package com.meridian.data.recording

import com.meridian.data.common.HttpDownloader
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.repository.RecordingEngine
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okio.BufferedSource

/**
 * Captures a live stream to a file.
 *
 * Continuous MPEG-TS streams are copied as they arrive. HLS streams are followed segment by
 * segment and the segments appended, which yields the same kind of file. Dropped connections are
 * retried, since a recording that survives a brief outage is worth far more than one that stops.
 */
@Singleton
class StreamRecordingEngine @Inject constructor(
    client: OkHttpClient,
    private val downloader: HttpDownloader,
    private val storage: RecordingStorage,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
) : RecordingEngine {
    // A live stream has no end, so there is no overall call timeout; a stalled socket still fails.
    private val streamClient = client.newBuilder()
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(STALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    override suspend fun capture(
        recordingId: Long,
        fileName: String,
        stream: StreamSpec,
        untilMs: Long,
        onFile: suspend (path: String) -> Unit,
        onProgress: suspend (bytes: Long) -> Unit,
    ): RecordingError? = withContext(dispatchers.io) {
        val target = storage.createTarget("$fileName [$recordingId].ts")
            ?: return@withContext RecordingError.STORAGE_UNAVAILABLE
        onFile(target.location)
        val output = try {
            target.open().buffered(COPY_BUFFER)
        } catch (_: Exception) {
            // Content providers report a vanished drive in more ways than an IOException.
            return@withContext RecordingError.STORAGE_UNAVAILABLE
        }
        try {
            output.use { Session(target, it, stream, untilMs, onProgress).run() }
        } catch (_: IOException) {
            // Closing flushes what is still buffered, which is where a full disk shows up last.
            RecordingError.STORAGE_UNAVAILABLE
        }
    }

    private inner class Session(
        private val target: RecordingTarget,
        private val output: OutputStream,
        private val stream: StreamSpec,
        private val untilMs: Long,
        private val onProgress: suspend (Long) -> Unit,
    ) {
        private var written = target.length()
        private var lastProgressAt = 0L
        private var lastSpaceCheckAt = 0L

        suspend fun run(): RecordingError? {
            var failures = 0
            var candidate = 0
            while (clock.now() < untilMs) {
                currentCoroutineContext().ensureActive()
                val url = stream.candidates[candidate % stream.candidates.size]
                val before = written
                val finished = try {
                    captureFrom(url)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: StopCapture) {
                    flush()
                    return e.reason
                } catch (_: Exception) {
                    false
                }
                flush()?.let { return it }
                if (finished) return null

                // Data since the last failure means the stream works and merely dropped.
                if (written - before >= HEALTHY_BYTES) failures = 0
                failures++
                if (failures > MAX_FAILURES) return RecordingError.STREAM_FAILED
                if (written == before) candidate++
                delay(RETRY_DELAYS_MS[(failures - 1).coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
            }
            return null
        }

        /** Returns true when capture reached its end, false when the stream dropped. */
        private suspend fun captureFrom(url: String): Boolean =
            downloader.open(url, stream.headers, streamClient) { response ->
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                val path = response.request.url.encodedPath.lowercase()
                val source = response.body.source()
                val isPlaylist = "mpegurl" in contentType || path.endsWith(".m3u8") || path.endsWith(".m3u") ||
                    (source.request(7) && HlsPlaylist.looksLikePlaylist(source.peek().readUtf8(7)))
                if (isPlaylist) {
                    followPlaylist(response.request.url.toString(), source.readUtf8())
                } else {
                    copy(source)
                    clock.now() >= untilMs
                }
            }

        /** Copies until the stream ends or the capture window closes. */
        private suspend fun copy(source: BufferedSource, stopAtDeadline: Boolean = true) {
            val buffer = ByteArray(COPY_BUFFER)
            while (!stopAtDeadline || clock.now() < untilMs) {
                val read = source.read(buffer)
                if (read < 0) return
                write(buffer, read)
            }
        }

        private suspend fun followPlaylist(playlistUrl: String, firstBody: String): Boolean {
            var url = playlistUrl
            var playlist = HlsPlaylist.parse(firstBody, url)
            if (playlist.isMaster) {
                url = playlist.bestVariant?.url ?: return false
                playlist = fetchPlaylist(url)
            }
            var lastSequence = -1L
            var idlePolls = 0
            while (true) {
                if (playlist.encrypted || playlist.usesInitSegment) throw StopCapture(RecordingError.UNSUPPORTED_STREAM)

                val segments = playlist.segments
                // Numbering that jumps backwards means the provider restarted the stream.
                if (segments.isNotEmpty() && segments.last().sequence < lastSequence - segments.size) lastSequence = -1L
                // The first pass takes only the newest segments, so the recording starts near
                // "now" rather than with the provider's whole sliding window.
                val pending = if (lastSequence < 0) {
                    segments.takeLast(INITIAL_SEGMENTS)
                } else {
                    segments.filter { it.sequence > lastSequence }
                }
                for (segment in pending) {
                    downloader.open(segment.url, stream.headers, streamClient) { response ->
                        copy(response.body.source(), stopAtDeadline = false)
                    }
                    lastSequence = segment.sequence
                }

                if (clock.now() >= untilMs || playlist.endList) return true
                idlePolls = if (pending.isEmpty()) idlePolls + 1 else 0
                if (idlePolls > MAX_IDLE_POLLS) return false

                delay((playlist.targetDurationSec * 500).toLong().coerceIn(MIN_POLL_MS, MAX_POLL_MS))
                playlist = fetchPlaylist(url)
            }
        }

        private suspend fun fetchPlaylist(url: String): HlsPlaylist =
            downloader.open(url, stream.headers, streamClient) { response ->
                HlsPlaylist.parse(response.body.string(), response.request.url.toString())
            }

        private suspend fun write(buffer: ByteArray, count: Int) {
            try {
                output.write(buffer, 0, count)
            } catch (_: IOException) {
                throw StopCapture(storageFailure())
            }
            written += count
            val now = clock.now()
            if (now - lastProgressAt >= PROGRESS_INTERVAL_MS) {
                lastProgressAt = now
                currentCoroutineContext().ensureActive()
                onProgress(written)
            }
            if (now - lastSpaceCheckAt >= SPACE_CHECK_INTERVAL_MS) {
                lastSpaceCheckAt = now
                if (freeBytes() < MIN_FREE_BYTES) throw StopCapture(RecordingError.STORAGE_FULL)
            }
        }

        /** Returns the storage problem that prevented the flush, if there was one. */
        private suspend fun flush(): RecordingError? {
            val failure = try {
                output.flush()
                null
            } catch (_: IOException) {
                storageFailure()
            }
            onProgress(written)
            return failure
        }

        private fun freeBytes(): Long = target.freeBytes()

        private fun storageFailure(): RecordingError =
            if (freeBytes() < MIN_FREE_BYTES) RecordingError.STORAGE_FULL else RecordingError.STORAGE_UNAVAILABLE
    }

    /** Ends the capture for a reason that retrying cannot fix. */
    private class StopCapture(val reason: RecordingError) : Exception()

    private companion object {
        const val COPY_BUFFER = 64 * 1024
        const val STALL_TIMEOUT_SEC = 20L
        const val MIN_FREE_BYTES = 200L * 1024L * 1024L
        const val HEALTHY_BYTES = 1024L * 1024L
        const val MAX_FAILURES = 6
        const val PROGRESS_INTERVAL_MS = 3_000L
        const val SPACE_CHECK_INTERVAL_MS = 10_000L
        const val INITIAL_SEGMENTS = 3
        const val MAX_IDLE_POLLS = 12
        const val MIN_POLL_MS = 1_000L
        const val MAX_POLL_MS = 6_000L
        val RETRY_DELAYS_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 15_000)
    }
}
