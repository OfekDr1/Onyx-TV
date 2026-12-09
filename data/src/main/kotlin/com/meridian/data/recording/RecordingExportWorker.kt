package com.meridian.data.recording

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.meridian.domain.model.ExportResult
import com.meridian.domain.model.NasFailure
import com.meridian.domain.repository.RecordingExportScheduler
import com.meridian.domain.usecase.ExportRecordingUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Copies one finished recording to the NAS. A failed transfer is retried later, with backoff, up to [MAX_ATTEMPTS] times. */
@HiltWorker
class RecordingExportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val exportRecording: ExportRecordingUseCase,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val recordingId = inputData.getLong(KEY_RECORDING_ID, 0L)
        if (recordingId <= 0L) return Result.failure()
        val result = try {
            exportRecording(recordingId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ExportResult.Failed(NasFailure.UNKNOWN)
        }
        return when (result) {
            is ExportResult.Failed -> if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
            is ExportResult.Exported, ExportResult.Skipped -> Result.success()
        }
    }

    companion object {
        const val KEY_RECORDING_ID = "recording_id"
        const val MAX_ATTEMPTS = 6
    }
}

/** Queues recording exports as WorkManager jobs: one per recording, run only while a network is up. */
class WorkManagerRecordingExportScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : RecordingExportScheduler {
    override fun enqueue(recordingId: Long) {
        val request = OneTimeWorkRequestBuilder<RecordingExportWorker>()
            .setInputData(workDataOf(RecordingExportWorker.KEY_RECORDING_ID to recordingId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(workName(recordingId), ExistingWorkPolicy.REPLACE, request)
    }

    private fun workName(recordingId: Long): String = "recording-export-$recordingId"
}
