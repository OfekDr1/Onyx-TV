package com.meridian.domain.model

enum class ProgramTiming { PAST, AIRING, FUTURE }

enum class ProgramAction { WATCH_CATCHUP, WATCH_LIVE, RECORD }

data class EpgProgram(
    val id: Long,
    val sourceId: Long,
    val channelKey: String,
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = endMs - startMs

    /** A program is airing from its start instant (inclusive) to its end instant (exclusive). */
    fun timingAt(nowMs: Long): ProgramTiming = when {
        endMs <= nowMs -> ProgramTiming.PAST
        startMs > nowMs -> ProgramTiming.FUTURE
        else -> ProgramTiming.AIRING
    }

    fun progressAt(nowMs: Long): Float {
        if (durationMs <= 0) return 0f
        return ((nowMs - startMs).toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

data class NowNext(val now: EpgProgram?, val next: EpgProgram?)
