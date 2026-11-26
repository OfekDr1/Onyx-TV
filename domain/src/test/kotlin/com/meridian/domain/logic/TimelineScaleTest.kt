package com.meridian.domain.logic

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelineScaleTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val origin = 1_795_000_000_000L
    private val scale = TimelineScale(origin, origin + 72 * hour, pxPerHour = 320f)
    private val viewport = 1_400f
    private val scrolls = listOf(0f, 13.37f, 480f, 1_234.5f, 9_999.99f, 21_000.25f)

    @Test
    fun `time maps linearly to distance from the origin`() {
        assertEquals(0f, scale.xOf(origin))
        assertEquals(320f, scale.xOf(origin + hour))
        assertEquals(160f, scale.xOf(origin + 30 * minute))
        assertEquals(72 * 320f, scale.totalWidth)
        assertEquals(-160f, scale.xOf(origin - 30 * minute))
    }

    @Test
    fun `position maps back to the same instant`() {
        for (offset in listOf(0L, 7 * minute, 59 * minute + 59_000, 36 * hour + 17 * minute, 72 * hour)) {
            val time = origin + offset
            val roundTrip = scale.timeAt(scale.xOf(time))
            assertTrue(abs(roundTrip - time) < 1_000, "round trip drifted for offset $offset")
        }
    }

    @Test
    fun `adjacent programs share an exact pixel boundary at every scroll offset`() {
        val durations = listOf(7, 13, 25, 55, 90, 5, 120, 31, 44, 180).map { it * minute }
        for (scroll in scrolls) {
            var start = origin + 3 * minute
            var previousRight: Int? = null
            for (duration in durations) {
                val end = start + duration
                val left = scale.screenX(start, scroll)
                val right = scale.screenX(end, scroll)
                previousRight?.let { assertEquals(it, left, "gap or overlap at scroll $scroll") }
                assertTrue(right >= left)
                previousRight = right
                start = end
            }
        }
    }

    @Test
    fun `now marker always falls inside the airing program cell`() {
        val start = origin + 26 * hour + 10 * minute
        val end = start + 50 * minute
        for (scroll in scrolls) {
            for (now in listOf(start, start + 1, start + 25 * minute, end - 1)) {
                val marker = scale.screenX(now, scroll)
                assertTrue(marker >= scale.screenX(start, scroll), "marker before cell start")
                assertTrue(marker <= scale.screenX(end, scroll), "marker after cell end")
            }
        }
    }

    @Test
    fun `axis ticks land on the same pixels as program boundaries`() {
        val ticks = scale.ticks(30 * minute)

        assertEquals(72 * 2 + 1, ticks.size)
        assertEquals(origin, ticks.first())
        assertEquals(origin + 72 * hour, ticks.last())
        for (scroll in scrolls) {
            ticks.forEachIndexed { index, tick ->
                // A program starting on a half-hour boundary must align with that tick.
                val programStart = origin + index * 30 * minute
                assertEquals(scale.screenX(programStart, scroll), scale.screenX(tick, scroll))
            }
        }
        assertEquals(160, scale.screenX(ticks[1], 0f) - scale.screenX(ticks[0], 0f))
    }

    @Test
    fun `cells are clipped to the viewport and dropped when off screen`() {
        val scroll = scale.xOf(origin + 10 * hour)

        val straddlingStart = scale.cell(origin + 9 * hour + 30 * minute, origin + 10 * hour + 30 * minute, scroll, viewport)
        assertNotNull(straddlingStart)
        assertEquals(0, straddlingStart.left)
        assertEquals(160, straddlingStart.right)

        val straddlingEnd = scale.cell(origin + 14 * hour, origin + 16 * hour, scroll, viewport)
        assertNotNull(straddlingEnd)
        assertEquals(1_280, straddlingEnd.left)
        assertEquals(1_400, straddlingEnd.right)

        assertNull(scale.cell(origin + 8 * hour, origin + 10 * hour, scroll, viewport))
        assertNull(scale.cell(origin + 20 * hour, origin + 21 * hour, scroll, viewport))
    }

    @Test
    fun `scroll is clamped to the timeline`() {
        assertEquals(0f, scale.clampScroll(-50f, viewport))
        assertEquals(scale.totalWidth - viewport, scale.clampScroll(1e9f, viewport))
        assertEquals(0f, scale.scrollTo(origin, viewport, anchorFraction = 0.25f))
        assertEquals(
            scale.xOf(origin + 36 * hour) - viewport * 0.25f,
            scale.scrollTo(origin + 36 * hour, viewport, anchorFraction = 0.25f),
        )
        assertEquals(scale.maxScroll(viewport), scale.scrollTo(origin + 72 * hour, viewport, 0.25f))
    }

    @Test
    fun `visible range matches the scroll offset`() {
        val scroll = scale.xOf(origin + 12 * hour)

        assertEquals(origin + 12 * hour, scale.visibleStartMs(scroll))
        assertEquals(origin + 12 * hour + scale.durationOf(viewport), scale.visibleEndMs(scroll, viewport))
    }

    @Test
    fun `invalid scales are rejected`() {
        assertFailsWith<IllegalArgumentException> { TimelineScale(origin, origin, 320f) }
        assertFailsWith<IllegalArgumentException> { TimelineScale(origin, origin + hour, 0f) }
    }
}
