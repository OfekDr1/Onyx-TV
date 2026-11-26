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
    /** A YouTube (or other web) trailer page, when Seerr lists one. */
    val trailerUrl: String? = null,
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

/** Seerr's `sortBy` orders for discover pages. */
enum class DiscoverSort(val wire: String) {
    POPULARITY("popularity.desc"),
    TOP_RATED("vote_average.desc"),
}

/** Where a row of Discover titles comes from. Every source is a page of Seerr's catalogue. */
sealed interface DiscoverSource {
    data class Movies(val sort: DiscoverSort = DiscoverSort.POPULARITY, val genreId: Int? = null) : DiscoverSource
    data class Shows(val sort: DiscoverSort = DiscoverSort.POPULARITY, val genreId: Int? = null) : DiscoverSource
    data class Upcoming(val type: DiscoverMediaType) : DiscoverSource
    data class Network(val networkId: Int) : DiscoverSource
    data class Studio(val studioId: Int) : DiscoverSource
    data class Language(val type: DiscoverMediaType, val code: String) : DiscoverSource
}

/** Seerr ids of the networks and studios that Discover shows as rows. */
object DiscoverCompanies {
    const val NETFLIX = 213
    const val HBO = 49
    const val APPLE_TV = 2552
    const val DISNEY = 2739
    const val PRIME_VIDEO = 1024
    const val MARVEL = 420
    const val WARNER_BROS = 174
    const val UNIVERSAL = 33
    const val A24 = 41077
    const val HEBREW = "he"
}

/** How far a request has got: waiting for approval, being downloaded, or ready to watch. */
enum class RequestProgress { PENDING, DOWNLOADING, AVAILABLE }

/** One request the viewer made. [progress] and [remainingMillis] come from its active downloads. */
data class MyRequest(
    val mediaType: DiscoverMediaType,
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val state: RequestProgress,
    /** Fraction of the download finished, 0 to 1. Null when nothing is downloading. */
    val progress: Float? = null,
    /** Time until the estimated completion. Null when no estimate is known. */
    val remainingMillis: Long? = null,
)

/** A title the viewer watched or favourited, identified the way Seerr identifies it. */
data class TitleRef(val mediaType: DiscoverMediaType, val tmdbId: Int)

data class SeerrSettings(val serverUrl: String, val apiKey: String)
