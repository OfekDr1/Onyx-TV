package com.meridian.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/**
 * Remembers which element of a screen had focus, so that coming back to the screen (from the
 * player, a detail page or a form) puts the highlight exactly where the viewer left it instead
 * of leaving the screen with no focus at all.
 */
class FocusMemory(saved: String?) {
    /** Key of the element that most recently held focus. */
    var lastKey: String? = saved

    /** Key waiting to be given focus again after the screen was recreated. */
    var pending: String? = saved

    /** True until the screen's default element has claimed focus on a first visit. */
    var awaitingDefault: Boolean = saved == null

    companion object {
        val Saver: Saver<FocusMemory, String> = Saver(save = { it.lastKey.orEmpty() }, restore = { FocusMemory(it.ifEmpty { null }) })
    }
}

val LocalFocusMemory = compositionLocalOf<FocusMemory?> { null }

@Composable
fun FocusMemoryScope(content: @Composable () -> Unit) {
    val memory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory(null) }
    // A remembered element that never reappears must not grab focus much later.
    LaunchedEffect(memory) {
        delay(2_000)
        memory.pending = null
    }
    CompositionLocalProvider(LocalFocusMemory provides memory, content = content)
}

/**
 * Registers this element under [key]. It regains focus when the screen is restored, and takes
 * focus on the first visit if it is the screen's [default].
 */
@Composable
fun Modifier.focusMemory(key: String, default: Boolean = false): Modifier {
    val memory = LocalFocusMemory.current ?: return this
    val requester = remember { FocusRequester() }
    val restoring = remember(key) { memory.pending == key }
    val defaulting = remember(key) { default && memory.pending == null && memory.awaitingDefault }
    if (restoring || defaulting) {
        LaunchedEffect(key) {
            // Skipped if focus has meanwhile settled somewhere else.
            val stillWanted = if (restoring) memory.pending == key else memory.awaitingDefault
            if (stillWanted) {
                memory.awaitingDefault = false
                requester.requestFocusSafely()
            }
        }
    }
    return this
        .focusRequester(requester)
        .onFocusChanged { state ->
            if (state.isFocused) {
                memory.lastKey = key
                memory.pending = null
                memory.awaitingDefault = false
            }
        }
}
