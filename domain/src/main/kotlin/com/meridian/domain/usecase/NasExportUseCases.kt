package com.meridian.domain.usecase

import com.meridian.domain.logic.RecordingTitleParser
import com.meridian.domain.logic.SmbRecordingPaths
import com.meridian.domain.model.ExportResult
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasFailure
import com.meridian.domain.model.NasOutcome
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.NasExportRepository
import com.meridian.domain.repository.RecordingExportScheduler
import com.meridian.domain.repository.RecordingRepository
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveNasExportUseCase @Inject constructor(private val nas: NasExportRepository) {
    operator fun invoke(): Flow<NasExportSettings> = nas.observeSettings()
}

class SaveNasExportUseCase @Inject constructor(private val nas: NasExportRepository) {
    suspend operator fun invoke(settings: NasExportSettings) = nas.save(settings)
}

/** Tests the values on screen, so they need not be saved first. */
class TestNasConnectionUseCase @Inject constructor(private val nas: NasExportRepository) {
    suspend operator fun invoke(settings: NasExportSettings): NasOutcome =
        if (settings.isConfigured) nas.testConnection(settings) else NasOutcome.Failed(NasFailure.NOT_CONFIGURED)
}

/** Queues a finished recording for export, when export is switched on and set up. */
class QueueRecordingExportUseCase @Inject constructor(
    private val nas: NasExportRepository,
    private val scheduler: RecordingExportScheduler,
) {
    suspend operator fun invoke(recordingId: Long) {
        val settings = nas.current()
        if (settings.enabled && settings.isConfigured) scheduler.enqueue(recordingId)
    }
}

/**
 * Copies one finished recording to the NAS, then asks Jellyfin to scan so it appears in the library. A recording
 * already exported is left alone, so a retried export never sends the same file twice.
 */
class ExportRecordingUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val nas: NasExportRepository,
    private val jellyfin: JellyfinRepository,
) {
    suspend operator fun invoke(recordingId: Long): ExportResult {
        val settings = nas.current()
        if (!settings.enabled || !settings.isConfigured) return ExportResult.Skipped
        val recording = recordings.get(recordingId) ?: return ExportResult.Skipped
        val source = recording.filePath?.takeIf { it.isNotEmpty() }
        if (recording.status != RecordingStatus.COMPLETED || source == null || recording.exportedPath != null) {
            return ExportResult.Skipped
        }
        val remotePath = SmbRecordingPaths.remotePath(
            baseFolder = settings.baseFolder,
            title = RecordingTitleParser.parse(recording.title, recording.description),
            startMs = recording.startMs,
            zone = ZoneId.systemDefault(),
        )
        return when (val outcome = nas.upload(source, remotePath, settings)) {
            is NasOutcome.Failed -> ExportResult.Failed(outcome.reason)
            NasOutcome.Done -> {
                recordings.markExported(recordingId, remotePath, deleteLocal = settings.deleteLocalAfterUpload)
                // Best effort: a server that is not configured, or that refuses the scan, leaves the file in place.
                jellyfin.requestLibraryScan()
                ExportResult.Exported(remotePath)
            }
        }
    }
}
