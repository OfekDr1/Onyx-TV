package com.meridian.domain.model

data class ChannelCategory(
    val id: String,
    val sourceId: Long,
    val name: String,
    val position: Int,
    val channelCount: Int = 0,
)

/** The list a channel is being browsed or zapped within. */
sealed interface ChannelGroup {
    data object All : ChannelGroup
    data object Favorites : ChannelGroup
    data class Category(val categoryId: String) : ChannelGroup

    fun encode(): String = when (this) {
        All -> "all"
        Favorites -> "fav"
        is Category -> "cat:$categoryId"
    }

    companion object {
        fun decode(value: String?): ChannelGroup = when {
            value == null || value == "all" -> All
            value == "fav" -> Favorites
            value.startsWith("cat:") && value.length > 4 -> Category(value.substring(4))
            else -> All
        }
    }
}

/** Catch-up attributes an M3U playlist may declare for a channel. */
data class CatchupSpec(
    val type: String,
    val source: String?,
    val days: Int,
)

data class Channel(
    val id: String,
    val sourceId: Long,
    val number: Int,
    val name: String,
    val logoUrl: String? = null,
    val categoryId: String? = null,
    val epgChannelId: String? = null,
    /** Xtream stream id. Null for playlist channels. */
    val streamId: Long? = null,
    /** Direct stream URL for playlist channels. Empty for Xtream, whose URL is built on demand. */
    val streamUrl: String = "",
    /** Provider's advertised archive depth. Informational only: it never gates catch-up. */
    val archiveDays: Int = 0,
    val catchup: CatchupSpec? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    val isFavorite: Boolean = false,
) {
    /** Normalized key joining this channel to its EPG rows. */
    val epgKey: String? get() = epgChannelId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
}
