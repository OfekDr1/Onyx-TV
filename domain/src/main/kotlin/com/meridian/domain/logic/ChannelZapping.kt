package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ZapDirection { NEXT, PREVIOUS }

object ChannelZapper {
    /** Index one step away from [currentIndex], wrapping at both ends. -1 for an empty list. */
    fun step(currentIndex: Int, size: Int, direction: ZapDirection): Int {
        if (size <= 0) return -1
        if (currentIndex !in 0 until size) return 0
        return when (direction) {
            ZapDirection.NEXT -> (currentIndex + 1) % size
            ZapDirection.PREVIOUS -> (currentIndex - 1 + size) % size
        }
    }

    fun indexOf(channels: List<Channel>, channelId: String): Int =
        channels.indexOfFirst { it.id == channelId }

    fun findByNumber(channels: List<Channel>, number: Int): Channel? =
        channels.firstOrNull { it.number == number }
}

/**
 * Collects digits typed on the remote into a channel number.
 *
 * Each digit restarts a [timeoutMs] countdown. When it elapses the buffered number is handed to
 * [onCommit] and the buffer clears. [digits] is what the on-screen display shows.
 */
class ChannelNumberEntry(
    private val scope: CoroutineScope,
    private val timeoutMs: Long = TIMEOUT_MS,
    private val maxDigits: Int = MAX_DIGITS,
    private val onCommit: (Int) -> Unit,
) {
    private val _digits = MutableStateFlow("")
    val digits: StateFlow<String> = _digits.asStateFlow()

    private var countdown: Job? = null

    val isActive: Boolean get() = _digits.value.isNotEmpty()

    fun onDigit(digit: Int) {
        require(digit in 0..9) { "Not a digit: $digit" }
        val current = _digits.value
        if (current.length < maxDigits) {
            _digits.value = current + digit
        }
        countdown?.cancel()
        countdown = scope.launch {
            delay(timeoutMs)
            commit()
        }
    }

    /** Switches immediately instead of waiting for the countdown. */
    fun commit() {
        val text = _digits.value
        _digits.value = ""
        val pending = countdown
        countdown = null
        text.toIntOrNull()?.let(onCommit)
        pending?.cancel()
    }

    fun cancel() {
        countdown?.cancel()
        countdown = null
        _digits.value = ""
    }

    companion object {
        const val TIMEOUT_MS = 1_500L
        const val MAX_DIGITS = 5
    }
}
