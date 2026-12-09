package com.meridian.domain.repository

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SeerrCreatedRequest
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import kotlinx.coroutines.flow.Flow

interface SeerrRepository {
    fun observeSettings(): Flow<SeerrSettings?>

    suspend fun save(settings: SeerrSettings)

    suspend fun disconnect()

    /** Checks that the address and key reach a Seerr server that accepts them. Nothing is stored. */
    suspend fun testConnection(settings: SeerrSettings): Outcome<String?>

    suspend fun trending(page: Int): Outcome<DiscoverPage>

    /** One page of a Discover row. */
    suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage>

    /** The viewer's most recent requests, newest first, with their download progress. */
    suspend fun myRequests(take: Int): Outcome<List<MyRequest>>

    suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>>

    suspend fun search(query: String, page: Int): Outcome<DiscoverPage>

    suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem>

    /** The collection a movie belongs to, with its parts as Seerr lists them. Null when it belongs to none. */
    suspend fun movieCollection(tmdbId: Int): Outcome<MovieCollection?>

    suspend fun recommendations(type: DiscoverMediaType, tmdbId: Int): Outcome<List<DiscoverItem>>

    /** An actor's details and the movies and shows they appear in, by TMDB person id. */
    suspend fun person(personId: Int): Outcome<PersonDetail>

    /** The TMDB person id of the actor Seerr lists under exactly [name], or null when none matches. */
    suspend fun findPersonId(name: String): Outcome<Int?>

    /** The Radarr (movies) or Sonarr (shows) servers, each with its quality profiles and root folders. */
    suspend fun requestServers(type: DiscoverMediaType): Outcome<List<SeerrServer>>

    /** Creates a request. For shows, [seasons] names the season numbers to request. */
    suspend fun request(
        type: DiscoverMediaType,
        tmdbId: Int,
        seasons: List<Int>,
        options: SeerrRequestOptions,
    ): Outcome<SeerrCreatedRequest>

    /** Approves a request that is waiting, so Seerr sends it to the download client. */
    suspend fun approve(requestId: Int): Outcome<Unit>

    /** Deletes the given requests. */
    suspend fun cancel(requestIds: List<Int>): Outcome<Unit>

    /** Deletes Seerr's media files for the title. Nothing to delete (409 while still downloading, or 404) counts as done. */
    suspend fun deleteMediaFile(mediaId: Int): Outcome<Unit>

    /** Removes Seerr's own media record for the title. A record already gone counts as deleted. */
    suspend fun deleteMedia(mediaId: Int): Outcome<Unit>

    /** The Seerr users, as Seerr lists them. */
    suspend fun users(): Outcome<List<SeerrUser>>

    /** The Seerr user requests are made as. Null lets Seerr use its own default user. */
    fun observeUserId(): Flow<Int?>

    suspend fun saveUserId(userId: Int?)

    /**
     * Finds the title in Radarr (movies) or Sonarr (shows) by its TMDB id and deletes it with its files,
     * which cancels its download. A title no server holds counts as removed.
     */
    suspend fun removeFromArr(tmdbId: Int, isMovie: Boolean): Outcome<Unit>
}
