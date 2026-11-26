package com.meridian.domain.usecase

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.logic.SourceInput
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SeerrCreatedRequest
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.getOrNull
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SeerrRepository
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveSeerrSettingsUseCase @Inject constructor(private val seerr: SeerrRepository) {
    operator fun invoke(): Flow<SeerrSettings?> = seerr.observeSettings()

    /** Whether Discover is available: a Seerr server has been configured. */
    fun configured(): Flow<Boolean> = seerr.observeSettings().map { it != null }
}

/** Normalizes and checks the address before storing it. */
class SaveSeerrSettingsUseCase @Inject constructor(private val seerr: SeerrRepository) {
    suspend operator fun invoke(serverUrl: String, apiKey: String): Outcome<SeerrSettings> {
        val settings = normalize(serverUrl, apiKey) ?: return Outcome.Err(AppError.InvalidInput)
        seerr.save(settings)
        return Outcome.Ok(settings)
    }

    companion object {
        fun normalize(serverUrl: String, apiKey: String): SeerrSettings? {
            val url = SourceInput.normalizeBaseUrl(serverUrl)
            val key = apiKey.trim()
            if (!SourceInput.isHttpUrl(url) || key.isEmpty()) return null
            return SeerrSettings(url, key)
        }
    }
}

class TestSeerrConnectionUseCase @Inject constructor(private val seerr: SeerrRepository) {
    /** Returns the server version on success. */
    suspend operator fun invoke(serverUrl: String, apiKey: String): Outcome<String?> {
        val settings = SaveSeerrSettingsUseCase.normalize(serverUrl, apiKey) ?: return Outcome.Err(AppError.InvalidInput)
        return seerr.testConnection(settings)
    }
}

class DisconnectSeerrUseCase @Inject constructor(private val seerr: SeerrRepository) {
    suspend operator fun invoke() = seerr.disconnect()
}

/** Everything the Discover screen browses, one call per shelf. */
class DiscoverCatalogUseCase @Inject constructor(private val seerr: SeerrRepository) {
    suspend fun trending(page: Int = 1): Outcome<DiscoverPage> = seerr.trending(page)

    suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage> = seerr.feed(source, page)

    suspend fun myRequests(take: Int = REQUEST_COUNT): Outcome<List<MyRequest>> = seerr.myRequests(take)

    suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>> = seerr.genres(type)

    suspend fun search(query: String): Outcome<DiscoverPage> = seerr.search(query.trim(), 1)

    suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem> = seerr.details(type, tmdbId)

    suspend fun requestServers(type: DiscoverMediaType): Outcome<List<SeerrServer>> = seerr.requestServers(type)

    /** Creates the request and, when Seerr holds it for approval, approves it so the download starts now. */
    suspend fun request(
        type: DiscoverMediaType,
        tmdbId: Int,
        seasons: List<Int>,
        options: SeerrRequestOptions,
    ): Outcome<SeerrCreatedRequest> {
        val created = when (val result = seerr.request(type, tmdbId, seasons, options)) {
            is Outcome.Ok -> result.value
            is Outcome.Err -> return result
        }
        val id = created.id
        if (id != null && DiscoverRules.needsApproval(created.status)) {
            val approved = seerr.approve(id)
            if (approved is Outcome.Err) return approved
        }
        return Outcome.Ok(created)
    }

    suspend fun cancel(requestIds: List<Int>): Outcome<Unit> = seerr.cancel(requestIds)

    /**
     * Clears Seerr's media files and record when Seerr has a record, then removes the title from Radarr or
     * Sonarr directly, which cancels its download even while Seerr still reports it. Stops at the first failure.
     */
    suspend fun deleteFromArr(mediaId: Int?, tmdbId: Int, isMovie: Boolean): Outcome<Unit> {
        if (mediaId != null) {
            val files = seerr.deleteMediaFile(mediaId)
            if (files is Outcome.Err) return files
            val record = seerr.deleteMedia(mediaId)
            if (record is Outcome.Err) return record
        }
        return seerr.removeFromArr(tmdbId, isMovie)
    }

    private companion object {
        const val REQUEST_COUNT = 20
    }
}

/**
 * Titles similar to what the viewer watched in Jellyfin. Empty when Jellyfin is not connected,
 * has no TMDB history, or Seerr cannot be reached, so the shelf can simply be hidden.
 */
class RecommendedForYouUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val seerr: SeerrRepository,
) {
    suspend operator fun invoke(limit: Int = SHELF_SIZE): List<DiscoverItem> {
        val watched = jellyfin.watchedTitles(HISTORY_SIZE).getOrNull().orEmpty()
        if (watched.isEmpty()) return emptyList()
        val lists = coroutineScope {
            watched.take(SEED_COUNT).map { title ->
                async {
                    val seed = seerr.details(title.mediaType, title.tmdbId).getOrNull()
                    if (DiscoverRules.isHebrewOriginal(seed?.originalLanguage)) {
                        emptyList()
                    } else {
                        seerr.recommendations(title.mediaType, title.tmdbId).getOrNull().orEmpty()
                    }
                }
            }.awaitAll()
        }
        return DiscoverRules.recommendedFor(lists, watched, limit)
    }

    private companion object {
        const val HISTORY_SIZE = 20
        const val SEED_COUNT = 6
        const val SHELF_SIZE = 20
    }
}
