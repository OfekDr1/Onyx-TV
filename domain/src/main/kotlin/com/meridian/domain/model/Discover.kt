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
    /** The language the title was originally made in, as an ISO 639-1 code such as "en" or "he". */
    val originalLanguage: String? = null,
    /** A show's regular seasons, Specials excluded. Empty for movies. */
    val seasons: List<TvSeason> = emptyList(),
    /** A YouTube (or other web) trailer page, when Seerr lists one. */
    val trailerUrl: String? = null,
    /** Ids of the viewer's requests for this title that are still pending or approved. */
    val requestIds: List<Int> = emptyList(),
    /** The title's active downloads, when Seerr reports any. */
    val downloads: List<ActiveDownload> = emptyList(),
    /** The downloads as one figure. Null when nothing is downloading or nothing is known. */
    val download: DownloadStatus? = null,
    /** Seerr's internal id of the title's media record. Radarr or Sonarr hold the title under it. Null when Seerr has no record. */
    val mediaId: Int? = null,
    /** Where the viewer's request for the title stands. Null when nothing is requested or processing. */
    val requestProgress: RequestProgress? = null,
    /** The release date as `YYYY-MM-DD`, for movies. Null when Seerr gives none. */
    val releaseDate: String? = null,
    /** The top-billed actors, from the title's detail page. Empty on list pages. */
    val cast: List<CastMember> = emptyList(),
    /** The Jellyfin item this title is in the library as, once it is. Null while it is not. */
    val jellyfinItemId: String? = null,
)

/**
 * One download Radarr or Sonarr reports for a title. Sizes are in bytes; [estimatedCompletionMillis] is an epoch time.
 * [sizeBytes] and [sizeLeftBytes] are the whole-byte sizes, zero when unknown.
 */
data class ActiveDownload(
    val size: Double? = null,
    val sizeLeft: Double? = null,
    val timeLeft: String? = null,
    val estimatedCompletionMillis: Long? = null,
    val sizeBytes: Long = 0L,
    val sizeLeftBytes: Long = 0L,
    /** The download's state as its source reports it, such as "downloading" or "queued". */
    val status: String? = null,
)

/** How far the active downloads of a title have got. Either part may be unknown. */
data class DownloadStatus(
    /** Fraction of the download finished, 0 to 1. Null when the sizes are unknown. */
    val progress: Float? = null,
    /** Time until the downloads finish. Null when no estimate is known. */
    val remainingMillis: Long? = null,
    /** Total bytes of the downloads whose size is known. Zero when none is known. */
    val sizeBytes: Long = 0L,
    /** Bytes still to arrive across the same downloads. */
    val sizeLeftBytes: Long = 0L,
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
}

/** How far a request has got: waiting for approval, being searched for, being downloaded, or ready to watch. */
enum class RequestProgress { PENDING, SEARCHING, DOWNLOADING, AVAILABLE }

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

/** A Seerr user. Requests are attributed to the selected one. */
data class SeerrUser(
    val id: Int,
    val displayName: String,
    val username: String?,
    val jellyfinUsername: String?,
) {
    /** Whether [name] is this user's Jellyfin, Seerr or display name, ignoring case. */
    fun isNamed(name: String): Boolean =
        name.isNotBlank() && listOf(jellyfinUsername, username, displayName).any { it.equals(name, ignoreCase = true) }
}

/** A Radarr or Sonarr server Seerr sends downloads to, with the profiles and folders it offers. */
data class SeerrServer(
    val id: Int,
    val name: String,
    val isDefault: Boolean,
    val activeProfileId: Int?,
    val activeDirectory: String?,
    val profiles: List<SeerrQualityProfile>,
    val rootFolders: List<SeerrRootFolder>,
)

data class SeerrQualityProfile(val id: Int, val name: String)

data class SeerrRootFolder(val id: Int, val path: String)

/** The server, quality profile and folder a request is sent with. Null fields let Seerr choose. */
data class SeerrRequestOptions(
    val serverId: Int? = null,
    val profileId: Int? = null,
    val rootFolder: String? = null,
)

/** What Seerr answers to a new request: its id and status code. */
data class SeerrCreatedRequest(val id: Int?, val status: Int?)
