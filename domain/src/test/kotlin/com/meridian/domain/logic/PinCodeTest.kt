package com.meridian.domain.logic

import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinCodeTest {
    /** Hands out the same salt bytes every time, so two records can be compared. */
    private fun fixedRandom(seed: Byte) = object : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            bytes.fill(seed)
        }
    }

    @Test
    fun onlyFourDigitsAreAValidPin() {
        assertTrue(PinCode.isValid("0000"))
        assertTrue(PinCode.isValid("4821"))
        assertFalse(PinCode.isValid("482"))
        assertFalse(PinCode.isValid("48215"))
        assertFalse(PinCode.isValid("48a1"))
        assertFalse(PinCode.isValid(" 482"))
        assertFalse(PinCode.isValid(""))
    }

    @Test
    fun invalidPinsAreNotStored() {
        assertNull(PinCode.create("12"))
        assertNull(PinCode.create("12ab"))
    }

    @Test
    fun theRightPinMatchesItsRecord() {
        val record = assertNotNull(PinCode.create("4821"))

        assertTrue(PinCode.matches("4821", record))
    }

    @Test
    fun aWrongOrMalformedPinDoesNotMatch() {
        val record = assertNotNull(PinCode.create("4821"))

        assertFalse(PinCode.matches("4822", record))
        assertFalse(PinCode.matches("482", record))
        assertFalse(PinCode.matches("", record))
    }

    @Test
    fun theRecordNeverHoldsThePinItself() {
        val record = assertNotNull(PinCode.create("4821"))

        assertFalse(record.hash.contains("4821"))
        assertFalse(record.salt.contains("4821"))
        assertEquals(64, record.hash.length)
    }

    @Test
    fun theSameDigitsUnderDifferentSaltsGiveDifferentHashes() {
        val first = assertNotNull(PinCode.create("4821", fixedRandom(1)))
        val second = assertNotNull(PinCode.create("4821", fixedRandom(2)))

        assertNotEquals(first.hash, second.hash)
        assertTrue(PinCode.matches("4821", first))
        assertTrue(PinCode.matches("4821", second))
    }

    @Test
    fun aPinFromAnotherRecordDoesNotMatch() {
        val record = assertNotNull(PinCode.create("4821"))
        val other = PinRecord(record.salt, assertNotNull(PinCode.create("9999", fixedRandom(7))).hash)

        assertFalse(PinCode.matches("4821", other))
    }
}
