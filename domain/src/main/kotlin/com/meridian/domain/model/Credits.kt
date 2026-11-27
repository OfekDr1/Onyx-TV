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
 */
data class SimilarItem(
    val id: String,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val rating: Double?,
    val isMovie: Boolean,
)

/** The Discover title as a card in a similar-titles row. */
fun DiscoverItem.asSimilar(): SimilarItem = SimilarItem(
    id = tmdbId.toString(),
    title = title,
    posterUrl = posterUrl,
    year = year?.toString(),
    rating = rating?.toDouble(),
    isMovie = mediaType == DiscoverMediaType.MOVIE,
)
