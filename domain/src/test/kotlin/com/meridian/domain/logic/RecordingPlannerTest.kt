package com.meridian.domain.logic

import com.meridian.domain.model.EpgProgram
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingPlannerTest {
    private val minute = 60_000L
    private val now = 1_795_000_000_000L
    private val zone = ZoneId.of("Asia/Jerusalem")

    private fun program(startMin: Long, endMin: Long) =
        EpgProgram(1, 1, "ch", "Show", null, now + startMin * minute, now + endMin * minute)

    @Test
    fun `airing and future programs can be recorded but past ones cannot`() {
        assertTrue(RecordingPlanner.canRecord(program(-10, 20), now))
        assertTrue(RecordingPlanner.canRecord(program(30, 60), now))
        assertFalse(RecordingPlanner.canRecord(program(-60, -1), now))
        assertFalse(RecordingPlanner.canRecord(program(-60, 0), now))
    }

    @Test
    fun `instant recording runs until the airing program ends`() {
        val airing = program(-20, 40)

        assertEquals(TimeWindow(now, airing.endMs), RecordingPlanner.instantWindow(now, airing))
    }

    @Test
    fun `instant recording uses the default length without usable guide data`() {
        val default = TimeWindow(now, now + RecordingPlanner.DEFAULT_INSTANT_DURATION_MS)

        assertEquals(default, RecordingPlanner.instantWindow(now, null))
        // A program that is about to end, or has not started, says nothing about what to record.
        assertEquals(default, RecordingPlanner.instantWindow(now, program(-59, 0)))
        assertEquals(default, RecordingPlanner.instantWindow(now, program(5, 65)))
    }

    @Test
    fun `capture is armed early and padded at the end`() {
        assertEquals(now - RecordingPlanner.START_LEAD_MS, RecordingPlanner.armTimeMs(now))
        assertTrue(RecordingPlanner.END_PADDING_MS > 0)
    }

    @Test
    fun `file names are safe and keep non-latin titles`() {
        val start = ZonedDateTime.of(2026, 11, 25, 20, 5, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(
            "News at 8 Live - Channel 12 - 20261125-2005",
            RecordingPlanner.fileBaseName("News: at 8 / \"Live\"?", "Channel\t12", start, zone),
        )
        assertEquals(
            "חדשות הערב - כאן 11 - 20261125-2005",
            RecordingPlanner.fileBaseName("חדשות הערב", "כאן 11", start, zone),
        )
        assertEquals("20261125-2005", RecordingPlanner.fileBaseName("???", "", start, zone))
    }

    @Test
    fun `long titles are truncated`() {
        val name = RecordingPlanner.fileBaseName("x".repeat(500), "y".repeat(500), now, zone)

        assertTrue(name.length < 150)
    }
}
