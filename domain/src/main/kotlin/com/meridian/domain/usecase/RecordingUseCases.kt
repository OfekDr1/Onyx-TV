package com.meridian.domain.usecase

import com.meridian.domain.logic.RecordingPlanner
import com.meridian.domain.logic.formatRecordingTitle
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingRequest
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.model.StorageVolume
import com.meridian.domain.model.getOrNull
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.RecordingEngine
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.repository.RecordingScheduler
import com.meridian.domain.util.WallClock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ObserveRecordingsUseCase @Inject constructor(private val recordings: RecordingRepository) {
    operator fun invoke(): Flow<List<Recording>> = recordings.observeRecordings()
}

class ObserveChannelRecordingUseCase @Inject constructor(private val recordings: RecordingRepository) {
    /** The capture currently running for a channel, if any. */
    operator fun invoke(channelId: String): Flow<Recording?> = recordings.observeActiveForChannel(channelId)
}

class GetRecordingUseCase @Inject constructor(private val recordings: RecordingRepository) {
    suspend operator fun invoke(id: Long): Recording? = recordings.get(id)
}

class FindProgramRecordingUseCase @Inject constructor(private val recordings: RecordingRepository) {
    suspend operator fun invoke(channelId: String, program: EpgProgram): Recording? =
        recordings.findPending(channelId, program.startMs)
}

sealed interface ScheduleRecordingResult {
    data class Scheduled(val recording: Recording) : ScheduleRecordingResult
    data class AlreadyScheduled(val recording: Recording) : ScheduleRecordingResult
    data object ProgramEnded : ScheduleRecordingResult
}

/** Records a guide program that is airing now or starts later. */
class ScheduleProgramRecordingUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val scheduler: RecordingScheduler,
    private val clock: WallClock,
) {
    suspend operator fun invoke(channel: Channel, program: EpgProgram): ScheduleRecordingResult {
        if (!RecordingPlanner.canRecord(program, clock.now())) return ScheduleRecordingResult.ProgramEnded
        recordings.findPending(channel.id, program.startMs)?.let {
            return ScheduleRecordingResult.AlreadyScheduled(it)
        }
        val recording = recordings.create(
            RecordingRequest(
                channel = channel,
                title = formatRecordingTitle(program.title, program.description).ifBlank { channel.name },
                description = program.description,
                startMs = program.startMs,
                endMs = program.endMs,
            ),
            RecordingStatus.SCHEDULED,
        )
        scheduler.schedule(recording)
        return ScheduleRecordingResult.Scheduled(recording)
    }
}

/** Starts recording the channel being watched, right now. */
class StartInstantRecordingUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val epg: EpgRepository,
    private val scheduler: RecordingScheduler,
    private val clock: WallClock,
) {
    suspend operator fun invoke(channel: Channel): Recording {
        val now = clock.now()
        val airing = channel.epgKey?.let { epg.nowAndNext(channel.sourceId, it, now).now }
        val window = RecordingPlanner.instantWindow(now, airing)
        val recording = recordings.create(
            RecordingRequest(
                channel = channel,
                title = airing?.takeIf { it.title.isNotBlank() }?.let { formatRecordingTitle(it.title, it.description) } ?: channel.name,
                description = airing?.description,
                startMs = window.startMs,
                endMs = window.endMs,
            ),
            RecordingStatus.SCHEDULED,
        )
        scheduler.schedule(recording)
        return recording
    }
}

class StopRecordingUseCase @Inject constructor(private val scheduler: RecordingScheduler) {
    operator fun invoke(recordingId: Long) = scheduler.stop(recordingId)
}

/** Removes a recording in any state: cancels it if pending, stops it if running, deletes its file. */
class DeleteRecordingUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val scheduler: RecordingScheduler,
) {
    suspend operator fun invoke(recordingId: Long) {
        val recording = recordings.get(recordingId) ?: return
        when (recording.status) {
            RecordingStatus.SCHEDULED -> scheduler.cancel(recordingId)
            RecordingStatus.RECORDING -> scheduler.stop(recordingId)
            RecordingStatus.COMPLETED, RecordingStatus.FAILED -> Unit
        }
        recordings.delete(recordingId)
    }
}

class GetRecordingStorageUseCase @Inject constructor(private val recordings: RecordingRepository) {
    suspend operator fun invoke(): StorageInfo = recordings.storageInfo()
}

/** What the recording storage picker needs: the volumes on offer, and a check for a typed path. */
class RecordingStorageOptionsUseCase @Inject constructor(private val recordings: RecordingRepository) {
    suspend fun volumes(): List<StorageVolume> = recordings.storageVolumes()

    suspend fun isWritable(location: String): Boolean = location.isNotBlank() && recordings.isWritable(location.trim())
}

/**
 * Performs one capture from start to finish and records how it ended. Called by the platform
 * recording service, which owns the lifetime; cancelling the call is how a capture is stopped.
 */
class RunRecordingUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val channels: ChannelRepository,
    private val engine: RecordingEngine,
    private val clock: WallClock,
    private val queueExport: QueueRecordingExportUseCase,
) {
    suspend operator fun invoke(recordingId: Long) {
        val recording = recordings.get(recordingId) ?: return
        if (recording.status == RecordingStatus.COMPLETED || recording.status == RecordingStatus.FAILED) return

        val until = RecordingPlanner.captureEndMs(recording)
        if (clock.now() >= until) {
            finish(recordingId, RecordingError.MISSED)
            return
        }

        val stream = channels.getChannel(recording.channelId)?.let { channels.liveStream(it).getOrNull() }
        if (stream == null) {
            finish(recordingId, RecordingError.STREAM_FAILED)
            return
        }

        val fileName = RecordingPlanner.fileBaseName(
            recording.title,
            recording.channelName,
            recording.startMs,
            ZoneId.systemDefault(),
        )
        val endedEarly = try {
            engine.capture(
                recordingId = recordingId,
                fileName = fileName,
                stream = stream,
                untilMs = until,
                onFile = { path -> recordings.markRecording(recordingId, path, clock.now()) },
                onProgress = { bytes -> recordings.updateSize(recordingId, bytes) },
            )
        } catch (e: CancellationException) {
            // Stopped on purpose: keep what was captured, without flagging it as a problem.
            withContext(NonCancellable) { finish(recordingId, null) }
            throw e
        }
        finish(recordingId, endedEarly)
    }

    private suspend fun finish(recordingId: Long, error: RecordingError?) {
        val size = recordings.fileSize(recordingId)
        val now = clock.now()
        if (size >= RecordingPlanner.MIN_USABLE_BYTES) {
            recordings.markCompleted(recordingId, now, size, warning = error)
            queueExport(recordingId)
        } else {
            recordings.markFailed(recordingId, now, error ?: RecordingError.NO_DATA)
        }
    }
}

/**
 * Reconciles recordings after the process starts or the device boots: re-arms what is still due,
 * and closes out what was missed or cut short while the app was not running.
 */
class RecoverRecordingsUseCase @Inject constructor(
    private val recordings: RecordingRepository,
    private val scheduler: RecordingScheduler,
    private val clock: WallClock,
    private val queueExport: QueueRecordingExportUseCase,
) {
    suspend operator fun invoke() {
        val now = clock.now()
        for (recording in recordings.pending()) {
            if (now < RecordingPlanner.captureEndMs(recording)) {
                scheduler.schedule(recording)
                continue
            }
            if (recording.status == RecordingStatus.RECORDING) {
                val size = recordings.fileSize(recording.id)
                if (size >= RecordingPlanner.MIN_USABLE_BYTES) {
                    recordings.markCompleted(recording.id, now, size, RecordingError.INTERRUPTED)
                    queueExport(recording.id)
                } else {
                    recordings.markFailed(recording.id, now, RecordingError.INTERRUPTED)
                }
            } else {
                recordings.markFailed(recording.id, now, RecordingError.MISSED)
            }
        }
    }
}
