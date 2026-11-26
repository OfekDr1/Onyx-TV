package com.meridian.domain.util

import kotlinx.coroutines.CoroutineDispatcher

/** Wall-clock time in epoch milliseconds. Injected so time-dependent rules can be tested. */
fun interface WallClock {
    fun now(): Long
}

class AppDispatchers(
    val io: CoroutineDispatcher,
    val default: CoroutineDispatcher,
    val main: CoroutineDispatcher,
)
