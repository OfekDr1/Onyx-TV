@file:OptIn(UnstableApi::class)

package com.meridian.tv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.meridian.data.subtitle.SubtitleCharset
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale

/**
 * Walks through the ways a stream can be opened: each candidate URL in order, and for a URL whose
 * container could not be recognised, a second try that reads it as an HLS playlist (many
 * providers serve playlists from URLs with no telling extension).
 */
class StreamAttempts(private val urls: List<String>) {
    data class Attempt(val url: String, val forceHls: Boolean)

    private var index = 0
    private var forceHls = false

    val current: Attempt? get() = urls.getOrNull(index)?.let { Attempt(it, forceHls) }

    /** Moves on after a failure and returns what to try next, or null when nothing is left. */
    fun next(unrecognizedFormat: Boolean): Attempt? {
        if (index >= urls.size) return null
        if (unrecognizedFormat && !forceHls) {
            forceHls = true
        } else {
            forceHls = false
            index++
        }
        return current
    }

    fun restart() {
        index = 0
        forceHls = false
    }
}

/** The part of the broadcast the live seek bar shows. Fractions run from [startMs] to [endMs]. */
data class LiveTimeline(val startMs: Long, val endMs: Long, val playheadMs: Long, val liveMs: Long) {
    val playheadFraction: Float get() = fraction(playheadMs)
    val liveFraction: Float get() = fraction(liveMs)

    private fun fraction(timeMs: Long): Float =
        if (endMs <= startMs) 1f else ((timeMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

/** The arithmetic of watching a live channel behind the live edge. */
object Timeshift {
    /** Closer to live than this counts as live: stream latency alone accounts for a few seconds. */
    const val LIVE_EDGE_TOLERANCE_MS = 8_000L

    /** Providers keep at most a week of archive, which is also how far back the guide reaches. */
    const val MAX_BEHIND_MS = 7L * 24L * 60L * 60L * 1000L

    private const val MINUTE_MS = 60_000L
    private const val DEFAULT_SPAN_MS = 60L * MINUTE_MS
    private const val SPAN_STEP_MS = 30L * MINUTE_MS

    fun isAtLiveEdge(behindMs: Long): Boolean = behindMs < LIVE_EDGE_TOLERANCE_MS

    /** The lag after seeking by [deltaMs] (negative rewinds), kept between live and the archive's depth. */
    fun behindAfterSeek(behindMs: Long, deltaMs: Long): Long = (behindMs - deltaMs).coerceIn(0L, MAX_BEHIND_MS)

    /** Archive addresses name their start to the minute, so a stream is opened on the minute before. */
    fun archiveStart(targetMs: Long): Long = targetMs - Math.floorMod(targetMs, MINUTE_MS)

    /** `LIVE` is drawn by the caller; this is the offset shown otherwise, such as `-04:15` or `-1:02:07`. */
    fun offsetLabel(behindMs: Long): String {
        val totalSeconds = behindMs.coerceAtLeast(0) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "-%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "-%02d:%02d", minutes, seconds)
        }
    }

    /**
     * The seek bar's range: the programme on air when the playhead is inside it, otherwise the
     * last hour, widened in half-hour steps to keep the playhead on the bar.
     */
    fun timeline(nowMs: Long, behindMs: Long, programStartMs: Long?, programEndMs: Long?): LiveTimeline {
        val playhead = nowMs - behindMs.coerceAtLeast(0)
        val inProgram = programStartMs != null && programEndMs != null &&
            programStartMs <= playhead && programEndMs > nowMs
        if (inProgram) return LiveTimeline(programStartMs, programEndMs, playhead, nowMs)
        var start = nowMs - DEFAULT_SPAN_MS
        if (playhead < start + SPAN_STEP_MS / 6) {
            val lag = nowMs - playhead + SPAN_STEP_MS / 6
            start = nowMs - ((lag + SPAN_STEP_MS - 1) / SPAN_STEP_MS) * SPAN_STEP_MS
        }
        return LiveTimeline(start, nowMs, playhead, nowMs)
    }
}

/**
 * A subtitle file held in memory as UTF-8, whatever encoding it arrived in. Hebrew subtitles
 * saved as Windows-1255 are the case this exists for; [SubtitleCharset] detects and converts them.
 */
class SubtitleBytes(raw: ByteArray) {
    val utf8: ByteArray = SubtitleCharset.toUtf8(raw)
    private var position = 0
    private var end = utf8.size

    /** Selects the byte range to serve and returns its length. [length] below zero means "to the end". */
    fun open(start: Long, length: Long): Long {
        position = start.coerceIn(0L, utf8.size.toLong()).toInt()
        end = if (length < 0) utf8.size else (position + length).coerceAtMost(utf8.size.toLong()).toInt()
        return (end - position).toLong()
    }

    /** Copies up to [length] bytes into [target]. Returns -1 once the range is used up. */
    fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val available = end - position
        if (available <= 0) return -1
        val count = minOf(available, length)
        System.arraycopy(utf8, position, target, offset, count)
        position += count
        return count
    }
}

/**
 * Sits in front of the player's network stack. Requests for sidecar subtitle files are downloaded
 * whole, converted to UTF-8 through [SubtitleCharset] and served from memory; every other request
 * (video, audio, playlists) passes straight through.
 */
class SubtitleCharsetDataSource(
    private val upstream: DataSource,
    private val isSubtitle: (Uri) -> Boolean,
) : DataSource {
    private var subtitle: SubtitleBytes? = null
    private var subtitleUri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        if (!isSubtitle(dataSpec.uri)) {
            subtitle = null
            subtitleUri = null
            return upstream.open(dataSpec)
        }
        val whole = dataSpec.buildUpon().setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build()
        val raw = try {
            upstream.open(whole)
            readAll(upstream)
        } catch (e: InterruptedIOException) {
            throw e
        } catch (_: IOException) {
            // A subtitle file that cannot be fetched must not stop the film: play without it.
            ByteArray(0)
        } finally {
            runCatching { upstream.close() }
        }
        val converted = SubtitleBytes(raw)
        subtitle = converted
        subtitleUri = dataSpec.uri
        return converted.open(dataSpec.position, dataSpec.length)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val converted = subtitle ?: return upstream.read(buffer, offset, length)
        return converted.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = if (subtitle != null) subtitleUri else upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (subtitle != null) emptyMap() else upstream.responseHeaders

    override fun close() {
        if (subtitle != null) {
            subtitle = null
            subtitleUri = null
        } else {
            upstream.close()
        }
    }

    private fun readAll(source: DataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = source.read(chunk, 0, chunk.size)
            if (read == C.RESULT_END_OF_INPUT) break
            out.write(chunk, 0, read)
            if (out.size() > MAX_SUBTITLE_BYTES) throw IOException("Subtitle file is too large")
        }
        return out.toByteArray()
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val isSubtitle: (Uri) -> Boolean,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SubtitleCharsetDataSource(upstream.createDataSource(), isSubtitle)
    }

    private companion object {
        const val MAX_SUBTITLE_BYTES = 16 * 1024 * 1024
    }
}
