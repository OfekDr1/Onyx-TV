package com.meridian.data.remote.m3u

import com.meridian.domain.model.CatchupSpec
import java.io.BufferedReader

sealed interface M3uItem {
    /** Attributes of the `#EXTM3U` line. */
    data class Header(val epgUrl: String?, val catchup: CatchupSpec?) : M3uItem

    data class Entry(
        val name: String,
        val url: String,
        val tvgId: String?,
        val tvgName: String?,
        val logoUrl: String?,
        val group: String?,
        val number: Int?,
        val catchup: CatchupSpec?,
        val userAgent: String?,
        val referrer: String?,
    ) : M3uItem
}

/**
 * Streaming parser for M3U and M3U Plus playlists. Lines are read one at a time, so playlists of
 * any size can be processed without loading them into memory.
 */
object M3uParser {
    private val vodExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "m4v", "mpg", "mpeg", "webm", "3gp", "vob", "divx",
    )

    fun parse(reader: BufferedReader, liveOnly: Boolean = true): Sequence<M3uItem> = sequence {
        var attributes: Map<String, String>? = null
        var title = ""
        var group: String? = null
        var userAgent: String? = null
        var referrer: String? = null
        var playlistCatchup: CatchupSpec? = null
        var first = true

        for (raw in reader.lineSequence()) {
            var line = raw.trim()
            if (first) {
                line = line.removePrefix("\uFEFF")
                first = false
            }
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val header = parseAttributes(line, 7).first
                    playlistCatchup = catchupOf(header)
                    val epgUrl = (header["url-tvg"] ?: header["x-tvg-url"])
                        ?.split(',')?.firstOrNull { it.isNotBlank() }?.trim()
                    yield(M3uItem.Header(epgUrl, playlistCatchup))
                }

                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val (parsed, name) = parseAttributes(line, extInfAttributesStart(line))
                    attributes = parsed
                    title = name
                }

                line.startsWith("#EXTGRP:", ignoreCase = true) -> group = line.substring(8).trim()

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val option = line.substring(11)
                    val value = option.substringAfter('=', "").trim()
                    when (option.substringBefore('=').trim().lowercase()) {
                        "http-user-agent" -> userAgent = value
                        "http-referrer", "http-referer" -> referrer = value
                    }
                }

                line.startsWith("#") -> Unit

                else -> {
                    val (url, urlHeaders) = splitInlineHeaders(line)
                    val tags = attributes.orEmpty()
                    if (!liveOnly || isLive(url)) {
                        val tvgName = tags["tvg-name"].clean()
                        yield(
                            M3uItem.Entry(
                                name = title.ifBlank { tvgName ?: nameFromUrl(url) },
                                url = url,
                                tvgId = tags["tvg-id"].clean(),
                                tvgName = tvgName,
                                logoUrl = tags["tvg-logo"].clean() ?: tags["logo"].clean(),
                                group = tags["group-title"].clean() ?: group.clean(),
                                number = (tags["tvg-chno"] ?: tags["channel-number"])?.trim()?.toIntOrNull(),
                                catchup = catchupOf(tags) ?: playlistCatchup,
                                userAgent = tags["user-agent"].clean() ?: userAgent.clean() ?: urlHeaders["user-agent"],
                                referrer = referrer.clean() ?: urlHeaders["referer"] ?: urlHeaders["referrer"],
                            ),
                        )
                    }
                    attributes = null
                    title = ""
                    group = null
                    userAgent = null
                    referrer = null
                }
            }
        }
    }

    /** Whether the playlist text looks like M3U at all. Used to validate a URL before saving. */
    fun looksLikePlaylist(head: String): Boolean {
        val text = head.removePrefix("\uFEFF").trimStart()
        return text.startsWith("#EXTM3U", ignoreCase = true) || text.contains("#EXTINF", ignoreCase = true)
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    /** Index just past the duration that follows `#EXTINF:`. */
    private fun extInfAttributesStart(line: String): Int {
        var index = 8
        while (index < line.length && (line[index] == '-' || line[index] == '.' || line[index] in '0'..'9')) index++
        return index
    }

    /**
     * Reads `key="value"` pairs starting at [from]. The first comma outside a quoted value ends
     * the attributes; everything after it is the display title, which may itself contain commas.
     */
    internal fun parseAttributes(line: String, from: Int): Pair<Map<String, String>, String> {
        val attributes = LinkedHashMap<String, String>()
        var index = from
        val length = line.length
        while (index < length) {
            val char = line[index]
            if (char.isWhitespace()) {
                index++
                continue
            }
            if (char == ',') return attributes to line.substring(index + 1).trim()

            val keyStart = index
            while (index < length && line[index] != '=' && line[index] != ',' && !line[index].isWhitespace()) index++
            if (index >= length || line[index] != '=') continue

            val key = line.substring(keyStart, index).lowercase()
            index++
            val value: String
            if (index < length && line[index] == '"') {
                val valueStart = ++index
                while (index < length && line[index] != '"') index++
                value = line.substring(valueStart, index)
                if (index < length) index++
            } else {
                val valueStart = index
                while (index < length && line[index] != ',' && !line[index].isWhitespace()) index++
                value = line.substring(valueStart, index)
            }
            if (key.isNotEmpty()) attributes[key] = value
        }
        return attributes to ""
    }

    private fun catchupOf(tags: Map<String, String>): CatchupSpec? {
        val type = (tags["catchup"] ?: tags["catchup-type"]).clean()
        val source = tags["catchup-source"].clean()
        val days = (tags["catchup-days"] ?: tags["timeshift"] ?: tags["tvg-rec"])?.trim()?.toIntOrNull() ?: 0
        if (type == null && source == null && days <= 0) return null
        return CatchupSpec(type = type.orEmpty().lowercase(), source = source, days = days)
    }

    /** Splits the Kodi-style `url|User-Agent=…&Referer=…` suffix off a stream URL. */
    private fun splitInlineHeaders(line: String): Pair<String, Map<String, String>> {
        val separator = line.indexOf('|')
        if (separator < 0) return line to emptyMap()
        val headers = HashMap<String, String>()
        for (pair in line.substring(separator + 1).split('&')) {
            val key = pair.substringBefore('=').trim().lowercase()
            val value = pair.substringAfter('=', "").trim()
            if (key.isNotEmpty() && value.isNotEmpty()) headers[key] = value
        }
        return line.substring(0, separator).trim() to headers
    }

    /** M3U Plus playlists often mix in films and series; those are not live channels. */
    private fun isLive(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        if ("/movie/" in path || "/series/" in path) return false
        val extension = path.substringAfterLast('/').substringAfterLast('.', "")
        return extension !in vodExtensions
    }

    private fun nameFromUrl(url: String): String =
        url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { url }
}
