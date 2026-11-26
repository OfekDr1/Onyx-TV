package com.meridian.data.remote.m3u

import com.meridian.data.remote.xtream.XtreamUrls
import com.meridian.domain.model.CatchupSpec
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Builds archive (catch-up) URLs for playlist channels.
 *
 * A URL is always produced, even for channels that declare no archive support: the best-known
 * convention for the stream's URL shape is used and the player reports it if the provider
 * refuses. Candidates are returned most-likely-first.
 */
object CatchupUrlBuilder {
    private val flussonicPlaylist = Regex("""/(index|video|mono)\.m3u8$""")

    fun build(
        streamUrl: String,
        spec: CatchupSpec?,
        startMs: Long,
        endMs: Long,
        nowMs: Long,
        xtreamZone: ZoneId,
    ): List<String> {
        val time = Times(startMs, endMs, nowMs)
        val type = spec?.type.orEmpty()
        val source = spec?.source

        val candidates = when {
            type == "xc" || type == "xtream" -> xtream(streamUrl, time, xtreamZone)
            type == "default" && source != null -> listOf(expand(source, time))
            type == "append" && source != null -> listOf(streamUrl + expand(source, time))
            type == "shift" || type == "timeshift" -> listOf(shift(streamUrl, time))
            type == "flussonic" || type == "fs" || type.startsWith("flussonic") ->
                listOfNotNull(flussonic(streamUrl, time))

            source != null -> listOf(
                if (source.startsWith("http", ignoreCase = true)) expand(source, time) else streamUrl + expand(source, time),
            )

            else -> emptyList()
        }
        if (candidates.isNotEmpty()) return candidates

        // Nothing declared (or the declared scheme did not fit the URL): infer from its shape.
        return (xtream(streamUrl, time, xtreamZone) + listOfNotNull(flussonic(streamUrl, time)) + shift(streamUrl, time))
            .distinct()
    }

    private fun xtream(streamUrl: String, time: Times, zone: ZoneId): List<String> {
        val ref = XtreamUrls.parseStreamUrl(streamUrl) ?: return emptyList()
        return XtreamUrls.timeshiftCandidates(ref.account, ref.streamId, time.startMs, time.endMs, zone)
    }

    private fun shift(streamUrl: String, time: Times): String {
        val separator = if ('?' in streamUrl) '&' else '?'
        return "$streamUrl${separator}utc=${time.start}&lutc=${time.now}"
    }

    private fun flussonic(streamUrl: String, time: Times): String? {
        val path = streamUrl.substringBefore('?')
        val query = streamUrl.substring(path.length)
        flussonicPlaylist.find(path)?.let { match ->
            val name = match.groupValues[1]
            return path.substring(0, match.range.first) + "/$name-${time.start}-${time.duration}.m3u8" + query
        }
        if (path.endsWith("/mpegts")) {
            return path.removeSuffix("/mpegts") + "/timeshift_abs-${time.start}.ts" + query
        }
        return null
    }

    /** Fills the placeholders used by `catchup-source` templates. */
    internal fun expand(template: String, time: Times): String {
        val utc = Instant.ofEpochSecond(time.start).atZone(ZoneOffset.UTC)
        val values = mapOf(
            "start" to time.start.toString(),
            "utc" to time.start.toString(),
            "end" to time.end.toString(),
            "utcend" to time.end.toString(),
            "timestamp" to time.now.toString(),
            "lutc" to time.now.toString(),
            "now" to time.now.toString(),
            "offset" to (time.now - time.start).toString(),
            "duration" to time.duration.toString(),
            "Y" to utc.year.toString(),
            "m" to utc.monthValue.twoDigits(),
            "d" to utc.dayOfMonth.twoDigits(),
            "H" to utc.hour.twoDigits(),
            "M" to utc.minute.twoDigits(),
            "S" to utc.second.twoDigits(),
        )
        return PLACEHOLDER.replace(template) { match -> values[match.groupValues[1]] ?: match.value }
    }

    private fun Int.twoDigits(): String = toString().padStart(2, '0')

    private val PLACEHOLDER = Regex("""\$?\{([A-Za-z]+)\}""")

    internal class Times(val startMs: Long, val endMs: Long, nowMs: Long) {
        val start: Long = startMs / 1000
        val end: Long = endMs / 1000
        val now: Long = nowMs / 1000
        val duration: Long = (end - start).coerceAtLeast(1)
    }
}
