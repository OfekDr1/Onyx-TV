package com.meridian.domain.logic

import java.security.MessageDigest
import java.security.SecureRandom

/** The salted hash a PIN is kept as. The PIN itself is never stored. */
data class PinRecord(val salt: String, val hash: String)

/** The four-digit PIN that locks Simple Viewing Mode. */
object PinCode {
    const val LENGTH = 4
    private const val SALT_BYTES = 16

    fun isValid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

    /** A record for [pin] under a fresh salt, or null when [pin] is not four digits. */
    fun create(pin: String, random: SecureRandom = SecureRandom()): PinRecord? {
        if (!isValid(pin)) return null
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes).toHex()
        return PinRecord(salt, hash(pin, salt))
    }

    /** Whether [entered] is the PIN that [record] was made from. Anything other than four digits never matches. */
    fun matches(entered: String, record: PinRecord): Boolean {
        if (!isValid(entered)) return false
        return MessageDigest.isEqual(hash(entered, record.salt).toByteArray(), record.hash.toByteArray())
    }

    private fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
