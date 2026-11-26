package com.meridian.domain.logic

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class EpgDayRangeTest {
    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 11, 26, 15, 30, 0, 0, zone).toInstant().toEpochMilli()

    private fun at(year: Int, month: Int, day: Int, hour: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun todayStartsAtMidnightAndLastsOneDay() {
        val range = EpgWindow.dayRange(now, zone, 0)
        assertEquals(at(2026, 11, 26), range.startMs)
        assertEquals(at(2026, 11, 27), range.endMs)
    }

    @Test
    fun yesterdayEndsWhereTodayStarts() {
        val range = EpgWindow.dayRange(now, zone, -1)
        assertEquals(at(2026, 11, 25), range.startMs)
        assertEquals(at(2026, 11, 26), range.endMs)
    }

    @Test
    fun offsetsCrossMonthBoundaries() {
        val range = EpgWindow.dayRange(now, zone, 7)
        assertEquals(at(2026, 12, 3), range.startMs)
        assertEquals(at(2026, 12, 4), range.endMs)
    }
}
