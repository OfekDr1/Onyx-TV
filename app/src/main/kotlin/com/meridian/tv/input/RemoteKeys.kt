package com.meridian.tv.input

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/** Classifies remote-control key codes. */
object RemoteKeys {
    /** The digit a top-row or numeric-keypad key stands for, or null. */
    fun digitOf(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    fun isSelect(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A
}

/**
 * Tells a short press of a key from a long one, using only what a remote reports: one press,
 * repeats while the key is held, then a release. A hold fires as soon as the first repeat
 * arrives; a short press fires on release, and only if no hold fired in between.
 */
class PressTracker {
    private var down = false
    private var held = false

    /** Feeds a key-down. Returns true exactly once per hold, when it becomes a long press. */
    fun onDown(repeatCount: Int): Boolean {
        if (repeatCount == 0) {
            down = true
            held = false
            return false
        }
        if (!down || held) return false
        held = true
        return true
    }

    /** Feeds the release. Returns true when the press that just ended was a short one. */
    fun onUp(): Boolean {
        val short = down && !held
        reset()
        return short
    }

    fun reset() {
        down = false
        held = false
    }
}

/**
 * Lets a screen see key presses before the focus system does. The player relies on this so that
 * zapping, digits and Back keep working no matter what currently holds focus, or if nothing does.
 *
 * A handler is called for key-down events (including repeats). When it consumes one, the
 * matching key-up is swallowed too, so a control that gains focus in between never sees half a
 * press; the handler that consumed the press is told about that release.
 */
class RemoteKeyRouter {
    fun interface Handler {
        fun onKeyDown(keyCode: Int, repeatCount: Int): Boolean

        /** The release of a key whose press this handler consumed. */
        fun onKeyUp(keyCode: Int) = Unit
    }

    private val handlers = ArrayList<Handler>()
    private val swallowed = HashMap<Int, Handler>()

    fun push(handler: Handler) {
        handlers += handler
    }

    fun remove(handler: Handler) {
        handlers -= handler
        if (handlers.isEmpty()) swallowed.clear()
    }

    fun dispatch(keyCode: Int, isDown: Boolean, repeatCount: Int): Boolean {
        if (!isDown) {
            val owner = swallowed.remove(keyCode) ?: return false
            if (owner in handlers) owner.onKeyUp(keyCode)
            return true
        }
        val handler = handlers.lastOrNull() ?: return false
        val consumed = handler.onKeyDown(keyCode, repeatCount)
        if (consumed) swallowed[keyCode] = handler else swallowed -= keyCode
        return consumed
    }
}

val LocalRemoteKeys = staticCompositionLocalOf { RemoteKeyRouter() }

/** Routes key presses to [onKeyDown] for as long as the caller stays in the composition. */
@Composable
fun RemoteKeyHandler(onKeyUp: (keyCode: Int) -> Unit = {}, onKeyDown: (keyCode: Int, repeatCount: Int) -> Boolean) {
    val router = LocalRemoteKeys.current
    val current by rememberUpdatedState(onKeyDown)
    val currentUp by rememberUpdatedState(onKeyUp)
    DisposableEffect(router) {
        val handler = object : RemoteKeyRouter.Handler {
            override fun onKeyDown(keyCode: Int, repeatCount: Int): Boolean = current(keyCode, repeatCount)

            override fun onKeyUp(keyCode: Int) = currentUp(keyCode)
        }
        router.push(handler)
        onDispose { router.remove(handler) }
    }
}
