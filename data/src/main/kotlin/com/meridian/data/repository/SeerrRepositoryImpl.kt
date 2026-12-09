package com.meridian.data.repository

import android.util.Log
import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.common.outcomeOf
import com.meridian.data.remote.arr.ArrClient
import com.meridian.data.remote.arr.ArrMapper
import com.meridian.data.remote.seerr.SeerrApi
import com.meridian.data.remote.seerr.SeerrApiFactory
import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrRequestDto
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.ActiveDownload
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrCreatedRequest
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.util.AppDispatchers
import java.util.Locale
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
    private val arr: ArrClient,
    private val jellyfin: JellyfinRepository,
) : SeerrRepository {
    override fun observeSettings(): Flow<SeerrSettings?> = preferences.seerrSettings

    override suspend fun save(settings: SeerrSettings) = preferences.saveSeerr(settings)

    override suspend fun disconnect() = preferences.clearSeerr()

    override suspend fun testConnection(settings: SeerrSettings): Outcome<String?> = withContext(dispatchers.io) {
        outcomeOf { apiFactory.create(settings).status().version }
    }

    override suspend fun trending(page: Int): Outcome<DiscoverPage> = call {
        SeerrMapper.page(trending(page, seerrLanguage())).internationalOnly()
    }

    override suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage> = call {
        val language = seerrLanguage()
        val result = when (source) {
            is DiscoverSource.Movies -> SeerrMapper.page(
                source.genreId?.let { movieGenre(it, page, language) } ?: discoverMovies(page, language, source.sort.wire),
                DiscoverMediaType.MOVIE,
            )
            is DiscoverSource.Shows -> SeerrMapper.page(
                source.genreId?.let { tvGenre(it, page, language) } ?: discoverTv(page, language, source.sort.wire),
                DiscoverMediaType.TV,
            )
            is DiscoverSource.Upcoming -> SeerrMapper.page(
                if (source.type == DiscoverMediaType.MOVIE) upcomingMovies(page, language) else upcomingTv(page, language),
                source.type,
            )
            is DiscoverSource.Network -> SeerrMapper.page(tvNetwork(source.networkId, page, language), DiscoverMediaType.TV)
            is DiscoverSource.Studio -> SeerrMapper.page(movieStudio(source.studioId, page, language), DiscoverMediaType.MOVIE)
        }
        result.internationalOnly()
    }

    override suspend fun myRequests(take: Int): Outcome<List<MyRequest>> = call {
        val now = System.currentTimeMillis()
        val settings = storedSettings()
        val refs = mediaRequests(take).results.mapNotNull { dto ->
            val media = dto.media ?: return@mapNotNull null
            val type = DiscoverMediaType.fromWire(media.mediaType) ?: return@mapNotNull null
            val tmdbId = media.tmdbId ?: return@mapNotNull null
            Triple(dto, type, tmdbId)
        }
        val language = seerrLanguage()
        coroutineScope {
            refs.map { (dto, type, tmdbId) ->
                async {
                    // A title that fails to load still shows its download, just without a name or poster.
                    val detail = runCatching { if (type == DiscoverMediaType.MOVIE) movie(tmdbId, language) else tv(tmdbId, language) }
                        .getOrNull()
                    val details = detail?.let { SeerrMapper.item(it, type, now) }
                    val detailDownloads = SeerrMapper.downloadsOf(detail?.mediaInfo)
                    val seerrDownloads = SeerrMapper.requestDownloads(dto, detailDownloads)
                    val mediaStatus = dto.media?.status ?: detail?.mediaInfo?.status
                    val live = if (DiscoverRules.needsLiveQueue(seerrDownloads.isNotEmpty(), DiscoverRules.isActiveRequest(dto.status), mediaStatus)) {
                        liveDownloads(settings, type, tmdbId)
                    } else {
                        emptyList()
                    }
                    val mapped = SeerrMapper.myRequest(dto, type, tmdbId, details, now, detailDownloads, live)
                        .let { request -> if (DiscoverRules.isInProgress(request.state)) request.withAvailability(settings, type, tmdbId, mediaStatus, details?.jellyfinItemId) else request }
                    Log.d(
                        "SeerrETA",
                        "tmdbId=$tmdbId status=${mapped.state} downloads.size=${seerrDownloads.size} live.size=${live.size} " +
                            "timeLeft=${seerrDownloads.map { it.timeLeft }} " +
                            "estimatedCompletionTime=${seerrDownloads.map { it.estimatedCompletionTime }}",
                    )
                    mapped
                }
            }.awaitAll()
        }
    }

    override suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>> = call {
        val language = seerrLanguage()
        (if (type == DiscoverMediaType.MOVIE) movieGenres(language) else tvGenres(language)).map { SeerrGenre(it.id, it.name) }
    }

    override suspend fun search(query: String, page: Int): Outcome<DiscoverPage> = call {
        SeerrMapper.page(search(query, page, seerrLanguage()))
    }

    override suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem> = call {
        val now = System.currentTimeMillis()
        val settings = storedSettings()
        val dto = if (type == DiscoverMediaType.MOVIE) movie(tmdbId, seerrLanguage()) else tv(tmdbId, seerrLanguage())
        val item = SeerrMapper.item(dto, type, now) ?: throw AppException(AppError.NotFound)
        val mediaStatus = dto.mediaInfo?.status
        val live = if (DiscoverRules.needsLiveQueue(item.downloads.isNotEmpty(), item.requestIds.isNotEmpty(), mediaStatus)) {
            liveDownloads(settings, type, tmdbId)
        } else {
            emptyList()
        }
        val withLive = if (live.isEmpty()) {
            item
        } else {
            item.copy(
                downloads = live,
                download = SeerrMapper.download(live, now),
                requestProgress = DiscoverRules.itemRequestProgress(mediaStatus, hasDownloads = true),
            )
        }
        val (jellyfinId, available) = availability(settings, type, tmdbId, mediaStatus, item.jellyfinItemId)
        withLive.copy(
            jellyfinItemId = jellyfinId,
            requestProgress = if (available) RequestProgress.AVAILABLE else withLive.requestProgress,
        )
    }

    /** The request with its progress set to available when the title is available to watch after all. */
    private suspend fun MyRequest.withAvailability(
        settings: SeerrSettings,
        type: DiscoverMediaType,
        tmdbId: Int,
        mediaStatus: Int?,
        knownJellyfinId: String?,
    ): MyRequest {
        val (_, available) = availability(settings, type, tmdbId, mediaStatus, knownJellyfinId)
        return if (available) copy(state = RequestProgress.AVAILABLE, progress = null, remainingMillis = null) else this
    }

    /**
     * Whether a title is available to watch, and its Jellyfin item when the library holds it. Seerr's status can
     * lag behind a finished download, so the library and then Radarr or Sonarr's files are checked as well.
     */
    private suspend fun availability(
        settings: SeerrSettings,
        type: DiscoverMediaType,
        tmdbId: Int,
        mediaStatus: Int?,
        knownJellyfinId: String?,
    ): Pair<String?, Boolean> {
        val jellyfinId = knownJellyfinId ?: jellyfin.libraryIdForTmdb(type, tmdbId)
        val available = DiscoverRules.isAvailable(mediaStatus, jellyfinId, arrHasFiles = false) ||
            arr.hasFiles(settings, type == DiscoverMediaType.MOVIE, tmdbId)
        return jellyfinId to available
    }

    override suspend fun movieCollection(tmdbId: Int): Outcome<MovieCollection?> = call {
        val collectionId = SeerrMapper.collectionId(movie(tmdbId, seerrLanguage())) ?: return@call null
        SeerrMapper.collection(collection(collectionId, seerrLanguage()), collectionId)
    }

    override suspend fun recommendations(type: DiscoverMediaType, tmdbId: Int): Outcome<List<DiscoverItem>> = call {
        val language = seerrLanguage()
        val page = if (type == DiscoverMediaType.MOVIE) {
            movieRecommendations(tmdbId, language = language)
        } else {
            tvRecommendations(tmdbId, language = language)
        }
        SeerrMapper.items(page.results, type).filterNot { DiscoverRules.isHebrewOriginal(it.originalLanguage) }
    }

    override suspend fun person(personId: Int): Outcome<PersonDetail> = call {
        val language = seerrLanguage()
        SeerrMapper.person(personId, personDetails(personId, language), personCredits(personId, language))
    }

    override suspend fun findPersonId(name: String): Outcome<Int?> = call {
        val wanted = name.trim()
        search(wanted, 1, seerrLanguage()).results.firstOrNull {
            it.mediaType.equals("person", ignoreCase = true) && it.name.equals(wanted, ignoreCase = true)
        }?.id
    }

    override suspend fun requestServers(type: DiscoverMediaType): Outcome<List<SeerrServer>> = call {
        val isMovie = type == DiscoverMediaType.MOVIE
        val stored = storedSettings()
        val servers = if (isMovie) radarrServers() else sonarrServers()
        coroutineScope {
            servers.map { summary ->
                async {
                    // The list endpoint has no profiles, so the detail call supplies them.
                    val detail = runCatching {
                        if (isMovie) radarrServer(summary.id) else sonarrServer(summary.id)
                    }.getOrNull()
                    val server = SeerrMapper.server(detail ?: summary)
                    if (server.profiles.size > 1) {
                        server.withoutCatchAll()
                    } else {
                        // Seerr gave at most one profile. The settings endpoint still gives the active profile and folder.
                        val settings = runCatching {
                            (if (isMovie) radarrSettings() else sonarrSettings()).firstOrNull { it.id == summary.id }
                        }.getOrNull()
                        val withSettings = server.withSettings(settings?.let(SeerrMapper::server))
                        if (withSettings.profiles.size > 1) {
                            withSettings.withoutCatchAll()
                        } else {
                            // The Radarr or Sonarr server itself lists every profile, which Seerr may have left out.
                            val arrProfiles = runCatching { arr.qualityProfiles(stored, isMovie, summary.id) }.getOrDefault(emptyList())
                            withSettings.copy(profiles = arrProfiles.ifEmpty { withSettings.profiles }).withoutCatchAll()
                        }
                    }
                }
            }.awaitAll()
        }
    }

    /** Fills what the server lacks from its settings, so a valid active profile is always offered. */
    private fun SeerrServer.withSettings(settings: SeerrServer?): SeerrServer {
        if (settings == null) return this
        val activeId = activeProfileId ?: settings.activeProfileId
        val offered = profiles.ifEmpty { settings.profiles }
            .ifEmpty { activeId?.let { listOf(SeerrQualityProfile(it, "Profile $it")) }.orEmpty() }
        return copy(
            activeProfileId = activeId,
            activeDirectory = activeDirectory ?: settings.activeDirectory,
            profiles = offered,
            rootFolders = rootFolders.ifEmpty { settings.rootFolders },
        )
    }

    /** With several profiles, Radarr's or Sonarr's catch-all "Any" profile is left out, so only the configured ones show. */
    private fun SeerrServer.withoutCatchAll(): SeerrServer {
        if (profiles.size <= 1) return this
        return copy(profiles = profiles.filterNot { it.name.equals(CATCH_ALL_PROFILE, ignoreCase = true) }.ifEmpty { profiles })
    }

    override suspend fun users(): Outcome<List<SeerrUser>> = call {
        getUsers().results.map(SeerrMapper::user)
    }

    override fun observeUserId(): Flow<Int?> = preferences.seerrUserId

    override suspend fun saveUserId(userId: Int?) = preferences.saveSeerrUserId(userId)

    override suspend fun request(
        type: DiscoverMediaType,
        tmdbId: Int,
        seasons: List<Int>,
        options: SeerrRequestOptions,
    ): Outcome<SeerrCreatedRequest> = call {
        val body = SeerrRequestDto(
            mediaType = type.wire,
            mediaId = tmdbId,
            seasons = seasons.takeIf { type == DiscoverMediaType.TV },
            serverId = options.serverId,
            profileId = options.profileId,
            rootFolder = options.rootFolder,
            userId = preferences.seerrUserId.first(),
        )
        val response = createRequest(body)
        if (!response.isSuccessful) throw AppException(httpError(response.code()))
        val created = response.body()
        SeerrCreatedRequest(created?.id, created?.status)
    }

    override suspend fun approve(requestId: Int): Outcome<Unit> = call {
        val response = approveRequest(requestId)
        if (!response.isSuccessful) throw AppException(httpError(response.code()))
    }

    override suspend fun cancel(requestIds: List<Int>): Outcome<Unit> = call {
        requestIds.forEach { id ->
            val response = deleteRequest(id)
            if (!response.isSuccessful && !response.isNonFatalDelete()) throw AppException(httpError(response.code()))
        }
    }

    override suspend fun deleteMediaFile(mediaId: Int): Outcome<Unit> = call {
        val response = deleteMediaFile(mediaId)
        // 409 means Seerr still has the title downloading or has no files yet, so there is nothing to delete.
        if (!response.isSuccessful && !response.isNonFatalDelete()) throw AppException(httpError(response.code()))
    }

    override suspend fun deleteMedia(mediaId: Int): Outcome<Unit> = call {
        val response = deleteMedia(mediaId)
        if (!response.isSuccessful && !response.isNonFatalDelete()) throw AppException(httpError(response.code()))
    }

    override suspend fun removeFromArr(tmdbId: Int, isMovie: Boolean): Outcome<Unit> = withContext(dispatchers.io) {
        outcomeOf { arr.removeTitle(storedSettings(), isMovie, tmdbId) }
    }

    /** The downloads of a title that Radarr or Sonarr's live queue holds, for when Seerr lists none. */
    private suspend fun liveDownloads(settings: SeerrSettings, type: DiscoverMediaType, tmdbId: Int): List<ActiveDownload> =
        ArrMapper.downloads(arr.queuedFor(settings, type == DiscoverMediaType.MOVIE, tmdbId))

    /** Seerr's `language` for titles: Hebrew when the app runs in Hebrew, English otherwise. */
    private fun seerrLanguage(): String = DiscoverRules.seerrLanguage(Locale.getDefault().language)

    /** Discover lists only titles not originally made in Hebrew. Their Hebrew translations still show. */
    private fun DiscoverPage.internationalOnly(): DiscoverPage =
        copy(items = items.filterNot { DiscoverRules.isHebrewOriginal(it.originalLanguage) })

    /** Runs one Seerr call against the stored server. Nothing is sent when no server is configured. */
    private suspend fun <T> call(block: suspend SeerrApi.() -> T): Outcome<T> = withContext(dispatchers.io) {
        outcomeOf { apiFactory.create(storedSettings()).block() }
    }

    private suspend fun storedSettings(): SeerrSettings = preferences.seerrSettings.first() ?: throw AppException(AppError.NotConfigured)
}

private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val CATCH_ALL_PROFILE = "Any"

/**
 * A delete that did not fail the flow: 404 means the item is already gone, and 409 means Seerr has
 * nothing it can remove yet (for example, a title still downloading). Neither should show an error.
 */
private fun retrofit2.Response<*>.isNonFatalDelete(): Boolean =
    code() == HTTP_NOT_FOUND || code() == HTTP_CONFLICT
