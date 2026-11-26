package com.meridian.domain.logic

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EpgWindowTest {
    private val hour = 3_600_000L
    private val jerusalem = ZoneId.of("Asia/Jerusalem")
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(zone: ZoneId, year: Int, month: Int, day: Int, hour: Int, minute: Int = 0, second: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, minute, second, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `window spans yesterday today and tomorrow in local time`() {
        val window = EpgWindow.around(at(jerusalem, 2026, 11, 25, 14, 30), jerusalem)

        assertEquals(at(jerusalem, 2026, 11, 24, 0), window.startMs)
        assertEquals(at(jerusalem, 2026, 11, 25, 0), window.todayStartMs)
        assertEquals(at(jerusalem, 2026, 11, 26, 0), window.tomorrowStartMs)
        assertEquals(at(jerusalem, 2026, 11, 27, 0), window.endMs)
        assertEquals(72 * hour, window.durationMs)
    }

    @Test
    fun `window always reaches at least 24 hours back and 24 hours ahead`() {
        val moments = listOf(
            at(jerusalem, 2026, 11, 25, 0, 0, 0),
            at(jerusalem, 2026, 11, 25, 0, 0, 1),
            at(jerusalem, 2026, 11, 25, 12, 0),
            at(jerusalem, 2026, 11, 25, 23, 59, 59),
        )
        for (now in moments) {
            val window = EpgWindow.around(now, jerusalem)
            assertTrue(now - window.startMs >= 24 * hour, "past coverage at $now")
            assertTrue(window.endMs - now >= 24 * hour, "future coverage at $now")
            assertTrue(now in window)
        }
    }

    @Test
    fun `window rolls forward at local midnight`() {
        val before = EpgWindow.around(at(jerusalem, 2026, 11, 25, 23, 59, 59), jerusalem)
        val after = EpgWindow.around(at(jerusalem, 2026, 11, 26, 0, 0, 0), jerusalem)

        assertEquals(before.todayStartMs, after.startMs)
        assertEquals(before.endMs, after.tomorrowStartMs)
    }

    @Test
    fun `window follows local days across daylight saving changes`() {
        val springForward = EpgWindow.around(at(berlin, 2026, 3, 29, 12), berlin)
        val fallBack = EpgWindow.around(at(berlin, 2026, 10, 25, 12), berlin)

        assertEquals(71 * hour, springForward.durationMs)
        assertEquals(73 * hour, fallBack.durationMs)
        assertEquals(at(berlin, 2026, 3, 28, 0), springForward.startMs)
        assertEquals(at(berlin, 2026, 3, 31, 0), springForward.endMs)
    }

    @Test
    fun `day lookup uses half open day boundaries`() {
        val window = EpgWindow.around(at(jerusalem, 2026, 11, 25, 10), jerusalem)

        assertEquals(EpgDay.YESTERDAY, window.dayOf(window.startMs))
        assertEquals(EpgDay.YESTERDAY, window.dayOf(window.todayStartMs - 1))
        assertEquals(EpgDay.TODAY, window.dayOf(window.todayStartMs))
        assertEquals(EpgDay.TODAY, window.dayOf(window.tomorrowStartMs - 1))
        assertEquals(EpgDay.TOMORROW, window.dayOf(window.tomorrowStartMs))
        assertEquals(window.todayStartMs, window.startOf(EpgDay.TODAY))
        assertFalse(window.endMs in window)
    }

    @Test
    fun `retention keeps seven days of history and stores seven days ahead`() {
        val now = at(jerusalem, 2026, 11, 25, 14, 30)
        val cutoff = EpgWindow.retentionCutoff(now)

        assertEquals(now - 168 * hour, cutoff)
        assertEquals(now + 168 * hour, EpgWindow.storageHorizon(now))
        // The default window always falls inside the retention period.
        assertTrue(EpgWindow.around(now, jerusalem).startMs > cutoff)
        assertTrue(EpgWindow.around(at(jerusalem, 2026, 11, 25, 23, 59, 59), jerusalem).startMs > cutoff)
    }

    @Test
    fun `window grows to cover the stored programmes`() {
        val now = at(jerusalem, 2026, 11, 25, 14, 30)
        val window = EpgWindow.spanning(
            now,
            jerusalem,
            earliestMs = at(jerusalem, 2026, 11, 21, 6),
            latestMs = at(jerusalem, 2026, 11, 28, 3),
        )

        assertEquals(at(jerusalem, 2026, 11, 21, 0), window.startMs)
        assertEquals(at(jerusalem, 2026, 11, 29, 0), window.endMs)
        assertEquals(-4..3, window.dayOffsets)
        assertEquals(8, window.dayStarts.size)
        assertEquals(at(jerusalem, 2026, 11, 25, 0), window.todayStartMs)
        assertEquals(at(jerusalem, 2026, 11, 26, 0), window.tomorrowStartMs)
    }

    @Test
    fun `window is clamped to seven days each way and one day at least`() {
        val now = at(jerusalem, 2026, 11, 25, 14, 30)
        val wide = EpgWindow.spanning(now, jerusalem, now - 30 * 24 * hour, now + 30 * 24 * hour)
        assertEquals(-7..7, wide.dayOffsets)
        assertEquals(at(jerusalem, 2026, 11, 18, 0), wide.startMs)
        assertEquals(at(jerusalem, 2026, 12, 3, 0), wide.endMs)

        val narrow = EpgWindow.spanning(now, jerusalem, now - hour, now + hour)
        assertEquals(EpgWindow.around(now, jerusalem), narrow)
        assertEquals(-1..1, EpgWindow.spanning(now, jerusalem, null, null).dayOffsets)
    }

    @Test
    fun `a guide ending exactly at midnight does not add an empty day`() {
        val now = at(jerusalem, 2026, 11, 25, 14, 30)
        val window = EpgWindow.spanning(now, jerusalem, now, at(jerusalem, 2026, 11, 28, 0))

        assertEquals(2, window.daysAhead)
        assertEquals(at(jerusalem, 2026, 11, 28, 0), window.endMs)
    }

    @Test
    fun `day offsets map instants to days and back`() {
        val now = at(jerusalem, 2026, 11, 25, 14, 30)
        val window = EpgWindow.spanning(now, jerusalem, now - 3 * 24 * hour, now + 2 * 24 * hour)

        assertEquals(0, window.dayOffsetOf(now))
        assertEquals(-3, window.dayOffsetOf(window.startMs))
        assertEquals(-1, window.dayOffsetOf(window.todayStartMs - 1))
        assertEquals(2, window.dayOffsetOf(window.endMs - 1))
        assertEquals(at(jerusalem, 2026, 11, 23, 0), window.startOfDay(-2))
        assertEquals(window.startMs, window.startOfDay(-99))
        assertEquals(at(jerusalem, 2026, 11, 24, 0), window.startOf(EpgDay.YESTERDAY))
    }
}
