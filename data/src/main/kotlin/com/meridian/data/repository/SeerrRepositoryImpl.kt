package com.meridian.data.repository

import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.common.outcomeOf
import com.meridian.data.remote.seerr.SeerrApi
import com.meridian.data.remote.seerr.SeerrApiFactory
import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrRequestDto
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.util.AppDispatchers
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class SeerrRepositoryImpl @Inject constructor(
    private val preferences: AppPreferences,
    private val apiFactory: SeerrApiFactory,
    private val dispatchers: AppDispatchers,
) : SeerrRepository {
    override fun observeSettings(): Flow<SeerrSettings?> = preferences.seerrSettings

    override suspend fun save(settings: SeerrSettings) = preferences.saveSeerr(settings)

    override suspend fun disconnect() = preferences.clearSeerr()

    override suspend fun testConnection(settings: SeerrSettings): Outcome<String?> = withContext(dispatchers.io) {
        outcomeOf { apiFactory.create(settings).status().version }
    }

    override suspend fun trending(page: Int): Outcome<DiscoverPage> = call {
        SeerrMapper.page(trending(page))
    }

    override suspend fun popular(type: DiscoverMediaType, page: Int, genreId: Int?): Outcome<DiscoverPage> = call {
        SeerrMapper.page(
            if (type == DiscoverMediaType.MOVIE) discoverMovies(page, genreId) else discoverTv(page, genreId),
            type,
        )
    }

    override suspend fun upcoming(type: DiscoverMediaType, page: Int): Outcome<DiscoverPage> = call {
        SeerrMapper.page(if (type == DiscoverMediaType.MOVIE) upcomingMovies(page) else upcomingTv(page), type)
    }

    override suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>> = call {
        (if (type == DiscoverMediaType.MOVIE) movieGenres() else tvGenres()).map { SeerrGenre(it.id, it.name) }
    }

    override suspend fun search(query: String, page: Int): Outcome<DiscoverPage> = call {
        SeerrMapper.page(search(query, page))
    }

    override suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem> = call {
        val dto = if (type == DiscoverMediaType.MOVIE) movie(tmdbId) else tv(tmdbId)
        SeerrMapper.item(dto, type) ?: throw AppException(AppError.NotFound)
    }

    override suspend fun recommendations(type: DiscoverMediaType, tmdbId: Int): Outcome<List<DiscoverItem>> = call {
        val page = if (type == DiscoverMediaType.MOVIE) movieRecommendations(tmdbId) else tvRecommendations(tmdbId)
        SeerrMapper.items(page.results, type)
    }

    override suspend fun request(type: DiscoverMediaType, tmdbId: Int, seasons: List<Int>): Outcome<Unit> = call {
        val body = SeerrRequestDto(type.wire, tmdbId, seasons.takeIf { type == DiscoverMediaType.TV })
        val response = createRequest(body)
        if (!response.isSuccessful) throw AppException(httpError(response.code()))
    }

    /** Runs one Seerr call against the stored server. Nothing is sent when no server is configured. */
    private suspend fun <T> call(block: suspend SeerrApi.() -> T): Outcome<T> = withContext(dispatchers.io) {
        outcomeOf {
            val settings = preferences.seerrSettings.first() ?: throw AppException(AppError.NotConfigured)
            apiFactory.create(settings).block()
        }
    }
}
