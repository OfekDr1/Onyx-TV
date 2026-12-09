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
        dao.observeAll().map { rows -> rows.toSeriesRules() }

    override suspend fun rules(): List<SeriesRecordingRule> = dao.all().toSeriesRules()

    override suspend fun get(id: Long): SeriesRecordingRule? = dao.get(id)?.toDomain()

    override suspend fun findRule(normalizedShowTitle: String): SeriesRecordingRule? =
        dao.all().toSeriesRules().firstOrNull { it.normalizedShowTitle == normalizedShowTitle }

    override suspend fun add(rule: SeriesRecordingRule): SeriesRecordingRule {
        val entity = SeriesRecordingRuleEntity(
            normalizedShowTitle = rule.normalizedShowTitle,
            displayTitle = rule.displayTitle,
            channelId = rule.channelId,
            createdAtMs = rule.createdAtMs,
        )
        return entity.copy(id = dao.insert(entity)).toDomain()
    }

    /** Removes the show's rule, and any copy of it that was saved under an older name of the same show. */
    override suspend fun delete(id: Long) {
        val rows = dao.all()
        val show = rows.firstOrNull { it.id == id }?.toDomain()?.normalizedShowTitle ?: return
        for (row in rows) {
            if (row.toDomain().normalizedShowTitle == show) dao.delete(row.id)
        }
    }
}
