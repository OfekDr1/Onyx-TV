package com.meridian.data.recording

import java.net.URI

/** The parts of an HLS playlist that matter for capturing a live stream to a file. */
data class HlsPlaylist(
    val variants: List<Variant>,
    val segments: List<Segment>,
    val targetDurationSec: Double,
    val endList: Boolean,
    val encrypted: Boolean,
    val usesInitSegment: Boolean,
) {
    data class Variant(val url: String, val bandwidth: Long)

    data class Segment(val url: String, val sequence: Long, val durationSec: Double)

    val isMaster: Boolean get() = variants.isNotEmpty()

    /** The highest-bitrate rendition, which is what a recording should keep. */
    val bestVariant: Variant? get() = variants.maxByOrNull { it.bandwidth }

    companion object {
        private val bandwidth = Regex("""(?:^|,)BANDWIDTH=(\d+)""")
        private val keyMethod = Regex("""METHOD=([A-Za-z0-9-]+)""")

        fun looksLikePlaylist(head: String): Boolean = head.trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")

        fun parse(text: String, baseUrl: String): HlsPlaylist {
            val variants = ArrayList<Variant>()
            val segments = ArrayList<Segment>()
            var sequence = 0L
            var targetDuration = 6.0
            var endList = false
            var encrypted = false
            var initSegment = false
            var pendingBandwidth: Long? = null
            var pendingDuration: Double? = null

            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                when {
                    line.startsWith("#EXT-X-STREAM-INF:") ->
                        pendingBandwidth = bandwidth.find(line.substringAfter(':'))?.groupValues?.get(1)?.toLongOrNull() ?: 0L

                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                        sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L

                    line.startsWith("#EXT-X-TARGETDURATION:") ->
                        targetDuration = line.substringAfter(':').trim().toDoubleOrNull() ?: targetDuration

                    line.startsWith("#EXTINF:") ->
                        pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0

                    line.startsWith("#EXT-X-KEY:") -> {
                        val method = keyMethod.find(line)?.groupValues?.get(1)
                        encrypted = method != null && !method.equals("NONE", ignoreCase = true)
                    }

                    line.startsWith("#EXT-X-MAP:") -> initSegment = true
                    line.startsWith("#EXT-X-ENDLIST") -> endList = true
                    line.startsWith("#") -> Unit

                    pendingBandwidth != null -> {
                        variants += Variant(resolve(baseUrl, line), pendingBandwidth)
                        pendingBandwidth = null
                    }

                    else -> {
                        segments += Segment(resolve(baseUrl, line), sequence++, pendingDuration ?: 0.0)
                        pendingDuration = null
                    }
                }
            }
            return HlsPlaylist(variants, segments, targetDuration, endList, encrypted, initSegment)
        }

        fun resolve(baseUrl: String, reference: String): String {
            if (reference.startsWith("http://", true) || reference.startsWith("https://", true)) return reference
            return try {
                URI(baseUrl).resolve(reference).toString()
            } catch (_: Exception) {
                // URI rejects characters some servers leave unescaped; resolve by hand instead.
                val base = baseUrl.substringBefore('?').substringBefore('#')
                if (reference.startsWith("/")) {
                    val schemeEnd = base.indexOf("://")
                    val hostEnd = base.indexOf('/', if (schemeEnd < 0) 0 else schemeEnd + 3)
                    (if (hostEnd < 0) base else base.substring(0, hostEnd)) + reference
                } else {
                    base.substringBeforeLast('/') + "/" + reference
                }
            }
        }
    }
}
