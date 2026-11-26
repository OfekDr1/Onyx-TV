package com.meridian.data.subtitle

import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Normalizes subtitle files to UTF-8.
 *
 * Hebrew subtitles are still widely distributed as Windows-1255 ("Hebrew ANSI"). Players that
 * assume UTF-8 render those as garbage, and media servers that guess the encoding wrong hand
 * out UTF-8 that is already garbled. Both cases are detected and repaired here, using only the
 * bytes of the file.
 */
object SubtitleCharset {
    enum class Encoding { UTF_8, UTF_16LE, UTF_16BE, WINDOWS_1255, WINDOWS_1252, REPAIRED_WINDOWS_1255 }

    class Result(val bytes: ByteArray, val encoding: Encoding)

    fun toUtf8(raw: ByteArray): ByteArray = convert(raw).bytes

    fun convert(raw: ByteArray): Result {
        if (raw.startsWith(0xEF, 0xBB, 0xBF)) return fromUtf8(raw.copyOfRange(3, raw.size))
        if (raw.startsWith(0xFF, 0xFE)) return utf16(raw, 2, Charsets.UTF_16LE, Encoding.UTF_16LE)
        if (raw.startsWith(0xFE, 0xFF)) return utf16(raw, 2, Charsets.UTF_16BE, Encoding.UTF_16BE)

        if (isMostlyUtf8(raw)) return fromUtf8(raw)

        // Single-byte text never contains NUL, so NULs mean UTF-16 saved without a byte-order mark.
        if (raw.any { it == 0.toByte() }) {
            val littleEndian = raw.indices.count { it % 2 == 1 && raw[it] == 0.toByte() } >=
                raw.indices.count { it % 2 == 0 && raw[it] == 0.toByte() }
            return if (littleEndian) {
                utf16(raw, 0, Charsets.UTF_16LE, Encoding.UTF_16LE)
            } else {
                utf16(raw, 0, Charsets.UTF_16BE, Encoding.UTF_16BE)
            }
        }

        return if (looksLikeHebrew1255(raw)) {
            Result(decode(raw, WINDOWS_1255).toByteArray(Charsets.UTF_8), Encoding.WINDOWS_1255)
        } else {
            Result(decode(raw, WINDOWS_1252).toByteArray(Charsets.UTF_8), Encoding.WINDOWS_1252)
        }
    }

    private fun fromUtf8(bytes: ByteArray): Result {
        val text = String(bytes, Charsets.UTF_8)
        val repaired = repairMisdecodedHebrew(text)
        return if (repaired != null) {
            Result(repaired.toByteArray(Charsets.UTF_8), Encoding.REPAIRED_WINDOWS_1255)
        } else {
            Result(text.toByteArray(Charsets.UTF_8), Encoding.UTF_8)
        }
    }

    private fun utf16(raw: ByteArray, offset: Int, charset: Charset, encoding: Encoding): Result {
        val length = (raw.size - offset) and 1.inv()
        return Result(String(raw, offset, length, charset).toByteArray(Charsets.UTF_8), encoding)
    }

    /**
     * Undoes a wrong guess made upstream: Windows-1255 bytes that were decoded with some other
     * legacy code page and re-encoded as UTF-8. Encoding the text back with that code page
     * recovers the original bytes, which are accepted only if they read as Hebrew.
     */
    internal fun repairMisdecodedHebrew(text: String): String? {
        var nonAscii = 0
        for (char in text) {
            if (char in HEBREW_BLOCK) return null
            if (char.code >= 0x80) nonAscii++
        }
        if (nonAscii < 2) return null

        for (name in MISDECODE_CANDIDATES) {
            val charset = try {
                if (Charset.isSupported(name)) Charset.forName(name) else continue
            } catch (_: Exception) {
                continue
            }
            val original = try {
                val encoder = charset.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val buffer = encoder.encode(CharBuffer.wrap(text))
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            } catch (_: Exception) {
                continue
            }
            if (looksLikeHebrew1255(original)) return decode(original, WINDOWS_1255)
        }
        return null
    }

    /**
     * True when the high bytes are overwhelmingly Hebrew letters that sit next to each other.
     *
     * Hebrew letters occupy 0xE0–0xFA. Western code pages put accented letters there too, but
     * those appear singly between ASCII letters, whereas Hebrew words are runs of them. Cyrillic
     * and Greek text does form runs in that range, but it also uses 0xFB, 0xFC and 0xFF heavily,
     * which Windows-1255 leaves undefined.
     */
    internal fun looksLikeHebrew1255(bytes: ByteArray): Boolean {
        var high = 0
        var letters = 0
        var marks = 0
        var adjacent = 0
        var foreign = 0
        var previousHebrew = false
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val isLetter = value in 0xE0..0xFA
            val isMark = value in 0xC0..0xD8
            if (value >= 0x80) high++
            if (isLetter) {
                letters++
                if (previousHebrew) adjacent++
            } else if (isMark) {
                marks++
            }
            if (value == 0xFB || value == 0xFC || value == 0xFF) foreign++
            previousHebrew = isLetter || isMark
        }
        if (letters < 2) return false
        return letters >= high * 0.5 &&
            letters + marks >= high * 0.8 &&
            adjacent >= letters * 0.4 &&
            foreign <= high * 0.01
    }

    /** UTF-8 if it validates, allowing a negligible number of stray bytes from a damaged file. */
    internal fun isMostlyUtf8(bytes: ByteArray): Boolean {
        var index = 0
        var sequences = 0
        var invalid = 0
        val size = bytes.size
        while (index < size) {
            val lead = bytes[index].toInt() and 0xFF
            if (lead < 0x80) {
                index++
                continue
            }
            val length = when (lead) {
                in 0xC2..0xDF -> 2
                in 0xE0..0xEF -> 3
                in 0xF0..0xF4 -> 4
                else -> 0
            }
            if (length == 0) {
                invalid++
                index++
                continue
            }
            if (index + length > size) {
                // A sequence cut off by the end of the data is not evidence against UTF-8.
                val tailOk = (index + 1 until size).all { (bytes[it].toInt() and 0xC0) == 0x80 }
                if (!tailOk) invalid++
                break
            }
            val second = bytes[index + 1].toInt() and 0xFF
            val secondOk = when (lead) {
                0xE0 -> second in 0xA0..0xBF
                0xED -> second in 0x80..0x9F
                0xF0 -> second in 0x90..0xBF
                0xF4 -> second in 0x80..0x8F
                else -> second in 0x80..0xBF
            }
            val restOk = (2 until length).all { (bytes[index + it].toInt() and 0xC0) == 0x80 }
            if (secondOk && restOk) {
                sequences++
                index += length
            } else {
                invalid++
                index++
            }
        }
        return invalid == 0 || sequences >= invalid * 50
    }

    private fun ByteArray.startsWith(vararg prefix: Int): Boolean {
        if (size < prefix.size) return false
        return prefix.indices.all { (this[it].toInt() and 0xFF) == prefix[it] }
    }

    private fun decode(bytes: ByteArray, highTable: CharArray): String {
        val out = StringBuilder(bytes.size)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            if (value < 0x80) {
                out.append(value.toChar())
            } else {
                val char = highTable[value - 0x80]
                if (char != UNDEFINED) out.append(char)
            }
        }
        return out.toString()
    }

    private const val UNDEFINED = '\uFFFF'
    private val HEBREW_BLOCK = '\u0590'..'\u05FF'

    /** Code pages an encoding detector plausibly confuses Windows-1255 with. */
    private val MISDECODE_CANDIDATES = listOf(
        "windows-1252", "ISO-8859-1", "windows-1251", "windows-1253", "ISO-8859-7",
        "windows-1250", "windows-1254", "KOI8-R", "ISO-8859-5", "IBM866",
    )

    private val C1_PUNCTUATION = mapOf(
        0x80 to '\u20AC', 0x82 to '\u201A', 0x83 to '\u0192', 0x84 to '\u201E', 0x85 to '\u2026',
        0x86 to '\u2020', 0x87 to '\u2021', 0x88 to '\u02C6', 0x89 to '\u2030', 0x8B to '\u2039',
        0x91 to '\u2018', 0x92 to '\u2019', 0x93 to '\u201C', 0x94 to '\u201D', 0x95 to '\u2022',
        0x96 to '\u2013', 0x97 to '\u2014', 0x98 to '\u02DC', 0x99 to '\u2122', 0x9B to '\u203A',
    )

    private val WINDOWS_1252: CharArray = CharArray(128) { offset ->
        val value = offset + 0x80
        when {
            value >= 0xA0 -> value.toChar()
            else -> C1_PUNCTUATION[value] ?: when (value) {
                0x8A -> '\u0160'
                0x8C -> '\u0152'
                0x8E -> '\u017D'
                0x9A -> '\u0161'
                0x9C -> '\u0153'
                0x9E -> '\u017E'
                0x9F -> '\u0178'
                else -> UNDEFINED
            }
        }
    }

    private val WINDOWS_1255: CharArray = CharArray(128) { offset ->
        val value = offset + 0x80
        when (value) {
            in 0x80..0x9F -> C1_PUNCTUATION[value] ?: UNDEFINED
            0xA4 -> '\u20AA'
            0xAA -> '\u00D7'
            0xBA -> '\u00F7'
            in 0xA0..0xBF -> value.toChar()
            in 0xC0..0xD3 -> (0x05B0 + (value - 0xC0)).toChar()
            in 0xD4..0xD8 -> (0x05F0 + (value - 0xD4)).toChar()
            in 0xE0..0xFA -> (0x05D0 + (value - 0xE0)).toChar()
            0xFD -> '\u200E'
            0xFE -> '\u200F'
            else -> UNDEFINED
        }
    }
}
