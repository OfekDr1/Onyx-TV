package com.meridian.domain.model

/** Everything the player needs to open a stream. [fallbackUrls] are tried in order if [url] fails. */
data class StreamSpec(
    val url: String,
    val fallbackUrls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
) {
    val candidates: List<String> get() = listOf(url) + fallbackUrls
}

sealed interface PlaybackRequest {
    data class Live(val channelId: String, val group: ChannelGroup) : PlaybackRequest

    data class Catchup(
        val channelId: String,
        val startMs: Long,
        val endMs: Long,
        val title: String,
    ) : PlaybackRequest

    data class Vod(val itemId: String, val fromStart: Boolean) : PlaybackRequest

    data class RecordingFile(val recordingId: Long) : PlaybackRequest
}

enum class PlayMethod { DIRECT_PLAY, TRANSCODE }

/** Why direct play was abandoned. Decides how conservative the transcode request is. */
enum class TranscodeReason { STALLED, UNSUPPORTED_FORMAT }

data class SubtitleSource(
    val url: String,
    val mimeType: String,
    val language: String?,
    val label: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
)

data class VodPlayback(
    val item: MediaItem,
    val stream: StreamSpec,
    val method: PlayMethod,
    val mediaSourceId: String,
    val playSessionId: String?,
    val subtitles: List<SubtitleSource>,
    val startPositionMs: Long,
    val durationMs: Long?,
    /** Languages of the tracks the server would pick by default for this user, if any. */
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
)

data class PlaybackProgress(
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String?,
    val positionMs: Long,
    val isPaused: Boolean,
    val method: PlayMethod,
)
