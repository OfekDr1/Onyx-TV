package com.meridian.domain.model

enum class MediaType { MOVIE, SERIES, EPISODE }

/** Playback within the first few seconds is not worth resuming from. */
const val RESUME_THRESHOLD_MS = 5_000L

/** Playback at or past this share of the runtime counts as watched. */
const val WATCHED_FRACTION = 0.9f

data class MediaItem(
    val id: String,
    val type: MediaType,
    val name: String,
    val overview: String? = null,
    val year: Int? = null,
    val runtimeMs: Long? = null,
    val genres: List<String> = emptyList(),
    val communityRating: Float? = null,
    val officialRating: String? = null,
    val dateCreatedMs: Long = 0,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val thumbUrl: String? = null,
    val played: Boolean = false,
    val resumePositionMs: Long = 0,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val unplayedCount: Int? = null,
    /** The title's TMDB id, when the server knows it. Only detail loads ask for it. */
    val tmdbId: Int? = null,
) {
    /** Partway through and not yet watched, so playback should pick up where it stopped. */
    val canResume: Boolean get() = !played && resumePositionMs > RESUME_THRESHOLD_MS

    /** Watched fraction in 0..1 for a partly watched title, or null when there is nothing to show. */
    val progressFraction: Float?
        get() {
            val runtime = runtimeMs ?: return null
            if (runtime <= 0 || !canResume) return null
            return (resumePositionMs.toFloat() / runtime).coerceIn(0f, 1f)
        }
}

data class Season(
    val id: String,
    val seriesId: String,
    val name: String,
    val number: Int?,
    val episodeCount: Int? = null,
    val unplayedCount: Int? = null,
)

/** A trailer for a Jellyfin title: a local file on the server, or a web page such as YouTube. */
sealed interface VodTrailer {
    /** A trailer item on the server. It plays in the built-in player like any other video. */
    data class Local(val itemId: String) : VodTrailer

    data class Remote(val url: String) : VodTrailer
}

data class IntroSegment(val startMs: Long, val endMs: Long) {
    val isValid: Boolean get() = startMs >= 0 && endMs > startMs
}

enum class ShelfKind { CONTINUE_WATCHING, RESUME_MOVIES, NEXT_UP, FEATURED, RECENT_MOVIES, RECENT_SERIES, GENRE, UNCATEGORIZED }

data class VodShelf(
    val key: String,
    val kind: ShelfKind,
    /** Server-provided title (a genre name). Null for shelves the UI titles from resources. */
    val title: String?,
    val items: List<MediaItem>,
)

data class VodOverview(
    val continueWatching: List<MediaItem> = emptyList(),
    val featured: List<MediaItem> = emptyList(),
    val recentMovies: List<MediaItem> = emptyList(),
    val recentSeries: List<MediaItem> = emptyList(),
) {
    val isEmpty: Boolean
        get() = continueWatching.isEmpty() && featured.isEmpty() && recentMovies.isEmpty() && recentSeries.isEmpty()
}

data class JellyfinSession(
    val serverUrl: String,
    val serverName: String,
    val serverVersion: String?,
    val userId: String,
    val userName: String,
    val accessToken: String,
)
