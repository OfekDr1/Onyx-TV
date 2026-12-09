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
    private val showRule = SeriesRecordingRule(2, "הפיג'מות", "הפיג'מות", channelId = null, createdAtMs = now)
    private val monstersRule = SeriesRecordingRule(3, "מפלצות קטנות", "מפלצות קטנות", channelId = null, createdAtMs = now)

    private val ep83 = "83. ווקמן מהגיהנום: ..."

    private fun airing(channel: Channel, title: String, startMs: Long, description: String? = null) =
        AiringProgram(channel, EpgProgram(0, 1, channel.epgKey!!, title, description, startMs, startMs + hour))

    private fun recorded(
        title: String,
        channelId: String,
        startMs: Long,
        status: RecordingStatus = RecordingStatus.SCHEDULED,
        description: String? = null,
    ) = Recording(
        id = startMs,
        channelId = channelId,
        channelName = channelId,
        channelLogoUrl = null,
        title = title,
        description = description,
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
    fun numberlessAiringsWithoutADescriptionAreEachScheduled() {
        val titles = plan(
            listOf(
                airing(chA, "News Show", now + hour),
                airing(chA, "News Show", now + hour + 60_000L),
                airing(chA, "News Show", now + 24 * hour),
            ),
        )

        assertEquals(listOf("News Show", "News Show", "News Show"), titles)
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

    @Test
    fun aRerunOfTheSameAiringIsNotScheduledTwice() {
        assertEquals(listOf("הפיג'מות 4"), plan(listOf(airing(chA, "הפיג'מות 4", now + hour, ep83)), rule = showRule))

        val saved = recorded(formatRecordingTitle("הפיג'מות 4", ep83), "a", now + hour, description = ep83)
        assertEquals(emptyList(), plan(listOf(airing(chA, "הפיג'מות 4", now + hour, ep83)), listOf(saved), showRule))
    }

    @Test
    fun aRerunAfterTheGuideMovedTheAiringIsNotScheduledTwice() {
        val saved = recorded(formatRecordingTitle("הפיג'מות 4", ep83), "a", now + hour, description = ep83)
        val moved = airing(chA, "הפיג'מות 4", now + hour + 10 * 60_000L, ep83)

        assertEquals(emptyList(), plan(listOf(moved), listOf(saved), showRule))
    }

    @Test
    fun aSeasonOfAShowIsAnAiringOfTheShowRule() {
        assertEquals(listOf("הפיג'מות עונה 5 פרק 1"), plan(listOf(airing(chA, "הפיג'מות עונה 5 פרק 1", now + hour)), rule = showRule))
    }

    @Test
    fun anAiringWithTheSameNameAsARecordedEpisodeIsSkipped() {
        val existing = listOf(recorded("מפלצות קטנות 1 - טלוויזיה", "a", now - 2 * hour, RecordingStatus.COMPLETED))

        val titles = plan(
            listOf(
                airing(chA, "מפלצות קטנות 1 - טלוויזיה", now + hour),
                airing(chA, "מפלצות קטנות 2 - טלוויזיה", now + 2 * hour),
                airing(chB, "מפלצות קטנות 1 - חדשות", now + 3 * hour),
            ),
            existing,
            monstersRule,
        )

        assertEquals(listOf("מפלצות קטנות 2 - טלוויזיה", "מפלצות קטנות 1 - חדשות"), titles)
    }

    @Test
    fun aNumberlessAiringIsSkippedWhenItsLongDescriptionWasAlreadyTaken() {
        val daily = "Daily news from the studio"
        val existing = listOf(recorded("News Show", "a", now - 24 * hour, RecordingStatus.COMPLETED, description = daily))

        val titles = plan(
            listOf(
                airing(chA, "News Show", now + hour, daily),
                airing(chA, "News Show", now + 2 * hour, "Short"),
                airing(chA, "News Show", now + 3 * hour),
            ),
            existing,
        )

        assertEquals(listOf("News Show", "News Show"), titles)
    }

    @Test
    fun aNumberedAiringIsNotSkippedBecauseAnotherEpisodeSharesItsDescription() {
        val shared = "The same generic description text"
        val existing = listOf(recorded("News Show S01E04", "a", now - 24 * hour, RecordingStatus.COMPLETED, description = shared))

        assertEquals(listOf("News Show S01E05"), plan(listOf(airing(chA, "News Show S01E05", now + hour, shared)), existing))
    }

    @Test
    fun otherShowsEpisodesDoNotBlockThisSeries() {
        val existing = listOf(recorded("Other Show S01E02", "b", now + 4 * hour))

        assertEquals(listOf("News Show S01E02"), plan(listOf(airing(chA, "News Show S01E02", now + hour)), existing))
    }
}
