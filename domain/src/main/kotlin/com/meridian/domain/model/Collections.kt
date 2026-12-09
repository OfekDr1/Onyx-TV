package com.meridian.domain.model

/** A film in a movie collection, as Seerr lists it. [inLibrary] is filled in from the Jellyfin library. */
data class CollectionPart(
    val tmdbId: Int,
    val title: String,
    val releaseDate: String?,
    val originalLanguage: String?,
    val posterUrl: String?,
    val rating: Double?,
    val inLibrary: Boolean = false,
)

/** A movie collection, such as a saga or a film series, with its parts. */
data class MovieCollection(val id: Int, val name: String, val parts: List<CollectionPart>)

/** A collection part as a card in a shelf, which opens the title in Seerr. */
fun CollectionPart.asSimilar(): SimilarItem = SimilarItem(
    id = tmdbId.toString(),
    title = title,
    posterUrl = posterUrl,
    year = releaseDate?.take(4)?.takeIf { it.length == 4 },
    rating = rating,
    isMovie = true,
    fromSeerr = true,
    inLibrary = inLibrary,
)
