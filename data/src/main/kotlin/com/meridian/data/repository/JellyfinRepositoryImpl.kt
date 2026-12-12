package com.meridian.data.repository

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.common.likeContains
import com.meridian.data.common.outcomeOf
import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.VodItemEntity
import com.meridian.data.db.VodProviderIds
import com.meridian.data.remote.jellyfin.AuthenticateRequest
import com.meridian.data.remote.jellyfin.BaseItemDto
import com.meridian.data.remote.jellyfin.ClientIdentity
import com.meridian.data.remote.jellyfin.CodecSupport
import com.meridian.data.remote.jellyfin.DeviceProfileFactory
import com.meridian.data.remote.jellyfin.ExternalStreamUrl
import com.meridian.data.remote.jellyfin.ItemsResponseDto
import com.meridian.data.remote.jellyfin.JellyfinApi
import com.meridian.data.remote.jellyfin.JellyfinApiFactory
import com.meridian.data.remote.jellyfin.JellyfinAuth
import com.meridian.data.remote.jellyfin.JellyfinMapper
import com.meridian.data.remote.jellyfin.MediaSourceDto
import com.meridian.data.remote.jellyfin.PlaybackInfoRequest
import com.meridian.data.remote.jellyfin.PlaybackReportDto
import com.meridian.data.remote.jellyfin.TranscodeUrl
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.AppError
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.TitleRef
import com.meridian.domain.model.map
import com.meridian.domain.model.PlayMethod
import com.meridian.domain.model.PlaybackProgress
import com.meridian.domain.model.Season
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.model.SubtitleSource
import com.meridian.domain.model.TranscodeReason
import com.meridian.domain.model.VideoQuality
import com.meridian.domain.model.VodTrailer
import com.meridian.domain.model.VodPlayback
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import retrofit2.HttpException

@Singleton
class JellyfinRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MeridianDatabase,
    private val preferences: AppPreferences,
    private val apiFactory: JellyfinApiFactory,
    private val codecs: CodecSupport,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
) : JellyfinRepository {
    private val vodDao = database.vodDao()

    private val clientVersion: String by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }

    override fun observeSession(): Flow<JellyfinSession?> = preferences.jellyfinSession

    override suspend fun currentSession(): JellyfinSession? = preferences.jellyfinSession.first()

    private suspend fun identity() = ClientIdentity(preferences.deviceId(), Build.MODEL ?: "Android TV", clientVersion)

    private suspend fun requireSession(): JellyfinSession =
        currentSession() ?: throw AppException(AppError.NotConfigured)

    private suspend fun api(session: JellyfinSession): JellyfinApi =
        apiFactory.create(session.serverUrl, session.accessToken, identity())

    override suspend fun connectWithPassword(
        serverUrl: String,
        username: String,
        password: String,
    ): Outcome<JellyfinSession> = withContext(dispatchers.io) {
        outcomeOf {
            val api = apiFactory.create(serverUrl, null, identity())
            val server = api.publicInfo()
            val result = api.authenticate(AuthenticateRequest(username, password))
            val token = result.accessToken?.takeIf { it.isNotEmpty() } ?: throw AppException(AppError.Unauthorized)
            val userId = result.user?.id ?: throw AppException(AppError.InvalidResponse)
            JellyfinSession(
                serverUrl = serverUrl,
                serverName = server.serverName.orEmpty(),
                serverVersion = server.version,
                userId = userId,
                userName = result.user.name ?: username,
                accessToken = token,
            ).also { activate(it) }
        }
    }

    private suspend fun activate(session: JellyfinSession) {
        val previous = currentSession()
        if (previous == null || previous.serverUrl != session.serverUrl || previous.userId != session.userId) {
            clearCache()
        }
        preferences.saveSession(session)
    }

    override suspend fun disconnect() {
        val session = currentSession()
        if (session != null) {
            // Revokes the token on the server so it cannot be reused after disconnecting.
            quietly { withContext(dispatchers.io) { api(session).logout() } }
        }
        preferences.clearSession()
        clearCache()
    }

    private suspend fun clearCache() {
        database.withTransaction {
            vodDao.clearItems()
            vodDao.clearResume()
        }
    }

    override suspend fun cachedLibraryCount(): Int = withContext(dispatchers.io) { vodDao.count() }

    /**
     * Downloads every movie and series, then replaces the cache in one transaction. The sync time is stored only
     * after that transaction commits, so a failed run is retried in full on the next launch.
     */
    override suspend fun syncLibrary(onProgress: (Float?) -> Unit): Outcome<Int> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val api = api(session)
            val mapper = JellyfinMapper(session.serverUrl)
            val stamp = clock.now()
            onProgress(null)

            val queries = listOf("Movie", "Series").map { libraryQuery(session.userId, it, since = null) }
            val rows = loadLibrary(api, mapper, stamp, queries, onProgress)
            database.withTransaction {
                upsertLibrary(rows)
                vodDao.deleteStale(stamp)
            }
            preferences.setLibrarySyncedAt(stamp)
            rows.size
        }
    }

    /**
     * Pulls what changed since [sinceMs] and reconciles the cache with the server:
     * - movies and series saved since then are upserted;
     * - a series that gained an episode since then is refetched, so new episodes and seasons appear;
     * - cached titles the server no longer lists are removed, once a direct lookup confirms they are gone.
     * Everything is fetched before the cache is touched, and the sync time is stored only after the transaction commits.
     */
    override suspend fun syncLibraryChanges(sinceMs: Long, onProgress: (Float?) -> Unit): Outcome<Int> =
        withContext(dispatchers.io) {
            outcomeOf {
                val session = requireSession()
                val api = api(session)
                val mapper = JellyfinMapper(session.serverUrl)
                val stamp = clock.now()
                onProgress(null)

                val since = changesSinceParam(sinceMs)
                val changed = loadLibrary(
                    api,
                    mapper,
                    stamp,
                    listOf(libraryQuery(session.userId, "Movie,Series", since)),
                    onProgress,
                )
                val changedIds = changed.mapTo(HashSet()) { it.id }
                val rows = changed + parentsOfNewEpisodes(api, mapper, session.userId, since, changedIds, stamp)
                val removed = removedFromServer(api, session.userId, rows.mapTo(HashSet()) { it.id })
                database.withTransaction {
                    upsertLibrary(rows)
                    removed.chunked(ID_BATCH).forEach { vodDao.deleteByIds(it) }
                }
                preferences.setLibrarySyncedAt(stamp)
                rows.size
            }
        }

    /** Pages through every query and maps each item to a cache row. Progress is reported across all the queries. */
    private suspend fun loadLibrary(
        api: JellyfinApi,
        mapper: JellyfinMapper,
        stamp: Long,
        queries: List<Map<String, String>>,
        onProgress: (Float?) -> Unit,
    ): List<VodItemEntity> {
        val expected = queries.sumOf { api.items(it + paging(0, 0)).totalRecordCount }
        val rows = mutableListOf<VodItemEntity>()
        var loaded = 0
        for (query in queries) {
            forEachPage(api, query) { items ->
                rows += items.mapNotNull { mapper.toEntity(it, stamp) }
                loaded += items.size
                if (expected > 0) onProgress((loaded.toFloat() / expected).coerceIn(0f, 1f))
            }
        }
        return rows
    }

    /**
     * Series that gained an episode since [since] and were not already in [refreshed]. Only their records are fetched,
     * which is what makes a newly added episode or season show up when Jellyfin left the series itself untouched.
     */
    private suspend fun parentsOfNewEpisodes(
        api: JellyfinApi,
        mapper: JellyfinMapper,
        userId: String,
        since: String,
        refreshed: Set<String>,
        stamp: Long,
    ): List<VodItemEntity> {
        val seriesIds = HashSet<String>()
        forEachPage(api, episodeSeriesQuery(userId, since)) { items -> items.mapNotNullTo(seriesIds) { it.seriesId } }
        return (seriesIds - refreshed).chunked(ID_BATCH).flatMap { batch ->
            api.items(
                mapOf(
                    "userId" to userId,
                    "ids" to batch.joinToString(","),
                    "fields" to LIBRARY_FIELDS,
                    "enableImageTypes" to IMAGE_TYPES,
                    "imageTypeLimit" to "1",
                    "enableUserData" to "true",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.mapNotNull { mapper.toEntity(it, stamp) }
        }
    }

    /**
     * Cached titles the server no longer lists, excluding those in [fresh]. The listing is ID-only and paged, so a
     * title is reported removed only after a direct lookup by id confirms the server does not return it.
     */
    private suspend fun removedFromServer(api: JellyfinApi, userId: String, fresh: Set<String>): List<String> {
        val listed = HashSet<String>()
        forEachPage(api, libraryIdsQuery(userId), pageSize = ID_PAGE) { items -> items.mapNotNullTo(listed) { it.id } }
        val unlisted = vodDao.ids().filter { it !in listed && it !in fresh }
        return unlisted.chunked(ID_BATCH).flatMap { batch ->
            val present = api.items(
                mapOf(
                    "userId" to userId,
                    "ids" to batch.joinToString(","),
                    "enableImageTypes" to "false",
                    "enableUserData" to "false",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.mapNotNullTo(HashSet()) { it.id }
            batch.filter { it !in present }
        }
    }

    /** Upserts [rows] in pages, keeping provider ids the cache already holds. Must run inside a transaction. */
    private suspend fun upsertLibrary(rows: List<VodItemEntity>) {
        rows.chunked(PAGE_SIZE).forEach { batch ->
            vodDao.insertAll(batch.keepingProviderIds(vodDao.providerIds(batch.map { it.id })))
        }
    }

    /** Walks every page of [query], handing each page's items to [onPage], until the server's total is reached. */
    private suspend fun forEachPage(
        api: JellyfinApi,
        query: Map<String, String>,
        pageSize: Int = PAGE_SIZE,
        onPage: (List<BaseItemDto>) -> Unit,
    ) {
        var start = 0
        while (true) {
            val page = api.items(query + paging(start, pageSize))
            if (page.items.isEmpty()) return
            onPage(page.items)
            start += page.items.size
            if (start >= page.totalRecordCount) return
        }
    }

    private fun paging(start: Int, limit: Int) = mapOf("startIndex" to start.toString(), "limit" to limit.toString())

    override fun observeLibrary(type: MediaType): Flow<List<MediaItem>> =
        combine(preferences.jellyfinSession, vodDao.observeByType(type.name)) { session, rows ->
            if (session == null) {
                emptyList()
            } else {
                val mapper = JellyfinMapper(session.serverUrl)
                rows.map(mapper::toMediaItem)
            }
        }.flowOn(dispatchers.default)

    override fun observeRecentlyAdded(type: MediaType, limit: Int): Flow<List<MediaItem>> =
        combine(preferences.jellyfinSession, vodDao.observeRecent(type.name, limit)) { session, rows ->
            if (session == null) {
                emptyList()
            } else {
                val mapper = JellyfinMapper(session.serverUrl)
                rows.map(mapper::toMediaItem)
            }
        }.flowOn(dispatchers.default)

    override suspend fun watchedTitles(limit: Int): Outcome<List<TitleRef>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = currentSession() ?: return@outcomeOf emptyList()
            val api = api(session)
            suspend fun fetch(filter: String) = api.items(
                mapOf(
                    "userId" to session.userId,
                    "recursive" to "true",
                    "includeItemTypes" to "Movie,Series",
                    "filters" to filter,
                    "sortBy" to "DatePlayed",
                    "sortOrder" to "Descending",
                    "limit" to limit.toString(),
                    "fields" to "ProviderIds",
                    "enableImageTypes" to "false",
                    "enableTotalRecordCount" to "false",
                ),
            ).items
            (fetch("IsPlayed") + fetch("IsFavorite")).mapNotNull { dto ->
                val type = when (dto.type) {
                    "Movie" -> DiscoverMediaType.MOVIE
                    "Series" -> DiscoverMediaType.TV
                    else -> null
                }
                val tmdbId = dto.providerIds?.get("Tmdb")?.toIntOrNull()
                if (type != null && tmdbId != null) TitleRef(type, tmdbId) else null
            }.distinct()
        }
    }

    override fun observeContinueWatching(): Flow<List<MediaItem>> =
        vodDao.observeResume().map { rows -> rows.map(JellyfinMapper::toMediaItem) }

    override suspend fun refreshContinueWatching(): Outcome<Unit> = withContext(dispatchers.io) {
        outcomeOf {
            val session = currentSession() ?: return@outcomeOf
            val api = api(session)
            val params = mapOf(
                "userId" to session.userId,
                "limit" to RESUME_LIMIT.toString(),
                "mediaTypes" to "Video",
                "fields" to "Overview",
                "enableImageTypes" to IMAGE_TYPES,
                "imageTypeLimit" to "1",
                "enableUserData" to "true",
                "enableTotalRecordCount" to "false",
            )
            val response = api.resumeItemsCompat(session.userId, params)
            val mapper = JellyfinMapper(session.serverUrl)
            val items = response.items.mapNotNull(mapper::toMediaItem).filter { it.type != MediaType.SERIES }
            database.withTransaction {
                vodDao.clearResume()
                vodDao.insertResume(items.mapIndexed { index, item -> JellyfinMapper.toResumeEntity(item, index) })
            }
        }
    }

    override suspend fun getResumableMovies(): Outcome<List<MediaItem>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val mapper = JellyfinMapper(session.serverUrl)
            api(session).userItems(
                session.userId,
                mapOf(
                    "recursive" to "true",
                    "includeItemTypes" to "Movie",
                    "filters" to "IsResumable",
                    "sortBy" to "DatePlayed",
                    "sortOrder" to "Descending",
                    "limit" to RESUMABLE_LIMIT.toString(),
                    "fields" to RESUMABLE_FIELDS,
                    "enableImageTypes" to IMAGE_TYPES,
                    "imageTypeLimit" to "1",
                    "enableUserData" to "true",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.mapNotNull(mapper::toMediaItem)
        }
    }

    /** The resume endpoint moved in Jellyfin 10.9; older servers only know the previous route. */
    private suspend fun JellyfinApi.resumeItemsCompat(userId: String, params: Map<String, String>): ItemsResponseDto =
        try {
            resumeItems(params)
        } catch (e: HttpException) {
            if (e.code() != 404 && e.code() != 405) throw e
            resumeItemsLegacy(userId, params - "userId")
        }

    override suspend fun getItem(itemId: String): Outcome<MediaItem> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            fetchItem(api(session), session, itemId)
        }
    }

    private suspend fun fetchItem(api: JellyfinApi, session: JellyfinSession, itemId: String): MediaItem {
        val response = api.items(
            mapOf(
                "userId" to session.userId,
                "ids" to itemId,
                "fields" to LIBRARY_FIELDS,
                "enableImageTypes" to IMAGE_TYPES,
                "imageTypeLimit" to "1",
                "enableUserData" to "true",
            ),
        )
        val item = response.items.firstOrNull()?.let(JellyfinMapper(session.serverUrl)::toMediaItem)
            ?: throw AppException(AppError.NotFound)
        if (item.type != MediaType.EPISODE) vodDao.updateUserData(item.id, item.played, item.resumePositionMs)
        return item
    }

    override suspend fun getSeasons(seriesId: String): Outcome<List<Season>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val mapper = JellyfinMapper(session.serverUrl)
            api(session).seasons(seriesId, mapOf("userId" to session.userId, "enableUserData" to "true"))
                .items.mapNotNull { mapper.toSeason(it, seriesId) }
        }
    }

    override suspend fun getEpisodes(seriesId: String, seasonId: String): Outcome<List<MediaItem>> =
        withContext(dispatchers.io) {
            outcomeOf {
                val session = requireSession()
                val mapper = JellyfinMapper(session.serverUrl)
                api(session).episodes(
                    seriesId,
                    mapOf(
                        "userId" to session.userId,
                        "seasonId" to seasonId,
                        "fields" to "Overview",
                        "enableImageTypes" to IMAGE_TYPES,
                        "imageTypeLimit" to "1",
                        "enableUserData" to "true",
                    ),
                ).items.mapNotNull(mapper::toMediaItem).filter { it.type == MediaType.EPISODE }
            }
        }

    override suspend fun getNextEpisode(episode: MediaItem): MediaItem? {
        val seriesId = episode.seriesId ?: return null
        return quietly {
            withContext(dispatchers.io) {
                val session = requireSession()
                val mapper = JellyfinMapper(session.serverUrl)
                api(session).episodes(
                    seriesId,
                    mapOf(
                        "userId" to session.userId,
                        "startItemId" to episode.id,
                        "limit" to "2",
                        "fields" to "Overview",
                        "enableImageTypes" to IMAGE_TYPES,
                        "imageTypeLimit" to "1",
                        "enableUserData" to "true",
                    ),
                ).items.mapNotNull(mapper::toMediaItem).firstOrNull { it.id != episode.id && it.type == MediaType.EPISODE }
            }
        }
    }

    override suspend fun getNextUpEpisodes(): Outcome<List<MediaItem>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val mapper = JellyfinMapper(session.serverUrl)
            api(session).nextUp(
                mapOf(
                    "UserId" to session.userId,
                    "Limit" to NEXT_UP_LIMIT.toString(),
                    "Fields" to NEXT_UP_FIELDS,
                    "enableImageTypes" to IMAGE_TYPES,
                    "imageTypeLimit" to "1",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.mapNotNull(mapper::toMediaItem).filter { it.type == MediaType.EPISODE }
        }
    }

    override suspend fun setItemWatched(itemId: String, watched: Boolean): Outcome<Unit> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val api = api(session)
            val response = if (watched) {
                api.markPlayed(session.userId, itemId)
            } else {
                api.markUnplayed(session.userId, itemId)
            }
            if (!response.isSuccessful) throw AppException(httpError(response.code()))
            // Movies are cached, so the server's resume position and watched flag are read back.
            quietly { fetchItem(api, session, itemId) }
            Unit
        }
    }

    override suspend fun getPlayback(
        itemId: String,
        startPositionMs: Long?,
        transcode: TranscodeReason?,
        quality: VideoQuality,
    ): Outcome<VodPlayback> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val api = api(session)
            val item = fetchItem(api, session, itemId)
            val startMs = startPositionMs ?: if (item.canResume) item.resumePositionMs else 0L
            val fallbackBitrate = when (transcode) {
                null -> DeviceProfileFactory.DIRECT_PLAY_BITRATE
                TranscodeReason.UNSUPPORTED_FORMAT -> DeviceProfileFactory.CODEC_FALLBACK_BITRATE
                TranscodeReason.STALLED -> DeviceProfileFactory.STALL_FALLBACK_BITRATE
            }
            // A quality the viewer picked always transcodes, and never above that quality.
            val cap = quality.maxBitrate
            val maxBitrate = if (cap == null) fallbackBitrate else minOf(cap, fallbackBitrate)
            val allowDirect = transcode == null && cap == null
            val info = api.playbackInfo(
                itemId,
                session.userId,
                PlaybackInfoRequest(
                    userId = session.userId,
                    deviceProfile = DeviceProfileFactory.build(codecs.decoderMimeTypes(), maxBitrate),
                    maxStreamingBitrate = maxBitrate,
                    startTimeTicks = JellyfinMapper.msToTicks(startMs),
                    enableDirectPlay = allowDirect,
                    enableDirectStream = allowDirect,
                ),
            )
            val source = info.mediaSources.firstOrNull() ?: throw AppException(AppError.NotFound)
            val sourceId = source.id ?: itemId
            val identity = identity()

            // Direct play first. The server's transcode URL is used when it says the file cannot
            // be played as-is, or when direct play has already been tried and failed.
            val transcodingUrl = source.transcodingUrl?.takeIf { it.isNotBlank() }
            val direct = allowDirect && (source.supportsDirectPlay || transcodingUrl == null)
            val url = when {
                direct ->
                    "${session.serverUrl}/Videos/$itemId/stream?static=true&mediaSourceId=$sourceId&deviceId=${identity.deviceId}"
                cap == null -> absolute(session, transcodingUrl ?: throw AppException(AppError.InvalidResponse))
                transcodingUrl != null -> TranscodeUrl.withCap(absolute(session, transcodingUrl), maxBitrate, quality.maxHeight)
                else -> TranscodeUrl.build(
                    session.serverUrl,
                    itemId,
                    sourceId,
                    identity.deviceId,
                    info.playSessionId,
                    maxBitrate,
                    quality.maxHeight,
                )
            }
            val method = if (direct) PlayMethod.DIRECT_PLAY else PlayMethod.TRANSCODE
            val authorization = JellyfinAuth.header(
                identity.deviceId,
                identity.deviceName,
                identity.clientVersion,
                session.accessToken,
            )

            VodPlayback(
                item = item,
                stream = StreamSpec(url, headers = mapOf("Authorization" to authorization)),
                method = method,
                mediaSourceId = sourceId,
                playSessionId = info.playSessionId,
                subtitles = subtitlesOf(session, itemId, sourceId, source, method),
                startPositionMs = startMs,
                durationMs = source.runTimeTicks?.let(JellyfinMapper::ticksToMs) ?: item.runtimeMs,
                preferredAudioLanguage = source.languageOf(source.defaultAudioStreamIndex, "Audio"),
                preferredSubtitleLanguage = source.languageOf(source.defaultSubtitleStreamIndex, "Subtitle"),
            )
        }
    }

    override suspend fun getExternalStreamUrl(itemId: String): Outcome<String> {
        val playback = getPlayback(itemId, startPositionMs = null, transcode = null)
        val token = currentSession()?.accessToken ?: return Outcome.Err(AppError.Unauthorized)
        return playback.map { ExternalStreamUrl.withAccessToken(it.stream.url, token) }
    }

    /**
     * A local trailer is preferred, since it plays in the built-in player. Otherwise the first
     * remote trailer is used. Each lookup is quiet, so a server without trailers still answers.
     */
    override suspend fun getTrailer(itemId: String): Outcome<VodTrailer?> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val api = api(session)
            val localId = quietly { api.localTrailers(session.userId, itemId).firstOrNull()?.id }
            val remoteUrl = if (localId != null) {
                null
            } else {
                quietly {
                    api.items(mapOf("userId" to session.userId, "ids" to itemId, "fields" to "RemoteTrailers"))
                        .items.firstOrNull()?.remoteTrailers.orEmpty().mapNotNull { it.url?.takeIf(String::isNotBlank) }.firstOrNull()
                }
            }
            localId?.let { VodTrailer.Local(it) } ?: remoteUrl?.let { VodTrailer.Remote(it) }
        }
    }

    override suspend fun resolveTmdbId(itemId: String): Outcome<Int?> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            api(session).userItem(session.userId, itemId, mapOf("fields" to "ProviderIds"))
                .providerIds?.get("Tmdb")?.toIntOrNull()
        }
    }

    override suspend fun getCast(itemId: String): Outcome<List<CastMember>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val mapper = JellyfinMapper(session.serverUrl)
            api(session).items(mapOf("userId" to session.userId, "ids" to itemId, "fields" to "People"))
                .items.firstOrNull()?.people.orEmpty().mapNotNull(mapper::toCast).take(CAST_LIMIT)
        }
    }

    override suspend fun getSimilar(itemId: String): Outcome<List<SimilarItem>> = withContext(dispatchers.io) {
        outcomeOf {
            val session = requireSession()
            val mapper = JellyfinMapper(session.serverUrl)
            api(session).similar(
                session.userId,
                itemId,
                mapOf("limit" to SIMILAR_LIMIT.toString(), "fields" to SIMILAR_FIELDS),
            ).items.mapNotNull(mapper::toSimilar)
        }
    }

    override suspend fun libraryIdForTmdb(type: DiscoverMediaType, tmdbId: Int): String? = withContext(dispatchers.io) {
        quietly {
            val session = currentSession() ?: return@quietly null
            val expectedType = if (type == DiscoverMediaType.MOVIE) "Movie" else "Series"
            api(session).items(
                mapOf(
                    "userId" to session.userId,
                    "recursive" to "true",
                    "includeItemTypes" to "Movie,Series",
                    "fields" to "ProviderIds",
                    "anyProviderIdEquals" to "tmdb.$tmdbId",
                    "enableImageTypes" to "false",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.firstOrNull { it.type == expectedType && it.providerIds?.get("Tmdb") == tmdbId.toString() }?.id
        }
    }

    override suspend fun requestLibraryScan(): Outcome<Unit> = withContext(dispatchers.io) {
        outcomeOf {
            val response = api(requireSession()).refreshLibrary()
            if (!response.isSuccessful) throw AppException(httpError(response.code()))
        }
    }

    private fun MediaSourceDto.languageOf(index: Int?, type: String): String? {
        if (index == null || index < 0) return null
        return mediaStreams.firstOrNull { it.index == index && it.type == type }?.language?.takeIf { it.isNotBlank() }
    }

    /**
     * Text subtitles the player has to fetch separately. When direct playing, tracks inside the
     * file are read from the container itself, so only sidecar files are listed. A transcoded
     * stream carries no subtitle tracks, so every text track is fetched from the server.
     *
     * They are always requested as SubRip. For a sidecar `.srt` the server then returns the file
     * without re-rendering it, which preserves the original bytes for charset repair.
     */
    private fun subtitlesOf(
        session: JellyfinSession,
        itemId: String,
        sourceId: String,
        source: MediaSourceDto,
        method: PlayMethod,
    ): List<SubtitleSource> = source.mediaStreams
        .filter { it.type == "Subtitle" && it.isTextSubtitleStream && it.index >= 0 }
        .filter { method == PlayMethod.TRANSCODE || it.isExternal }
        .map { stream ->
            SubtitleSource(
                url = "${session.serverUrl}/Videos/$itemId/$sourceId/Subtitles/${stream.index}/0/Stream.srt",
                mimeType = MIME_SUBRIP,
                language = stream.language?.takeIf { it.isNotBlank() },
                label = stream.displayTitle ?: stream.title,
                isDefault = stream.index == source.defaultSubtitleStreamIndex,
                isForced = stream.isForced,
            )
        }

    private fun absolute(session: JellyfinSession, url: String): String = when {
        url.startsWith("http://", true) || url.startsWith("https://", true) -> url
        url.startsWith("/") -> session.serverUrl + url
        else -> "${session.serverUrl}/$url"
    }

    override suspend fun getIntroSegment(itemId: String): IntroSegment? = withContext(dispatchers.io) {
        val session = currentSession() ?: return@withContext null
        val api = api(session)
        quietly { JellyfinMapper.introFromSegments(api.mediaSegments(itemId, "Intro")) }
            ?: quietly { JellyfinMapper.introFromPlugin(api.introTimestamps(itemId)) }
            ?: quietly { JellyfinMapper.introFromPlugin(api.introSkipperSegments(itemId)["Introduction"]) }
    }

    override suspend fun getRecapSegment(itemId: String): IntroSegment? = withContext(dispatchers.io) {
        val session = currentSession() ?: return@withContext null
        quietly { JellyfinMapper.segmentFromSegments(api(session).mediaSegments(itemId, "Recap"), "Recap") }
    }

    override suspend fun reportStart(progress: PlaybackProgress) {
        report(progress) { api, body -> api.reportStart(body) }
    }

    override suspend fun reportProgress(progress: PlaybackProgress) {
        report(progress) { api, body -> api.reportProgress(body) }
    }

    override suspend fun reportStopped(progress: PlaybackProgress) {
        report(progress) { api, body ->
            api.reportStopped(body)
            val playSessionId = progress.playSessionId
            if (progress.method == PlayMethod.TRANSCODE && playSessionId != null) {
                // Frees the server-side encoder instead of leaving it to time out.
                api.stopEncoding(preferences.deviceId(), playSessionId)
            }
        }
        // Brings the cached watched state in line with what the server just recorded.
        quietly {
            withContext(dispatchers.io) {
                val session = requireSession()
                fetchItem(api(session), session, progress.itemId)
            }
        }
    }

    private suspend fun report(progress: PlaybackProgress, send: suspend (JellyfinApi, PlaybackReportDto) -> Unit) {
        quietly {
            withContext(dispatchers.io) {
                val session = requireSession()
                send(
                    api(session),
                    PlaybackReportDto(
                        itemId = progress.itemId,
                        mediaSourceId = progress.mediaSourceId,
                        playSessionId = progress.playSessionId,
                        positionTicks = JellyfinMapper.msToTicks(progress.positionMs.coerceAtLeast(0)),
                        isPaused = progress.isPaused,
                        playMethod = if (progress.method == PlayMethod.DIRECT_PLAY) "DirectPlay" else "Transcode",
                    ),
                )
            }
        }
    }

    override suspend fun search(query: String, type: MediaType, limit: Int): List<MediaItem> {
        val session = currentSession() ?: return emptyList()
        val mapper = JellyfinMapper(session.serverUrl)
        if (vodDao.count() > 0) {
            return vodDao.search(type.name, likeContains(query.trim()), limit).map(mapper::toMediaItem)
        }
        // Nothing cached yet (first sync still running): ask the server directly.
        return withContext(dispatchers.io) {
            api(session).items(
                mapOf(
                    "userId" to session.userId,
                    "recursive" to "true",
                    "searchTerm" to query.trim(),
                    "includeItemTypes" to if (type == MediaType.SERIES) "Series" else "Movie",
                    "fields" to LIBRARY_FIELDS,
                    "limit" to limit.toString(),
                    "enableImageTypes" to IMAGE_TYPES,
                    "imageTypeLimit" to "1",
                    "enableTotalRecordCount" to "false",
                ),
            ).items.mapNotNull(mapper::toMediaItem)
        }
    }

    /** For calls whose failure should not interrupt playback or browsing. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val CAST_LIMIT = 15
        private const val SIMILAR_LIMIT = 15
        private const val SIMILAR_FIELDS = "PrimaryImageAspectRatio,Overview,ProductionYear,CommunityRating"
        private const val PAGE_SIZE = 200
        private const val ID_PAGE = 1000
        /** Ids per lookup, which keeps the request line well under the server's header limit. */
        private const val ID_BATCH = 50
        private const val RESUME_LIMIT = 24
        private const val RESUMABLE_LIMIT = 20
        private const val RESUMABLE_FIELDS = "PrimaryImageAspectRatio,Overview,UserData"
        private const val NEXT_UP_LIMIT = 20
        private const val NEXT_UP_FIELDS = "PrimaryImageAspectRatio,Overview,UserData"
        private const val LIBRARY_FIELDS = "Genres,Overview,DateCreated,SortName,ProviderIds"
        private const val IMAGE_TYPES = "Primary,Backdrop,Thumb"
        private const val MIME_SUBRIP = "application/x-subrip"

        /**
         * Query for the library's movies or series, shared by the full and the changes-only sync. `GET Items` with
         * `userId` is the route Jellyfin keeps current; the `Users/{userId}/Items` route is marked obsolete by the
         * server, though it takes the same `minDateLastSaved`.
         */
        internal fun libraryQuery(userId: String, types: String, since: String?): Map<String, String> = buildMap {
            put("userId", userId)
            put("recursive", "true")
            put("includeItemTypes", types)
            put("fields", LIBRARY_FIELDS)
            put("sortBy", "SortName")
            put("sortOrder", "Ascending")
            put("enableImageTypes", IMAGE_TYPES)
            put("imageTypeLimit", "1")
            put("enableUserData", "true")
            put("enableTotalRecordCount", "true")
            if (since != null) put("minDateLastSaved", since)
        }

        /** Episodes saved since [since], read only for the series they belong to. */
        internal fun episodeSeriesQuery(userId: String, since: String): Map<String, String> = mapOf(
            "userId" to userId,
            "recursive" to "true",
            "includeItemTypes" to "Episode",
            "minDateLastSaved" to since,
            "fields" to "SeriesId,DateLastSaved",
            "enableImageTypes" to "false",
            "enableUserData" to "false",
            "enableTotalRecordCount" to "true",
        )

        /** Every movie and series id the viewer can see, with no other fields. */
        internal fun libraryIdsQuery(userId: String): Map<String, String> = mapOf(
            "userId" to userId,
            "recursive" to "true",
            "includeItemTypes" to "Movie,Series",
            "enableImageTypes" to "false",
            "enableUserData" to "false",
            "enableTotalRecordCount" to "true",
        )
    }
}

/**
 * How far before the last sync a changes-only pull starts. Jellyfin stamps items with the server clock, so a server
 * running behind the device would otherwise lose the changes made just before the last sync.
 */
internal const val CLOCK_SKEW_MARGIN_MS = 60L * 1000L

/** The `minDateLastSaved` bound for a changes-only pull, as the ISO-8601 UTC instant Jellyfin expects. */
internal fun changesSinceParam(lastSyncMs: Long): String =
    Instant.ofEpochMilli(maxOf(0L, lastSyncMs - CLOCK_SKEW_MARGIN_MS)).toString()

/**
 * Sync rows with the TMDB and IMDb ids the cache already holds filled in wherever the page leaves them out. A page
 * without provider ids, or with blank ones, therefore never clears an id that was stored.
 */
internal fun List<VodItemEntity>.keepingProviderIds(cached: List<VodProviderIds>): List<VodItemEntity> {
    val known = cached.associateBy { it.id }
    return map { row ->
        val kept = known[row.id] ?: return@map row
        row.copy(
            tmdbId = row.tmdbId ?: kept.tmdbId,
            imdbId = row.imdbId?.takeIf { it.isNotBlank() } ?: kept.imdbId,
        )
    }
}
