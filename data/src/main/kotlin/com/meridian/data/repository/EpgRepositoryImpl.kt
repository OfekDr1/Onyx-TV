package com.meridian.data.repository

import android.util.Xml
import androidx.room.withTransaction
import com.meridian.data.common.AppException
import com.meridian.data.common.CountingInputStream
import com.meridian.data.common.HttpDownloader
import com.meridian.data.common.likeContains
import com.meridian.data.common.outcomeOf
import com.meridian.data.db.EpgProgramEntity
import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.SourceEntity
import com.meridian.data.di.ApplicationScope
import com.meridian.data.remote.epg.XmlTvEvent
import com.meridian.data.remote.epg.XmlTvParser
import com.meridian.data.remote.xtream.XtreamClient
import com.meridian.data.remote.xtream.XtreamUrls
import com.meridian.data.security.SecretCipher
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.logic.EpgTimeline
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.TimeWindow
import com.meridian.domain.model.AppError
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SourceType
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Singleton
class EpgRepositoryImpl @Inject constructor(
    private val database: MeridianDatabase,
    private val cipher: SecretCipher,
    private val xtream: XtreamClient,
    private val downloader: HttpDownloader,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
    private val preferences: AppPreferences,
    @ApplicationScope scope: CoroutineScope,
) : EpgRepository {
    private val epgDao = database.epgDao()
    private val channelDao = database.channelDao()
    private val sourceDao = database.sourceDao()

    private val _revision = MutableStateFlow(0L)
    override val revision: StateFlow<Long> = _revision.asStateFlow()

    /** When each channel was last fetched on demand, so scrolling the guide cannot spam a panel. */
    private val channelRefreshes = ConcurrentHashMap<String, Long>()
    private val channelRefreshLimit = Semaphore(MAX_PARALLEL_CHANNEL_REFRESHES)

    init {
        // Every stored time is shown shifted by the offset, so changing it invalidates what views hold.
        scope.launch {
            preferences.settings.map { it.epgOffsetMinutes }.distinctUntilChanged().drop(1).collect {
                _revision.update { it + 1 }
            }
        }
    }

    /**
     * The viewer's guide time offset. Rows are stored exactly as the provider sent them; the
     * offset is added on the way out and subtracted from every instant used to query.
     */
    private suspend fun offsetMs(): Long = preferences.current().epgOffsetMs

    private fun EpgProgram.shifted(offsetMs: Long): EpgProgram =
        if (offsetMs == 0L) this else copy(startMs = startMs + offsetMs, endMs = endMs + offsetMs)

    override suspend fun schedule(sourceId: Long, channelKey: String, fromMs: Long, toMs: Long): List<EpgProgram> {
        val offset = offsetMs()
        val rows = epgDao.between(sourceId, channelKey, fromMs - offset, toMs - offset)
        return EpgTimeline.normalize(rows.map { it.toDomain().shifted(offset) })
    }

    override suspend fun nowPlaying(
        sourceId: Long,
        channelKeys: Collection<String>,
        atMs: Long,
    ): Map<String, EpgProgram> {
        val offset = offsetMs()
        val storedAt = atMs - offset
        val result = HashMap<String, EpgProgramEntity>()
        for (chunk in channelKeys.distinct().chunked(SQL_IN_CHUNK)) {
            for (row in epgDao.airingAt(sourceId, chunk, storedAt, storedAt - MAX_PROGRAM_SPAN_MS)) {
                val current = result[row.channelKey]
                // Where stored programs overlap, the one that started most recently is airing.
                if (current == null || row.startMs > current.startMs) result[row.channelKey] = row
            }
        }
        return result.mapValues { it.value.toDomain().shifted(offset) }
    }

    override suspend fun nowAndNext(sourceId: Long, channelKey: String, atMs: Long): NowNext {
        val offset = offsetMs()
        val upcoming = EpgTimeline.normalize(
            epgDao.upcoming(sourceId, channelKey, atMs - offset, 6).map { it.toDomain().shifted(offset) },
        )
        return NowNext(
            now = upcoming.firstOrNull { it.startMs <= atMs && it.endMs > atMs },
            next = upcoming.firstOrNull { it.startMs > atMs },
        )
    }

    override suspend fun search(sourceId: Long, query: String, fromMs: Long, limit: Int): List<EpgProgram> {
        val offset = offsetMs()
        return epgDao.search(sourceId, likeContains(query.trim()), fromMs - offset, limit)
            .map { it.toDomain().shifted(offset) }
    }

    override suspend fun bounds(sourceId: Long): TimeWindow? {
        val stored = epgDao.bounds(sourceId)
        val offset = offsetMs()
        return TimeWindow(
            startMs = (stored.earliestStartMs ?: return null) + offset,
            endMs = (stored.latestEndMs ?: return null) + offset,
        )
    }

    override suspend fun clear() {
        database.withTransaction {
            epgDao.deleteAll()
            sourceDao.resetEpgSynced()
        }
        channelRefreshes.clear()
        _revision.update { it + 1 }
    }

    override suspend fun sync(sourceId: Long, onProgress: (Float?) -> Unit): Outcome<Int> =
        withContext(dispatchers.io) {
            outcomeOf {
                val source = sourceDao.get(sourceId) ?: throw AppException(AppError.NotConfigured)
                val url = guideUrl(source)
                val stored = if (url.isEmpty()) 0 else importGuide(source, url, onProgress)
                sourceDao.markEpgSynced(sourceId, clock.now())
                epgDao.deleteEndedBefore(EpgWindow.retentionCutoff(clock.now()))
                _revision.update { it + 1 }
                stored
            }
        }

    private fun guideUrl(source: SourceEntity): String = when (source.sourceType()) {
        SourceType.XTREAM -> source.epgUrl.ifBlank { XtreamUrls.xmltv(source.account(cipher)) }
        SourceType.M3U -> source.epgUrl.ifBlank { source.detectedEpgUrl }
    }

    /**
     * Streams an XMLTV document into the database.
     *
     * Rows are merged rather than replaced: programs already stored that the feed no longer
     * mentions (typically everything before "now") stay, which is what builds up the past half
     * of the guide window. Only rows the feed supersedes are removed.
     */
    private suspend fun importGuide(source: SourceEntity, url: String, onProgress: (Float?) -> Unit): Int {
        val refs = channelDao.epgRefs(source.id)
        val wanted = refs.mapNotNullTo(HashSet()) { normalizeEpgKey(it.epgChannelId) }
        // Channels the provider left without a guide id can still be matched by display name.
        val unmapped = HashMap<String, MutableList<String>>()
        for (ref in refs) {
            if (normalizeEpgKey(ref.epgChannelId) != null) continue
            val name = normalizeChannelName(ref.name)
            if (name.isNotEmpty()) unmapped.getOrPut(name) { ArrayList(1) } += ref.id
        }

        val now = clock.now()
        val keepFrom = EpgWindow.retentionCutoff(now)
        val keepUntil = EpgWindow.storageHorizon(now)
        val generation = now
        val firstStart = HashMap<String, Long>()
        val nameMatches = HashMap<String, String>()
        val batch = ArrayList<EpgProgramEntity>(BATCH_SIZE)
        var stored = 0

        downloader.open(url) { response ->
            val total = response.body.contentLength()
            var lastReported = -1
            val counted = CountingInputStream(response.body.byteStream()) { read ->
                if (total > 0) {
                    val percent = (read * 100 / total).toInt().coerceIn(0, 100)
                    if (percent != lastReported) {
                        lastReported = percent
                        onProgress(percent / 100f)
                    }
                }
            }
            if (total <= 0) onProgress(null)

            val parser = XmlTvParser { Xml.newPullParser() }
            val context = currentCoroutineContext()
            for (event in parser.parse(counted) { it.lowercase() in wanted }) {
                when (event) {
                    is XmlTvEvent.Channel -> {
                        val key = event.id.lowercase()
                        if (key in wanted) continue
                        for (displayName in event.displayNames) {
                            val channelIds = unmapped[normalizeChannelName(displayName)] ?: continue
                            wanted += key
                            channelIds.forEach { nameMatches[it] = key }
                        }
                    }

                    is XmlTvEvent.Programme -> {
                        if (event.endMs <= keepFrom || event.startMs >= keepUntil) continue
                        val key = event.channelId.lowercase()
                        val known = firstStart[key]
                        if (known == null || event.startMs < known) firstStart[key] = event.startMs
                        batch += EpgProgramEntity(
                            sourceId = source.id,
                            channelKey = key,
                            startMs = event.startMs,
                            endMs = event.endMs,
                            title = event.title.take(MAX_TITLE),
                            description = event.description?.take(MAX_DESCRIPTION),
                            generation = generation,
                        )
                        if (batch.size >= BATCH_SIZE) {
                            context.ensureActive()
                            epgDao.insertAll(batch)
                            stored += batch.size
                            batch.clear()
                        }
                    }
                }
            }
        }
        if (batch.isNotEmpty()) {
            epgDao.insertAll(batch)
            stored += batch.size
        }

        database.withTransaction {
            for ((key, fromMs) in firstStart) epgDao.deleteSuperseded(source.id, key, fromMs, generation)
            for ((channelId, key) in nameMatches) channelDao.setEpgMatch(channelId, key)
        }
        return stored
    }

    override suspend fun refreshChannel(channel: Channel): Outcome<Int> = withContext(dispatchers.io) {
        val key = channel.epgKey
        val streamId = channel.streamId
        if (key == null || streamId == null) return@withContext Outcome.Ok(0)

        val now = clock.now()
        val last = channelRefreshes[channel.id]
        if (last != null && now - last < CHANNEL_REFRESH_INTERVAL_MS) return@withContext Outcome.Ok(0)
        channelRefreshes[channel.id] = now

        outcomeOf {
            val source = sourceDao.get(channel.sourceId) ?: throw AppException(AppError.NotConfigured)
            if (source.sourceType() != SourceType.XTREAM) return@outcomeOf 0
            val zone = XtreamUrls.zoneOrNull(source.serverTimeZone) ?: ZoneId.systemDefault()
            val listings = channelRefreshLimit.withPermit {
                xtream.epgTable(source.account(cipher), streamId, zone)
            }
            val keepFrom = EpgWindow.retentionCutoff(now)
            val keepUntil = EpgWindow.storageHorizon(now)
            val rows = listings
                .filter { it.endMs > keepFrom && it.startMs < keepUntil }
                .map {
                    EpgProgramEntity(
                        sourceId = channel.sourceId,
                        channelKey = key,
                        startMs = it.startMs,
                        endMs = it.endMs,
                        title = it.title.take(MAX_TITLE),
                        description = it.description?.take(MAX_DESCRIPTION),
                        generation = now,
                    )
                }
            if (rows.isNotEmpty()) {
                database.withTransaction {
                    epgDao.insertAll(rows)
                    epgDao.deleteSuperseded(channel.sourceId, key, rows.minOf { it.startMs }, now)
                }
            }
            rows.size
        }
    }

    override suspend fun prune(nowMs: Long): Int {
        val removed = epgDao.deleteEndedBefore(EpgWindow.retentionCutoff(nowMs))
        if (removed > 0) _revision.update { it + 1 }
        return removed
    }

    private companion object {
        const val BATCH_SIZE = 1_000
        const val SQL_IN_CHUNK = 400
        const val MAX_TITLE = 200
        const val MAX_DESCRIPTION = 800
        const val MAX_PROGRAM_SPAN_MS = 24L * 60L * 60L * 1000L
        const val CHANNEL_REFRESH_INTERVAL_MS = 30L * 60L * 1000L
        const val MAX_PARALLEL_CHANNEL_REFRESHES = 2
    }
}
