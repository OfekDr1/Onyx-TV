package com.meridian.domain.usecase

import com.meridian.domain.logic.RecordingPlanner
import com.meridian.domain.model.AppError
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingError
import com.meridian.domain.model.RecordingStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingUseCasesTest {
    private val minute = 60_000L
    private val now = 1_795_000_000_000L
    private val usable = RecordingPlanner.MIN_USABLE_BYTES

    private val channel = Channel(id = "1:x:10", sourceId = 1, number = 10, name = "News", epgChannelId = "news")
    private val clock = FakeClock(now)
    private val recordings = FakeRecordingRepository()
    private val scheduler = FakeRecordingScheduler()
    private val engine = FakeRecordingEngine(recordings)
    private val channels = FakeChannelRepository(listOf(channel))
    private val exportQueue = FakeRecordingExportScheduler()
    private val queueExport = QueueRecordingExportUseCase(FakeNasExportRepository(NasExportSettings(enabled = true, host = "nas", share = "media")), exportQueue)

    private val schedule = ScheduleProgramRecordingUseCase(recordings, scheduler, clock)
    private val run = RunRecordingUseCase(recordings, channels, engine, clock, queueExport)
    private val recover = RecoverRecordingsUseCase(recordings, scheduler, clock, queueExport)

    private fun program(startMin: Long, endMin: Long, title: String = "Evening News", description: String? = "Headlines") =
        EpgProgram(1, 1, "news", title, description, now + startMin * minute, now + endMin * minute)

    private fun stored(id: Long, status: RecordingStatus, startMin: Long, endMin: Long) = Recording(
        id = id,
        channelId = channel.id,
        channelName = channel.name,
        channelLogoUrl = null,
        title = "Show $id",
        description = null,
        startMs = now + startMin * minute,
        endMs = now + endMin * minute,
        status = status,
    ).also(recordings::put)

    @Test
    fun `scheduling a future program stores it and arms the scheduler`() = runTest {
        val result = schedule(channel, program(30, 90))

        val recording = assertIs<ScheduleRecordingResult.Scheduled>(result).recording
        assertEquals(RecordingStatus.SCHEDULED, recording.status)
        assertEquals("Evening News", recording.title)
        assertEquals(now + 30 * minute, recording.startMs)
        assertEquals(now + 90 * minute, recording.endMs)
        assertEquals(listOf(recording.id), scheduler.scheduled)
    }

    @Test
    fun `an airing program can be recorded`() = runTest {
        assertIs<ScheduleRecordingResult.Scheduled>(schedule(channel, program(-10, 20)))
    }

    @Test
    fun `a program that has ended cannot be recorded`() = runTest {
        assertEquals(ScheduleRecordingResult.ProgramEnded, schedule(channel, program(-90, -30)))
        assertTrue(recordings.rows.isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `scheduling the same program twice does not duplicate it`() = runTest {
        val first = assertIs<ScheduleRecordingResult.Scheduled>(schedule(channel, program(30, 90)))
        val second = assertIs<ScheduleRecordingResult.AlreadyScheduled>(schedule(channel, program(30, 90)))

        assertEquals(first.recording.id, second.recording.id)
        assertEquals(1, recordings.rows.size)
        assertEquals(1, scheduler.scheduled.size)
    }

    @Test
    fun `instant recording covers the airing program`() = runTest {
        val airing = program(-20, 40)
        val start = StartInstantRecordingUseCase(recordings, FakeEpgRepository(listOf(airing)), scheduler, clock)

        val recording = start(channel)

        assertEquals("Evening News", recording.title)
        assertEquals(now, recording.startMs)
        assertEquals(airing.endMs, recording.endMs)
        assertEquals(listOf(recording.id), scheduler.scheduled)
    }

    @Test
    fun `a scheduled episode is saved under its canonical title`() = runTest {
        val result = assertIs<ScheduleRecordingResult.Scheduled>(
            schedule(channel, program(30, 90, title = "הפיג'מות 4", description = "83. ווקמן מהגיהנום: ...")),
        )

        assertEquals("הפיג'מות עונה 4 פרק 83", result.recording.title)
    }

    @Test
    fun `an instant recording is saved under the canonical title of the airing`() = runTest {
        val airing = program(-20, 40, title = "הפיג'מות 4", description = "83. ווקמן מהגיהנום: ...")
        val start = StartInstantRecordingUseCase(recordings, FakeEpgRepository(listOf(airing)), scheduler, clock)

        assertEquals("הפיג'מות עונה 4 פרק 83", start(channel).title)
    }

    @Test
    fun `instant recording without guide data is named after the channel`() = runTest {
        val start = StartInstantRecordingUseCase(recordings, FakeEpgRepository(), scheduler, clock)

        val recording = start(channel)

        assertEquals("News", recording.title)
        assertEquals(now + RecordingPlanner.DEFAULT_INSTANT_DURATION_MS, recording.endMs)
    }

    @Test
    fun `a capture that runs to the end is completed`() = runTest {
        val recording = stored(1, RecordingStatus.SCHEDULED, 0, 60)
        engine.bytesToWrite = usable * 4

        run(recording.id)

        val done = assertNotNull(recordings.rows[recording.id])
        assertEquals(RecordingStatus.COMPLETED, done.status)
        assertEquals(usable * 4, done.sizeBytes)
        assertNull(done.error)
        assertNotNull(done.filePath)
        assertEquals(now, done.startedAtMs)
        assertEquals(recording.endMs + RecordingPlanner.END_PADDING_MS, engine.lastUntilMs)
    }

    @Test
    fun `a capture cut short keeps its footage and notes why`() = runTest {
        val recording = stored(1, RecordingStatus.SCHEDULED, 0, 60)
        engine.bytesToWrite = usable
        engine.endsEarlyWith = RecordingError.STREAM_FAILED

        run(recording.id)

        val done = assertNotNull(recordings.rows[recording.id])
        assertEquals(RecordingStatus.COMPLETED, done.status)
        assertEquals(RecordingError.STREAM_FAILED, done.error)
    }

    @Test
    fun `a capture with no usable data fails`() = runTest {
        val empty = stored(1, RecordingStatus.SCHEDULED, 0, 60)
        engine.bytesToWrite = usable - 1
        run(empty.id)
        assertEquals(RecordingStatus.FAILED, recordings.rows[empty.id]?.status)
        assertEquals(RecordingError.NO_DATA, recordings.rows[empty.id]?.error)

        val broken = stored(2, RecordingStatus.SCHEDULED, 0, 60)
        engine.bytesToWrite = 0
        engine.endsEarlyWith = RecordingError.STORAGE_FULL
        run(broken.id)
        assertEquals(RecordingStatus.FAILED, recordings.rows[broken.id]?.status)
        assertEquals(RecordingError.STORAGE_FULL, recordings.rows[broken.id]?.error)
    }

    @Test
    fun `stopping a capture keeps what was recorded without a warning`() = runTest {
        val recording = stored(1, RecordingStatus.SCHEDULED, 0, 60)
        engine.bytesToWrite = usable * 2
        engine.runsUntilCancelled = true

        val job = launch { run(recording.id) }
        runCurrent()
        assertEquals(RecordingStatus.RECORDING, recordings.rows[recording.id]?.status)

        job.cancelAndJoin()

        val done = assertNotNull(recordings.rows[recording.id])
        assertEquals(RecordingStatus.COMPLETED, done.status)
        assertNull(done.error)
        assertEquals(usable * 2, done.sizeBytes)
    }

    @Test
    fun `a recording whose window has passed is marked missed`() = runTest {
        val recording = stored(1, RecordingStatus.SCHEDULED, -120, -60)

        run(recording.id)

        assertEquals(RecordingStatus.FAILED, recordings.rows[recording.id]?.status)
        assertEquals(RecordingError.MISSED, recordings.rows[recording.id]?.error)
        assertEquals(0, engine.captures)
    }

    @Test
    fun `a recording whose stream cannot be resolved fails`() = runTest {
        val recording = stored(1, RecordingStatus.SCHEDULED, 0, 60)
        channels.streamOutcome = { Outcome.Err(AppError.NotConfigured) }

        run(recording.id)

        assertEquals(RecordingError.STREAM_FAILED, recordings.rows[recording.id]?.error)
        assertEquals(0, engine.captures)
    }

    @Test
    fun `finished recordings are never captured again`() = runTest {
        val recording = stored(1, RecordingStatus.COMPLETED, -60, 0)

        run(recording.id)
        run(999)

        assertEquals(0, engine.captures)
        assertEquals(RecordingStatus.COMPLETED, recordings.rows[recording.id]?.status)
    }

    @Test
    fun `recovery re-arms recordings that are still due`() = runTest {
        val upcoming = stored(1, RecordingStatus.SCHEDULED, 30, 90)
        val underway = stored(2, RecordingStatus.SCHEDULED, -10, 20)
        val interrupted = stored(3, RecordingStatus.RECORDING, -30, 30)

        recover()

        assertEquals(listOf(upcoming.id, underway.id, interrupted.id), scheduler.scheduled)
        assertTrue(recordings.rows.values.none { it.status == RecordingStatus.FAILED })
    }

    @Test
    fun `recovery closes out recordings whose window passed`() = runTest {
        val missed = stored(1, RecordingStatus.SCHEDULED, -120, -60)
        val cutShort = stored(2, RecordingStatus.RECORDING, -120, -60)
        val lost = stored(3, RecordingStatus.RECORDING, -120, -60)
        recordings.fileSizes[cutShort.id] = usable * 3

        recover()

        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(RecordingStatus.FAILED, recordings.rows[missed.id]?.status)
        assertEquals(RecordingError.MISSED, recordings.rows[missed.id]?.error)
        assertEquals(RecordingStatus.COMPLETED, recordings.rows[cutShort.id]?.status)
        assertEquals(RecordingError.INTERRUPTED, recordings.rows[cutShort.id]?.error)
        assertEquals(RecordingStatus.FAILED, recordings.rows[lost.id]?.status)
        assertEquals(RecordingError.INTERRUPTED, recordings.rows[lost.id]?.error)
    }

    @Test
    fun `deleting cancels or stops a recording that is not finished`() = runTest {
        val delete = DeleteRecordingUseCase(recordings, scheduler)
        val scheduled = stored(1, RecordingStatus.SCHEDULED, 30, 90)
        val running = stored(2, RecordingStatus.RECORDING, -10, 20)
        val finished = stored(3, RecordingStatus.COMPLETED, -90, -30)

        delete(scheduled.id)
        delete(running.id)
        delete(finished.id)

        assertEquals(listOf(scheduled.id), scheduler.cancelled)
        assertEquals(listOf(running.id), scheduler.stopped)
        assertTrue(recordings.rows.isEmpty())
    }
}
