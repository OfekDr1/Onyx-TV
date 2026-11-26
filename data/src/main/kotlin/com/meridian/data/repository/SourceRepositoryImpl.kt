package com.meridian.data.repository

import androidx.room.withTransaction
import com.meridian.data.common.AppException
import com.meridian.data.common.HttpDownloader
import com.meridian.data.common.outcomeOf
import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.SourceEntity
import com.meridian.data.remote.m3u.M3uParser
import com.meridian.data.remote.xtream.XtreamAccount
import com.meridian.data.remote.xtream.XtreamClient
import com.meridian.data.security.SecretCipher
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.AppError
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceType
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class SourceRepositoryImpl @Inject constructor(
    private val database: MeridianDatabase,
    private val preferences: AppPreferences,
    private val cipher: SecretCipher,
    private val xtream: XtreamClient,
    private val downloader: HttpDownloader,
    private val dispatchers: AppDispatchers,
    private val clock: WallClock,
) : SourceRepository {
    private val sourceDao = database.sourceDao()

    override fun observeSources(): Flow<List<IptvSource>> =
        sourceDao.observeAll().map { rows -> rows.map { it.toDomain(cipher) } }.flowOn(dispatchers.io)

    override fun observeActiveSource(): Flow<IptvSource?> =
        combine(sourceDao.observeAll(), preferences.activeSourceId) { rows, activeId ->
            (rows.firstOrNull { it.id == activeId } ?: rows.firstOrNull())?.toDomain(cipher)
        }.distinctUntilChanged().flowOn(dispatchers.io)

    override suspend fun getActiveSource(): IptvSource? = observeActiveSource().first()

    override suspend fun getSource(id: Long): IptvSource? = sourceDao.get(id)?.toDomain(cipher)

    override suspend fun verify(draft: SourceDraft): Outcome<Unit> = withContext(dispatchers.io) {
        outcomeOf {
            when (draft.type) {
                SourceType.XTREAM -> {
                    xtream.authenticate(XtreamAccount(draft.serverUrl, draft.username, draft.password))
                }

                SourceType.M3U -> downloader.open(draft.playlistUrl) { response ->
                    val head = response.peekBody(PLAYLIST_PROBE_BYTES).string()
                    if (!M3uParser.looksLikePlaylist(head)) throw AppException(AppError.InvalidResponse)
                }
            }
            Unit
        }
    }

    override suspend fun save(draft: SourceDraft, existingId: Long?): Long {
        val existing = existingId?.let { sourceDao.get(it) }
        val id = if (existing == null) {
            sourceDao.insert(
                SourceEntity(
                    name = draft.name,
                    type = draft.type.name,
                    serverUrl = draft.serverUrl,
                    username = draft.username,
                    passwordEnc = cipher.encrypt(draft.password),
                    playlistUrl = draft.playlistUrl,
                    epgUrl = draft.epgUrl,
                    detectedEpgUrl = "",
                    serverTimeZone = null,
                    channelCount = 0,
                    lastChannelSyncMs = 0,
                    lastEpgSyncMs = 0,
                    createdAtMs = clock.now(),
                ),
            )
        } else {
            sourceDao.update(
                existing.copy(
                    name = draft.name,
                    type = draft.type.name,
                    serverUrl = draft.serverUrl,
                    username = draft.username,
                    passwordEnc = cipher.encrypt(draft.password),
                    playlistUrl = draft.playlistUrl,
                    epgUrl = draft.epgUrl,
                ),
            )
            existing.id
        }
        val activeId = preferences.activeSourceId.first()
        if (activeId == null || sourceDao.get(activeId) == null) preferences.setActiveSourceId(id)
        return id
    }

    override suspend fun delete(id: Long) {
        database.withTransaction {
            database.channelDao().deleteChannels(id)
            database.channelDao().deleteCategories(id)
            database.channelDao().deleteFavorites(id)
            database.epgDao().deleteForSource(id)
            sourceDao.delete(id)
        }
        preferences.forgetSource(id)
        if (preferences.activeSourceId.first() == id) {
            preferences.setActiveSourceId(sourceDao.getAll().firstOrNull()?.id)
        }
    }

    override suspend fun setActive(id: Long) {
        if (sourceDao.get(id) != null) preferences.setActiveSourceId(id)
    }

    private companion object {
        const val PLAYLIST_PROBE_BYTES = 64L * 1024L
    }
}
