package com.meridian.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueBoostTest {
    private class FakeBoost(val session: Int) : AudioBoost {
        var gainMb = 0
        var active = false
        var released = false
        var failsWhenEnabled = false

        override fun setTargetGain(gainMb: Int) {
            this.gainMb = gainMb
        }

        override fun setEnabled(enabled: Boolean) {
            if (failsWhenEnabled) throw IllegalStateException("released")
            active = enabled
        }

        override fun release() {
            released = true
        }
    }

    private val created = ArrayList<FakeBoost>()
    private val boost = DialogueBoost { session -> FakeBoost(session).also(created::add) }

    @Test
    fun theEffectIsAttachedToTheSessionWithTheTargetGainAndStartsOff() {
        boost.attach(7)

        assertEquals(1, created.size)
        assertEquals(7, created[0].session)
        assertEquals(DialogueBoost.TARGET_GAIN_MB, created[0].gainMb)
        assertFalse(created[0].active)
    }

    @Test
    fun turningNightModeOnAndOffReachesTheEffect() {
        boost.attach(7)

        boost.setEnabled(true)
        assertTrue(created[0].active)
        boost.setEnabled(false)
        assertFalse(created[0].active)
    }

    @Test
    fun aNewSessionReleasesTheOldEffectAndKeepsNightMode() {
        boost.setEnabled(true)
        boost.attach(7)

        boost.attach(9)

        assertTrue(created[0].released)
        assertFalse(created[1].released)
        assertTrue(created[1].active)
    }

    @Test
    fun theSameSessionIsNotAttachedTwice() {
        boost.attach(7)
        boost.attach(7)

        assertEquals(1, created.size)
    }

    @Test
    fun devicesThatRefuseAudioEffectsAreLeftAloneWithoutFailing() {
        val refusing = DialogueBoost { throw UnsupportedOperationException("no audio effects") }

        refusing.attach(7)
        refusing.setEnabled(true)
        refusing.attach(9)
        refusing.release()
    }

    @Test
    fun anEffectThatFailsWhileChangingIsReleasedAnyway() {
        boost.attach(7)
        created[0].failsWhenEnabled = true

        boost.setEnabled(true)
        boost.attach(9)

        assertTrue(created[0].released)
    }

    @Test
    fun releasingTheBoostReleasesItsEffect() {
        boost.attach(7)

        boost.release()

        assertTrue(created[0].released)
    }
}
