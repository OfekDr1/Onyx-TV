package com.meridian.data.remote.xtream

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Xtream panels are inconsistent about types: the same field may arrive as a number, a quoted
 * number, null, an empty string, or occasionally an array. These serializers accept all of them.
 */

internal fun JsonElement?.scalarOrNull(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> content
    is JsonArray, is JsonObject -> null
}

@OptIn(ExperimentalSerializationApi::class)
object LenientString : KSerializer<String?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientString", PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): String? =
        if (decoder is JsonDecoder) decoder.decodeJsonElement().scalarOrNull() else decoder.decodeString()

    override fun serialize(encoder: Encoder, value: String?) =
        encoder.encodeNullableSerializableValue(String.serializer(), value)
}

@OptIn(ExperimentalSerializationApi::class)
object LenientLong : KSerializer<Long?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientLong", PrimitiveKind.LONG).nullable

    override fun deserialize(decoder: Decoder): Long? {
        if (decoder !is JsonDecoder) return decoder.decodeLong()
        val text = decoder.decodeJsonElement().scalarOrNull()?.trim() ?: return null
        return text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong()
    }

    override fun serialize(encoder: Encoder, value: Long?) =
        encoder.encodeNullableSerializableValue(Long.serializer(), value)
}

@OptIn(ExperimentalSerializationApi::class)
object LenientInt : KSerializer<Int?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientInt", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? {
        if (decoder !is JsonDecoder) return decoder.decodeInt()
        val text = decoder.decodeJsonElement().scalarOrNull()?.trim() ?: return null
        return text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    }

    override fun serialize(encoder: Encoder, value: Int?) =
        encoder.encodeNullableSerializableValue(Int.serializer(), value)
}

@Serializable
data class XtreamStreamDto(
    @Serializable(with = LenientInt::class) val num: Int? = null,
    @Serializable(with = LenientString::class) val name: String? = null,
    @SerialName("stream_id") @Serializable(with = LenientLong::class) val streamId: Long? = null,
    @SerialName("stream_icon") @Serializable(with = LenientString::class) val streamIcon: String? = null,
    @SerialName("epg_channel_id") @Serializable(with = LenientString::class) val epgChannelId: String? = null,
    @SerialName("category_id") @Serializable(with = LenientString::class) val categoryId: String? = null,
    @SerialName("tv_archive") @Serializable(with = LenientInt::class) val tvArchive: Int? = null,
    @SerialName("tv_archive_duration") @Serializable(with = LenientInt::class) val tvArchiveDuration: Int? = null,
)

@Serializable
data class XtreamEpgListingDto(
    @Serializable(with = LenientString::class) val title: String? = null,
    @Serializable(with = LenientString::class) val description: String? = null,
    @Serializable(with = LenientString::class) val start: String? = null,
    @Serializable(with = LenientString::class) val end: String? = null,
    @SerialName("start_timestamp") @Serializable(with = LenientLong::class) val startTimestamp: Long? = null,
    @SerialName("stop_timestamp") @Serializable(with = LenientLong::class) val stopTimestamp: Long? = null,
)

data class XtreamCategory(val id: String, val name: String)

data class XtreamServerInfo(val timeZone: String?)

data class XtreamListing(val title: String, val description: String?, val startMs: Long, val endMs: Long)
