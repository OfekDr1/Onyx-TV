package com.meridian.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY createdAtMs, id")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources ORDER BY createdAtMs, id")
    suspend fun getAll(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun get(id: Long): SourceEntity?

    @Insert
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        "UPDATE sources SET channelCount = :count, lastChannelSyncMs = :atMs, " +
            "serverTimeZone = COALESCE(:timeZone, serverTimeZone), detectedEpgUrl = :detectedEpgUrl WHERE id = :id",
    )
    suspend fun markChannelsSynced(id: Long, count: Int, atMs: Long, timeZone: String?, detectedEpgUrl: String)

    @Query("UPDATE sources SET lastEpgSyncMs = :atMs WHERE id = :id")
    suspend fun markEpgSynced(id: Long, atMs: Long)

    @Query("UPDATE sources SET lastEpgSyncMs = 0")
    suspend fun resetEpgSynced()
}

@Dao
interface ChannelDao {
    @Query(
        "SELECT cat.*, (SELECT COUNT(*) FROM channels ch WHERE ch.sourceId = cat.sourceId " +
            "AND ch.categoryId = cat.id) AS channelCount " +
            "FROM categories cat WHERE cat.sourceId = :sourceId ORDER BY cat.position",
    )
    fun observeCategories(sourceId: Long): Flow<List<CategoryRow>>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId ORDER BY c.position",
    )
    fun observeAll(sourceId: Long): Flow<List<ChannelRow>>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId AND c.categoryId = :categoryId ORDER BY c.position",
    )
    fun observeByCategory(sourceId: Long, categoryId: String): Flow<List<ChannelRow>>

    @Query(
        "SELECT c.*, 1 AS isFavorite FROM channels c " +
            "INNER JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId ORDER BY c.position",
    )
    fun observeFavorites(sourceId: Long): Flow<List<ChannelRow>>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId ORDER BY c.position",
    )
    suspend fun getAll(sourceId: Long): List<ChannelRow>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId AND c.categoryId = :categoryId ORDER BY c.position",
    )
    suspend fun getByCategory(sourceId: Long, categoryId: String): List<ChannelRow>

    @Query(
        "SELECT c.*, 1 AS isFavorite FROM channels c " +
            "INNER JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId ORDER BY c.position",
    )
    suspend fun getFavorites(sourceId: Long): List<ChannelRow>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id WHERE c.id = :channelId",
    )
    suspend fun get(channelId: String): ChannelRow?

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId AND c.number = :number ORDER BY c.position LIMIT 1",
    )
    suspend fun findByNumber(sourceId: Long, number: Int): ChannelRow?

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId AND (c.name LIKE :pattern ESCAPE '\\' OR CAST(c.number AS TEXT) = :exactNumber) " +
            "ORDER BY c.position LIMIT :limit",
    )
    suspend fun search(sourceId: Long, pattern: String, exactNumber: String, limit: Int): List<ChannelRow>

    @Query(
        "SELECT c.*, (f.channelId IS NOT NULL) AS isFavorite FROM channels c " +
            "LEFT JOIN favorites f ON f.channelId = c.id " +
            "WHERE c.sourceId = :sourceId AND c.epgKey IN (:epgKeys) ORDER BY c.position",
    )
    suspend fun findByEpgKeys(sourceId: Long, epgKeys: List<String>): List<ChannelRow>

    @Query("SELECT id, name, epgChannelId FROM channels WHERE sourceId = :sourceId")
    suspend fun epgRefs(sourceId: Long): List<ChannelEpgRef>

    @Query("SELECT id, epgMatchId FROM channels WHERE sourceId = :sourceId AND epgMatchId IS NOT NULL")
    suspend fun epgMatches(sourceId: Long): List<EpgMatch>

    @Query("UPDATE channels SET epgMatchId = :epgKey, epgKey = :epgKey WHERE id = :channelId")
    suspend fun setEpgMatch(channelId: String, epgKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntity>)

    @Query("DELETE FROM categories WHERE sourceId = :sourceId AND syncStamp != :syncStamp")
    suspend fun deleteStaleCategories(sourceId: Long, syncStamp: Long)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId AND syncStamp != :syncStamp")
    suspend fun deleteStaleChannels(sourceId: Long, syncStamp: Long)

    @Query("DELETE FROM categories WHERE sourceId = :sourceId")
    suspend fun deleteCategories(sourceId: Long)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId")
    suspend fun deleteChannels(sourceId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE channelId = :channelId")
    suspend fun deleteFavorite(channelId: String)

    @Query("DELETE FROM favorites WHERE sourceId = :sourceId")
    suspend fun deleteFavorites(sourceId: Long)
}

data class EpgMatch(val id: String, val epgMatchId: String)

@Dao
interface EpgDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(programs: List<EpgProgramEntity>)

    @Query(
        "SELECT * FROM epg_programs WHERE sourceId = :sourceId AND channelKey = :channelKey " +
            "AND endMs > :fromMs AND startMs < :toMs ORDER BY startMs",
    )
    suspend fun between(sourceId: Long, channelKey: String, fromMs: Long, toMs: Long): List<EpgProgramEntity>

    /** [earliestStartMs] bounds the index scan; programs longer than that span are not found. */
    @Query(
        "SELECT * FROM epg_programs WHERE sourceId = :sourceId AND channelKey IN (:channelKeys) " +
            "AND startMs <= :atMs AND startMs > :earliestStartMs AND endMs > :atMs",
    )
    suspend fun airingAt(
        sourceId: Long,
        channelKeys: List<String>,
        atMs: Long,
        earliestStartMs: Long,
    ): List<EpgProgramEntity>

    @Query(
        "SELECT * FROM epg_programs WHERE sourceId = :sourceId AND channelKey = :channelKey " +
            "AND endMs > :atMs ORDER BY startMs LIMIT :limit",
    )
    suspend fun upcoming(sourceId: Long, channelKey: String, atMs: Long, limit: Int): List<EpgProgramEntity>

    @Query(
        "SELECT * FROM epg_programs WHERE sourceId = :sourceId AND endMs > :fromMs " +
            "AND title LIKE :pattern ESCAPE '\\' ORDER BY startMs LIMIT :limit",
    )
    suspend fun search(sourceId: Long, pattern: String, fromMs: Long, limit: Int): List<EpgProgramEntity>

    /** Removes rows a newer feed replaced: same channel, at or after the feed's first program. */
    @Query(
        "DELETE FROM epg_programs WHERE sourceId = :sourceId AND channelKey = :channelKey " +
            "AND startMs >= :fromMs AND generation != :generation",
    )
    suspend fun deleteSuperseded(sourceId: Long, channelKey: String, fromMs: Long, generation: Long)

    @Query("DELETE FROM epg_programs WHERE endMs < :cutoffMs")
    suspend fun deleteEndedBefore(cutoffMs: Long): Int

    @Query("DELETE FROM epg_programs WHERE sourceId = :sourceId")
    suspend fun deleteForSource(sourceId: Long)

    @Query("SELECT COUNT(*) FROM epg_programs WHERE sourceId = :sourceId")
    suspend fun count(sourceId: Long): Int

    @Query("SELECT MIN(startMs) AS earliestStartMs, MAX(endMs) AS latestEndMs FROM epg_programs WHERE sourceId = :sourceId")
    suspend fun bounds(sourceId: Long): EpgBounds

    @Query("DELETE FROM epg_programs")
    suspend fun deleteAll()
}

/** Both fields are null when the source has no programmes stored. */
data class EpgBounds(val earliestStartMs: Long?, val latestEndMs: Long?)

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY startMs DESC, id DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings WHERE channelId = :channelId AND status = 'RECORDING' ORDER BY id DESC LIMIT 1")
    fun observeActiveForChannel(channelId: String): Flow<RecordingEntity?>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun get(id: Long): RecordingEntity?

    @Query(
        "SELECT * FROM recordings WHERE channelId = :channelId AND startMs = :startMs " +
            "AND status IN ('SCHEDULED', 'RECORDING') LIMIT 1",
    )
    suspend fun findPending(channelId: String, startMs: Long): RecordingEntity?

    @Query("SELECT * FROM recordings WHERE status IN ('SCHEDULED', 'RECORDING') ORDER BY startMs")
    suspend fun pending(): List<RecordingEntity>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM recordings")
    suspend fun totalSize(): Long

    @Insert
    suspend fun insert(recording: RecordingEntity): Long

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        "UPDATE recordings SET status = 'RECORDING', filePath = :filePath, " +
            "startedAtMs = COALESCE(startedAtMs, :startedAtMs), error = NULL WHERE id = :id",
    )
    suspend fun markRecording(id: Long, filePath: String, startedAtMs: Long)

    @Query("UPDATE recordings SET sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateSize(id: Long, sizeBytes: Long)

    @Query(
        "UPDATE recordings SET status = 'COMPLETED', finishedAtMs = :finishedAtMs, " +
            "sizeBytes = :sizeBytes, error = :warning WHERE id = :id",
    )
    suspend fun markCompleted(id: Long, finishedAtMs: Long, sizeBytes: Long, warning: String?)

    @Query(
        "UPDATE recordings SET status = 'FAILED', finishedAtMs = :finishedAtMs, " +
            "error = :error, filePath = NULL, sizeBytes = 0 WHERE id = :id",
    )
    suspend fun markFailed(id: Long, finishedAtMs: Long, error: String)

    @Query("UPDATE recordings SET exportedPath = :remotePath WHERE id = :id")
    suspend fun markExported(id: Long, remotePath: String)

    @Query("UPDATE recordings SET filePath = NULL WHERE id = :id")
    suspend fun clearFilePath(id: Long)
}

@Dao
interface SeriesRecordingDao {
    @Query("SELECT * FROM series_recording_rules ORDER BY createdAtMs, id")
    fun observeAll(): Flow<List<SeriesRecordingRuleEntity>>

    @Query("SELECT * FROM series_recording_rules ORDER BY createdAtMs, id")
    suspend fun all(): List<SeriesRecordingRuleEntity>

    @Query("SELECT * FROM series_recording_rules WHERE id = :id")
    suspend fun get(id: Long): SeriesRecordingRuleEntity?

    @Query("SELECT * FROM series_recording_rules WHERE normalizedShowTitle = :normalizedShowTitle")
    suspend fun findByTitle(normalizedShowTitle: String): SeriesRecordingRuleEntity?

    @Insert
    suspend fun insert(rule: SeriesRecordingRuleEntity): Long

    @Query("DELETE FROM series_recording_rules WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface VodDao {
    @Query("SELECT * FROM vod_items WHERE type = :type ORDER BY sortName")
    fun observeByType(type: String): Flow<List<VodItemEntity>>

    @Query("SELECT * FROM vod_items WHERE type = :type ORDER BY dateCreatedMs DESC LIMIT :limit")
    fun observeRecent(type: String, limit: Int): Flow<List<VodItemEntity>>

    @Query("SELECT * FROM vod_items WHERE id = :id")
    suspend fun get(id: String): VodItemEntity?

    @Query(
        "SELECT * FROM vod_items WHERE type = :type AND name LIKE :pattern ESCAPE '\\' " +
            "ORDER BY sortName LIMIT :limit",
    )
    suspend fun search(type: String, pattern: String, limit: Int): List<VodItemEntity>

    @Query("SELECT COUNT(*) FROM vod_items")
    suspend fun count(): Int

    @Query("SELECT id, tmdbId, imdbId FROM vod_items WHERE id IN (:ids)")
    suspend fun providerIds(ids: List<String>): List<VodProviderIds>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<VodItemEntity>)

    @Query("SELECT id FROM vod_items")
    suspend fun ids(): List<String>

    @Query("DELETE FROM vod_items WHERE syncStamp != :syncStamp")
    suspend fun deleteStale(syncStamp: Long)

    @Query("DELETE FROM vod_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("UPDATE vod_items SET played = :played, resumePositionMs = :resumePositionMs WHERE id = :id")
    suspend fun updateUserData(id: String, played: Boolean, resumePositionMs: Long)

    @Query("DELETE FROM vod_items")
    suspend fun clearItems()

    @Query("SELECT * FROM resume_items ORDER BY position")
    fun observeResume(): Flow<List<ResumeItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResume(items: List<ResumeItemEntity>)

    @Query("DELETE FROM resume_items")
    suspend fun clearResume()
}
