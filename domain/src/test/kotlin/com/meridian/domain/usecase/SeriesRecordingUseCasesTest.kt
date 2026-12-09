package com.meridian.domain.usecase

import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SeriesRecordingUseCasesTest {
    private val hour = 3_600_000L
    private val now = 20 * 86_400_000L + 12 * hour

    private val channel = Channel(id = "a", sourceId = 1, number = 1, name = "Channel A", epgChannelId = "a.tv")

    private fun program(title: String, startMs: Long, description: String? = null) =
        EpgProgram(startMs, 1, "a.tv", title, description, startMs, startMs + hour)

    private fun recording(id: Long, title: String, startMs: Long, status: RecordingStatus) = Recording(
        id = id,
        channelId = "a",
        channelName = "Channel A",
        channelLogoUrl = null,
        title = title,
        description = null,
        startMs = startMs,
        endMs = startMs + hour,
        status = status,
    )

    private class Harness(epg: List<EpgProgram>, recordings: FakeRecordingRepository = FakeRecordingRepository()) {
        val rules = FakeSeriesRecordingRepository()
        val recordings = recordings
        val scheduler = FakeRecordingScheduler()
        val clock = FakeClock(20 * 86_400_000L + 12 * 3_600_000L)
        val epgRepo = FakeEpgRepository(epg)
        val channels = FakeChannelRepository(listOf(Channel(id = "a", sourceId = 1, number = 1, name = "Channel A", epgChannelId = "a.tv")))
        private val scheduleProgram = ScheduleProgramRecordingUseCase(recordings, scheduler, clock)
        val apply = ApplySeriesRecordingRulesUseCase(rules, recordings, channels, epgRepo, scheduleProgram, clock)
        val schedule = ScheduleSeriesRecordingUseCase(rules, apply, clock)
        val cancel = CancelSeriesRecordingUseCase(rules, recordings, scheduler, clock)
    }

    @Test
    fun recordingASeriesSchedulesTheGuideAiringsAndKeepsOneRule() = runTest {
        val h = Harness(
            listOf(
                program("News Show - פרק 3", 20 * 86_400_000L + 13 * hour),
                program("News Show - פרק 4", 20 * 86_400_000L + 14 * hour),
            ),
        )

        val result = assertIs<ScheduleSeriesResult.Scheduled>(h.schedule(channel, program("News Show - פרק 3", 20 * 86_400_000L + 13 * hour)))

        assertEquals("news show", result.rule.normalizedShowTitle)
        assertEquals("News Show", result.rule.displayTitle)
        assertEquals("a", result.rule.channelId)
        assertEquals(2, result.episodes)
        assertEquals(2, h.scheduler.scheduled.size)

        val again = h.schedule(channel, program("News Show - פרק 5", 20 * 86_400_000L + 15 * hour))
        assertIs<ScheduleSeriesResult.AlreadyRecording>(again)
        assertEquals(1, h.rules.rules().size)
    }

    @Test
    fun aSeriesStartedFromAFinishedRecordingUsesItsChannel() = runTest {
        val h = Harness(listOf(program("News Show - פרק 3", now + hour)))
        val source = FakeSourceRepository(IptvSource(id = 1, name = "Source", type = SourceType.M3U))
        val start = ScheduleSeriesFromRecordingUseCase(h.rules, source, h.apply, h.clock)

        val result = assertIs<ScheduleSeriesResult.Scheduled>(start(recording(7, "News Show - פרק 2", now - hour, RecordingStatus.COMPLETED)))

        assertEquals("news show", result.rule.normalizedShowTitle)
        assertEquals("a", result.rule.channelId)
        assertEquals(1, result.episodes)
        assertIs<ScheduleSeriesResult.AlreadyRecording>(start(recording(8, "News Show - פרק 5", now, RecordingStatus.COMPLETED)))
        assertEquals(1, h.rules.rules().size)
    }

    @Test
    fun aProgrammeWithoutATitleCannotStartASeries() = runTest {
        val h = Harness(emptyList())

        assertEquals(ScheduleSeriesResult.Untitled, h.schedule(channel, program("  ", now + hour)))
        assertTrue(h.rules.rules().isEmpty())
    }

    @Test
    fun aGuideSyncSchedulesNewAiringsOnly() = runTest {
        val h = Harness(
            listOf(
                program("News Show S01E01", now + hour),
                program("News Show S01E02", now + 2 * hour),
            ),
            recordings = FakeRecordingRepository().apply {
                put(recording(9, "News Show S01E01", now + hour, RecordingStatus.SCHEDULED))
            },
        )
        h.rules.add(SeriesRecordingRule(0, "news show", "News Show", channelId = null, createdAtMs = now))

        assertEquals(1, h.apply(sourceId = 1))
        assertEquals(listOf(10L), h.scheduler.scheduled)
    }

    @Test
    fun cancellingASeriesKeepsRecordingsUnderWayOrFinished() = runTest {
        val h = Harness(emptyList())
        val rule = h.rules.add(SeriesRecordingRule(0, "news show", "News Show", channelId = "a", createdAtMs = now))
        h.recordings.put(recording(1, "News Show - פרק 5", now + 5 * hour, RecordingStatus.SCHEDULED))
        h.recordings.put(recording(2, "News Show - פרק 4", now - 3 * hour, RecordingStatus.COMPLETED))
        h.recordings.put(recording(3, "News Show - פרק 6", now + 6 * hour, RecordingStatus.SCHEDULED))
        h.recordings.put(recording(4, "Other Show", now + 6 * hour, RecordingStatus.SCHEDULED))

        h.cancel(rule.id)

        assertTrue(h.rules.rules().isEmpty())
        assertEquals(listOf(1L, 3L), h.scheduler.cancelled)
        assertEquals(listOf(2L, 4L), h.recordings.rows.keys.toList())
    }

    @Test
    fun aSeriesIsNamedByItsShowWhateverSeasonStartedIt() = runTest {
        val h = Harness(emptyList())

        val result = assertIs<ScheduleSeriesResult.Scheduled>(
            h.schedule(channel, program("הפיג'מות 4", now + hour, "83. ווקמן מהגיהנום: ...")),
        )

        assertEquals("הפיג'מות", result.rule.normalizedShowTitle)
        assertEquals("הפיג'מות", result.rule.displayTitle)
        assertIs<ScheduleSeriesResult.AlreadyRecording>(h.schedule(channel, program("הפיג'מות עונה 5 פרק 1", now + 2 * hour)))
        assertEquals(1, h.rules.rules().size)
    }

    @Test
    fun aRerunOfTheGuideSchedulesAnEpisodeOnlyOnce() = runTest {
        val h = Harness(listOf(program("הפיג'מות 4", now + hour, "83. ווקמן מהגיהנום: ...")))
        h.rules.add(SeriesRecordingRule(0, "הפיג'מות", "הפיג'מות", channelId = null, createdAtMs = now))

        assertEquals(1, h.apply(sourceId = 1))
        assertEquals(0, h.apply(sourceId = 1))
        assertEquals(listOf("הפיג'מות עונה 4 פרק 83"), h.recordings.rows.values.map { it.title })
    }
}
