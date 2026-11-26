package com.meridian.domain.logic

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Horizontal extent of a timeline cell inside the viewport, in whole pixels. */
data class CellBounds(val left: Int, val right: Int) {
    val width: Int get() = right - left
}

/**
 * The single mapping between time and horizontal position for the guide.
 *
 * Program cells, the axis ticks and the "now" marker are all positioned through [screenX], so a
 * given instant always lands on the same pixel no matter which of them draws it. Positions are
 * measured from the start edge of the timeline; mirroring for right-to-left layouts is applied
 * by the caller when placing, never here.
 */
class TimelineScale(
    val originMs: Long,
    val endMs: Long,
    val pxPerHour: Float,
) {
    init {
        require(endMs > originMs) { "Timeline must have a positive duration" }
        require(pxPerHour > 0f) { "pxPerHour must be positive" }
    }

    val totalWidth: Float = xOf(endMs)

    /** Distance from the timeline origin, unclamped. */
    fun xOf(timeMs: Long): Float =
        ((timeMs - originMs).toDouble() * pxPerHour / HOUR_MS).toFloat()

    fun timeAt(x: Float): Long =
        originMs + (x.toDouble() * HOUR_MS / pxPerHour).roundToLong()

    fun widthOf(durationMs: Long): Float = (durationMs.toDouble() * pxPerHour / HOUR_MS).toFloat()

    fun durationOf(width: Float): Long = (width.toDouble() * HOUR_MS / pxPerHour).roundToLong()

    /** Pixel column of [timeMs] in a viewport scrolled by [scroll]. May lie outside the viewport. */
    fun screenX(timeMs: Long, scroll: Float): Int = (xOf(timeMs) - scroll).roundToInt()

    fun maxScroll(viewport: Float): Float = max(0f, totalWidth - viewport)

    fun clampScroll(scroll: Float, viewport: Float): Float = scroll.coerceIn(0f, maxScroll(viewport))

    /** Scroll offset that puts [timeMs] at [anchorFraction] of the viewport width. */
    fun scrollTo(timeMs: Long, viewport: Float, anchorFraction: Float): Float =
        clampScroll(xOf(timeMs) - viewport * anchorFraction, viewport)

    fun visibleStartMs(scroll: Float): Long = timeAt(scroll).coerceIn(originMs, endMs)

    fun visibleEndMs(scroll: Float, viewport: Float): Long = timeAt(scroll + viewport).coerceIn(originMs, endMs)

    /**
     * The on-screen extent of the range clipped to the viewport, or null if none of it is visible.
     */
    fun cell(startMs: Long, endMs: Long, scroll: Float, viewport: Float): CellBounds? {
        val left = max(screenX(startMs, scroll), 0)
        val right = minOf(screenX(endMs, scroll), viewport.roundToInt())
        return if (right > left) CellBounds(left, right) else null
    }

    /** Tick instants every [stepMs] from the origin through the end of the timeline. */
    fun ticks(stepMs: Long): List<Long> {
        require(stepMs > 0) { "stepMs must be positive" }
        val count = ((endMs - originMs) / stepMs).toInt()
        return List(count + 1) { originMs + it * stepMs }
    }

    companion object {
        const val HOUR_MS = 3_600_000.0
    }
}
