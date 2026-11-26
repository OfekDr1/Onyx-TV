package com.meridian.data.remote.epg

import java.io.InputStream
import java.io.PushbackInputStream
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import org.xmlpull.v1.XmlPullParser

sealed interface XmlTvEvent {
    data class Channel(val id: String, val displayNames: List<String>) : XmlTvEvent

    data class Programme(
        val channelId: String,
        val startMs: Long,
        val endMs: Long,
        val title: String,
        val description: String?,
    ) : XmlTvEvent
}

object XmlTvTime {
    private const val MISSING_STOP_DURATION_MS = 3_600_000L

    /**
     * Parses XMLTV timestamps such as `20261125143000 +0200`, `202611251430`, or
     * `20261125143000Z`. A timestamp without an offset is taken as UTC, per the XMLTV DTD.
     */
    fun parse(value: String?): Long? {
        val text = value?.trim() ?: return null
        var digits = 0
        while (digits < text.length && text[digits] in '0'..'9') digits++
        if (digits < 8) return null

        fun field(from: Int, length: Int, default: Int): Int =
            if (digits >= from + length) text.substring(from, from + length).toInt() else default

        val hour = field(8, 2, 0)
        val minute = field(10, 2, 0)
        val second = field(12, 2, 0)
        if (hour > 23 || minute > 59 || second > 60) return null

        val epochDay = try {
            LocalDate.of(field(0, 4, 0), field(4, 2, 1), field(6, 2, 1)).toEpochDay()
        } catch (_: Exception) {
            return null
        }
        val offsetSeconds = parseOffset(text.substring(digits)) ?: return null
        return (epochDay * 86_400L + hour * 3_600L + minute * 60L + second - offsetSeconds) * 1000L
    }

    /** End time to assume for a programme that declares no `stop`. */
    fun defaultStop(startMs: Long): Long = startMs + MISSING_STOP_DURATION_MS

    private fun parseOffset(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty() || text.equals("Z", true) || text.equals("UTC", true) || text.equals("GMT", true)) return 0
        val sign = when (text[0]) {
            '+' -> 1
            '-' -> -1
            else -> return 0
        }
        val numbers = text.substring(1).replace(":", "")
        if (numbers.length < 2 || numbers.any { it !in '0'..'9' }) return null
        val hours = numbers.substring(0, 2).toInt()
        val minutes = if (numbers.length >= 4) numbers.substring(2, 4).toInt() else 0
        if (hours > 18 || minutes > 59) return null
        return sign * (hours * 3600 + minutes * 60)
    }
}

/**
 * Streaming XMLTV reader. Events are produced lazily while the document is pulled, so a guide of
 * hundreds of megabytes is processed in constant memory.
 */
class XmlTvParser(private val newParser: () -> XmlPullParser) {

    /**
     * @param wantsProgramme lets the caller skip programmes of channels it does not carry before
     *   any of their text is read, which is most of a typical provider feed.
     */
    fun parse(input: InputStream, wantsProgramme: (channelId: String) -> Boolean = { true }): Sequence<XmlTvEvent> =
        sequence {
            val parser = newParser()
            try {
                parser.setFeature(FEATURE_RELAXED, true)
            } catch (_: Exception) {
                // Strict parsing is fine; relaxed mode only tolerates sloppier feeds.
            }
            parser.setInput(gunzipIfNeeded(input), null)

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "channel" -> readChannel(parser)?.let { yield(it) }
                        "programme" -> readProgramme(parser, wantsProgramme)?.let { yield(it) }
                    }
                }
                event = parser.next()
            }
        }

    private fun readChannel(parser: XmlPullParser): XmlTvEvent.Channel? {
        val id = parser.getAttributeValue(null, "id")?.trim()
        val names = ArrayList<String>(2)
        forEachChild(parser) { name ->
            if (name == "display-name") {
                readText(parser).trim().takeIf { it.isNotEmpty() }?.let(names::add)
            } else {
                skipElement(parser)
            }
        }
        return if (id.isNullOrEmpty()) null else XmlTvEvent.Channel(id, names)
    }

    private fun readProgramme(parser: XmlPullParser, wants: (String) -> Boolean): XmlTvEvent.Programme? {
        val channelId = parser.getAttributeValue(null, "channel")?.trim()
        val startMs = XmlTvTime.parse(parser.getAttributeValue(null, "start"))
        val stopMs = XmlTvTime.parse(parser.getAttributeValue(null, "stop"))
        if (channelId.isNullOrEmpty() || startMs == null || !wants(channelId)) {
            skipElement(parser)
            return null
        }

        var title: String? = null
        var description: String? = null
        forEachChild(parser) { name ->
            when (name) {
                "title" -> readText(parser).trim().let { if (title == null && it.isNotEmpty()) title = it }
                "desc" -> readText(parser).trim().let { if (description == null && it.isNotEmpty()) description = it }
                else -> skipElement(parser)
            }
        }

        val endMs = stopMs?.takeIf { it > startMs } ?: XmlTvTime.defaultStop(startMs)
        return XmlTvEvent.Programme(channelId, startMs, endMs, title ?: return null, description)
    }

    /** Invokes [onChild] at each direct child start tag. [onChild] must consume that element. */
    private inline fun forEachChild(parser: XmlPullParser, onChild: (name: String) -> Unit) {
        val depth = parser.depth
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) return
            if (event == XmlPullParser.END_TAG && parser.depth == depth) return
            if (event == XmlPullParser.START_TAG) onChild(parser.name)
        }
    }

    /** Concatenated text of the current element, which is left positioned on its end tag. */
    private fun readText(parser: XmlPullParser): String {
        val depth = parser.depth
        val text = StringBuilder()
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event == XmlPullParser.END_TAG && parser.depth == depth) break
            if (event == XmlPullParser.TEXT) text.append(parser.text)
        }
        return text.toString()
    }

    private fun skipElement(parser: XmlPullParser) {
        val depth = parser.depth
        while (true) {
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) return
            if (event == XmlPullParser.END_TAG && parser.depth == depth) return
        }
    }

    companion object {
        private const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"

        /** Guides are commonly served gzip-compressed regardless of their URL or headers. */
        fun gunzipIfNeeded(input: InputStream): InputStream {
            val pushback = PushbackInputStream(input, 2)
            val first = pushback.read()
            if (first < 0) return pushback
            val second = pushback.read()
            if (second >= 0) pushback.unread(second)
            pushback.unread(first)
            return if (first == 0x1F && second == 0x8B) GZIPInputStream(pushback, 64 * 1024) else pushback
        }
    }
}
