package com.meridian.tv.ui

import com.meridian.domain.model.CastMember
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.PlaybackRequest

object Routes {
    const val HOME = "home"
    const val MOVIE = "movie/{id}"
    const val SERIES = "series/{id}"
    const val SOURCE_EDITOR = "source?id={id}"
    const val JELLYFIN = "jellyfin"
    const val PLAYER = "player/{request}"
    const val SEERR_DETAIL = "seerr/{mediaType}/{tmdbId}"
    const val PERSON = "person/{id}/{name}"

    const val ARG_ID = "id"
    const val ARG_NAME = "name"
    const val ARG_REQUEST = "request"

    fun movie(id: String) = "movie/${PlaybackRoute.hex(id)}"

    fun series(id: String) = "series/${PlaybackRoute.hex(id)}"

    fun sourceEditor(id: Long?) = "source?id=${id ?: -1L}"

    fun seerrDetail(type: DiscoverMediaType, tmdbId: Int) = "seerr/${type.wire}/$tmdbId"

    /** An actor's page. The cast id and name are hex-encoded, since a name may hold characters a route cannot. */
    fun person(cast: CastMember) = "person/${PlaybackRoute.hex(cast.id)}/${PlaybackRoute.hex(cast.name)}"

    fun player(request: PlaybackRequest) = "player/${PlaybackRoute.encode(request)}"

    fun itemId(argument: String?): String = argument?.let(PlaybackRoute::unhex).orEmpty()
}

/**
 * Carries a [PlaybackRequest] through a navigation route. Channel ids and titles can hold any
 * character, so the fields are joined and hex-encoded: the result needs no escaping, and it
 * survives process death along with the rest of the back stack.
 */
object PlaybackRoute {
    private const val SEPARATOR = '\u001F'

    fun encode(request: PlaybackRequest): String {
        val fields = when (request) {
            is PlaybackRequest.Live -> listOf("live", request.channelId, request.group.encode())
            is PlaybackRequest.Catchup -> listOf(
                "catchup",
                request.channelId,
                request.startMs.toString(),
                request.endMs.toString(),
                request.title,
            )
            is PlaybackRequest.Vod -> listOf("vod", request.itemId, request.fromStart.toString())
            is PlaybackRequest.RecordingFile -> listOf("recording", request.recordingId.toString())
        }
        return hex(fields.joinToString(SEPARATOR.toString()) { it.replace(SEPARATOR, ' ') })
    }

    fun decode(route: String?): PlaybackRequest? {
        val fields = route?.let(::unhex)?.split(SEPARATOR) ?: return null
        return try {
            when (fields.firstOrNull()) {
                "live" -> PlaybackRequest.Live(fields[1], ChannelGroup.decode(fields[2]))
                "catchup" -> PlaybackRequest.Catchup(fields[1], fields[2].toLong(), fields[3].toLong(), fields[4])
                "vod" -> PlaybackRequest.Vod(fields[1], fields[2].toBooleanStrict())
                "recording" -> PlaybackRequest.RecordingFile(fields[1].toLong())
                else -> null
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    fun hex(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            out.append(DIGITS[value ushr 4]).append(DIGITS[value and 0x0F])
        }
        return out.toString()
    }

    fun unhex(hex: String): String? {
        if (hex.length % 2 != 0) return null
        val bytes = ByteArray(hex.length / 2)
        for (index in bytes.indices) {
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            bytes[index] = ((high shl 4) or low).toByte()
        }
        return String(bytes, Charsets.UTF_8)
    }

    private const val DIGITS = "0123456789abcdef"
}
