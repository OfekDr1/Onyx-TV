package com.meridian.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val serverUrl: String,
    val username: String,
    /** Encrypted with the Android Keystore. Never the plain password. */
    val passwordEnc: String,
    val playlistUrl: String,
    val epgUrl: String,
    val detectedEpgUrl: String,
    val serverTimeZone: String?,
    val channelCount: Int,
    val lastChannelSyncMs: Long,
    val lastEpgSyncMs: Long,
    val createdAtMs: Long,
)

@Entity(tableName = "categories", indices = [Index("sourceId", "position")])
data class CategoryEntity(
    @PrimaryKey val id: String,
    val sourceId: Long,
    val name: String,
    val position: Int,
    val syncStamp: Long,
)

data class CategoryRow(
    @Embedded val category: CategoryEntity,
    val channelCount: Int,
)

@Entity(
    tableName = "channels",
    indices = [
        Index("sourceId", "position"),
        Index("sourceId", "categoryId", "position"),
        Index("sourceId", "number"),
        Index("sourceId", "epgKey"),
    ],
)
data class ChannelEntity(
    /** Stable across syncs, so favorites and recordings keep pointing at the same channel. */
    @PrimaryKey val id: String,
    val sourceId: Long,
    val number: Int,
    val name: String,
    val logoUrl: String?,
    val categoryId: String?,
    /** Guide id declared by the provider. */
    val epgChannelId: String?,
    /** Guide id found by matching the channel name, for channels the provider left unmapped. */
    val epgMatchId: String?,
    /** Lowercased effective guide id, used to join against `epg_programs.channelKey`. */
    val epgKey: String?,
    val streamId: Long?,
    val streamUrl: String,
    val archiveDays: Int,
    val catchupType: String?,
    val catchupSource: String?,
    val catchupDays: Int,
    val userAgent: String?,
    val referrer: String?,
    val position: Int,
    val syncStamp: Long,
)

data class ChannelRow(
    @Embedded val channel: ChannelEntity,
    val isFavorite: Boolean,
)

/** The few columns guide sync needs to map feed channels onto stored channels. */
data class ChannelEpgRef(
    val id: String,
    val name: String,
    val epgChannelId: String?,
)

/** Kept apart from `channels` so a re-sync can replace channel rows without losing favorites. */
@Entity(tableName = "favorites", indices = [Index("sourceId")])
data class FavoriteEntity(
    @PrimaryKey val channelId: String,
    val sourceId: Long,
    val addedAtMs: Long,
)

@Entity(
    tableName = "epg_programs",
    indices = [
        Index(value = ["sourceId", "channelKey", "startMs"], unique = true),
        Index("endMs"),
    ],
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val channelKey: String,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String?,
    /** Identifies the sync that wrote the row, so rows a newer feed superseded can be removed. */
    val generation: Long,
)

@Entity(tableName = "recordings", indices = [Index("status"), Index("channelId", "startMs")])
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelId: String,
    val channelName: String,
    val channelLogoUrl: String?,
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
    /** One of Scheduled, Recording, Completed, Failed (stored as the enum name). */
    val status: String,
    val filePath: String?,
    val sizeBytes: Long,
    val startedAtMs: Long?,
    val finishedAtMs: Long?,
    val error: String?,
    val createdAtMs: Long,
    /** Where the recording was copied on the NAS share, once exported. */
    val exportedPath: String? = null,
)

/** A series the viewer asked to record. [normalizedShowTitle] is unique, so one rule covers each show. */
@Entity(
    tableName = "series_recording_rules",
    indices = [Index(value = ["normalizedShowTitle"], unique = true)],
)
data class SeriesRecordingRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val normalizedShowTitle: String,
    val displayTitle: String,
    val channelId: String?,
    val createdAtMs: Long,
)

@Entity(tableName = "vod_items", indices = [Index("type", "dateCreatedMs"), Index("type", "sortName")])
data class VodItemEntity(
    @PrimaryKey val id: String,
    val type: String,
    val name: String,
    val sortName: String,
    val overview: String?,
    val year: Int?,
    val runtimeMs: Long?,
    /** Genre names joined with [GENRE_SEPARATOR]. */
    val genres: String,
    val communityRating: Float?,
    val officialRating: String?,
    val dateCreatedMs: Long,
    val primaryTag: String?,
    val backdropTag: String?,
    val thumbTag: String?,
    val played: Boolean,
    val resumePositionMs: Long,
    val unplayedCount: Int?,
    /** The TMDB id Jellyfin holds for the title. Null until a sync supplies it. */
    val tmdbId: Int? = null,
    /** The IMDb id Jellyfin holds for the title. Null until a sync supplies it. */
    val imdbId: String? = null,
    val syncStamp: Long,
) {
    companion object {
        const val GENRE_SEPARATOR = "\u001F"
    }
}

/** The provider ids a cached title already holds, read before a sync page replaces its row. */
data class VodProviderIds(val id: String, val tmdbId: Int?, val imdbId: String?)

/** Last known "continue watching" list, so the shelf renders before the server answers. */
@Entity(tableName = "resume_items")
data class ResumeItemEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val type: String,
    val name: String,
    val overview: String?,
    val year: Int?,
    val runtimeMs: Long?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val thumbUrl: String?,
    val resumePositionMs: Long,
    val seriesId: String?,
    val seriesName: String?,
    val seasonId: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
)
