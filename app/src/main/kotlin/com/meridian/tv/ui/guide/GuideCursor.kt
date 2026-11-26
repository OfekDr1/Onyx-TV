package com.meridian.tv.ui.guide

import com.meridian.domain.logic.EpgTimeline
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.TimelineScale
import com.meridian.domain.model.EpgProgram
import kotlin.math.max

/**
 * D-pad navigation over the guide grid.
 *
 * The grid has one cursor: an instant in time, shared by every row. A row highlights whichever of
 * its programmes covers that instant, so moving up and down stays in the same time column, and
 * moving sideways steps from programme to programme and takes the cursor with it.
 */
object GuideCursor {
    /** Where on the viewport, as a fraction of its width, a programme scrolled into view begins. */
    const val ANCHOR = 0.3f

    /** A programme starting beyond this fraction of the viewport triggers a scroll. */
    const val FORWARD_EDGE = 0.6f

    /** The programme covering [cursorMs], or the nearest one if the cursor sits in a gap. */
    fun focusProgram(programs: List<EpgProgram>, cursorMs: Long): EpgProgram? {
        if (programs.isEmpty()) return null
        val index = EpgTimeline.indexAt(programs, cursorMs)
        if (index >= 0) return programs[index]
        val after = programs.firstOrNull { it.startMs > cursorMs }
        val before = programs.lastOrNull { it.endMs <= cursorMs }
        return when {
            after == null -> before
            before == null -> after
            after.startMs - cursorMs <= cursorMs - before.endMs -> after
            else -> before
        }
    }

    /** The cursor instant that selects [program]: its start, kept inside the window. */
    fun anchorOf(program: EpgProgram, window: EpgWindow): Long =
        program.startMs.coerceIn(window.startMs, window.endMs - 1)

    /**
     * The cursor after stepping one programme forward or backward in a row, or null when the row
     * has nothing further in that direction inside the window.
     */
    fun step(programs: List<EpgProgram>, cursorMs: Long, forward: Boolean, window: EpgWindow): Long? {
        val current = focusProgram(programs, cursorMs) ?: return null
        val index = programs.indexOf(current)
        val target = programs.getOrNull(if (forward) index + 1 else index - 1) ?: return null
        if (target.startMs >= window.endMs || target.endMs <= window.startMs) return null
        return anchorOf(target, window)
    }

    /**
     * The scroll offset that keeps [program]'s start on screen: unchanged while it is comfortably
     * visible, otherwise moved so the programme begins at [ANCHOR].
     */
    fun scrollFor(scale: TimelineScale, program: EpgProgram, scroll: Float, viewport: Float): Float {
        val start = scale.xOf(max(program.startMs, scale.originMs))
        val visible = start >= scroll && start <= scroll + viewport * FORWARD_EDGE
        return if (visible) scale.clampScroll(scroll, viewport) else scale.scrollTo(program.startMs, viewport, ANCHOR)
    }

    /** The time span worth composing cells for: the viewport plus a margin for scroll animation. */
    fun composeRange(scale: TimelineScale, scroll: Float, viewport: Float): LongRange =
        scale.timeAt(scroll - viewport * 1.6f)..scale.timeAt(scroll + viewport * 2.6f)

    fun visibleIn(programs: List<EpgProgram>, range: LongRange): List<EpgProgram> =
        programs.filter { it.endMs > range.first && it.startMs < range.last }
}
