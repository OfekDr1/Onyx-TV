package com.meridian.domain.model

/** The two kinds of title Seerr can discover and request. [wire] is the value the Seerr API uses. */
enum class DiscoverMediaType(val wire: String) {
    MOVIE("movie"),
    TV("tv"),
    ;

    companion object {
        fun fromWire(value: String?): DiscoverMediaType? = entries.firstOrNull { it.wire == value }
    }
}

/** A title's request state in Seerr, as shown on its card. */
enum class MediaRequestStatus { AVAILABLE, PARTIALLY_AVAILABLE, REQUESTED, NONE }

data class DiscoverItem(
    val mediaType: DiscoverMediaType,
    val tmdbId: Int,
    val title: String,
    val overview: String? = null,
    val year: Int? = null,
    val rating: Float? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val status: MediaRequestStatus = MediaRequestStatus.NONE,
    val genreIds: List<Int> = emptyList(),
    /** A show's regular seasons, Specials excluded. Empty for movies. */
    val seasons: List<TvSeason> = emptyList(),
)

/** One regular season of a show and how much of it Seerr already has. */
data class TvSeason(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val airDate: String? = null,
    val status: MediaRequestStatus = MediaRequestStatus.NONE,
)

data class DiscoverPage(val items: List<DiscoverItem>, val page: Int, val totalPages: Int)

data class SeerrGenre(val id: Int, val name: String)

/** A title the viewer watched or favourited, identified the way Seerr identifies it. */
data class TitleRef(val mediaType: DiscoverMediaType, val tmdbId: Int)

data class SeerrSettings(val serverUrl: String, val apiKey: String)
