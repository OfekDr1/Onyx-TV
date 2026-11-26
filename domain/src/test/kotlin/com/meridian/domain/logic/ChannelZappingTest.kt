package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelZappingTest {
    private fun channel(number: Int) = Channel(id = "c$number", sourceId = 1, number = number, name = "Channel $number")

    private fun TestScope.entry(committed: MutableList<Int>) =
        ChannelNumberEntry(backgroundScope, onCommit = { committed += it })

    @Test
    fun `zapping steps through the list and wraps at both ends`() {
        assertEquals(1, ChannelZapper.step(0, 3, ZapDirection.NEXT))
        assertEquals(0, ChannelZapper.step(2, 3, ZapDirection.NEXT))
        assertEquals(2, ChannelZapper.step(0, 3, ZapDirection.PREVIOUS))
        assertEquals(1, ChannelZapper.step(2, 3, ZapDirection.PREVIOUS))
        assertEquals(0, ChannelZapper.step(0, 1, ZapDirection.NEXT))
    }

    @Test
    fun `zapping handles empty lists and unknown positions`() {
        assertEquals(-1, ChannelZapper.step(0, 0, ZapDirection.NEXT))
        assertEquals(0, ChannelZapper.step(-1, 3, ZapDirection.NEXT))
        assertEquals(0, ChannelZapper.step(9, 3, ZapDirection.PREVIOUS))
    }

    @Test
    fun `channels are found by number and id`() {
        val channels = listOf(channel(5), channel(12), channel(120))

        assertEquals("c12", ChannelZapper.findByNumber(channels, 12)?.id)
        assertNull(ChannelZapper.findByNumber(channels, 1))
        assertEquals(2, ChannelZapper.indexOf(channels, "c120"))
        assertEquals(-1, ChannelZapper.indexOf(channels, "missing"))
    }

    @Test
    fun `typed digits accumulate on the display`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(1)
        assertEquals("1", entry.digits.value)
        entry.onDigit(2)
        assertEquals("12", entry.digits.value)
        assertTrue(entry.isActive)
        assertTrue(committed.isEmpty())
    }

    @Test
    fun `number is committed 1500 ms after the last digit`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(1)
        advanceTimeBy(1_000)
        runCurrent()
        entry.onDigit(2)

        advanceTimeBy(1_499)
        runCurrent()
        assertTrue(committed.isEmpty(), "committed before the timeout elapsed")
        assertEquals("12", entry.digits.value)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(12), committed)
        assertEquals("", entry.digits.value)
        assertFalse(entry.isActive)
    }

    @Test
    fun `a single digit commits on its own after the timeout`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(7)
        advanceTimeBy(ChannelNumberEntry.TIMEOUT_MS)
        runCurrent()

        assertEquals(listOf(7), committed)
    }

    @Test
    fun `explicit commit switches immediately and only once`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(4)
        entry.onDigit(2)
        entry.commit()
        assertEquals(listOf(42), committed)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(listOf(42), committed)
    }

    @Test
    fun `cancel discards the pending number`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(9)
        entry.cancel()
        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(committed.isEmpty())
        assertEquals("", entry.digits.value)
    }

    @Test
    fun `digits beyond the maximum length are ignored`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        repeat(ChannelNumberEntry.MAX_DIGITS + 2) { entry.onDigit(1) }
        assertEquals("11111", entry.digits.value)

        advanceTimeBy(ChannelNumberEntry.TIMEOUT_MS)
        runCurrent()
        assertEquals(listOf(11111), committed)
    }

    @Test
    fun `leading zeros are accepted`() = runTest {
        val committed = mutableListOf<Int>()
        val entry = entry(committed)

        entry.onDigit(0)
        entry.onDigit(7)
        assertEquals("07", entry.digits.value)
        entry.commit()

        assertEquals(listOf(7), committed)
    }

    @Test
    fun `non digits are rejected`() = runTest {
        val entry = entry(mutableListOf())

        assertFailsWith<IllegalArgumentException> { entry.onDigit(10) }
    }
}
