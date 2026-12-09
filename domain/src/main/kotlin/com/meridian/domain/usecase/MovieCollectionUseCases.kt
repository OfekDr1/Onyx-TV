package com.meridian.domain.usecase

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.map
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SeerrRepository
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The collection a movie belongs to, shaped for its shelf: parts in release order, Hebrew originals left out, and each
 * part marked when the Jellyfin library already holds it. Null when the movie belongs to no collection.
 */
class GetMovieCollectionUseCase @Inject constructor(
    private val seerr: SeerrRepository,
    private val jellyfin: JellyfinRepository,
) {
    suspend operator fun invoke(tmdbId: Int): Outcome<MovieCollection?> = seerr.movieCollection(tmdbId).map { found ->
        found?.let { collection ->
            val parts = DiscoverRules.collectionParts(collection.parts)
            val owned = coroutineScope {
                parts.map { part -> async { jellyfin.libraryIdForTmdb(DiscoverMediaType.MOVIE, part.tmdbId) != null } }.awaitAll()
            }
            collection.copy(parts = parts.zip(owned) { part, inLibrary -> part.copy(inLibrary = inLibrary) })
        }
    }
}
