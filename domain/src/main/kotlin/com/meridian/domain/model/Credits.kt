package com.meridian.domain.model

/** An actor in a title's cast, with the character they play when known. */
data class CastMember(
    val id: String,
    val name: String,
    val character: String?,
    val profileImageUrl: String?,
)

/**
 * A title related to the one on screen. For Seerr titles [id] is the TMDB id; for Jellyfin titles it is the
 * server's item id. [isMovie] tells a movie from a show, so the card opens the right detail page.
 * [fromSeerr] marks a TMDB title, which opens in Seerr's title page rather than the Jellyfin library.
 */
data class SimilarItem(
    val id: String,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val rating: Double?,
    val isMovie: Boolean,
    val fromSeerr: Boolean = false,
    /** Whether the Jellyfin library already holds this title. Shown as a badge on collection shelves. */
    val inLibrary: Boolean = false,
)

/** The Discover title as a card in a similar-titles row. */
fun DiscoverItem.asSimilar(): SimilarItem = SimilarItem(
    id = tmdbId.toString(),
    title = title,
    posterUrl = posterUrl,
    year = year?.toString(),
    rating = rating?.toDouble(),
    isMovie = mediaType == DiscoverMediaType.MOVIE,
    fromSeerr = true,
)

/**
 * An actor's page: the portrait and biography, with the movies and shows they appear in. [movies] and [tvShows]
 * hold Seerr's titles, Hebrew originals left out.
 */
data class PersonDetail(
    val id: Int,
    val name: String,
    val biography: String?,
    val profileImageUrl: String?,
    val movies: List<DiscoverItem>,
    val tvShows: List<DiscoverItem>,
)
