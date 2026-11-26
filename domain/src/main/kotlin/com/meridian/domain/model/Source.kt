package com.meridian.domain.model

enum class SourceType { XTREAM, M3U }

data class IptvSource(
    val id: Long,
    val name: String,
    val type: SourceType,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val playlistUrl: String = "",
    /** XMLTV URL entered by the user. Takes precedence over [detectedEpgUrl]. */
    val epgUrl: String = "",
    /** XMLTV URL advertised by the playlist header (`url-tvg` / `x-tvg-url`). */
    val detectedEpgUrl: String = "",
    /** IANA zone or UTC offset the Xtream panel formats timeshift times in. */
    val serverTimeZone: String? = null,
    val channelCount: Int = 0,
    val lastChannelSyncMs: Long = 0,
    val lastEpgSyncMs: Long = 0,
) {
    val effectiveEpgUrl: String get() = epgUrl.ifBlank { detectedEpgUrl }
}

/** User-editable fields of a source, used by both the add and edit forms. */
data class SourceDraft(
    val name: String = "",
    val type: SourceType = SourceType.XTREAM,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val playlistUrl: String = "",
    val epgUrl: String = "",
)

enum class SourceField { NAME, SERVER_URL, USERNAME, PASSWORD, PLAYLIST_URL, EPG_URL }
