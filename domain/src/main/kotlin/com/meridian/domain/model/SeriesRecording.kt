package com.meridian.domain.model

/**
 * A series the viewer asked to record. Each airing of the show on [channelId] (any channel when null) is scheduled as
 * it appears in the guide, unless the same episode is already recorded or scheduled. [normalizedShowTitle] is the
 * lowercase key the show's name is matched by, and [displayTitle] is the name as the guide spells it.
 */
data class SeriesRecordingRule(
    val id: Long,
    val normalizedShowTitle: String,
    val displayTitle: String,
    val channelId: String?,
    val createdAtMs: Long,
)
