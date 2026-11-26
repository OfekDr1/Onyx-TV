package com.meridian.data.remote.xtream

import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class XtreamAccount(val baseUrl: String, val username: String, val password: String)

data class XtreamStreamRef(val account: XtreamAccount, val streamId: Long)

/** Builds every URL of the Xtream Codes API. Nothing here touches the network. */
object XtreamUrls {
    private val timeshiftStart = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm", Locale.ROOT)
    private val serverClock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val streamUrl = Regex("""^(https?://[^/?#]+)(?:/live)?/([^/?#]+)/([^/?#]+)/(\d+)(?:\.[A-Za-z0-9]+)?(?:[?#].*)?$""")
    private const val MAX_OFFSET_SECONDS = 18 * 3600
    private const val QUARTER_HOUR_SECONDS = 900

    fun playerApi(account: XtreamAccount, action: String? = null, params: Map<String, String> = emptyMap()): String =
        buildString {
            append(account.baseUrl).append("/player_api.php?username=").append(query(account.username))
            append("&password=").append(query(account.password))
            if (action != null) append("&action=").append(action)
            for ((key, value) in params) append('&').append(key).append('=').append(query(value))
        }

    fun xmltv(account: XtreamAccount): String =
        "${account.baseUrl}/xmltv.php?username=${query(account.username)}&password=${query(account.password)}"

    fun live(account: XtreamAccount, streamId: Long, extension: String = "ts"): String =
        "${account.baseUrl}/live/${path(account.username)}/${path(account.password)}/$streamId.$extension"

    /**
     * Archive playback URL: `/timeshift/{user}/{pass}/{minutes}/{yyyy-MM-dd:HH-mm}/{stream}.{ext}`.
     * The start time must be expressed in the panel's own time zone, hence [serverZone].
     */
    fun timeshift(
        account: XtreamAccount,
        streamId: Long,
        startMs: Long,
        endMs: Long,
        serverZone: ZoneId,
        extension: String = "ts",
    ): String = "${account.baseUrl}/timeshift/${path(account.username)}/${path(account.password)}/" +
        "${durationMinutes(startMs, endMs)}/${formatStart(startMs, serverZone)}/$streamId.$extension"

    /** The query-string form of the same request, accepted by panels that reject the path form. */
    fun timeshiftQuery(
        account: XtreamAccount,
        streamId: Long,
        startMs: Long,
        endMs: Long,
        serverZone: ZoneId,
    ): String = "${account.baseUrl}/streaming/timeshift.php?username=${query(account.username)}" +
        "&password=${query(account.password)}&stream=$streamId" +
        "&start=${formatStart(startMs, serverZone)}&duration=${durationMinutes(startMs, endMs)}"

    /** All known forms of the archive URL, most widely supported first. */
    fun timeshiftCandidates(
        account: XtreamAccount,
        streamId: Long,
        startMs: Long,
        endMs: Long,
        serverZone: ZoneId,
    ): List<String> = listOf(
        timeshift(account, streamId, startMs, endMs, serverZone, "ts"),
        timeshiftQuery(account, streamId, startMs, endMs, serverZone),
        timeshift(account, streamId, startMs, endMs, serverZone, "m3u8"),
    )

    fun formatStart(startMs: Long, serverZone: ZoneId): String =
        timeshiftStart.format(Instant.ofEpochMilli(startMs).atZone(serverZone))

    /** Whole minutes covering the range, rounded up so the end of the program is not cut off. */
    fun durationMinutes(startMs: Long, endMs: Long): Int {
        val millis = (endMs - startMs).coerceAtLeast(0)
        return ((millis + 59_999) / 60_000).toInt().coerceAtLeast(1)
    }

    fun zoneOrNull(timeZone: String?): ZoneId? {
        val id = timeZone?.trim().orEmpty()
        if (id.isEmpty()) return null
        return try {
            ZoneId.of(id)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Derives the panel's UTC offset from its reported wall clock and epoch time, for panels
     * that do not name their time zone. Returns an offset id such as `+02:00`.
     */
    fun zoneFromServerClock(timeNow: String?, timestampNow: Long?): String? {
        if (timeNow.isNullOrBlank() || timestampNow == null || timestampNow <= 0) return null
        return try {
            val wallClock = LocalDateTime.parse(timeNow.trim(), serverClock).toEpochSecond(ZoneOffset.UTC)
            val quarters = ((wallClock - timestampNow).toDouble() / QUARTER_HOUR_SECONDS).roundToInt()
            val offset = quarters * QUARTER_HOUR_SECONDS
            if (abs(offset) > MAX_OFFSET_SECONDS) null else ZoneOffset.ofTotalSeconds(offset).id
        } catch (_: Exception) {
            null
        }
    }

    /** Recognizes an Xtream live URL inside a playlist so its archive URL can be derived. */
    fun parseStreamUrl(url: String): XtreamStreamRef? {
        val match = streamUrl.matchEntire(url.trim()) ?: return null
        val (base, user, pass, id) = match.destructured
        if (user.equals("movie", true) || user.equals("series", true) || user.equals("timeshift", true)) return null
        val streamId = id.toLongOrNull() ?: return null
        return XtreamStreamRef(XtreamAccount(base, percentDecode(user), percentDecode(pass)), streamId)
    }

    private fun query(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun path(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (byte in bytes) {
            val code = byte.toInt() and 0xFF
            val char = code.toChar()
            if (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char in "-._~") {
                out.append(char)
            } else {
                out.append('%').append(HEX[code shr 4]).append(HEX[code and 0x0F])
            }
        }
        return out.toString()
    }

    private fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = ArrayList<Byte>(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index]
            val hex = if (char == '%' && index + 2 < value.length) {
                value.substring(index + 1, index + 3).toIntOrNull(16)
            } else {
                null
            }
            if (hex != null) {
                bytes += hex.toByte()
                index += 3
            } else {
                char.toString().toByteArray(Charsets.UTF_8).forEach { bytes += it }
                index++
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private const val HEX = "0123456789ABCDEF"
}
