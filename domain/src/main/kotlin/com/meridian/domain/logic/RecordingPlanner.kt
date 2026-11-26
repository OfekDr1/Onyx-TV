package com.meridian.domain.logic

import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TimeWindow(val startMs: Long, val endMs: Long)

object RecordingPlanner {
    /** Length of an instant recording when the guide cannot say when the program ends. */
    const val DEFAULT_INSTANT_DURATION_MS = 2L * 60L * 60L * 1000L

    /** Capture continues this long past the planned end, since broadcasts often overrun. */
    const val END_PADDING_MS = 2L * 60L * 1000L

    /** A capture is armed slightly early so the stream is already open at the start time. */
    const val START_LEAD_MS = 15_000L

    /** Below this size a capture holds no watchable video and is treated as failed. */
    const val MIN_USABLE_BYTES = 256L * 1024L

    private const val MIN_REMAINING_MS = 60_000L
    private const val MAX_NAME_PART = 60

    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT)
    private val illegalChars = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
    private val whitespace = Regex("""\s+""")

    /** Only programs that have not ended can be recorded. */
    fun canRecord(program: EpgProgram, nowMs: Long): Boolean = program.endMs > nowMs

    /**
     * Window for a recording started from the player: until the airing program ends when the
     * guide knows it, otherwise for a fixed default duration.
     */
    fun instantWindow(nowMs: Long, airing: EpgProgram?): TimeWindow {
        val programEnd = airing
            ?.takeIf { it.startMs <= nowMs && it.endMs - nowMs >= MIN_REMAINING_MS }
            ?.endMs
        return TimeWindow(nowMs, programEnd ?: (nowMs + DEFAULT_INSTANT_DURATION_MS))
    }

    fun captureEndMs(recording: Recording): Long = recording.endMs + END_PADDING_MS

    /** When the capture should be started for a recording planned at [startMs]. */
    fun armTimeMs(startMs: Long): Long = startMs - START_LEAD_MS

    /** A file-system-safe base name (no extension) identifying a recording. */
    fun fileBaseName(title: String, channelName: String, startMs: Long, zone: ZoneId): String {
        val stamp = stampFormat.format(Instant.ofEpochMilli(startMs).atZone(zone))
        val parts = listOf(sanitize(title), sanitize(channelName)).filter { it.isNotEmpty() }
        return (parts + stamp).joinToString(" - ")
    }

    private fun sanitize(value: String): String =
        value.replace(illegalChars, " ")
            .replace(whitespace, " ")
            .trim()
            .trim('.')
            .take(MAX_NAME_PART)
            .trim()
}
