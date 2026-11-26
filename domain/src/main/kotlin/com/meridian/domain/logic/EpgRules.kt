package com.meridian.domain.logic

import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.ProgramAction
import com.meridian.domain.model.ProgramHit
import com.meridian.domain.model.ProgramTiming

/**
 * The only place that decides what can be done with a program.
 *
 * - Past: watch from the archive. Always offered, regardless of provider archive flags.
 * - Airing: watch live, or record.
 * - Future: record only. A future program can never be watched.
 */
object ProgramActionPolicy {
    fun actionsFor(timing: ProgramTiming): List<ProgramAction> = when (timing) {
        ProgramTiming.PAST -> listOf(ProgramAction.WATCH_CATCHUP)
        ProgramTiming.AIRING -> listOf(ProgramAction.WATCH_LIVE, ProgramAction.RECORD)
        ProgramTiming.FUTURE -> listOf(ProgramAction.RECORD)
    }

    fun actionsFor(program: EpgProgram, nowMs: Long): List<ProgramAction> =
        actionsFor(program.timingAt(nowMs))
}

object EpgTimeline {
    /**
     * Orders programs by start and removes overlaps so a row is a clean sequence of cells.
     * When two programs overlap, the one starting later wins from its start time on, because
     * it reflects the more specific (usually more recent) schedule.
     */
    fun normalize(programs: List<EpgProgram>): List<EpgProgram> {
        val sorted = programs
            .filter { it.endMs > it.startMs }
            .sortedWith(compareBy<EpgProgram> { it.startMs }.thenByDescending { it.id })
        val result = ArrayList<EpgProgram>(sorted.size)
        for (program in sorted) {
            val last = result.lastOrNull()
            if (last != null) {
                if (program.startMs == last.startMs) continue
                if (program.startMs < last.endMs) {
                    result[result.lastIndex] = last.copy(endMs = program.startMs)
                }
            }
            result += program
        }
        return result
    }

    /** Index of the program covering [timeMs] in a normalized list, or -1. */
    fun indexAt(programs: List<EpgProgram>, timeMs: Long): Int {
        var low = 0
        var high = programs.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val program = programs[mid]
            when {
                timeMs < program.startMs -> high = mid - 1
                timeMs >= program.endMs -> low = mid + 1
                else -> return mid
            }
        }
        return -1
    }

    fun programAt(programs: List<EpgProgram>, timeMs: Long): EpgProgram? =
        programs.getOrNull(indexAt(programs, timeMs))

    /** Whether a channel's stored schedule is missing the recent past and is worth re-fetching. */
    fun lacksHistory(programs: List<EpgProgram>, nowMs: Long): Boolean =
        programs.isEmpty() || programs.first().startMs > nowMs - HISTORY_THRESHOLD_MS

    private const val HISTORY_THRESHOLD_MS = 3L * 60L * 60L * 1000L
}

object SearchRanking {
    /** What is on now first, then what is coming up soonest, then the most recent past. */
    fun orderPrograms(hits: List<ProgramHit>, nowMs: Long): List<ProgramHit> {
        val airing = ArrayList<ProgramHit>()
        val future = ArrayList<ProgramHit>()
        val past = ArrayList<ProgramHit>()
        for (hit in hits) {
            when (hit.program.timingAt(nowMs)) {
                ProgramTiming.AIRING -> airing += hit
                ProgramTiming.FUTURE -> future += hit
                ProgramTiming.PAST -> past += hit
            }
        }
        airing.sortBy { it.program.startMs }
        future.sortBy { it.program.startMs }
        past.sortByDescending { it.program.startMs }
        return airing + future + past
    }
}
