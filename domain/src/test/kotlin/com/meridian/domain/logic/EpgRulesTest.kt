package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.ProgramAction
import com.meridian.domain.model.ProgramHit
import com.meridian.domain.model.ProgramTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpgRulesTest {
    private val minute = 60_000L
    private val now = 1_795_000_000_000L

    private fun program(id: Long, startMin: Long, endMin: Long, title: String = "P$id") =
        EpgProgram(id, 1, "ch", title, null, now + startMin * minute, now + endMin * minute)

    @Test
    fun `past programs offer only catch-up`() {
        val past = program(1, -90, -30)

        assertEquals(ProgramTiming.PAST, past.timingAt(now))
        assertEquals(listOf(ProgramAction.WATCH_CATCHUP), ProgramActionPolicy.actionsFor(past, now))
    }

    @Test
    fun `airing programs offer watch live and record`() {
        val airing = program(1, -10, 20)

        assertEquals(ProgramTiming.AIRING, airing.timingAt(now))
        assertEquals(
            listOf(ProgramAction.WATCH_LIVE, ProgramAction.RECORD),
            ProgramActionPolicy.actionsFor(airing, now),
        )
    }

    @Test
    fun `future programs offer only record and never a watch action`() {
        val future = program(1, 30, 90)
        val actions = ProgramActionPolicy.actionsFor(future, now)

        assertEquals(ProgramTiming.FUTURE, future.timingAt(now))
        assertEquals(listOf(ProgramAction.RECORD), actions)
        assertFalse(ProgramAction.WATCH_LIVE in actions)
        assertFalse(ProgramAction.WATCH_CATCHUP in actions)
    }

    @Test
    fun `timing boundaries are start inclusive and end exclusive`() {
        val program = program(1, 0, 30)

        assertEquals(ProgramTiming.FUTURE, program.timingAt(program.startMs - 1))
        assertEquals(ProgramTiming.AIRING, program.timingAt(program.startMs))
        assertEquals(ProgramTiming.AIRING, program.timingAt(program.endMs - 1))
        assertEquals(ProgramTiming.PAST, program.timingAt(program.endMs))
    }

    @Test
    fun `every timing maps to exactly the specified actions`() {
        assertEquals(
            mapOf(
                ProgramTiming.PAST to listOf(ProgramAction.WATCH_CATCHUP),
                ProgramTiming.AIRING to listOf(ProgramAction.WATCH_LIVE, ProgramAction.RECORD),
                ProgramTiming.FUTURE to listOf(ProgramAction.RECORD),
            ),
            ProgramTiming.entries.associateWith(ProgramActionPolicy::actionsFor),
        )
    }

    @Test
    fun `progress is clamped to the program duration`() {
        val program = program(1, -15, 45)

        assertEquals(0.25f, program.progressAt(now))
        assertEquals(0f, program.progressAt(program.startMs - minute))
        assertEquals(1f, program.progressAt(program.endMs + minute))
    }

    @Test
    fun `normalize sorts programs and trims overlaps`() {
        val normalized = EpgTimeline.normalize(
            listOf(
                program(3, 60, 120),
                program(1, 0, 70),
                program(2, 30, 60),
                program(4, 200, 200),
                program(5, 150, 140),
            ),
        )

        assertEquals(listOf(1L, 2L, 3L), normalized.map { it.id })
        assertEquals(now + 30 * minute, normalized[0].endMs)
        for (i in 1 until normalized.size) {
            assertTrue(normalized[i].startMs >= normalized[i - 1].endMs)
        }
    }

    @Test
    fun `normalize keeps the newest row when two programs share a start`() {
        val normalized = EpgTimeline.normalize(listOf(program(7, 0, 30, "old"), program(9, 0, 45, "new")))

        assertEquals(listOf("new"), normalized.map { it.title })
    }

    @Test
    fun `program lookup finds the cell covering an instant`() {
        val programs = listOf(program(1, 0, 30), program(2, 30, 60), program(3, 90, 120))

        assertEquals(0, EpgTimeline.indexAt(programs, now))
        assertEquals(1, EpgTimeline.indexAt(programs, now + 30 * minute))
        assertEquals(1, EpgTimeline.indexAt(programs, now + 59 * minute))
        assertEquals(-1, EpgTimeline.indexAt(programs, now + 75 * minute))
        assertEquals(2, EpgTimeline.indexAt(programs, now + 119 * minute))
        assertEquals(-1, EpgTimeline.indexAt(programs, now + 120 * minute))
        assertNull(EpgTimeline.programAt(emptyList(), now))
    }

    @Test
    fun `schedules without a recent past are flagged for backfill`() {
        assertTrue(EpgTimeline.lacksHistory(emptyList(), now))
        assertTrue(EpgTimeline.lacksHistory(listOf(program(1, -60, 0)), now))
        assertFalse(EpgTimeline.lacksHistory(listOf(program(1, -600, -540)), now))
    }

    @Test
    fun `search results list airing then upcoming then most recent past`() {
        val channel = Channel(id = "c", sourceId = 1, number = 1, name = "Channel")
        val hits = listOf(
            program(1, -300, -240),
            program(2, 120, 180),
            program(3, -10, 20),
            program(4, -100, -40),
            program(5, 30, 60),
        ).map { ProgramHit(it, channel) }

        assertEquals(listOf(3L, 5L, 2L, 4L, 1L), SearchRanking.orderPrograms(hits, now).map { it.program.id })
    }
}
