package com.meridian.domain.repository

import com.meridian.domain.logic.TimeWindow
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.StreamSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SourceRepository {
    fun observeSources(): Flow<List<IptvSource>>

    /** The source Live TV and the guide currently show. Null when no source exists. */
    fun observeActiveSource(): Flow<IptvSource?>

    suspend fun getActiveSource(): IptvSource?

    suspend fun getSource(id: Long): IptvSource?

    /** Contacts the provider to confirm the draft's address and credentials work. */
    suspend fun verify(draft: SourceDraft): Outcome<Unit>

    /** Inserts a new source, or updates [existingId]. Returns the source id. */
    suspend fun save(draft: SourceDraft, existingId: Long?): Long

    suspend fun delete(id: Long)

    suspend fun setActive(id: Long)
}

interface ChannelRepository {
    fun observeCategories(sourceId: Long): Flow<List<ChannelCategory>>

    fun observeChannels(sourceId: Long, group: ChannelGroup): Flow<List<Channel>>

    suspend fun getChannels(sourceId: Long, group: ChannelGroup): List<Channel>

    suspend fun getChannel(channelId: String): Channel?

    suspend fun findByNumber(sourceId: Long, number: Int): Channel?

    suspend fun setFavorite(channelId: String, favorite: Boolean)

    suspend fun search(sourceId: Long, query: String, limit: Int): List<Channel>

    /** The first channel, in provider order, carrying each of the given guide keys. */
    suspend fun findByEpgKeys(sourceId: Long, epgKeys: Collection<String>): Map<String, Channel>

    suspend fun liveStream(channel: Channel): Outcome<StreamSpec>

    /** Builds the archive stream for a past time range. Never refuses based on provider flags. */
    suspend fun catchupStream(channel: Channel, startMs: Long, endMs: Long): Outcome<StreamSpec>

    /** Downloads the source's categories and channels. Returns the channel count. */
    suspend fun sync(sourceId: Long): Outcome<Int>
}

interface EpgRepository {
    /** Changes whenever stored guide data changes, so views know to reload. */
    val revision: StateFlow<Long>

    /** Programs overlapping the range, ordered by start and free of overlaps. */
    suspend fun schedule(sourceId: Long, channelKey: String, fromMs: Long, toMs: Long): List<EpgProgram>

    /** The program airing at [atMs] for each requested channel key that has one. */
    suspend fun nowPlaying(sourceId: Long, channelKeys: Collection<String>, atMs: Long): Map<String, EpgProgram>

    suspend fun nowAndNext(sourceId: Long, channelKey: String, atMs: Long): NowNext

    suspend fun search(sourceId: Long, query: String, fromMs: Long, limit: Int): List<EpgProgram>

    /** Downloads the source's guide. Returns the number of programs stored. */
    suspend fun sync(sourceId: Long, onProgress: (Float?) -> Unit): Outcome<Int>

    /** Fetches a single channel's schedule on demand, for providers that offer it. */
    suspend fun refreshChannel(channel: Channel): Outcome<Int>

    /** Removes programs that ended before the retention cutoff for [nowMs]. */
    suspend fun prune(nowMs: Long): Int

    /** The earliest programme start and latest programme end stored for the source, if any. */
    suspend fun bounds(sourceId: Long): TimeWindow?

    /** Discards every stored programme, so the next sync rebuilds the guide from scratch. */
    suspend fun clear()
}
