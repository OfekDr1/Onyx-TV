package com.meridian.domain.repository

import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingRequest
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.model.StorageVolume
import com.meridian.domain.model.StreamSpec
import kotlinx.coroutines.flow.Flow

interface RecordingRepository {
    fun observeRecordings(): Flow<List<Recording>>

    /** The in-progress recording of a channel, if any. */
    fun observeActiveForChannel(channelId: String): Flow<Recording?>

    suspend fun get(id: Long): Recording?

    /** A scheduled or in-progress recording of the program starting at [startMs] on the channel. */
    suspend fun findPending(channelId: String, startMs: Long): Recording?

    /** Every recording that is scheduled or marked in progress. */
    suspend fun pending(): List<Recording>

    suspend fun create(request: RecordingRequest, status: RecordingStatus): Recording

    /** Removes the entry and its file. */
    suspend fun delete(id: Long)

    suspend fun markRecording(id: Long, filePath: String, startedAtMs: Long)

    suspend fun updateSize(id: Long, sizeBytes: Long)

    suspend fun markCompleted(id: Long, finishedAtMs: Long, sizeBytes: Long, warning: RecordingError?)

    /** Marks the entry failed and discards any file it left behind. */
    suspend fun markFailed(id: Long, finishedAtMs: Long, error: RecordingError)

    /** Records the NAS path of an exported recording. With [deleteLocal] the device's copy is removed too. */
    suspend fun markExported(id: Long, remotePath: String, deleteLocal: Boolean)

    /** Bytes currently on disk for the recording. Zero if it has no file. */
    suspend fun fileSize(id: Long): Long

    suspend fun storageInfo(): StorageInfo

    /** The built-in location first, then every mounted external or USB volume. */
    suspend fun storageVolumes(): List<StorageVolume>

    /** Whether recordings can currently be written to [location] (a directory path or tree URI). */
    suspend fun isWritable(location: String): Boolean
}

/** Starts and stops captures at the right time. Implemented by the platform layer. */
interface RecordingScheduler {
    /** Arms the recording for its start time, or starts it now if that time has passed. */
    fun schedule(recording: Recording)

    fun cancel(recordingId: Long)

    /** Stops an in-progress capture, keeping what was recorded. */
    fun stop(recordingId: Long)
}

/** Writes a live stream to local storage. */
interface RecordingEngine {
    /**
     * Captures [stream] until [untilMs], until the stream can no longer be read, or until the
     * calling coroutine is cancelled. [onFile] is invoked once with the output location (a file
     * path or a content URI) before any data is written. Returns why capture ended early, or null if it ran to [untilMs].
     */
    suspend fun capture(
        recordingId: Long,
        fileName: String,
        stream: StreamSpec,
        untilMs: Long,
        onFile: suspend (path: String) -> Unit,
        onProgress: suspend (bytes: Long) -> Unit,
    ): RecordingError?
}
