package com.meridian.data.subtitle

import com.meridian.data.subtitle.SubtitleCharset.Encoding
import java.nio.charset.Charset
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubtitleCharsetTest {
    private val hebrewSrt = """
        1
        00:00:01,000 --> 00:00:03,500
        שלום, מה שלומך?

        2
        00:00:04,000 --> 00:00:06,000
        - אני בסדר, תודה.
        - Really? מצוין!
    """.trimIndent().replace("\n", "\r\n")

    /** Encodes Hebrew letters the way Windows-1255 does: alef..tav map to 0xE0..0xFA. */
    private fun windows1255(text: String): ByteArray = ByteArray(text.length) { index ->
        val char = text[index]
        when {
            char.code < 0x80 -> char.code.toByte()
            char in '\u05D0'..'\u05EA' -> (0xE0 + (char.code - 0x05D0)).toByte()
            else -> error("Not representable in this test helper: $char")
        }
    }

    private fun convert(bytes: ByteArray): Pair<String, Encoding> =
        SubtitleCharset.convert(bytes).let { String(it.bytes, Charsets.UTF_8) to it.encoding }

    @Test
    fun `windows-1255 hebrew is converted to utf-8`() {
        val (text, encoding) = convert(windows1255(hebrewSrt))

        assertEquals(hebrewSrt, text)
        assertEquals(Encoding.WINDOWS_1255, encoding)
    }

    @Test
    fun `windows-1255 punctuation and direction marks are mapped`() {
        val sentence = "הוא אמר שהכרטיס עולה מאה שקלים בלבד "
        val bytes = windows1255(sentence) + byteArrayOf(0x93.toByte(), 0x94.toByte(), 0x96.toByte(), 0xA4.toByte(), 0xFE.toByte())

        assertEquals("$sentence\u201C\u201D\u2013\u20AA\u200F", convert(bytes).first)
    }

    @Test
    fun `pointed hebrew is still recognized`() {
        // shin, qamats, lamed, holam, mem-sofit, then a second plain word.
        val bytes = byteArrayOf(0xF9.toByte(), 0xC8.toByte(), 0xEC.toByte(), 0xC9.toByte(), 0xED.toByte(), 0x20) +
            windows1255("עולם טוב")

        val (text, encoding) = convert(bytes)
        assertEquals(Encoding.WINDOWS_1255, encoding)
        assertEquals("\u05E9\u05B8\u05DC\u05B9\u05DD עולם טוב", text)
    }

    @Test
    fun `utf-8 is passed through unchanged for any language`() {
        for (sample in listOf(hebrewSrt, "Café déjà vu — naïve façade", "Привет, как дела? Это субтитры.", "Plain ASCII only")) {
            val result = SubtitleCharset.convert(sample.toByteArray(Charsets.UTF_8))
            assertEquals(Encoding.UTF_8, result.encoding, sample)
            assertContentEquals(sample.toByteArray(Charsets.UTF_8), result.bytes)
        }
    }

    @Test
    fun `byte order marks are honored and removed`() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + hebrewSrt.toByteArray(Charsets.UTF_8)
        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + hebrewSrt.toByteArray(Charsets.UTF_16LE)
        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + hebrewSrt.toByteArray(Charsets.UTF_16BE)

        assertEquals(hebrewSrt to Encoding.UTF_8, convert(utf8Bom))
        assertEquals(hebrewSrt to Encoding.UTF_16LE, convert(utf16Le))
        assertEquals(hebrewSrt to Encoding.UTF_16BE, convert(utf16Be))
        assertEquals(hebrewSrt to Encoding.UTF_16LE, convert(hebrewSrt.toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun `hebrew garbled by a wrong upstream guess is repaired`() {
        val original = windows1255(hebrewSrt)
        for (wrongGuess in listOf("windows-1252", "ISO-8859-1", "windows-1251", "ISO-8859-7", "KOI8-R")) {
            val garbled = String(original, Charset.forName(wrongGuess)).toByteArray(Charsets.UTF_8)
            val (text, encoding) = convert(garbled)
            assertEquals(hebrewSrt, text, "decoded upstream as $wrongGuess")
            assertEquals(Encoding.REPAIRED_WINDOWS_1255, encoding)
        }
    }

    @Test
    fun `western legacy text is not mistaken for hebrew`() {
        val french = "Où est le café? Déjà très âgé, créée à Noël."
        val spanish = "¿Dónde está el niño? Mañana será otro día, quizás."

        for (sample in listOf(french, spanish)) {
            val (text, encoding) = convert(sample.toByteArray(Charset.forName("windows-1252")))
            assertEquals(sample, text)
            assertEquals(Encoding.WINDOWS_1252, encoding)
        }
    }

    @Test
    fun `cyrillic legacy text is not mistaken for hebrew`() {
        val russian = "Привет, как дела? Это субтитры для фильма. Мы будем смотреть его сегодня вечером."

        assertFalse(SubtitleCharset.looksLikeHebrew1255(russian.toByteArray(Charset.forName("windows-1251"))))
        assertTrue(SubtitleCharset.looksLikeHebrew1255(windows1255(hebrewSrt)))
    }

    @Test
    fun `a utf-8 file truncated mid character is still utf-8`() {
        val bytes = "שלום עולם".toByteArray(Charsets.UTF_8)

        assertTrue(SubtitleCharset.isMostlyUtf8(bytes.copyOf(bytes.size - 1)))
        assertFalse(SubtitleCharset.isMostlyUtf8(windows1255("שלום עולם")))
        assertEquals(Encoding.UTF_8, SubtitleCharset.convert(ByteArray(0)).encoding)
    }
}
