package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import kotlin.test.Test
import kotlin.test.assertEquals

class SeriesRecordingPlannerTest {
    private val hour = 3_600_000L
    private val day = 86_400_000L

    /** Midday, so an hour or a minute later stays on the same day. */
    private val now = 20 * day + 12 * hour

    private val chA = Channel(id = "a", sourceId = 1, number = 1, name = "Channel A", epgChannelId = "a.tv")
    private val chB = Channel(id = "b", sourceId = 1, number = 2, name = "Channel B", epgChannelId = "b.tv")

    private val rule = SeriesRecordingRule(1, "news show", "News Show", channelId = null, createdAtMs = now)

    private fun airing(channel: Channel, title: String, startMs: Long, lengthMs: Long = hour) =
        AiringProgram(channel, EpgProgram(0, 1, channel.epgKey!!, title, null, startMs, startMs + lengthMs))

    private fun recorded(title: String, channelId: String, startMs: Long, status: RecordingStatus = RecordingStatus.SCHEDULED) =
        Recording(
            id = startMs,
            channelId = channelId,
            channelName = channelId,
            channelLogoUrl = null,
            title = title,
            description = null,
            startMs = startMs,
            endMs = startMs + hour,
            status = status,
        )

    private fun plan(
        candidates: List<AiringProgram>,
        existing: List<Recording> = emptyList(),
        rule: SeriesRecordingRule = this.rule,
    ) = SeriesRecordingPlanner.plan(rule, candidates, existing, now).map { it.program.title }

    @Test
    fun anEpisodeAiringOnTwoChannelsIsScheduledOnce() {
        val picks = SeriesRecordingPlanner.plan(
            rule,
            listOf(
                airing(chA, "News Show - פרק 1", now + hour),
                airing(chA, "News Show - פרק 2", now + 2 * hour),
                airing(chB, "News Show - פרק 2", now + 2 * hour),
            ),
            emptyList(),
            now,
        )

        assertEquals(listOf("a" to "News Show - פרק 1", "a" to "News Show - פרק 2"), picks.map { it.channel.id to it.program.title })
    }

    @Test
    fun episodesAlreadyRecordedOrScheduledAreSkipped() {
        val existing = listOf(
            recorded("News Show S01E02", "a", now - 3 * hour, RecordingStatus.COMPLETED),
            recorded("News Show S01E03", "a", now + 3 * hour),
        )

        val titles = plan(
            listOf(
                airing(chA, "News Show S01E02", now + hour),
                airing(chA, "News Show S01E03", now + 3 * hour),
                airing(chA, "News Show S01E04", now + 4 * hour),
            ),
            existing,
        )

        assertEquals(listOf("News Show S01E04"), titles)
    }

    @Test
    fun aSameSlotIsSkippedEvenWhenItsTitleDiffers() {
        val existing = listOf(recorded("Other Show", "a", now + hour))

        assertEquals(emptyList(), plan(listOf(airing(chA, "News Show - פרק 9", now + hour)), existing))
    }

    @Test
    fun failedRecordingsDoNotBlockAnotherTry() {
        val existing = listOf(recorded("News Show S01E01", "a", now - 5 * hour, RecordingStatus.FAILED))

        assertEquals(listOf("News Show S01E01"), plan(listOf(airing(chA, "News Show S01E01", now + hour)), existing))
    }

    @Test
    fun episodesWithoutNumbersAreKeptPerAirDay() {
        val titles = plan(
            listOf(
                airing(chA, "News Show", now + hour),
                airing(chA, "News Show", now + hour + 60_000L),
                airing(chA, "News Show", now + 24 * hour),
            ),
        )

        assertEquals(listOf("News Show", "News Show"), titles)
    }

    @Test
    fun aChannelRuleIgnoresOtherChannels() {
        val onA = rule.copy(channelId = "a")

        assertEquals(emptyList(), plan(listOf(airing(chB, "News Show - פרק 1", now + hour)), rule = onA))
        assertEquals(listOf("News Show - פרק 1"), plan(listOf(airing(chA, "News Show - פרק 1", now + hour)), rule = onA))
    }

    @Test
    fun endedAndUnrelatedProgrammesAreIgnored() {
        val picks = plan(
            listOf(
                airing(chA, "News Show - פרק 1", now - 2 * hour),
                airing(chA, "Other Show - פרק 1", now + hour),
            ),
        )

        assertEquals(emptyList(), picks)
    }
}
