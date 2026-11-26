package com.meridian.domain.repository

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrSettings
import kotlinx.coroutines.flow.Flow

interface SeerrRepository {
    fun observeSettings(): Flow<SeerrSettings?>

    suspend fun save(settings: SeerrSettings)

    suspend fun disconnect()

    /** Checks that the address and key reach a Seerr server that accepts them. Nothing is stored. */
    suspend fun testConnection(settings: SeerrSettings): Outcome<String?>

    suspend fun trending(page: Int): Outcome<DiscoverPage>

    /** Popular titles of one kind, optionally narrowed to one genre. */
    suspend fun popular(type: DiscoverMediaType, page: Int, genreId: Int?): Outcome<DiscoverPage>

    suspend fun upcoming(type: DiscoverMediaType, page: Int): Outcome<DiscoverPage>

    suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>>

    suspend fun search(query: String, page: Int): Outcome<DiscoverPage>

    suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem>

    suspend fun recommendations(type: DiscoverMediaType, tmdbId: Int): Outcome<List<DiscoverItem>>

    /** Requests a title. For shows, [seasons] names the season numbers to request. */
    suspend fun request(type: DiscoverMediaType, tmdbId: Int, seasons: List<Int> = emptyList()): Outcome<Unit>
}
