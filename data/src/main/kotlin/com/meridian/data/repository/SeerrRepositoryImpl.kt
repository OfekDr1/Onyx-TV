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
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.util.AppDispatchers
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

    override suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage> = call {
        when (source) {
            is DiscoverSource.Movies -> SeerrMapper.page(discoverMovies(page, source.genreId, source.sort.wire), DiscoverMediaType.MOVIE)
            is DiscoverSource.Shows -> SeerrMapper.page(discoverTv(page, source.genreId, source.sort.wire), DiscoverMediaType.TV)
            is DiscoverSource.Upcoming -> SeerrMapper.page(
                if (source.type == DiscoverMediaType.MOVIE) upcomingMovies(page) else upcomingTv(page),
                source.type,
            )
            is DiscoverSource.Network -> SeerrMapper.page(tvNetwork(source.networkId, page), DiscoverMediaType.TV)
            is DiscoverSource.Studio -> SeerrMapper.page(movieStudio(source.studioId, page), DiscoverMediaType.MOVIE)
            is DiscoverSource.Language -> SeerrMapper.page(
                if (source.type == DiscoverMediaType.MOVIE) movieLanguage(source.code, page) else tvLanguage(source.code, page),
                source.type,
            )
        }
    }

    override suspend fun myRequests(take: Int): Outcome<List<MyRequest>> = call {
        val now = System.currentTimeMillis()
        val refs = mediaRequests(take).results.mapNotNull { dto ->
            val media = dto.media ?: return@mapNotNull null
            val type = DiscoverMediaType.fromWire(media.mediaType) ?: return@mapNotNull null
            val tmdbId = media.tmdbId ?: return@mapNotNull null
            Triple(dto, type, tmdbId)
        }
        coroutineScope {
            refs.map { (dto, type, tmdbId) ->
                async {
                    // A title that fails to load still shows its download, just without a name or poster.
                    val details = runCatching { if (type == DiscoverMediaType.MOVIE) movie(tmdbId) else tv(tmdbId) }
                        .getOrNull()
                        ?.let { SeerrMapper.item(it, type) }
                    SeerrMapper.myRequest(dto, type, tmdbId, details, now)
                }
            }.awaitAll()
        }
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
