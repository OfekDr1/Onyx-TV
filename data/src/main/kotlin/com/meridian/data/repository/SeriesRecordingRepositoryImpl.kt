package com.meridian.data.repository

import com.meridian.data.db.MeridianDatabase
import com.meridian.data.db.SeriesRecordingRuleEntity
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.repository.SeriesRecordingRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class SeriesRecordingRepositoryImpl @Inject constructor(
    database: MeridianDatabase,
) : SeriesRecordingRepository {
    private val dao = database.seriesRecordingDao()

    override fun observeRules(): Flow<List<SeriesRecordingRule>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun rules(): List<SeriesRecordingRule> = dao.all().map { it.toDomain() }

    override suspend fun get(id: Long): SeriesRecordingRule? = dao.get(id)?.toDomain()

    override suspend fun findRule(normalizedShowTitle: String): SeriesRecordingRule? =
        dao.findByTitle(normalizedShowTitle)?.toDomain()

    override suspend fun add(rule: SeriesRecordingRule): SeriesRecordingRule {
        val entity = SeriesRecordingRuleEntity(
            normalizedShowTitle = rule.normalizedShowTitle,
            displayTitle = rule.displayTitle,
            channelId = rule.channelId,
            createdAtMs = rule.createdAtMs,
        )
        return entity.copy(id = dao.insert(entity)).toDomain()
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    private fun SeriesRecordingRuleEntity.toDomain() = SeriesRecordingRule(
        id = id,
        normalizedShowTitle = normalizedShowTitle,
        displayTitle = displayTitle,
        channelId = channelId,
        createdAtMs = createdAtMs,
    )
}
