package com.meridian.data.repository

import com.meridian.data.recording.RecordingStorage
import com.meridian.data.recording.SmbExporter
import com.meridian.data.settings.AppPreferences
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasOutcome
import com.meridian.domain.repository.NasExportRepository
import com.meridian.domain.util.AppDispatchers
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class NasExportRepositoryImpl @Inject constructor(
    private val preferences: AppPreferences,
    private val smb: SmbExporter,
    private val storage: RecordingStorage,
    private val dispatchers: AppDispatchers,
) : NasExportRepository {
    override fun observeSettings(): Flow<NasExportSettings> = preferences.nasExport

    override suspend fun current(): NasExportSettings = preferences.nasExport.first()

    override suspend fun save(settings: NasExportSettings) = preferences.saveNasExport(settings)

    override suspend fun testConnection(settings: NasExportSettings): NasOutcome = withContext(dispatchers.io) {
        smb.check(settings)
    }

    override suspend fun upload(source: String, remotePath: String, settings: NasExportSettings): NasOutcome =
        withContext(dispatchers.io) {
            smb.upload({ storage.openForRead(source) ?: throw FileNotFoundException(source) }, remotePath, settings)
        }
}
