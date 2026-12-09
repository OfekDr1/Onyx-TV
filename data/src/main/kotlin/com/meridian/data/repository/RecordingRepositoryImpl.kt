package com.meridian.data.repository

import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.RecordingEntity
import com.meridian.data.recording.RecordingStorage
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingRequest
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.model.StorageVolume
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RecordingRepositoryImpl @Inject constructor(
    database: MeridianDatabase,
    private val storage: RecordingStorage,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
) : RecordingRepository {
    private val dao = database.recordingDao()

    override fun observeRecordings(): Flow<List<Recording>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeActiveForChannel(channelId: String): Flow<Recording?> =
        dao.observeActiveForChannel(channelId).map { it?.toDomain() }

    override suspend fun get(id: Long): Recording? = dao.get(id)?.toDomain()

    override suspend fun findPending(channelId: String, startMs: Long): Recording? =
        dao.findPending(channelId, startMs)?.toDomain()

    override suspend fun pending(): List<Recording> = dao.pending().map { it.toDomain() }

    override suspend fun create(request: RecordingRequest, status: RecordingStatus): Recording {
        val entity = RecordingEntity(
            channelId = request.channel.id,
            channelName = request.channel.name,
            channelLogoUrl = request.channel.logoUrl,
            title = request.title,
            description = request.description,
            startMs = request.startMs,
            endMs = request.endMs,
            status = status.name,
            filePath = null,
            sizeBytes = 0,
            startedAtMs = null,
            finishedAtMs = null,
            error = null,
            createdAtMs = clock.now(),
        )
        return entity.copy(id = dao.insert(entity)).toDomain()
    }

    override suspend fun delete(id: Long) {
        val path = dao.get(id)?.filePath
        dao.delete(id)
        deleteFile(path)
    }

    override suspend fun markRecording(id: Long, filePath: String, startedAtMs: Long) =
        dao.markRecording(id, filePath, startedAtMs)

    override suspend fun updateSize(id: Long, sizeBytes: Long) = dao.updateSize(id, sizeBytes)

    override suspend fun markCompleted(id: Long, finishedAtMs: Long, sizeBytes: Long, warning: RecordingError?) =
        dao.markCompleted(id, finishedAtMs, sizeBytes, warning?.name)

    override suspend fun markFailed(id: Long, finishedAtMs: Long, error: RecordingError) {
        val path = dao.get(id)?.filePath
        dao.markFailed(id, finishedAtMs, error.name)
        deleteFile(path)
    }

    override suspend fun markExported(id: Long, remotePath: String, deleteLocal: Boolean) {
        val path = dao.get(id)?.filePath
        dao.markExported(id, remotePath)
        if (deleteLocal) {
            deleteFile(path)
            dao.clearFilePath(id)
        }
    }

    override suspend fun fileSize(id: Long): Long {
        val path = dao.get(id)?.filePath ?: return 0L
        return withContext(dispatchers.io) { storage.sizeOf(path) }
    }

    override suspend fun storageInfo(): StorageInfo {
        val used = dao.totalSize()
        return withContext(dispatchers.io) { storage.info(used) }
    }

    override suspend fun storageVolumes(): List<StorageVolume> = withContext(dispatchers.io) { storage.volumes() }

    override suspend fun isWritable(location: String): Boolean =
        withContext(dispatchers.io) { storage.isWritable(location) }

    private suspend fun deleteFile(path: String?) {
        if (path.isNullOrEmpty()) return
        withContext(dispatchers.io) { storage.delete(path) }
    }
}
