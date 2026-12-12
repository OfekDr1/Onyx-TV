package com.meridian.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.meridian.data.di.ApplicationScope
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SyncState
import com.meridian.domain.model.SyncStatus
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.repository.SyncRepository
import com.meridian.domain.usecase.ApplySeriesRecordingRulesUseCase
import com.meridian.domain.util.WallClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How a library sync pulls data: only what changed since the last one, or the whole library. */
enum class LibraryMode { FULL, CHANGES }

/** How old each kind of data may be before a non-forced sync refreshes it. */
object SyncPolicy {
    const val CHANNELS_MAX_AGE_MS = 12L * 60L * 60L * 1000L
    const val EPG_MAX_AGE_MS = 3L * 60L * 60L * 1000L
    const val LIBRARY_MAX_AGE_MS = 10L * 60L * 1000L

    fun isStale(lastSyncMs: Long, nowMs: Long, maxAgeMs: Long): Boolean =
        lastSyncMs <= 0L || nowMs - lastSyncMs >= maxAgeMs || lastSyncMs > nowMs

    /**
     * A library only needs what changed since its last sync when the cache holds items and that sync time is a real
     * past instant. An empty cache, a missing or zero sync time, or one ahead of the clock downloads everything.
     */
    fun libraryMode(lastSyncMs: Long, cachedItems: Int, nowMs: Long): LibraryMode =
        if (cachedItems > 0 && lastSyncMs in 1L..nowMs) LibraryMode.CHANGES else LibraryMode.FULL
}

@Singleton
class SyncCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sources: SourceRepository,
    private val channels: ChannelRepository,
    private val epg: EpgRepository,
    private val jellyfin: JellyfinRepository,
    private val preferences: AppPreferences,
    private val clock: WallClock,
    private val applySeriesRules: ApplySeriesRecordingRulesUseCase,
    @ApplicationScope private val scope: CoroutineScope,
) : SyncRepository {
    private val _status = MutableStateFlow(SyncStatus())
    override val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val iptvLock = Mutex()
    private val libraryLock = Mutex()

    override suspend fun sync(targets: Set<SyncTarget>, force: Boolean): Unit = coroutineScope {
        val iptvTargets = targets - SyncTarget.LIBRARY
        val iptv = if (iptvTargets.isNotEmpty()) {
            async { syncIptv(sources.getActiveSource()?.id, iptvTargets, force) }
        } else {
            null
        }
        val library = if (SyncTarget.LIBRARY in targets) async { syncLibrary(force) } else null
        iptv?.await()
        library?.await()
    }

    override fun request(targets: Set<SyncTarget>, force: Boolean) {
        scope.launch { sync(targets, force) }
    }

    override fun requestSource(sourceId: Long) {
        scope.launch { syncIptv(sourceId, setOf(SyncTarget.CHANNELS, SyncTarget.EPG), force = true) }
    }

    override fun requestLaunchSync() {
        // Separate launches: the channel list and the guide share one lock, and the library has its own.
        scope.launch {
            syncIptv(sources.getActiveSource()?.id, setOf(SyncTarget.CHANNELS, SyncTarget.EPG), force = true)
        }
        scope.launch { launchLibrarySync() }
    }

    override fun scheduleBackgroundSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val workManager = WorkManager.getInstance(context)
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_HOURS, TimeUnit.HOURS).setConstraints(constraints).build(),
        )
    }

    override fun cancelBackgroundSync() {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(STARTUP_WORK)
        workManager.cancelUniqueWork(PERIODIC_WORK)
    }

    private suspend fun syncIptv(
        sourceId: Long?,
        targets: Set<SyncTarget>,
        force: Boolean,
        forceChannels: Boolean = force,
    ) = iptvLock.withLock {
        var source = sourceId?.let { sources.getSource(it) } ?: return@withLock
        val now = clock.now()

        if (SyncTarget.CHANNELS in targets &&
            (forceChannels || SyncPolicy.isStale(source.lastChannelSyncMs, now, SyncPolicy.CHANNELS_MAX_AGE_MS))
        ) {
            set(SyncTarget.CHANNELS, SyncState.Running())
            set(SyncTarget.CHANNELS, channels.sync(source.id).toState())
            source = sources.getSource(source.id) ?: return@withLock
        }

        // The guide is matched against stored channels, so it is pointless before a first lineup.
        val guideDue = SyncTarget.EPG in targets && source.lastChannelSyncMs > 0 &&
            (force || SyncPolicy.isStale(source.lastEpgSyncMs, now, SyncPolicy.EPG_MAX_AGE_MS))
        if (guideDue) {
            set(SyncTarget.EPG, SyncState.Running())
            val result = epg.sync(source.id) { progress -> set(SyncTarget.EPG, SyncState.Running(progress)) }
            set(SyncTarget.EPG, result.toState())
            if (result is Outcome.Ok) scheduleSeriesRecordings(source.id)
        } else {
            epg.prune(now)
        }
    }

    /** Schedules the airings the series rules ask for. A failure here leaves the guide sync as it was, and is retried next time. */
    private suspend fun scheduleSeriesRecordings(sourceId: Long) {
        try {
            applySeriesRules(sourceId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next guide sync tries again.
        }
    }

    /** Every launch pulls the library: only what changed when the cache already holds one, otherwise all of it. */
    private suspend fun launchLibrarySync() = libraryLock.withLock {
        if (jellyfin.currentSession() == null) return@withLock
        pullLibrary(since = preferences.librarySyncedAt(), now = clock.now(), fullRescan = false)
    }

    private suspend fun syncLibrary(force: Boolean) = libraryLock.withLock {
        if (jellyfin.currentSession() == null) return@withLock
        val now = clock.now()
        val since = preferences.librarySyncedAt()
        if (!force && !SyncPolicy.isStale(since, now, SyncPolicy.LIBRARY_MAX_AGE_MS)) {
            jellyfin.refreshContinueWatching()
            return@withLock
        }
        pullLibrary(since, now, fullRescan = force)
    }

    /**
     * Brings the cached library up to date. An explicit rescan, or a cache that cannot be pulled as changes, downloads
     * the whole library after asking the server to rescan. Continue Watching is refreshed afterwards even when the pull
     * fails, so the shelf never stays on an old copy.
     */
    private suspend fun pullLibrary(since: Long, now: Long, fullRescan: Boolean) {
        val mode = if (fullRescan) LibraryMode.FULL else SyncPolicy.libraryMode(since, jellyfin.cachedLibraryCount(), now)
        if (mode == LibraryMode.CHANGES) {
            runLibrary { onProgress -> jellyfin.syncLibraryChanges(since, onProgress) }
        } else {
            // Asking the server to rescan is best effort: it needs admin rights, and the download below runs either way.
            jellyfin.requestLibraryScan()
            runLibrary { onProgress -> jellyfin.syncLibrary(onProgress) }
        }
        jellyfin.refreshContinueWatching()
    }

    private suspend fun runLibrary(download: suspend ((Float?) -> Unit) -> Outcome<Int>) {
        set(SyncTarget.LIBRARY, SyncState.Running())
        set(SyncTarget.LIBRARY, download { progress -> set(SyncTarget.LIBRARY, SyncState.Running(progress)) }.toState())
    }

    private fun set(target: SyncTarget, state: SyncState) {
        _status.update { it.with(target, state) }
    }

    private fun Outcome<Int>.toState(): SyncState = when (this) {
        is Outcome.Ok -> SyncState.Done(clock.now(), value)
        is Outcome.Err -> SyncState.Failed(clock.now(), error)
    }

    private companion object {
        /** Startup sync used to be queued under this name. It is still cancelled so an old queued job cannot run. */
        const val STARTUP_WORK = "meridian-startup-sync"
        const val PERIODIC_WORK = "meridian-periodic-sync"
        const val PERIODIC_HOURS = 6L
    }
}

/** Runs the same age-based sync the app performs on startup, when WorkManager decides it is due. */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: SyncRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        sync.sync(SyncTarget.entries.toSet(), force = false)
        // Failures are surfaced through the sync status and retried on the next run; asking
        // WorkManager to retry would only hammer a provider that is already struggling.
        return Result.success()
    }
}
