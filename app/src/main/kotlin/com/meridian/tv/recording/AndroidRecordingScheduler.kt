package com.meridian.tv.recording

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.meridian.domain.logic.RecordingPlanner
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.repository.RecordingScheduler
import com.meridian.domain.util.WallClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job

/** When and how a recording's capture gets started. */
sealed interface RecordingTrigger {
    data object StartNow : RecordingTrigger

    /** Wake at [atMs]; a WorkManager job [backupDelayMs] from now covers a lost alarm. */
    data class ArmAt(val atMs: Long, val backupDelayMs: Long) : RecordingTrigger

    companion object {
        /** The backup fires just after the alarm, so it only acts when the alarm did not. */
        const val BACKUP_LAG_MS = 20_000L

        fun plan(startMs: Long, nowMs: Long): RecordingTrigger {
            val armAt = RecordingPlanner.armTimeMs(startMs)
            return if (armAt <= nowMs) StartNow else ArmAt(armAt, armAt - nowMs + BACKUP_LAG_MS)
        }
    }
}

/** The captures running in this process. Stopping one is just cancelling its job. */
@Singleton
class ActiveCaptures @Inject constructor() {
    private val jobs = ConcurrentHashMap<Long, Job>()

    fun isActive(recordingId: Long): Boolean = jobs.containsKey(recordingId)

    /** False when the recording is already being captured. */
    fun register(recordingId: Long, job: Job): Boolean = jobs.putIfAbsent(recordingId, job) == null

    fun unregister(recordingId: Long, job: Job) {
        jobs.remove(recordingId, job)
    }

    fun stop(recordingId: Long) {
        jobs[recordingId]?.cancel()
    }
}

/**
 * Arms recordings with an exact alarm, which is what allows the foreground [RecordingService] to
 * be started while the app is in the background. A delayed WorkManager job backs every alarm up,
 * because it survives reboots and app updates that drop alarms.
 */
@Singleton
class AndroidRecordingScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val captures: ActiveCaptures,
    private val clock: WallClock,
) : RecordingScheduler {
    private val alarms: AlarmManager? get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    override fun schedule(recording: Recording) {
        if (captures.isActive(recording.id)) return
        when (val trigger = RecordingTrigger.plan(recording.startMs, clock.now())) {
            RecordingTrigger.StartNow -> {
                // Refused when the process is in the background; an alarm delivery lifts that.
                if (!RecordingService.start(context, recording.id)) {
                    setAlarm(recording.id, clock.now() + BACKGROUND_RETRY_MS)
                }
            }

            is RecordingTrigger.ArmAt -> {
                setAlarm(recording.id, trigger.atMs)
                enqueueBackup(recording.id, trigger.backupDelayMs)
            }
        }
    }

    override fun cancel(recordingId: Long) {
        disarm(recordingId)
        captures.stop(recordingId)
    }

    override fun stop(recordingId: Long) {
        disarm(recordingId)
        captures.stop(recordingId)
    }

    private fun disarm(recordingId: Long) {
        runCatching { alarms?.cancel(alarmIntent(recordingId)) }
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(recordingId)) }
    }

    private fun setAlarm(recordingId: Long, atMs: Long) {
        val manager = alarms ?: return
        val intent = alarmIntent(recordingId)
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        try {
            if (exactAllowed) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
            }
        } catch (_: SecurityException) {
            runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent) }
        }
    }

    private fun enqueueBackup(recordingId: Long, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<RecordingTriggerWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(RecordingService.EXTRA_RECORDING_ID to recordingId))
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName(recordingId), ExistingWorkPolicy.REPLACE, request)
        }
    }

    private fun alarmIntent(recordingId: Long): PendingIntent {
        val intent = Intent(context, RecordingAlarmReceiver::class.java)
            .setAction(RecordingAlarmReceiver.ACTION_START)
            // The data URI makes each recording's intent distinct, so alarms do not replace each other.
            .setData("meridian://recording/$recordingId".toUri())
            .putExtra(RecordingService.EXTRA_RECORDING_ID, recordingId)
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun workName(recordingId: Long) = "meridian-recording-$recordingId"

    private companion object {
        const val BACKGROUND_RETRY_MS = 1_000L
    }
}

class RecordingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val recordingId = intent.getLongExtra(RecordingService.EXTRA_RECORDING_ID, -1L)
        if (recordingId > 0) RecordingService.start(context, recordingId)
    }

    companion object {
        const val ACTION_START = "com.meridian.tv.recording.START"
    }
}

/**
 * Receives the boot and app-update broadcasts. Its only job is to bring the process up: the
 * application then re-arms every pending recording as part of its normal start.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

/** Starts a recording whose alarm never arrived. Does nothing if the capture already began. */
@HiltWorker
class RecordingTriggerWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val recordings: RecordingRepository,
    private val scheduler: RecordingScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val recordingId = inputData.getLong(RecordingService.EXTRA_RECORDING_ID, -1L)
        val recording = recordings.get(recordingId) ?: return Result.success()
        if (recording.status == RecordingStatus.SCHEDULED) scheduler.schedule(recording)
        return Result.success()
    }
}
