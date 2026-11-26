package com.meridian.tv.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.usecase.RunRecordingUseCase
import com.meridian.tv.MainActivity
import com.meridian.tv.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Keeps the process alive, awake and online while captures run. Each start command names one
 * recording; the capture itself, and every state change it goes through (scheduled, recording,
 * completed, failed), is carried out by [RunRecordingUseCase].
 */
@AndroidEntryPoint
class RecordingService : LifecycleService() {
    @Inject lateinit var runRecording: RunRecordingUseCase

    @Inject lateinit var recordings: RecordingRepository

    @Inject lateinit var captures: ActiveCaptures

    private val titles = LinkedHashMap<Long, String>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!promote()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val recordingId = intent?.getLongExtra(EXTRA_RECORDING_ID, -1L) ?: -1L
        if (recordingId > 0) begin(recordingId)
        stopIfIdle()
        // If the process is killed mid-capture the command comes back, and the capture resumes
        // into the same file for whatever remains of its window.
        return START_REDELIVER_INTENT
    }

    private fun begin(recordingId: Long) {
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext.job
            try {
                titles[recordingId] = recordings.get(recordingId)?.title.orEmpty()
                refreshNotification()
                runRecording(recordingId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The use case records failures itself; anything escaping must not kill the others.
            } finally {
                captures.unregister(recordingId, self)
                titles.remove(recordingId)
                stopIfIdle()
            }
        }
        if (captures.register(recordingId, job)) {
            titles[recordingId] = ""
            acquireLocks()
            job.start()
        } else {
            job.cancel()
        }
    }

    private fun stopIfIdle() {
        if (titles.isEmpty()) {
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            refreshNotification()
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    /** Returns false when the system refuses to let the service run in the foreground. */
    private fun promote(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        true
    } catch (_: RuntimeException) {
        false
    }

    private fun refreshNotification() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val names = titles.values.filter { it.isNotBlank() }
        val text = if (names.isEmpty()) getString(R.string.recording_notification_preparing) else names.joinToString(" · ")
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_recording)
            .setContentTitle(getString(R.string.recording_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.recording_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    /** A TV in standby would otherwise suspend the CPU and drop Wi-Fi in the middle of a capture. */
    private fun acquireLocks() {
        if (wakeLock == null) {
            wakeLock = runCatching {
                (getSystemService(POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meridian:recording")
                    .apply {
                        setReferenceCounted(false)
                        acquire(MAX_WAKE_MS)
                    }
            }.getOrNull()
        }
        if (wifiLock == null) {
            wifiLock = runCatching {
                @Suppress("DEPRECATION")
                (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "meridian:recording")
                    .apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }.getOrNull()
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    companion object {
        const val EXTRA_RECORDING_ID = "recording_id"
        private const val CHANNEL_ID = "recordings"
        private const val NOTIFICATION_ID = 4101

        /** Upper bound on one stretch of capturing, so a lock can never outlive a stuck service. */
        private const val MAX_WAKE_MS = 12L * 60L * 60L * 1000L

        /** Returns false when the system does not allow the service to be started right now. */
        fun start(context: Context, recordingId: Long): Boolean = try {
            val intent = Intent(context, RecordingService::class.java).putExtra(EXTRA_RECORDING_ID, recordingId)
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
