package com.meridian.domain.usecase

import com.meridian.domain.logic.TimeWindow
import com.meridian.domain.logic.PinRecord
import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasOutcome
import com.meridian.domain.model.ReleaseAsset
import com.meridian.domain.repository.NasExportRepository
import com.meridian.domain.repository.RecordingExportScheduler
import com.meridian.domain.repository.UpdateRepository
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SeerrCreatedRequest
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.TitleRef
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PlaybackProgress
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingRequest
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.Season
import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceType
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.model.StorageVolume
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.model.SyncStatus
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.model.TranscodeReason
import com.meridian.domain.model.VideoQuality
import com.meridian.domain.model.VodTrailer
import com.meridian.domain.model.VodPlayback
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.RecordingEngine
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.repository.RecordingScheduler
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.repository.SeriesRecordingRepository
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.repository.SyncRepository
import com.meridian.domain.util.WallClock
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

private fun unused(): Nothing = error("Not expected to be called by this test")

class FakeClock(var nowMs: Long) : WallClock {
    override fun now(): Long = nowMs
}

class FakeRecordingRepository : RecordingRepository {
    val rows = LinkedHashMap<Long, Recording>()
    val fileSizes = HashMap<Long, Long>()
    private var nextId = 1L
    private val state = MutableStateFlow<List<Recording>>(emptyList())

    fun put(recording: Recording) {
        rows[recording.id] = recording
        nextId = maxOf(nextId, recording.id + 1)
        state.value = rows.values.toList()
    }

    private fun update(id: Long, change: (Recording) -> Recording) {
        rows[id]?.let { put(change(it)) }
    }

    override fun observeRecordings(): Flow<List<Recording>> = state

    override fun observeActiveForChannel(channelId: String): Flow<Recording?> = state.map { list ->
        list.firstOrNull { it.channelId == channelId && it.status == RecordingStatus.RECORDING }
    }

    override suspend fun get(id: Long): Recording? = rows[id]

    override suspend fun findPending(channelId: String, startMs: Long): Recording? = pending()
        .firstOrNull { it.channelId == channelId && it.startMs == startMs }

    override suspend fun pending(): List<Recording> = rows.values.filter {
        it.status == RecordingStatus.SCHEDULED || it.status == RecordingStatus.RECORDING
    }

    override suspend fun create(request: RecordingRequest, status: RecordingStatus): Recording {
        val recording = Recording(
            id = nextId,
            channelId = request.channel.id,
            channelName = request.channel.name,
            channelLogoUrl = request.channel.logoUrl,
            title = request.title,
            description = request.description,
            startMs = request.startMs,
            endMs = request.endMs,
            status = status,
        )
        put(recording)
        return recording
    }

    override suspend fun delete(id: Long) {
        rows.remove(id)
        fileSizes.remove(id)
        state.value = rows.values.toList()
    }

    override suspend fun markRecording(id: Long, filePath: String, startedAtMs: Long) = update(id) {
        it.copy(status = RecordingStatus.RECORDING, filePath = filePath, startedAtMs = it.startedAtMs ?: startedAtMs)
    }

    override suspend fun updateSize(id: Long, sizeBytes: Long) = update(id) { it.copy(sizeBytes = sizeBytes) }

    override suspend fun markCompleted(id: Long, finishedAtMs: Long, sizeBytes: Long, warning: RecordingError?) =
        update(id) {
            it.copy(
                status = RecordingStatus.COMPLETED,
                finishedAtMs = finishedAtMs,
                sizeBytes = sizeBytes,
                error = warning,
            )
        }

    override suspend fun markFailed(id: Long, finishedAtMs: Long, error: RecordingError) = update(id) {
        it.copy(status = RecordingStatus.FAILED, finishedAtMs = finishedAtMs, error = error, filePath = null)
    }

    override suspend fun markExported(id: Long, remotePath: String, deleteLocal: Boolean) = update(id) {
        it.copy(exportedPath = remotePath, filePath = if (deleteLocal) null else it.filePath)
    }

    override suspend fun fileSize(id: Long): Long = fileSizes[id] ?: 0L

    override suspend fun storageInfo(): StorageInfo = StorageInfo(0, 0, 0)

    override suspend fun storageVolumes(): List<StorageVolume> = emptyList()

    override suspend fun isWritable(location: String): Boolean = location.startsWith("/mnt/")
}

class FakeSeriesRecordingRepository : SeriesRecordingRepository {
    private val stored = MutableStateFlow<List<SeriesRecordingRule>>(emptyList())
    private var nextId = 1L

    override fun observeRules(): Flow<List<SeriesRecordingRule>> = stored

    override suspend fun rules(): List<SeriesRecordingRule> = stored.value

    override suspend fun get(id: Long): SeriesRecordingRule? = stored.value.firstOrNull { it.id == id }

    override suspend fun findRule(normalizedShowTitle: String): SeriesRecordingRule? =
        stored.value.firstOrNull { it.normalizedShowTitle == normalizedShowTitle }

    override suspend fun add(rule: SeriesRecordingRule): SeriesRecordingRule {
        val saved = rule.copy(id = nextId++)
        stored.value = stored.value + saved
        return saved
    }

    override suspend fun delete(id: Long) {
        stored.value = stored.value.filterNot { it.id == id }
    }
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)

    override val settings: Flow<AppSettings> = state

    override suspend fun current(): AppSettings = state.value

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.value = transform(state.value)
    }

    override suspend fun lastChannelId(sourceId: Long): String? = null

    override suspend fun setLastChannelId(sourceId: Long, channelId: String) = Unit

    var lastWatched: String? = null

    override suspend fun lastWatchedChannelId(): String? = lastWatched

    override suspend fun setLastWatchedChannelId(channelId: String) {
        lastWatched = channelId
    }

    override suspend fun liveGroup(sourceId: Long): ChannelGroup = ChannelGroup.All

    override suspend fun setLiveGroup(sourceId: Long, group: ChannelGroup) = Unit

    private var pin: PinRecord? = null

    override suspend fun simpleModePin(): PinRecord? = pin

    override suspend fun setSimpleModePin(record: PinRecord?) {
        pin = record
    }
}

class FakeNasExportRepository(var settings: NasExportSettings = NasExportSettings()) : NasExportRepository {
    var uploadResult: NasOutcome = NasOutcome.Done
    val uploads = ArrayList<Pair<String, String>>()

    override fun observeSettings(): Flow<NasExportSettings> = unused()

    override suspend fun current(): NasExportSettings = settings

    override suspend fun save(settings: NasExportSettings) = unused()

    override suspend fun testConnection(settings: NasExportSettings): NasOutcome = unused()

    override suspend fun upload(source: String, remotePath: String, settings: NasExportSettings): NasOutcome {
        uploads += source to remotePath
        return uploadResult
    }
}

class FakeRecordingExportScheduler : RecordingExportScheduler {
    val queued = ArrayList<Long>()

    override fun enqueue(recordingId: Long) {
        queued += recordingId
    }
}

class FakeUpdateRepository(var release: Outcome<AppRelease> = Outcome.Err(AppError.Network)) : UpdateRepository {
    var downloadResult: Outcome<String> = Outcome.Ok("/cache/updates/update.apk")
    val downloads = ArrayList<ReleaseAsset>()

    override suspend fun latestRelease(): Outcome<AppRelease> = release

    override suspend fun download(asset: ReleaseAsset, onProgress: (Float?) -> Unit): Outcome<String> {
        downloads += asset
        return downloadResult
    }
}

class FakeSyncRepository : SyncRepository {
    val requests = ArrayList<Pair<Set<SyncTarget>, Boolean>>()
    var scheduled = 0
    var cancelled = 0

    override val status: StateFlow<SyncStatus> = MutableStateFlow(SyncStatus())

    override suspend fun sync(targets: Set<SyncTarget>, force: Boolean) = unused()

    override fun request(targets: Set<SyncTarget>, force: Boolean) {
        requests += targets to force
    }

    override fun requestSource(sourceId: Long) = unused()

    var launchSyncs = 0

    override fun requestLaunchSync() {
        launchSyncs++
    }

    override fun scheduleBackgroundSync() {
        scheduled++
    }

    override fun cancelBackgroundSync() {
        cancelled++
    }
}

class FakeRecordingScheduler : RecordingScheduler {
    val scheduled = ArrayList<Long>()
    val cancelled = ArrayList<Long>()
    val stopped = ArrayList<Long>()

    override fun schedule(recording: Recording) {
        scheduled += recording.id
    }

    override fun cancel(recordingId: Long) {
        cancelled += recordingId
    }

    override fun stop(recordingId: Long) {
        stopped += recordingId
    }
}

class FakeRecordingEngine(private val repository: FakeRecordingRepository) : RecordingEngine {
    var bytesToWrite = 0L
    var endsEarlyWith: RecordingError? = null
    var runsUntilCancelled = false
    var captures = 0
    var lastUntilMs = 0L
    var lastFileName = ""

    override suspend fun capture(
        recordingId: Long,
        fileName: String,
        stream: StreamSpec,
        untilMs: Long,
        onFile: suspend (path: String) -> Unit,
        onProgress: suspend (bytes: Long) -> Unit,
    ): RecordingError? {
        captures++
        lastUntilMs = untilMs
        lastFileName = fileName
        onFile("/recordings/$fileName.ts")
        repository.fileSizes[recordingId] = bytesToWrite
        onProgress(bytesToWrite)
        if (runsUntilCancelled) awaitCancellation()
        return endsEarlyWith
    }
}

class FakeChannelRepository(private val channels: List<Channel> = emptyList()) : ChannelRepository {
    var streamOutcome: (Channel) -> Outcome<StreamSpec> = { Outcome.Ok(StreamSpec("http://stream/${it.id}")) }
    var searchFails = false

    override fun observeCategories(sourceId: Long): Flow<List<ChannelCategory>> = unused()

    override fun observeChannels(sourceId: Long, group: ChannelGroup): Flow<List<Channel>> = unused()

    override suspend fun getChannels(sourceId: Long, group: ChannelGroup): List<Channel> = channels

    override suspend fun getChannel(channelId: String): Channel? = channels.firstOrNull { it.id == channelId }

    override suspend fun findByNumber(sourceId: Long, number: Int): Channel? =
        channels.firstOrNull { it.number == number }

    override suspend fun setFavorite(channelId: String, favorite: Boolean) = unused()

    override suspend fun search(sourceId: Long, query: String, limit: Int): List<Channel> {
        if (searchFails) error("database unavailable")
        return channels.filter { it.name.contains(query, ignoreCase = true) }.take(limit)
    }

    override suspend fun findByEpgKeys(sourceId: Long, epgKeys: Collection<String>): Map<String, Channel> =
        channels.filter { it.epgKey in epgKeys }.associateBy { it.epgKey!! }

    override suspend fun liveStream(channel: Channel): Outcome<StreamSpec> = streamOutcome(channel)

    override suspend fun catchupStream(channel: Channel, startMs: Long, endMs: Long): Outcome<StreamSpec> = unused()

    override suspend fun sync(sourceId: Long): Outcome<Int> = unused()
}

class FakeEpgRepository(private val programs: List<EpgProgram> = emptyList()) : EpgRepository {
    var refreshResult: Outcome<Int> = Outcome.Ok(0)
    var refreshedPrograms: List<EpgProgram> = emptyList()
    var refreshCalls = 0
    private var stored = programs

    override val revision: StateFlow<Long> = MutableStateFlow(0L)

    override suspend fun schedule(sourceId: Long, channelKey: String, fromMs: Long, toMs: Long): List<EpgProgram> =
        stored.filter { it.channelKey == channelKey && it.endMs > fromMs && it.startMs < toMs }.sortedBy { it.startMs }

    override suspend fun nowPlaying(
        sourceId: Long,
        channelKeys: Collection<String>,
        atMs: Long,
    ): Map<String, EpgProgram> = stored
        .filter { it.channelKey in channelKeys && it.startMs <= atMs && it.endMs > atMs }
        .associateBy { it.channelKey }

    override suspend fun nowAndNext(sourceId: Long, channelKey: String, atMs: Long): NowNext {
        val row = stored.filter { it.channelKey == channelKey }.sortedBy { it.startMs }
        return NowNext(
            now = row.firstOrNull { it.startMs <= atMs && it.endMs > atMs },
            next = row.firstOrNull { it.startMs > atMs },
        )
    }

    override suspend fun search(sourceId: Long, query: String, fromMs: Long, limit: Int): List<EpgProgram> =
        stored.filter { it.title.contains(query, ignoreCase = true) && it.endMs > fromMs }.take(limit)

    override suspend fun sync(sourceId: Long, onProgress: (Float?) -> Unit): Outcome<Int> = unused()

    override suspend fun refreshChannel(channel: Channel): Outcome<Int> {
        refreshCalls++
        if (refreshResult is Outcome.Ok) stored = stored + refreshedPrograms
        return refreshResult
    }

    override suspend fun prune(nowMs: Long): Int = unused()

    override suspend fun bounds(sourceId: Long): TimeWindow? =
        if (stored.isEmpty()) null else TimeWindow(stored.minOf { it.startMs }, stored.maxOf { it.endMs })

    override suspend fun clear() {
        stored = emptyList()
    }
}

class FakeSourceRepository(private val active: IptvSource?) : SourceRepository {
    override fun observeSources(): Flow<List<IptvSource>> = unused()

    override fun observeActiveSource(): Flow<IptvSource?> = unused()

    override suspend fun getActiveSource(): IptvSource? = active

    override suspend fun getSource(id: Long): IptvSource? = active?.takeIf { it.id == id }

    override suspend fun verify(draft: SourceDraft): Outcome<Unit> = unused()

    override suspend fun save(draft: SourceDraft, existingId: Long?): Long = unused()

    override suspend fun delete(id: Long) = unused()

    override suspend fun setActive(id: Long) = unused()

    companion object {
        fun withSource() = FakeSourceRepository(IptvSource(id = 1, name = "Test", type = SourceType.XTREAM))
    }
}

class FakeJellyfinRepository(private val library: List<MediaItem> = emptyList()) : JellyfinRepository {
    var ownedTmdbIds: Set<Int> = emptySet()
    var searchFails = false
    var detail: MediaItem? = null
    var similarTitles: List<SimilarItem> = emptyList()
    var resumable: List<MediaItem> = emptyList()

    override fun observeSession(): Flow<JellyfinSession?> = emptyFlow()

    override suspend fun currentSession(): JellyfinSession? = null

    override suspend fun connectWithPassword(
        serverUrl: String,
        username: String,
        password: String,
    ): Outcome<JellyfinSession> = unused()

    override suspend fun disconnect() = unused()

    override suspend fun syncLibrary(onProgress: (Float?) -> Unit): Outcome<Int> = unused()

    override suspend fun syncLibraryChanges(sinceMs: Long, onProgress: (Float?) -> Unit): Outcome<Int> = unused()

    override suspend fun cachedLibraryCount(): Int = unused()

    override fun observeLibrary(type: MediaType): Flow<List<MediaItem>> = unused()

    override fun observeRecentlyAdded(type: MediaType, limit: Int): Flow<List<MediaItem>> = unused()

    override fun observeContinueWatching(): Flow<List<MediaItem>> = unused()

    override suspend fun refreshContinueWatching(): Outcome<Unit> = unused()

    override suspend fun getItem(itemId: String): Outcome<MediaItem> =
        detail?.let { Outcome.Ok(it) } ?: Outcome.Err(AppError.NotFound)

    override suspend fun getResumableMovies(): Outcome<List<MediaItem>> = Outcome.Ok(resumable)

    override suspend fun getSeasons(seriesId: String): Outcome<List<Season>> = unused()

    override suspend fun getEpisodes(seriesId: String, seasonId: String): Outcome<List<MediaItem>> = unused()

    override suspend fun getNextEpisode(episode: MediaItem): MediaItem? = unused()

    override suspend fun getNextUpEpisodes(): Outcome<List<MediaItem>> = unused()

    override suspend fun setItemWatched(itemId: String, watched: Boolean): Outcome<Unit> = unused()

    override suspend fun getPlayback(
        itemId: String,
        startPositionMs: Long?,
        transcode: TranscodeReason?,
        quality: VideoQuality,
    ): Outcome<VodPlayback> = unused()

    override suspend fun getExternalStreamUrl(itemId: String): Outcome<String> = unused()

    override suspend fun getTrailer(itemId: String): Outcome<VodTrailer?> = unused()

    override suspend fun getCast(itemId: String): Outcome<List<CastMember>> = unused()

    override suspend fun getSimilar(itemId: String): Outcome<List<SimilarItem>> = Outcome.Ok(similarTitles)

    override suspend fun resolveTmdbId(itemId: String): Outcome<Int?> = unused()

    override suspend fun libraryIdForTmdb(type: DiscoverMediaType, tmdbId: Int): String? =
        if (tmdbId in ownedTmdbIds) "owned-$tmdbId" else null

    var libraryScans = 0

    override suspend fun requestLibraryScan(): Outcome<Unit> {
        libraryScans++
        return Outcome.Ok(Unit)
    }

    override suspend fun watchedTitles(limit: Int): Outcome<List<TitleRef>> = unused()

    override suspend fun getIntroSegment(itemId: String): IntroSegment? = unused()

    override suspend fun getRecapSegment(itemId: String): IntroSegment? = unused()

    override suspend fun reportStart(progress: PlaybackProgress) = unused()

    override suspend fun reportProgress(progress: PlaybackProgress) = unused()

    override suspend fun reportStopped(progress: PlaybackProgress) = unused()

    override suspend fun search(query: String, type: MediaType, limit: Int): List<MediaItem> {
        if (searchFails) error("server unreachable")
        return library.filter { it.type == type && it.name.contains(query, ignoreCase = true) }.take(limit)
    }
}

class FakeSeerrRepository : SeerrRepository {
    var recommendedTitles: Outcome<List<DiscoverItem>> = Outcome.Err(AppError.NotConfigured)
    var collection: Outcome<MovieCollection?> = Outcome.Ok(null)

    override suspend fun movieCollection(tmdbId: Int): Outcome<MovieCollection?> = collection
    var foundPersonId: Outcome<Int?> = Outcome.Ok(null)
    var personResult: Outcome<PersonDetail> = Outcome.Err(AppError.NotFound)
    val personRequests = mutableListOf<Int>()

    override fun observeSettings(): Flow<SeerrSettings?> = emptyFlow()

    override suspend fun save(settings: SeerrSettings) = unused()

    override suspend fun disconnect() = unused()

    override suspend fun testConnection(settings: SeerrSettings): Outcome<String?> = unused()

    override suspend fun trending(page: Int): Outcome<DiscoverPage> = unused()

    override suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage> = unused()

    override suspend fun myRequests(take: Int): Outcome<List<MyRequest>> = unused()

    override suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>> = unused()

    override suspend fun search(query: String, page: Int): Outcome<DiscoverPage> = unused()

    override suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem> = unused()

    override suspend fun recommendations(type: DiscoverMediaType, tmdbId: Int): Outcome<List<DiscoverItem>> = recommendedTitles

    override suspend fun person(personId: Int): Outcome<PersonDetail> {
        personRequests += personId
        return personResult
    }

    override suspend fun findPersonId(name: String): Outcome<Int?> = foundPersonId

    override suspend fun requestServers(type: DiscoverMediaType): Outcome<List<SeerrServer>> = unused()

    override suspend fun request(
        type: DiscoverMediaType,
        tmdbId: Int,
        seasons: List<Int>,
        options: SeerrRequestOptions,
    ): Outcome<SeerrCreatedRequest> = unused()

    override suspend fun approve(requestId: Int): Outcome<Unit> = unused()

    override suspend fun cancel(requestIds: List<Int>): Outcome<Unit> = unused()

    override suspend fun deleteMediaFile(mediaId: Int): Outcome<Unit> = unused()

    override suspend fun deleteMedia(mediaId: Int): Outcome<Unit> = unused()

    override suspend fun users(): Outcome<List<SeerrUser>> = unused()

    override fun observeUserId(): Flow<Int?> = emptyFlow()

    override suspend fun saveUserId(userId: Int?) = unused()

    override suspend fun removeFromArr(tmdbId: Int, isMovie: Boolean): Outcome<Unit> = unused()
}
