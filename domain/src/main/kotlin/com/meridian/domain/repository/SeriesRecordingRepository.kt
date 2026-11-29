package com.meridian.domain.repository

import com.meridian.domain.model.SeriesRecordingRule
import kotlinx.coroutines.flow.Flow

interface SeriesRecordingRepository {
    fun observeRules(): Flow<List<SeriesRecordingRule>>

    suspend fun rules(): List<SeriesRecordingRule>

    suspend fun get(id: Long): SeriesRecordingRule?

    /** The rule for a show, by its lowercase key. */
    suspend fun findRule(normalizedShowTitle: String): SeriesRecordingRule?

    /** Stores the rule, ignoring its id, and returns it with the id it was given. */
    suspend fun add(rule: SeriesRecordingRule): SeriesRecordingRule

    suspend fun delete(id: Long)
}
