package com.meridian.tv.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteKeysTest {
    @Test
    fun topRowAndNumpadKeysMapToTheirDigits() {
        for (digit in 0..9) {
            assertEquals(digit, RemoteKeys.digitOf(KeyEvent.KEYCODE_0 + digit))
            assertEquals(digit, RemoteKeys.digitOf(KeyEvent.KEYCODE_NUMPAD_0 + digit))
        }
    }

    @Test
    fun otherKeysAreNotDigits() {
        assertNull(RemoteKeys.digitOf(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(RemoteKeys.digitOf(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(RemoteKeys.digitOf(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertNull(RemoteKeys.digitOf(KeyEvent.KEYCODE_STAR))
    }

    @Test
    fun selectCoversEveryConfirmKey() {
        assertTrue(RemoteKeys.isSelect(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(RemoteKeys.isSelect(KeyEvent.KEYCODE_ENTER))
        assertTrue(RemoteKeys.isSelect(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertFalse(RemoteKeys.isSelect(KeyEvent.KEYCODE_DPAD_DOWN))
    }

    @Test
    fun routerDoesNothingWithoutAHandler() {
        val router = RemoteKeyRouter()
        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_UP, isDown = true, repeatCount = 0))
        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_UP, isDown = false, repeatCount = 0))
    }

    @Test
    fun consumedPressAlsoSwallowsItsRelease() {
        val router = RemoteKeyRouter()
        val seen = ArrayList<Int>()
        router.push { keyCode, _ ->
            seen += keyCode
            keyCode == KeyEvent.KEYCODE_DPAD_UP
        }

        assertTrue(router.dispatch(KeyEvent.KEYCODE_DPAD_UP, isDown = true, repeatCount = 0))
        assertTrue(router.dispatch(KeyEvent.KEYCODE_DPAD_UP, isDown = false, repeatCount = 0))
        // The release was swallowed once; a stray second release is not.
        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_UP, isDown = false, repeatCount = 0))

        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_LEFT, isDown = true, repeatCount = 0))
        assertFalse(router.dispatch(KeyEvent.KEYCODE_DPAD_LEFT, isDown = false, repeatCount = 0))
        // Handlers only ever see presses.
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT), seen)
    }

    @Test
    fun newestHandlerWinsAndRemovalRestoresThePreviousOne() {
        val router = RemoteKeyRouter()
        val calls = ArrayList<String>()
        val first = RemoteKeyRouter.Handler { _, _ -> calls.add("first") }
        val second = RemoteKeyRouter.Handler { _, _ -> calls.add("second") }
        router.push(first)
        router.push(second)
        router.dispatch(KeyEvent.KEYCODE_1, isDown = true, repeatCount = 0)
        router.remove(second)
        router.dispatch(KeyEvent.KEYCODE_2, isDown = true, repeatCount = 0)
        assertEquals(listOf("second", "first"), calls)
    }
}
