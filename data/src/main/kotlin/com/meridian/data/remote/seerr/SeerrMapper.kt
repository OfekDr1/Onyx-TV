package com.meridian.data.remote.seerr

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.TvSeason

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
        )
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
}
