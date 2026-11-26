package com.meridian.data.remote.jellyfin

import java.net.URLEncoder

/** Shapes the HLS transcode URL used when the viewer caps the streaming quality. */
object TranscodeUrl {
    private const val DEFAULT_AUDIO_BITRATE = 192_000
    private const val MIN_VIDEO_BITRATE = 300_000
    private val capParameters = setOf("maxstreamingbitrate", "videobitrate", "maxheight")

    /**
     * Applies a bitrate and height cap to a transcode URL handed out by the server. The server
     * reads parameter names case-insensitively, so any spelling already present is replaced.
     */
    fun withCap(url: String, maxBitrate: Int, maxHeight: Int?): String {
        val fragmentless = url.substringBefore('#')
        val path = fragmentless.substringBefore('?')
        val pairs = fragmentless.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        val audioBitrate = pairs.firstOrNull { it.substringBefore('=').equals("AudioBitrate", ignoreCase = true) }
            ?.substringAfter('=', "")?.toIntOrNull() ?: DEFAULT_AUDIO_BITRATE
        val kept = pairs.filterNot { it.substringBefore('=').lowercase() in capParameters }
        val cap = buildList {
            add("MaxStreamingBitrate=$maxBitrate")
            add("VideoBitRate=${videoBitrate(maxBitrate, audioBitrate)}")
            if (maxHeight != null) add("MaxHeight=$maxHeight")
        }
        return path + "?" + (kept + cap).joinToString("&")
    }

    /** The transcode URL to use when the server did not offer one of its own. */
    fun build(
        serverUrl: String,
        itemId: String,
        mediaSourceId: String,
        deviceId: String,
        playSessionId: String?,
        maxBitrate: Int,
        maxHeight: Int?,
    ): String {
        val parameters = buildList {
            add("MediaSourceId" to mediaSourceId)
            add("DeviceId" to deviceId)
            if (playSessionId != null) add("PlaySessionId" to playSessionId)
            add("VideoCodec" to "h264")
            add("AudioCodec" to "aac")
            add("AudioBitrate" to DEFAULT_AUDIO_BITRATE.toString())
            add("TranscodingMaxAudioChannels" to "2")
            add("SegmentContainer" to "ts")
            add("MinSegments" to "1")
            add("BreakOnNonKeyFrames" to "true")
        }.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        return withCap("${serverUrl.trimEnd('/')}/Videos/$itemId/master.m3u8?$parameters", maxBitrate, maxHeight)
    }

    /** What is left for video once the audio track has taken its share of the cap. */
    fun videoBitrate(maxBitrate: Int, audioBitrate: Int): Int =
        (maxBitrate - audioBitrate.coerceAtLeast(0)).coerceAtLeast(minOf(MIN_VIDEO_BITRATE, maxBitrate))
}
