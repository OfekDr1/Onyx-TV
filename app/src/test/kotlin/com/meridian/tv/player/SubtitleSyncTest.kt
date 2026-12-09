package com.meridian.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleSyncTest {
    @Test
    fun eachStepMovesTheOffsetHalfASecond() {
        assertEquals(500L, SubtitleSync.nudge(0L, SubtitleSync.STEP_MS))
        assertEquals(-500L, SubtitleSync.nudge(0L, -SubtitleSync.STEP_MS))
        assertEquals(1_000L, SubtitleSync.nudge(500L, SubtitleSync.STEP_MS))
    }

    @Test
    fun theOffsetStaysWithinTenSecondsEitherWay() {
        assertEquals(SubtitleSync.LIMIT_MS, SubtitleSync.nudge(9_500L, SubtitleSync.STEP_MS))
        assertEquals(-SubtitleSync.LIMIT_MS, SubtitleSync.nudge(-9_500L, -SubtitleSync.STEP_MS))
    }

    @Test
    fun labelsShowTheOffsetInSeconds() {
        assertEquals("0.0s", SubtitleSync.label(0L))
        assertEquals("+0.5s", SubtitleSync.label(500L))
        assertEquals("-0.5s", SubtitleSync.label(-500L))
        assertEquals("-1.5s", SubtitleSync.label(-1_500L))
        assertEquals("+2.0s", SubtitleSync.label(2_000L))
    }
}
