package com.meridian.data.remote.jellyfin

import com.meridian.data.db.ResumeItemEntity
import com.meridian.data.db.VodItemEntity
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Season
import com.meridian.domain.model.SimilarItem
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Converts between Jellyfin payloads, cached rows and domain models for one server. */
class JellyfinMapper(serverUrl: String) {
    private val baseUrl = serverUrl.trimEnd('/')

    fun toMediaItem(dto: BaseItemDto): MediaItem? {
        val id = dto.id ?: return null
        val type = mediaTypeOf(dto.type) ?: return null
        val isEpisode = type == MediaType.EPISODE

        val ownPrimary = dto.imageTags?.get("Primary")?.let { imageUrl(id, "Primary", it, if (isEpisode) 480 else 400) }
        val ownBackdrop = dto.backdropImageTags?.firstOrNull()?.let { imageUrl(id, "Backdrop", it, BACKDROP_WIDTH) }
        val parentBackdrop = dto.parentBackdropItemId?.let { parentId ->
            dto.parentBackdropImageTags?.firstOrNull()?.let { imageUrl(parentId, "Backdrop", it, BACKDROP_WIDTH) }
        }
        val seriesPoster = dto.seriesId?.let { seriesId ->
            dto.seriesPrimaryImageTag?.let { imageUrl(seriesId, "Primary", it, 400) }
        }
        val ownThumb = dto.imageTags?.get("Thumb")?.let { imageUrl(id, "Thumb", it, 480) }
        val parentThumb = dto.parentThumbItemId?.let { parentId ->
            dto.parentThumbImageTag?.let { imageUrl(parentId, "Thumb", it, 480) }
        }
        val backdrop = ownBackdrop ?: parentBackdrop

        return MediaItem(
            id = id,
            type = type,
            name = dto.name.orEmpty(),
            overview = dto.overview?.trim()?.takeIf { it.isNotEmpty() },
            year = dto.productionYear,
            runtimeMs = dto.runTimeTicks?.let(::ticksToMs),
            genres = dto.genres.orEmpty(),
            communityRating = dto.communityRating,
            officialRating = dto.officialRating?.takeIf { it.isNotBlank() },
            dateCreatedMs = parseDate(dto.dateCreated),
            // An episode's own image is a 16:9 still, so its portrait artwork is the series poster.
            posterUrl = if (isEpisode) seriesPoster else ownPrimary,
            backdropUrl = backdrop,
            thumbUrl = if (isEpisode) ownPrimary ?: parentThumb ?: backdrop else ownThumb ?: backdrop,
            played = dto.userData?.played ?: false,
            resumePositionMs = ticksToMs(dto.userData?.playbackPositionTicks ?: 0),
            seriesId = dto.seriesId,
            seriesName = dto.seriesName,
            seasonId = dto.seasonId,
            seasonNumber = dto.parentIndexNumber,
            episodeNumber = dto.indexNumber,
            unplayedCount = dto.userData?.unplayedItemCount,
            tmdbId = dto.providerIds?.get("Tmdb")?.toIntOrNull(),
        )
    }

    fun toSeason(dto: BaseItemDto, seriesId: String): Season? {
        val id = dto.id ?: return null
        return Season(
            id = id,
            seriesId = seriesId,
            name = dto.name.orEmpty(),
            number = dto.indexNumber,
            episodeCount = dto.childCount,
            unplayedCount = dto.userData?.unplayedItemCount,
        )
    }

    fun toEntity(dto: BaseItemDto, syncStamp: Long): VodItemEntity? {
        val id = dto.id ?: return null
        val type = mediaTypeOf(dto.type)?.takeIf { it != MediaType.EPISODE } ?: return null
        val name = dto.name.orEmpty()
        return VodItemEntity(
            id = id,
            type = type.name,
            name = name,
            sortName = (dto.sortName ?: name).lowercase(),
            overview = dto.overview?.trim()?.takeIf { it.isNotEmpty() },
            year = dto.productionYear,
            runtimeMs = dto.runTimeTicks?.let(::ticksToMs),
            genres = dto.genres.orEmpty().joinToString(VodItemEntity.GENRE_SEPARATOR),
            communityRating = dto.communityRating,
            officialRating = dto.officialRating?.takeIf { it.isNotBlank() },
            dateCreatedMs = parseDate(dto.dateCreated),
            primaryTag = dto.imageTags?.get("Primary"),
            backdropTag = dto.backdropImageTags?.firstOrNull(),
            thumbTag = dto.imageTags?.get("Thumb"),
            played = dto.userData?.played ?: false,
            resumePositionMs = ticksToMs(dto.userData?.playbackPositionTicks ?: 0),
            unplayedCount = dto.userData?.unplayedItemCount,
            tmdbId = dto.providerIds?.get("Tmdb")?.toIntOrNull(),
            imdbId = dto.providerIds?.get("Imdb")?.takeIf { it.isNotBlank() },
            syncStamp = syncStamp,
        )
    }

    fun toMediaItem(entity: VodItemEntity): MediaItem {
        val backdrop = entity.backdropTag?.let { imageUrl(entity.id, "Backdrop", it, BACKDROP_WIDTH) }
        return MediaItem(
            id = entity.id,
            type = MediaType.valueOf(entity.type),
            name = entity.name,
            overview = entity.overview,
            year = entity.year,
            runtimeMs = entity.runtimeMs,
            genres = if (entity.genres.isEmpty()) emptyList() else entity.genres.split(VodItemEntity.GENRE_SEPARATOR),
            communityRating = entity.communityRating,
            officialRating = entity.officialRating,
            dateCreatedMs = entity.dateCreatedMs,
            posterUrl = entity.primaryTag?.let { imageUrl(entity.id, "Primary", it, 400) },
            backdropUrl = backdrop,
            thumbUrl = entity.thumbTag?.let { imageUrl(entity.id, "Thumb", it, 480) } ?: backdrop,
            played = entity.played,
            resumePositionMs = entity.resumePositionMs,
            unplayedCount = entity.unplayedCount,
            tmdbId = entity.tmdbId,
        )
    }

    /** An actor with a portrait, or null for anyone who is not an actor or has no id or name. */
    fun toCast(dto: PersonDto): CastMember? {
        if (!dto.type.equals("Actor", ignoreCase = true)) return null
        val id = dto.id ?: return null
        val name = dto.name?.takeIf { it.isNotBlank() } ?: return null
        return CastMember(
            id = id,
            name = name,
            character = dto.role?.takeIf { it.isNotBlank() },
            profileImageUrl = "$baseUrl/Items/$id/Images/Primary?maxWidth=240&quality=85",
        )
    }

    /** A movie or show as a similar-title card. Episodes and other kinds are left out. */
    fun toSimilar(dto: BaseItemDto): SimilarItem? {
        val media = toMediaItem(dto) ?: return null
        if (media.type == MediaType.EPISODE) return null
        return SimilarItem(
            id = media.id,
            title = media.name,
            posterUrl = media.posterUrl,
            year = media.year?.toString(),
            rating = media.communityRating?.toDouble(),
            isMovie = media.type == MediaType.MOVIE,
        )
    }

    private fun imageUrl(itemId: String, type: String, tag: String, maxWidth: Int): String =
        "$baseUrl/Items/$itemId/Images/$type?tag=$tag&maxWidth=$maxWidth&quality=90"

    companion object {
        private const val BACKDROP_WIDTH = 1280
        private const val TICKS_PER_MS = 10_000L

        fun ticksToMs(ticks: Long): Long = ticks / TICKS_PER_MS

        fun msToTicks(ms: Long): Long = ms * TICKS_PER_MS

        fun mediaTypeOf(type: String?): MediaType? = when (type) {
            "Movie" -> MediaType.MOVIE
            "Series" -> MediaType.SERIES
            "Episode" -> MediaType.EPISODE
            else -> null
        }

        /** Jellyfin writes ISO-8601 with seven fractional digits, with or without a zone. */
        fun parseDate(value: String?): Long {
            val text = value?.trim().orEmpty()
            if (text.isEmpty()) return 0
            return try {
                Instant.parse(text).toEpochMilli()
            } catch (_: Exception) {
                try {
                    OffsetDateTime.parse(text).toInstant().toEpochMilli()
                } catch (_: Exception) {
                    try {
                        LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
                    } catch (_: Exception) {
                        0
                    }
                }
            }
        }

        fun introFromSegments(dto: MediaSegmentsDto): IntroSegment? = segmentFromSegments(dto, "Intro")

        /** The first segment of [type] with a positive length, as Jellyfin names types: Intro, Recap, Outro. */
        fun segmentFromSegments(dto: MediaSegmentsDto, type: String): IntroSegment? = dto.items
            .firstOrNull { it.type.equals(type, ignoreCase = true) && it.endTicks > it.startTicks }
            ?.let { IntroSegment(ticksToMs(it.startTicks), ticksToMs(it.endTicks)) }

        fun introFromPlugin(dto: IntroTimestampsDto?): IntroSegment? {
            if (dto == null || !dto.valid || dto.introEnd <= dto.introStart) return null
            return IntroSegment((dto.introStart * 1000).toLong(), (dto.introEnd * 1000).toLong())
        }

        fun toResumeEntity(item: MediaItem, position: Int) = ResumeItemEntity(
            id = item.id,
            position = position,
            type = item.type.name,
            name = item.name,
            overview = item.overview,
            year = item.year,
            runtimeMs = item.runtimeMs,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            thumbUrl = item.thumbUrl,
            resumePositionMs = item.resumePositionMs,
            seriesId = item.seriesId,
            seriesName = item.seriesName,
            seasonId = item.seasonId,
            seasonNumber = item.seasonNumber,
            episodeNumber = item.episodeNumber,
        )

        fun toMediaItem(entity: ResumeItemEntity) = MediaItem(
            id = entity.id,
            type = MediaType.valueOf(entity.type),
            name = entity.name,
            overview = entity.overview,
            year = entity.year,
            runtimeMs = entity.runtimeMs,
            posterUrl = entity.posterUrl,
            backdropUrl = entity.backdropUrl,
            thumbUrl = entity.thumbUrl,
            resumePositionMs = entity.resumePositionMs,
            seriesId = entity.seriesId,
            seriesName = entity.seriesName,
            seasonId = entity.seasonId,
            seasonNumber = entity.seasonNumber,
            episodeNumber = entity.episodeNumber,
        )
    }
}
