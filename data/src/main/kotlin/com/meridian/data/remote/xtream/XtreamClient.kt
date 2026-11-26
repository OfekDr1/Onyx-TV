package com.meridian.data.remote.xtream

import com.meridian.data.common.AppException
import com.meridian.domain.model.AppError
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeToSequence
import okhttp3.ResponseBody
import okio.ByteString.Companion.decodeBase64
import retrofit2.http.GET
import retrofit2.http.Streaming
import retrofit2.http.Url

interface XtreamApi {
    @GET
    suspend fun get(@Url url: String): JsonElement

    @Streaming
    @GET
    suspend fun stream(@Url url: String): ResponseBody
}

@Singleton
class XtreamClient @Inject constructor(
    private val api: XtreamApi,
    private val json: Json,
) {
    /** Verifies the credentials. Throws [AppException] with [AppError.Unauthorized] if rejected. */
    suspend fun authenticate(account: XtreamAccount): XtreamServerInfo {
        val root = api.get(XtreamUrls.playerApi(account)) as? JsonObject
            ?: throw AppException(AppError.InvalidResponse)
        val user = root["user_info"] as? JsonObject ?: throw AppException(AppError.InvalidResponse)

        val authorized = user["auth"].scalarOrNull()?.trim().let { it == "1" || it.equals("true", true) }
        val status = user["status"].scalarOrNull()?.trim().orEmpty()
        val active = status.isEmpty() || status.equals("Active", ignoreCase = true)
        if (!authorized || !active) throw AppException(AppError.Unauthorized)

        val server = root["server_info"] as? JsonObject
        val named = server?.get("timezone").scalarOrNull()?.takeIf { XtreamUrls.zoneOrNull(it) != null }
        val derived = XtreamUrls.zoneFromServerClock(
            server?.get("time_now").scalarOrNull(),
            server?.get("timestamp_now").scalarOrNull()?.toLongOrNull(),
        )
        return XtreamServerInfo(timeZone = named ?: derived)
    }

    suspend fun liveCategories(account: XtreamAccount): List<XtreamCategory> {
        val root = api.get(XtreamUrls.playerApi(account, "get_live_categories")) as? JsonArray ?: return emptyList()
        return root.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item["category_id"].scalarOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            XtreamCategory(id, item["category_name"].scalarOrNull()?.trim().orEmpty())
        }
    }

    /**
     * Streams the live channel list to [consume] one element at a time, so even a provider with
     * tens of thousands of channels is never held in memory as raw JSON.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun <T> liveStreams(account: XtreamAccount, consume: (Sequence<XtreamStreamDto>) -> T): T =
        api.stream(XtreamUrls.playerApi(account, "get_live_streams")).use { body ->
            consume(
                json.decodeToSequence(
                    body.byteStream(),
                    XtreamStreamDto.serializer(),
                    DecodeSequenceMode.ARRAY_WRAPPED,
                ),
            )
        }

    /** The full stored schedule of one channel, including past programs for archive channels. */
    suspend fun epgTable(account: XtreamAccount, streamId: Long, serverZone: ZoneId): List<XtreamListing> {
        val url = XtreamUrls.playerApi(account, "get_simple_data_table", mapOf("stream_id" to streamId.toString()))
        val listings = (api.get(url) as? JsonObject)?.get("epg_listings") as? JsonArray ?: return emptyList()
        return listings.mapNotNull { element ->
            val dto = try {
                json.decodeFromJsonElement(XtreamEpgListingDto.serializer(), element)
            } catch (_: Exception) {
                return@mapNotNull null
            }
            toListing(dto, serverZone)
        }
    }

    internal fun toListing(dto: XtreamEpgListingDto, serverZone: ZoneId): XtreamListing? {
        val startMs = dto.startTimestamp?.takeIf { it > 0 }?.times(1000) ?: parseClock(dto.start, serverZone)
        val endMs = dto.stopTimestamp?.takeIf { it > 0 }?.times(1000) ?: parseClock(dto.end, serverZone)
        if (startMs == null || endMs == null || endMs <= startMs) return null
        val title = decodeText(dto.title).orEmpty().trim()
        if (title.isEmpty()) return null
        return XtreamListing(title, decodeText(dto.description)?.trim()?.takeIf { it.isNotEmpty() }, startMs, endMs)
    }

    private fun parseClock(value: String?, zone: ZoneId): Long? = try {
        value?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { LocalDateTime.parse(it, CLOCK).atZone(zone).toInstant().toEpochMilli() }
    } catch (_: Exception) {
        null
    }

    companion object {
        private val CLOCK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

        /** Guide text is normally Base64-encoded UTF-8, but some panels send it as plain text. */
        internal fun decodeText(value: String?): String? {
            if (value.isNullOrEmpty()) return value
            val decoded = value.trim().decodeBase64()?.utf8() ?: return value
            return if ('\uFFFD' in decoded) value else decoded
        }
    }
}
