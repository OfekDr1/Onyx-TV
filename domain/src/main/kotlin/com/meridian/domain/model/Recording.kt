package com.meridian.domain.model

enum class RecordingStatus { SCHEDULED, RECORDING, COMPLETED, FAILED }

data class Recording(
    val id: Long,
    val channelId: String,
    val channelName: String,
    val channelLogoUrl: String?,
    val title: String,
    val description: String?,
    /** Planned window. For program recordings these are the program's own timestamps. */
    val startMs: Long,
    val endMs: Long,
    val status: RecordingStatus,
    val filePath: String? = null,
    val sizeBytes: Long = 0,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    /** Set for [RecordingStatus.FAILED], and for completed recordings that ended early. */
    val error: RecordingError? = null,
    val createdAtMs: Long = 0,
    /** Where the recording was copied on the NAS share, once it has been exported. */
    val exportedPath: String? = null,
) {
    val isPlayable: Boolean get() = status == RecordingStatus.COMPLETED && !filePath.isNullOrEmpty()
}

enum class RecordingError {
    MISSED,
    NO_DATA,
    STREAM_FAILED,
    STORAGE_FULL,
    STORAGE_UNAVAILABLE,
    UNSUPPORTED_STREAM,
    INTERRUPTED,
}

data class RecordingRequest(
    val channel: Channel,
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
)

data class StorageInfo(val freeBytes: Long, val totalBytes: Long, val usedByRecordingsBytes: Long)
