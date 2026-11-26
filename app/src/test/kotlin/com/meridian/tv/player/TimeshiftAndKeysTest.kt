package com.meridian.tv.player

import android.view.KeyEvent
import com.meridian.domain.model.StartScreen
import com.meridian.tv.input.PressTracker
import com.meridian.tv.input.RemoteKeyRouter
import com.meridian.tv.ui.home.Section
import com.meridian.tv.ui.settings.epgOffsetChoices
import com.meridian.tv.ui.util.TimeText
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeshiftAndKeysTest {
    private val minute = 60_000L
    private val now = 1_795_000_000_000L

    // region Live timeshift

    @Test
    fun offsetBehindLiveIsShownAsMinutesAndSeconds() {
        assertEquals("-04:15", Timeshift.offsetLabel(4 * minute + 15_000))
        assertEquals("-00:09", Timeshift.offsetLabel(9_999))
        assertEquals("-1:02:07", Timeshift.offsetLabel(62 * minute + 7_000))
        assertEquals("-00:00", Timeshift.offsetLabel(-5_000))
    }

    @Test
    fun liveEdgeAllowsForStreamLatencyButNotForARewind() {
        assertTrue(Timeshift.isAtLiveEdge(0))
        assertTrue(Timeshift.isAtLiveEdge(Timeshift.LIVE_EDGE_TOLERANCE_MS - 1))
        // One press of the rewind key is ten seconds, and must count as being behind.
        assertFalse(Timeshift.isAtLiveEdge(10_000))
    }

    @Test
    fun seekingMovesTheLagAndStopsAtLiveAndAtTheArchiveDepth() {
        assertEquals(40_000L, Timeshift.behindAfterSeek(30_000, -10_000))
        assertEquals(20_000L, Timeshift.behindAfterSeek(30_000, 10_000))
        assertEquals(0L, Timeshift.behindAfterSeek(5_000, 30_000))
        assertEquals(Timeshift.MAX_BEHIND_MS, Timeshift.behindAfterSeek(Timeshift.MAX_BEHIND_MS - 1_000, -30_000))
    }

    @Test
    fun archiveStreamsStartOnTheMinuteAtOrBeforeTheTarget() {
        val target = now + 37_500
        val start = Timeshift.archiveStart(target)
        assertEquals(0L, start % minute)
        assertTrue(start <= target && target - start < minute)
        assertEquals(start, Timeshift.archiveStart(start))
    }

    @Test
    fun timelineSpansTheProgrammeOnAirWhileThePlayheadIsInsideIt() {
        val start = now - 20 * minute
        val end = now + 40 * minute
        val timeline = Timeshift.timeline(now, 5 * minute, start, end)

        assertEquals(start, timeline.startMs)
        assertEquals(end, timeline.endMs)
        assertEquals(0.25f, timeline.playheadFraction, 0.001f)
        assertEquals(1f / 3f, timeline.liveFraction, 0.001f)
    }

    @Test
    fun timelineFallsBackToTheLastHourAndWidensToKeepThePlayheadVisible() {
        val recent = Timeshift.timeline(now, 10 * minute, null, null)
        assertEquals(now - 60 * minute, recent.startMs)
        assertEquals(now, recent.endMs)
        assertEquals(1f, recent.liveFraction, 0f)
        assertEquals(50f / 60f, recent.playheadFraction, 0.001f)

        // Rewound to before the programme on air began: the programme no longer frames it.
        val earlier = Timeshift.timeline(now, 100 * minute, now - 20 * minute, now + 40 * minute)
        assertEquals(now - 120 * minute, earlier.startMs)
        assertEquals(now, earlier.endMs)
        assertTrue(earlier.playheadFraction > 0f && earlier.playheadFraction < earlier.liveFraction)
    }

    // endregion

    // region Remote keys

    @Test
    fun aQuickPressIsShortAndAHeldKeyIsLongExactlyOnce() {
        val tracker = PressTracker()
        assertFalse(tracker.onDown(0))
        assertTrue(tracker.onUp())

        assertFalse(tracker.onDown(0))
        assertTrue(tracker.onDown(1))
        assertFalse(tracker.onDown(2))
        assertFalse(tracker.onDown(3))
        assertFalse("A long press must not also count as a short one", tracker.onUp())
    }

    @Test
    fun repeatsOrReleasesWithoutAPressAreIgnored() {
        val tracker = PressTracker()
        assertFalse(tracker.onDown(3))
        assertFalse(tracker.onUp())

        tracker.onDown(0)
        tracker.reset()
        assertFalse(tracker.onUp())
    }

    @Test
    fun theHandlerThatConsumedAPressIsToldAboutItsRelease() {
        val router = RemoteKeyRouter()
        val released = ArrayList<Int>()
        val handler = object : RemoteKeyRouter.Handler {
            override fun onKeyDown(keyCode: Int, repeatCount: Int) = keyCode == KeyEvent.KEYCODE_DPAD_CENTER

            override fun onKeyUp(keyCode: Int) {
                released += keyCode
            }
        }
        router.push(handler)

        router.dispatch(KeyEvent.KEYCODE_DPAD_CENTER, isDown = true, repeatCount = 0)
        assertTrue(router.dispatch(KeyEvent.KEYCODE_DPAD_CENTER, isDown = false, repeatCount = 0))
        router.dispatch(KeyEvent.KEYCODE_DPAD_LEFT, isDown = true, repeatCount = 0)
        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_LEFT, isDown = false, repeatCount = 0))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_CENTER), released)

        // A handler that has left the screen hears nothing more, but the release is still swallowed.
        val other = RemoteKeyRouter.Handler { _, _ -> false }
        router.push(other)
        router.remove(other)
        router.dispatch(KeyEvent.KEYCODE_DPAD_CENTER, isDown = true, repeatCount = 0)
        router.push(other)
        router.remove(handler)
        assertTrue(router.dispatch(KeyEvent.KEYCODE_DPAD_CENTER, isDown = false, repeatCount = 0))
        assertEquals(1, released.size)
    }

    // endregion

    // region Settings

    @Test
    fun startupScreenIsHonouredOnlyWhenItsContentIsSetUp() {
        assertEquals(Section.LIVE, Section.startFor(StartScreen.LIVE_TV, hasSource = true, hasLibrary = true))
        assertEquals(Section.GUIDE, Section.startFor(StartScreen.GUIDE, hasSource = true, hasLibrary = true))
        assertEquals(Section.HOME, Section.startFor(StartScreen.VOD, hasSource = true, hasLibrary = true))
        assertEquals(Section.HOME, Section.startFor(StartScreen.GUIDE, hasSource = false, hasLibrary = true))
        assertEquals(Section.LIVE, Section.startFor(StartScreen.VOD, hasSource = true, hasLibrary = false))
        assertEquals(Section.SETTINGS, Section.startFor(StartScreen.LIVE_TV, hasSource = false, hasLibrary = false))
    }

    @Test
    fun epgOffsetsRunTwelveHoursEitherWayInHalfHours() {
        assertEquals(49, epgOffsetChoices.size)
        assertEquals(-720, epgOffsetChoices.first())
        assertEquals(720, epgOffsetChoices.last())
        assertTrue(0 in epgOffsetChoices && 30 in epgOffsetChoices && -90 in epgOffsetChoices)
        assertEquals("+2:30", TimeText.offset(150))
        assertEquals("-0:30", TimeText.offset(-30))
        assertEquals("0:00", TimeText.offset(0))
        assertEquals("-12:00", TimeText.offset(-720))
    }

    @Test
    fun farOffGuideDaysAreLabelledByWeekdayAndDate() {
        val zone = ZoneId.of("UTC")
        // 2026-11-21 is a Saturday.
        val saturday = java.time.LocalDate.of(2026, 11, 21).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("Sat 21", TimeText.shortDay(saturday, Locale.ENGLISH, zone))
    }

    // endregion
}
