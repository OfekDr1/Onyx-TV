package com.meridian.domain.usecase

import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.SearchRanking
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.Channel
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.ProgramHit
import com.meridian.domain.model.SearchResults
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.model.SyncStatus
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.repository.SyncRepository
import com.meridian.domain.util.WallClock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class ResolveLiveStreamUseCase @Inject constructor(private val channels: ChannelRepository) {
    suspend operator fun invoke(channel: Channel): Outcome<StreamSpec> = channels.liveStream(channel)
}

class ResolveCatchupStreamUseCase @Inject constructor(private val channels: ChannelRepository) {
    suspend operator fun invoke(channel: Channel, startMs: Long, endMs: Long): Outcome<StreamSpec> =
        channels.catchupStream(channel, startMs, endMs)
}

/** One query against live channels, guide programs, movies and series at the same time. */
class SearchEverythingUseCase @Inject constructor(
    private val sources: SourceRepository,
    private val channels: ChannelRepository,
    private val epg: EpgRepository,
    private val jellyfin: JellyfinRepository,
    private val clock: WallClock,
) {
    suspend operator fun invoke(rawQuery: String): SearchResults = coroutineScope {
        val query = rawQuery.trim()
        if (query.length < MIN_QUERY_LENGTH) return@coroutineScope SearchResults(query)

        val source = sources.getActiveSource()
        val channelHits = async {
            if (source == null) emptyList() else safely { channels.search(source.id, query, CHANNEL_LIMIT) }
        }
        val programHits = async {
            if (source == null) emptyList() else safely { searchPrograms(source.id, query) }
        }
        val movieHits = async { safely { jellyfin.search(query, MediaType.MOVIE, VOD_LIMIT) } }
        val seriesHits = async { safely { jellyfin.search(query, MediaType.SERIES, VOD_LIMIT) } }

        SearchResults(
            query = query,
            channels = channelHits.await(),
            programs = programHits.await(),
            movies = movieHits.await(),
            series = seriesHits.await(),
        )
    }

    private suspend fun searchPrograms(sourceId: Long, query: String): List<ProgramHit> {
        val now = clock.now()
        val programs = epg.search(sourceId, query, EpgWindow.retentionCutoff(now), PROGRAM_LIMIT)
        if (programs.isEmpty()) return emptyList()
        val byKey = channels.findByEpgKeys(sourceId, programs.mapTo(HashSet()) { it.channelKey })
        val hits = programs.mapNotNull { program ->
            byKey[program.channelKey]?.let { ProgramHit(program, it) }
        }
        return SearchRanking.orderPrograms(hits, now)
    }

    /** One failing backend must not blank out the results from the others. */
    private inline fun <T> safely(block: () -> List<T>): List<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        const val MIN_QUERY_LENGTH = 2
        private const val CHANNEL_LIMIT = 40
        private const val PROGRAM_LIMIT = 60
        private const val VOD_LIMIT = 40
    }
}

class ObserveSyncStatusUseCase @Inject constructor(private val sync: SyncRepository) {
    operator fun invoke(): StateFlow<SyncStatus> = sync.status
}

class RequestSyncUseCase @Inject constructor(private val sync: SyncRepository) {
    operator fun invoke(targets: Set<SyncTarget> = SyncTarget.entries.toSet(), force: Boolean = true) =
        sync.request(targets, force)
}

class SyncSourceUseCase @Inject constructor(private val sync: SyncRepository) {
    operator fun invoke(sourceId: Long) = sync.requestSource(sourceId)
}

/**
 * Applies the "auto-sync on launch" preference. When it is on, every launch runs the channel, guide and library
 * syncs in the background, and the periodic refresh stays registered. When it is off, both are removed.
 */
class StartBackgroundSyncUseCase @Inject constructor(
    private val sync: SyncRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke() {
        if (settings.current().autoSyncOnLaunch) {
            sync.scheduleBackgroundSync()
            sync.requestLaunchSync()
        } else {
            sync.cancelBackgroundSync()
        }
    }
}

class ObserveSettingsUseCase @Inject constructor(private val settings: SettingsRepository) {
    operator fun invoke(): Flow<AppSettings> = settings.settings
}

class UpdateSettingsUseCase @Inject constructor(private val settings: SettingsRepository) {
    suspend operator fun invoke(transform: (AppSettings) -> AppSettings) = settings.update(transform)
}

/** Throws away the stored guide and downloads it again. */
class ReloadEpgUseCase @Inject constructor(
    private val epg: EpgRepository,
    private val sync: SyncRepository,
) {
    suspend operator fun invoke() {
        epg.clear()
        sync.request(setOf(SyncTarget.EPG), force = true)
    }
}
