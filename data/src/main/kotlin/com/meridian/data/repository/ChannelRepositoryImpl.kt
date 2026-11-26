package com.meridian.data.repository

import androidx.room.withTransaction
import com.meridian.data.common.AppException
import com.meridian.data.common.HttpDownloader
import com.meridian.data.common.likeContains
import com.meridian.data.common.outcomeOf
import com.meridian.data.db.CategoryEntity
import com.meridian.data.db.ChannelEntity
import com.meridian.data.db.ChannelRow
import com.meridian.data.db.FavoriteEntity
import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.SourceEntity
import com.meridian.data.remote.m3u.CatchupUrlBuilder
import com.meridian.data.remote.m3u.M3uItem
import com.meridian.data.remote.m3u.M3uParser
import com.meridian.data.remote.xtream.XtreamClient
import com.meridian.data.remote.xtream.XtreamStreamDto
import com.meridian.data.remote.xtream.XtreamUrls
import com.meridian.data.security.SecretCipher
import com.meridian.domain.model.AppError
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SourceType
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class ChannelRepositoryImpl @Inject constructor(
    private val database: MeridianDatabase,
    private val cipher: SecretCipher,
    private val xtream: XtreamClient,
    private val downloader: HttpDownloader,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
) : ChannelRepository {
    private val channelDao = database.channelDao()
    private val sourceDao = database.sourceDao()

    override fun observeCategories(sourceId: Long): Flow<List<ChannelCategory>> =
        channelDao.observeCategories(sourceId)
            .map { rows -> rows.filter { it.channelCount > 0 }.map { it.toDomain() } }
            .flowOn(dispatchers.default)

    override fun observeChannels(sourceId: Long, group: ChannelGroup): Flow<List<Channel>> = when (group) {
        ChannelGroup.All -> channelDao.observeAll(sourceId)
        ChannelGroup.Favorites -> channelDao.observeFavorites(sourceId)
        is ChannelGroup.Category -> channelDao.observeByCategory(sourceId, group.categoryId)
    }.map { rows -> rows.map(ChannelRow::toDomain) }.flowOn(dispatchers.default)

    override suspend fun getChannels(sourceId: Long, group: ChannelGroup): List<Channel> = when (group) {
        ChannelGroup.All -> channelDao.getAll(sourceId)
        ChannelGroup.Favorites -> channelDao.getFavorites(sourceId)
        is ChannelGroup.Category -> channelDao.getByCategory(sourceId, group.categoryId)
    }.map(ChannelRow::toDomain)

    override suspend fun getChannel(channelId: String): Channel? = channelDao.get(channelId)?.toDomain()

    override suspend fun findByNumber(sourceId: Long, number: Int): Channel? =
        channelDao.findByNumber(sourceId, number)?.toDomain()

    override suspend fun setFavorite(channelId: String, favorite: Boolean) {
        if (favorite) {
            val channel = channelDao.get(channelId) ?: return
            channelDao.insertFavorite(FavoriteEntity(channelId, channel.channel.sourceId, clock.now()))
        } else {
            channelDao.deleteFavorite(channelId)
        }
    }

    override suspend fun search(sourceId: Long, query: String, limit: Int): List<Channel> =
        channelDao.search(sourceId, likeContains(query.trim()), query.trim(), limit).map(ChannelRow::toDomain)

    override suspend fun findByEpgKeys(sourceId: Long, epgKeys: Collection<String>): Map<String, Channel> {
        val result = HashMap<String, Channel>()
        for (chunk in epgKeys.distinct().chunked(SQL_IN_CHUNK)) {
            for (row in channelDao.findByEpgKeys(sourceId, chunk)) {
                val key = row.channel.epgKey ?: continue
                result.getOrPut(key) { row.toDomain() }
            }
        }
        return result
    }

    override suspend fun liveStream(channel: Channel): Outcome<StreamSpec> {
        val streamId = channel.streamId
        if (streamId == null) {
            if (channel.streamUrl.isBlank()) return Outcome.Err(AppError.NotFound)
            return Outcome.Ok(StreamSpec(channel.streamUrl, headers = headersOf(channel)))
        }
        val source = sourceDao.get(channel.sourceId) ?: return Outcome.Err(AppError.NotConfigured)
        val account = source.account(cipher)
        return Outcome.Ok(
            StreamSpec(
                url = XtreamUrls.live(account, streamId, "ts"),
                fallbackUrls = listOf(XtreamUrls.live(account, streamId, "m3u8")),
                headers = headersOf(channel),
            ),
        )
    }

    override suspend fun catchupStream(channel: Channel, startMs: Long, endMs: Long): Outcome<StreamSpec> {
        val source = sourceDao.get(channel.sourceId) ?: return Outcome.Err(AppError.NotConfigured)
        val serverZone = XtreamUrls.zoneOrNull(source.serverTimeZone) ?: ZoneId.systemDefault()
        val streamId = channel.streamId
        val candidates = if (streamId != null) {
            XtreamUrls.timeshiftCandidates(source.account(cipher), streamId, startMs, endMs, serverZone)
        } else {
            CatchupUrlBuilder.build(channel.streamUrl, channel.catchup, startMs, endMs, clock.now(), serverZone)
        }
        if (candidates.isEmpty()) return Outcome.Err(AppError.NotFound)
        return Outcome.Ok(StreamSpec(candidates.first(), candidates.drop(1), headersOf(channel)))
    }

    override suspend fun sync(sourceId: Long): Outcome<Int> = withContext(dispatchers.io) {
        outcomeOf {
            val source = sourceDao.get(sourceId) ?: throw AppException(AppError.NotConfigured)
            val stamp = clock.now()
            val snapshot = when (source.sourceType()) {
                SourceType.XTREAM -> loadXtream(source, stamp)
                SourceType.M3U -> loadPlaylist(source, stamp)
            }
            // An empty answer is far more likely a provider hiccup than a real empty lineup,
            // so the channels already stored are kept rather than wiped.
            if (snapshot.channels.isEmpty()) throw AppException(AppError.InvalidResponse)

            database.withTransaction {
                channelDao.insertCategories(snapshot.categories)
                channelDao.deleteStaleCategories(sourceId, stamp)
                snapshot.channels.chunked(INSERT_CHUNK).forEach { channelDao.insertChannels(it) }
                channelDao.deleteStaleChannels(sourceId, stamp)
                sourceDao.markChannelsSynced(
                    id = sourceId,
                    count = snapshot.channels.size,
                    atMs = stamp,
                    timeZone = snapshot.serverTimeZone,
                    detectedEpgUrl = snapshot.detectedEpgUrl,
                )
            }
            snapshot.channels.size
        }
    }

    private class Snapshot(
        val categories: List<CategoryEntity>,
        val channels: List<ChannelEntity>,
        val serverTimeZone: String?,
        val detectedEpgUrl: String,
    )

    private suspend fun loadXtream(source: SourceEntity, stamp: Long): Snapshot {
        val account = source.account(cipher)
        val server = xtream.authenticate(account)
        val categories = xtream.liveCategories(account).mapIndexed { index, category ->
            CategoryEntity(xtreamCategoryId(source.id, category.id), source.id, category.name, index, stamp)
        }
        val knownCategories = categories.mapTo(HashSet()) { it.id }
        val matches = channelDao.epgMatches(source.id).associate { it.id to it.epgMatchId }

        val seen = HashSet<Long>()
        val channels = xtream.liveStreams(account) { streams ->
            streams.mapIndexedNotNull { index, dto -> xtreamChannel(source.id, index, dto, knownCategories, matches, stamp) }
                .filter { seen.add(it.streamId!!) }
                .toList()
        }
        return Snapshot(categories, channels, server.timeZone, detectedEpgUrl = "")
    }

    private fun xtreamChannel(
        sourceId: Long,
        index: Int,
        dto: XtreamStreamDto,
        knownCategories: Set<String>,
        matches: Map<String, String>,
        stamp: Long,
    ): ChannelEntity? {
        val streamId = dto.streamId ?: return null
        val id = "$sourceId:x:$streamId"
        val declared = dto.epgChannelId?.trim()?.takeIf { it.isNotEmpty() }
        val matched = if (declared == null) matches[id] else null
        return ChannelEntity(
            id = id,
            sourceId = sourceId,
            number = dto.num?.takeIf { it > 0 } ?: (index + 1),
            name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "#$streamId",
            logoUrl = dto.streamIcon?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) },
            categoryId = dto.categoryId?.let { xtreamCategoryId(sourceId, it) }?.takeIf { it in knownCategories },
            epgChannelId = declared,
            epgMatchId = matched,
            epgKey = normalizeEpgKey(declared ?: matched),
            streamId = streamId,
            streamUrl = "",
            archiveDays = if (dto.tvArchive == 1) dto.tvArchiveDuration ?: 0 else 0,
            catchupType = null,
            catchupSource = null,
            catchupDays = 0,
            userAgent = null,
            referrer = null,
            position = index,
            syncStamp = stamp,
        )
    }

    private suspend fun loadPlaylist(source: SourceEntity, stamp: Long): Snapshot {
        val entries = ArrayList<M3uItem.Entry>()
        var detectedEpgUrl = ""
        downloader.open(source.playlistUrl) { response ->
            response.body.charStream().buffered().use { reader ->
                for (item in M3uParser.parse(reader)) {
                    when (item) {
                        is M3uItem.Header -> detectedEpgUrl = item.epgUrl.orEmpty()
                        is M3uItem.Entry -> entries += item
                    }
                }
            }
        }

        val categories = LinkedHashMap<String, CategoryEntity>()
        val idCounts = HashMap<String, Int>()
        val matches = channelDao.epgMatches(source.id).associate { it.id to it.epgMatchId }
        val channels = entries.mapIndexed { index, entry ->
            val categoryId = entry.group?.let { group ->
                val key = "${source.id}:g:${stableHash(group.lowercase())}"
                categories.getOrPut(key) { CategoryEntity(key, source.id, group, categories.size, stamp) }
                key
            }
            // Identity comes from what a playlist keeps stable (guide id and name), not from the
            // stream URL, which often carries a token that changes on every download.
            val base = "${source.id}:m:${stableHash("${entry.tvgId.orEmpty()}|${entry.name}")}"
            val occurrence = (idCounts[base] ?: 0) + 1
            idCounts[base] = occurrence
            val id = if (occurrence == 1) base else "$base#$occurrence"
            val matched = if (entry.tvgId == null) matches[id] else null
            ChannelEntity(
                id = id,
                sourceId = source.id,
                number = entry.number?.takeIf { it > 0 } ?: (index + 1),
                name = entry.name,
                logoUrl = entry.logoUrl?.takeIf { it.startsWith("http", ignoreCase = true) },
                categoryId = categoryId,
                epgChannelId = entry.tvgId,
                epgMatchId = matched,
                epgKey = normalizeEpgKey(entry.tvgId ?: matched),
                streamId = null,
                streamUrl = entry.url,
                archiveDays = entry.catchup?.days ?: 0,
                catchupType = entry.catchup?.type,
                catchupSource = entry.catchup?.source,
                catchupDays = entry.catchup?.days ?: 0,
                userAgent = entry.userAgent,
                referrer = entry.referrer,
                position = index,
                syncStamp = stamp,
            )
        }
        return Snapshot(categories.values.toList(), channels, playlistServerZone(entries), detectedEpgUrl)
    }

    /**
     * Playlists exported by Xtream panels carry the account in every stream URL. Asking the panel
     * for its time zone lets archive URLs be built correctly for those channels too.
     */
    private suspend fun playlistServerZone(entries: List<M3uItem.Entry>): String? {
        val account = entries.firstNotNullOfOrNull { XtreamUrls.parseStreamUrl(it.url) }?.account ?: return null
        return try {
            xtream.authenticate(account).timeZone
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun headersOf(channel: Channel): Map<String, String> = buildMap {
        channel.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        channel.referrer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
    }

    private fun xtreamCategoryId(sourceId: Long, remoteId: String) = "$sourceId:c:$remoteId"

    private companion object {
        const val INSERT_CHUNK = 500
        const val SQL_IN_CHUNK = 400
    }
}
