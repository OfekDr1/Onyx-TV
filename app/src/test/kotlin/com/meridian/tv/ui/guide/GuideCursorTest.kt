package com.meridian.tv.ui.guide

import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.TimelineScale
import com.meridian.domain.model.EpgProgram
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCursorTest {
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = 1_750_000_000_000L
    private val window = EpgWindow.around(now, zone)
    private val scale = TimelineScale(window.startMs, window.endMs, pxPerHour = 600f)
    private val viewport = 1_300f

    private fun program(id: Long, startHour: Double, endHour: Double) = EpgProgram(
        id = id,
        sourceId = 1,
        channelKey = "ch",
        title = "Program $id",
        description = null,
        startMs = window.todayStartMs + (startHour * hour).toLong(),
        endMs = window.todayStartMs + (endHour * hour).toLong(),
    )

    private val row = listOf(program(1, 8.0, 9.0), program(2, 9.0, 10.5), program(3, 12.0, 13.0))

    @Test
    fun highlightsTheProgramCoveringTheCursor() {
        val cursor = window.todayStartMs + (9.75 * hour).toLong()
        assertEquals(2L, GuideCursor.focusProgram(row, cursor)?.id)
    }

    @Test
    fun cursorInAGapPicksTheNearestProgram() {
        assertEquals(2L, GuideCursor.focusProgram(row, window.todayStartMs + (10.75 * hour).toLong())?.id)
        assertEquals(3L, GuideCursor.focusProgram(row, window.todayStartMs + (11.75 * hour).toLong())?.id)
        assertEquals(1L, GuideCursor.focusProgram(row, window.todayStartMs + 2 * hour)?.id)
        assertEquals(3L, GuideCursor.focusProgram(row, window.todayStartMs + 20 * hour)?.id)
        assertNull(GuideCursor.focusProgram(emptyList(), now))
    }

    @Test
    fun steppingMovesToTheNeighbourAndStopsAtTheEnds() {
        val onSecond = window.todayStartMs + (9.5 * hour).toLong()
        assertEquals(row[2].startMs, GuideCursor.step(row, onSecond, forward = true, window = window))
        assertEquals(row[0].startMs, GuideCursor.step(row, onSecond, forward = false, window = window))
        assertNull(GuideCursor.step(row, row[0].startMs, forward = false, window = window))
        assertNull(GuideCursor.step(row, row[2].startMs, forward = true, window = window))
        assertNull(GuideCursor.step(emptyList(), now, forward = true, window = window))
    }

    @Test
    fun steppingLandsOnAProgramThatTheCursorThenSelects() {
        var cursor = row[0].startMs
        val visited = ArrayList<Long>()
        while (true) {
            visited += GuideCursor.focusProgram(row, cursor)!!.id
            cursor = GuideCursor.step(row, cursor, forward = true, window = window) ?: break
        }
        assertEquals(listOf(1L, 2L, 3L), visited)
    }

    @Test
    fun aProgramThatBeganBeforeTheWindowIsAnchoredAtTheWindowStart() {
        val overnight = EpgProgram(9, 1, "ch", "Overnight", null, window.startMs - hour, window.startMs + hour)
        assertEquals(window.startMs, GuideCursor.anchorOf(overnight, window))
        assertEquals(9L, GuideCursor.focusProgram(listOf(overnight), GuideCursor.anchorOf(overnight, window))?.id)
    }

    @Test
    fun scrollStaysPutWhileTheProgramStartIsComfortablyVisible() {
        val scroll = scale.xOf(row[0].startMs)
        assertEquals(scroll, GuideCursor.scrollFor(scale, row[1], scroll, viewport), 0.01f)
    }

    @Test
    fun scrollFollowsAProgramOutsideTheViewport() {
        val scroll = scale.xOf(row[0].startMs)
        val forward = GuideCursor.scrollFor(scale, row[2], scroll, viewport)
        assertEquals(scale.xOf(row[2].startMs) - viewport * GuideCursor.ANCHOR, forward, 0.5f)

        val backward = GuideCursor.scrollFor(scale, row[0], forward, viewport)
        assertEquals(scale.xOf(row[0].startMs) - viewport * GuideCursor.ANCHOR, backward, 0.5f)
        assertTrue(scale.xOf(row[0].startMs) >= backward)
    }

    @Test
    fun cellsTicksAndTheNowMarkerShareOnePixelGrid() {
        val scroll = scale.scrollTo(now, viewport, GuideCursor.ANCHOR)
        // Adjacent programmes meet on exactly the pixel their shared boundary maps to.
        val first = scale.cell(row[0].startMs, row[0].endMs, scale.xOf(row[0].startMs) - 40f, viewport)
        val second = scale.cell(row[1].startMs, row[1].endMs, scale.xOf(row[0].startMs) - 40f, viewport)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(first!!.right, second!!.left)
        assertEquals(scale.screenX(row[1].startMs, scale.xOf(row[0].startMs) - 40f), second.left)

        // A programme starting on a half-hour tick starts on that tick's pixel.
        val tick = scale.ticks(30 * 60_000L).first { it >= now }
        val onTick = EpgProgram(5, 1, "ch", "On the tick", null, tick, tick + hour)
        assertEquals(scale.screenX(tick, scroll), scale.cell(onTick.startMs, onTick.endMs, scroll, viewport)!!.left)

        // The now marker falls inside the cell of the programme that is airing.
        val airing = EpgProgram(6, 1, "ch", "Airing", null, now - 10 * 60_000L, now + 20 * 60_000L)
        val cell = scale.cell(airing.startMs, airing.endMs, scroll, viewport)!!
        val marker = scale.screenX(now, scroll)
        assertTrue(marker in cell.left..cell.right)
        assertEquals((viewport * GuideCursor.ANCHOR).toInt().toFloat(), marker.toFloat(), 1f)
    }

    @Test
    fun composeRangeCoversTheViewportWithMarginAndFiltersPrograms() {
        val scroll = scale.xOf(row[1].startMs)
        val range = GuideCursor.composeRange(scale, scroll, viewport)
        assertTrue(range.first < scale.visibleStartMs(scroll))
        assertTrue(range.last > scale.visibleEndMs(scroll, viewport))
        val far = program(7, 40.0, 41.0)
        assertEquals(listOf(1L, 2L, 3L), GuideCursor.visibleIn(row + far, range).map { it.id })
    }
}
