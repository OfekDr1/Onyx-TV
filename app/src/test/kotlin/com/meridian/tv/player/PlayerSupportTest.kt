package com.meridian.tv.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSupportTest {
    private val hebrewLine = "שלום עולם, מה נשמע?"

    /** Encodes Hebrew text the way a legacy Windows-1255 subtitle file stores it. */
    private fun windows1255(text: String): ByteArray = ByteArray(text.length) { index ->
        val char = text[index]
        when (char) {
            in 'א'..'ת' -> (0xE0 + (char - 'א')).toByte()
            else -> char.code.toByte()
        }
    }

    private fun srt(line: String) = "1\r\n00:00:01,000 --> 00:00:04,000\r\n$line\r\n\r\n"

    @Test
    fun windows1255HebrewSubtitlesBecomeUtf8() {
        val raw = windows1255(srt(hebrewLine))
        val converted = SubtitleBytes(raw)
        assertEquals(srt(hebrewLine), String(converted.utf8, Charsets.UTF_8))
    }

    @Test
    fun utf8SubtitlesPassThroughUnchanged() {
        val raw = srt(hebrewLine).toByteArray(Charsets.UTF_8)
        assertArrayEquals(raw, SubtitleBytes(raw).utf8)
    }

    @Test
    fun servesTheWholeFileInChunks() {
        val converted = SubtitleBytes(windows1255(srt(hebrewLine)))
        assertEquals(converted.utf8.size.toLong(), converted.open(0, -1))
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(7)
        while (true) {
            val read = converted.read(chunk, 0, chunk.size)
            if (read < 0) break
            out.write(chunk, 0, read)
        }
        assertArrayEquals(converted.utf8, out.toByteArray())
        assertEquals(-1, converted.read(chunk, 0, chunk.size))
    }

    @Test
    fun servesARequestedRangeOfTheConvertedBytes() {
        val converted = SubtitleBytes(windows1255(srt(hebrewLine)))
        assertEquals(10L, converted.open(5, 10))
        val target = ByteArray(32)
        assertEquals(10, converted.read(target, 0, target.size))
        assertArrayEquals(converted.utf8.copyOfRange(5, 15), target.copyOf(10))
        assertEquals(-1, converted.read(target, 0, target.size))

        // A range past the end is empty rather than an error.
        assertEquals(0L, converted.open(converted.utf8.size + 100L, -1))
        assertEquals(-1, converted.read(target, 0, target.size))
        assertEquals(0, converted.read(target, 0, 0))
    }

    @Test
    fun attemptsWalkThroughEveryCandidateInOrder() {
        val attempts = StreamAttempts(listOf("a", "b"))
        assertEquals(StreamAttempts.Attempt("a", forceHls = false), attempts.current)
        assertEquals(StreamAttempts.Attempt("b", forceHls = false), attempts.next(unrecognizedFormat = false))
        assertNull(attempts.next(unrecognizedFormat = false))
        assertNull(attempts.current)
        assertNull(attempts.next(unrecognizedFormat = true))
    }

    @Test
    fun unrecognisedContainerIsRetriedOnceAsHls() {
        val attempts = StreamAttempts(listOf("a", "b"))
        assertEquals(StreamAttempts.Attempt("a", forceHls = true), attempts.next(unrecognizedFormat = true))
        // Still unrecognised as HLS: move on rather than loop.
        assertEquals(StreamAttempts.Attempt("b", forceHls = false), attempts.next(unrecognizedFormat = true))
        assertEquals(StreamAttempts.Attempt("b", forceHls = true), attempts.next(unrecognizedFormat = true))
        assertNull(attempts.next(unrecognizedFormat = true))
    }

    @Test
    fun restartBeginsAgainFromTheFirstCandidate() {
        val attempts = StreamAttempts(listOf("a", "b"))
        attempts.next(unrecognizedFormat = true)
        attempts.next(unrecognizedFormat = false)
        attempts.restart()
        assertEquals(StreamAttempts.Attempt("a", forceHls = false), attempts.current)
        assertTrue(StreamAttempts(emptyList()).current == null)
    }
}
