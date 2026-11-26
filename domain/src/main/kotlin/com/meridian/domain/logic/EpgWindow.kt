package com.meridian.domain.logic

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class EpgDay { YESTERDAY, TODAY, TOMORROW }

/**
 * The continuous guide window: a run of whole local days around today in the viewer's time zone.
 *
 * It always reaches at least 24 hours into the past and 24 hours into the future, grows up to
 * [MAX_DAYS] days each way to cover the guide data that is actually stored, and rolls forward at
 * local midnight. [dayStarts] holds the first instant of every day in the window.
 */
data class EpgWindow(
    val startMs: Long,
    val todayStartMs: Long,
    val tomorrowStartMs: Long,
    val endMs: Long,
    val dayStarts: List<Long> = listOf(startMs, todayStartMs, tomorrowStartMs),
) {
    val durationMs: Long get() = endMs - startMs

    val daysBack: Int get() = dayStarts.indexOf(todayStartMs).coerceAtLeast(0)

    val daysAhead: Int get() = dayStarts.size - 1 - daysBack

    /** Every day in the window as an offset from today: -1 is yesterday, 1 is tomorrow. */
    val dayOffsets: IntRange get() = -daysBack..daysAhead

    operator fun contains(timeMs: Long): Boolean = timeMs in startMs until endMs

    fun clamp(timeMs: Long): Long = timeMs.coerceIn(startMs, endMs)

    fun dayOf(timeMs: Long): EpgDay = when {
        timeMs < todayStartMs -> EpgDay.YESTERDAY
        timeMs < tomorrowStartMs -> EpgDay.TODAY
        else -> EpgDay.TOMORROW
    }

    fun startOf(day: EpgDay): Long = when (day) {
        EpgDay.YESTERDAY -> startOfDay(-1)
        EpgDay.TODAY -> todayStartMs
        EpgDay.TOMORROW -> tomorrowStartMs
    }

    /** The day [timeMs] falls on, as an offset from today, kept inside the window. */
    fun dayOffsetOf(timeMs: Long): Int = dayStarts.indexOfLast { it <= timeMs }.coerceAtLeast(0) - daysBack

    fun startOfDay(offset: Int): Long = dayStarts[(offset + daysBack).coerceIn(0, dayStarts.lastIndex)]

    companion object {
        private const val HOUR_MS = 60L * 60L * 1000L

        /** The furthest the window and the stored guide reach in either direction. */
        const val MAX_DAYS = 7

        /** Guide data is kept until it ended this long ago. Nothing younger is ever pruned. */
        const val RETENTION_MS: Long = MAX_DAYS * 24L * HOUR_MS

        /** How far ahead of now guide data is stored. */
        const val STORAGE_HORIZON_MS: Long = MAX_DAYS * 24L * HOUR_MS

        /** Yesterday, today and tomorrow: the window used while no guide data is stored. */
        fun around(nowMs: Long, zone: ZoneId): EpgWindow = spanning(nowMs, zone, null, null)

        /**
         * The window covering stored guide data that starts at [earliestMs] and ends at
         * [latestMs], never less than one day and never more than [MAX_DAYS] days each way.
         */
        fun spanning(nowMs: Long, zone: ZoneId, earliestMs: Long?, latestMs: Long?): EpgWindow {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            fun dayOf(timeMs: Long) = Instant.ofEpochMilli(timeMs).atZone(zone).toLocalDate()
            fun startOfDay(offsetDays: Int) =
                today.plusDays(offsetDays.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

            val back = earliestMs?.let { ChronoUnit.DAYS.between(dayOf(it), today) }.clampDays()
            // A programme ending exactly at midnight belongs to the day before.
            val ahead = latestMs?.let { ChronoUnit.DAYS.between(today, dayOf(it - 1)) }.clampDays()
            return EpgWindow(
                startMs = startOfDay(-back),
                todayStartMs = startOfDay(0),
                tomorrowStartMs = startOfDay(1),
                endMs = startOfDay(ahead + 1),
                dayStarts = (-back..ahead).map(::startOfDay),
            )
        }

        private fun Long?.clampDays(): Int = (this ?: 1L).coerceIn(1L, MAX_DAYS.toLong()).toInt()

        /** The start and end of the local day [dayOffset] days from the day holding [nowMs]. */
        fun dayRange(nowMs: Long, zone: ZoneId, dayOffset: Int): TimeWindow {
            val day = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(dayOffset.toLong())
            return TimeWindow(
                startMs = day.atStartOfDay(zone).toInstant().toEpochMilli(),
                endMs = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            )
        }

        fun retentionCutoff(nowMs: Long): Long = nowMs - RETENTION_MS

        fun storageHorizon(nowMs: Long): Long = nowMs + STORAGE_HORIZON_MS
    }
}
