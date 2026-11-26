package com.meridian.data.remote.seerr

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.TvSeason
import java.time.OffsetDateTime

/** Turns Seerr responses into domain titles. Artwork is served by TMDB at fixed sizes. */
object SeerrMapper {
    private const val POSTER_BASE = "https://image.tmdb.org/t/p/w500"
    private const val BACKDROP_BASE = "https://image.tmdb.org/t/p/w780"

    /** Returns null for anything that is not a movie or show, such as a person in a search. */
    fun item(dto: SeerrMediaDto, fallbackType: DiscoverMediaType? = null): DiscoverItem? {
        val type = DiscoverMediaType.fromWire(dto.mediaType) ?: fallbackType ?: return null
        val tmdbId = dto.id ?: return null
        return DiscoverItem(
            mediaType = type,
            tmdbId = tmdbId,
            title = dto.title ?: dto.name ?: "",
            overview = dto.overview?.takeIf { it.isNotBlank() },
            year = (dto.releaseDate ?: dto.firstAirDate)?.take(4)?.toIntOrNull(),
            rating = dto.voteAverage?.takeIf { it > 0f },
            posterUrl = dto.posterPath?.let { POSTER_BASE + it },
            backdropUrl = dto.backdropPath?.let { BACKDROP_BASE + it },
            status = DiscoverRules.statusFromSeerr(dto.mediaInfo?.status),
            genreIds = dto.genreIds ?: dto.genres?.map { it.id }.orEmpty(),
            seasons = seasons(dto),
            trailerUrl = trailerUrl(dto.relatedVideos),
        )
    }

    /**
     * The best YouTube trailer: a trailer first, then a teaser, then any YouTube video. Seerr may
     * leave the URL empty, so it is built from the key when needed.
     */
    fun trailerUrl(videos: List<SeerrVideoDto>?): String? {
        val list = videos.orEmpty()
        fun youtube(v: SeerrVideoDto) = v.site.equals("YouTube", ignoreCase = true)
        val pick = list.firstOrNull { youtube(it) && it.type.equals("Trailer", ignoreCase = true) }
            ?: list.firstOrNull { youtube(it) && it.type.equals("Teaser", ignoreCase = true) }
            ?: list.firstOrNull(::youtube)
            ?: return null
        val url = pick.url?.takeIf { it.startsWith("http", ignoreCase = true) }
        return url ?: pick.key?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/watch?v=$it" }
    }

    /**
     * Regular seasons only (Specials, number 0, are left out). Names, episode counts and air dates
     * come from the show's season list; each season's availability comes from `mediaInfo.seasons`.
     */
    private fun seasons(dto: SeerrMediaDto): List<TvSeason> {
        val statuses = dto.mediaInfo?.seasons.orEmpty().associate { it.seasonNumber to it.status }
        return dto.seasons.orEmpty()
            .filter { it.seasonNumber >= 1 }
            .sortedBy { it.seasonNumber }
            .map {
                TvSeason(
                    seasonNumber = it.seasonNumber,
                    name = it.name.orEmpty(),
                    episodeCount = it.episodeCount ?: 0,
                    airDate = it.airDate?.takeIf { date -> date.isNotBlank() },
                    status = DiscoverRules.statusFromSeerr(statuses[it.seasonNumber]),
                )
            }
    }

    fun items(dtos: List<SeerrMediaDto>, fallbackType: DiscoverMediaType? = null): List<DiscoverItem> =
        dtos.mapNotNull { item(it, fallbackType) }

    fun page(dto: SeerrPageDto, fallbackType: DiscoverMediaType? = null): DiscoverPage =
        DiscoverPage(items(dto.results, fallbackType), dto.page, dto.totalPages)

    /**
     * A request with its download progress. [details] supplies the title and poster, which the
     * request itself does not carry. Downloads add up to one progress figure, and the latest
     * estimated completion sets the remaining time.
     */
    fun myRequest(
        dto: SeerrMediaRequestDto,
        mediaType: DiscoverMediaType,
        tmdbId: Int,
        details: DiscoverItem?,
        nowMillis: Long,
    ): MyRequest {
        val media = dto.media
        val downloads = media?.downloadStatus.orEmpty()
        val total = downloads.sumOf { it.size ?: 0.0 }
        val left = downloads.sumOf { it.sizeLeft ?: 0.0 }
        val completion = downloads.mapNotNull { millisOf(it.estimatedCompletionTime) }.maxOrNull()
        return MyRequest(
            mediaType = mediaType,
            tmdbId = tmdbId,
            title = details?.title.orEmpty(),
            posterUrl = details?.posterUrl,
            state = DiscoverRules.requestProgressFromSeerr(media?.status ?: dto.status),
            progress = if (downloads.isEmpty()) null else DiscoverRules.downloadProgress(total, left),
            remainingMillis = DiscoverRules.remainingMillis(completion, nowMillis),
        )
    }

    private fun millisOf(timestamp: String?): Long? =
        timestamp?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
}
