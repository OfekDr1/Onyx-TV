package com.meridian.tv.ui.util

import kotlinx.coroutines.CancellationException

/**
 * Runs one lookup on its own. A failure gives null, so a shelf loading beside it is neither blocked nor cleared.
 * Cancellation is not swallowed.
 */
suspend fun <T> isolated(block: suspend () -> T): T? = runCatching { block() }
    .onFailure { if (it is CancellationException) throw it }
    .getOrNull()
