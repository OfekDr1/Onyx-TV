package com.meridian.data.repository

import com.meridian.data.db.CategoryRow
import com.meridian.data.db.ChannelRow
import com.meridian.data.db.EpgProgramEntity
import com.meridian.data.db.RecordingEntity
import com.meridian.data.db.SeriesRecordingRuleEntity
import com.meridian.data.db.SourceEntity
import com.meridian.data.remote.xtream.XtreamAccount
import com.meridian.data.security.SecretCipher
import com.meridian.domain.logic.RecordingTitleParser
import com.meridian.domain.model.CatchupSpec
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.model.SourceType

internal fun SourceEntity.toDomain(cipher: SecretCipher) = IptvSource(
    id = id,
    name = name,
    type = sourceType(),
    serverUrl = serverUrl,
    username = username,
    password = cipher.decrypt(passwordEnc),
    playlistUrl = playlistUrl,
    epgUrl = epgUrl,
    detectedEpgUrl = detectedEpgUrl,
    serverTimeZone = serverTimeZone,
    channelCount = channelCount,
    lastChannelSyncMs = lastChannelSyncMs,
    lastEpgSyncMs = lastEpgSyncMs,
)

internal fun SourceEntity.sourceType(): SourceType =
    runCatching { SourceType.valueOf(type) }.getOrDefault(SourceType.M3U)

internal fun SourceEntity.account(cipher: SecretCipher) =
    XtreamAccount(serverUrl, username, cipher.decrypt(passwordEnc))

internal fun CategoryRow.toDomain() = ChannelCategory(
    id = category.id,
    sourceId = category.sourceId,
    name = category.name,
    position = category.position,
    channelCount = channelCount,
)

internal fun ChannelRow.toDomain() = Channel(
    id = channel.id,
    sourceId = channel.sourceId,
    number = channel.number,
    name = channel.name,
    logoUrl = channel.logoUrl,
    categoryId = channel.categoryId,
    epgChannelId = channel.epgKey,
    streamId = channel.streamId,
    streamUrl = channel.streamUrl,
    archiveDays = channel.archiveDays,
    catchup = if (channel.catchupType != null || channel.catchupSource != null || channel.catchupDays > 0) {
        CatchupSpec(channel.catchupType.orEmpty(), channel.catchupSource, channel.catchupDays)
    } else {
        null
    },
    userAgent = channel.userAgent,
    referrer = channel.referrer,
    isFavorite = isFavorite,
)

internal fun EpgProgramEntity.toDomain() = EpgProgram(
    id = id,
    sourceId = sourceId,
    channelKey = channelKey,
    title = title,
    description = description,
    startMs = startMs,
    endMs = endMs,
)

internal fun RecordingEntity.toDomain() = Recording(
    id = id,
    channelId = channelId,
    channelName = channelName,
    channelLogoUrl = channelLogoUrl,
    title = title,
    description = description,
    startMs = startMs,
    endMs = endMs,
    status = runCatching { RecordingStatus.valueOf(status) }.getOrDefault(RecordingStatus.FAILED),
    filePath = filePath,
    sizeBytes = sizeBytes,
    startedAtMs = startedAtMs,
    finishedAtMs = finishedAtMs,
    error = error?.let { runCatching { RecordingError.valueOf(it) }.getOrNull() },
    createdAtMs = createdAtMs,
    exportedPath = exportedPath,
)

/**
 * A stored series rule under its show's name. Rules saved before the season was split off the name kept it in the stored
 * name, so a name that carries a season or episode number reads back as the show it belongs to. Other names are kept.
 */
internal fun SeriesRecordingRuleEntity.toDomain(): SeriesRecordingRule {
    val parsed = RecordingTitleParser.parse(displayTitle)
    val show = if (parsed.seasonNumber > 0 || parsed.episodeNumber > 0) {
        parsed.baseShowTitle
    } else {
        RecordingTitleParser.clean(displayTitle)
    }
    return SeriesRecordingRule(
        id = id,
        normalizedShowTitle = RecordingTitleParser.key(show),
        displayTitle = show,
        channelId = channelId,
        createdAtMs = createdAtMs,
    )
}

/** The series rules as the app uses them: one per show, the earliest saved, in the order they were saved. */
internal fun List<SeriesRecordingRuleEntity>.toSeriesRules(): List<SeriesRecordingRule> =
    map { it.toDomain() }.distinctBy { it.normalizedShowTitle }

/** FNV-1a, used to derive channel and category ids that stay the same from one sync to the next. */
internal fun stableHash(value: String): String {
    var hash = -0x340d631b7bdddcdbL
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        hash = hash xor (byte.toLong() and 0xFF)
        hash *= 0x100000001b3L
    }
    return java.lang.Long.toHexString(hash)
}

internal fun normalizeEpgKey(value: String?): String? = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

/** Reduces a channel name to its letters and digits, for matching against guide display names. */
internal fun normalizeChannelName(value: String): String =
    value.lowercase().filter { it.isLetterOrDigit() }
