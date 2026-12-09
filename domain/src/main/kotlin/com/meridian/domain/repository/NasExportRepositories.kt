package com.meridian.domain.repository

import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasOutcome
import kotlinx.coroutines.flow.Flow

interface NasExportRepository {
    fun observeSettings(): Flow<NasExportSettings>

    suspend fun current(): NasExportSettings

    suspend fun save(settings: NasExportSettings)

    /** Connects with [settings], logs in, and proves that files can be written to the base folder. */
    suspend fun testConnection(settings: NasExportSettings): NasOutcome

    /** Copies the local file at [source] (a path or a content URI) to [remotePath] on the share, making folders as needed. */
    suspend fun upload(source: String, remotePath: String, settings: NasExportSettings): NasOutcome
}

/** Queues a finished recording for export. The export runs once the network allows and outlives the recording service. */
interface RecordingExportScheduler {
    fun enqueue(recordingId: Long)
}
