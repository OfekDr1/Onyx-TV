package com.meridian.tv.player

import android.media.audiofx.LoudnessEnhancer

/** The part of an audio effect that Night Mode needs. */
interface AudioBoost {
    fun setTargetGain(gainMb: Int)

    fun setEnabled(enabled: Boolean)

    fun release()
}

/** The platform loudness enhancer, attached to one audio session. */
fun platformAudioBoost(sessionId: Int): AudioBoost {
    val enhancer = LoudnessEnhancer(sessionId)
    return object : AudioBoost {
        override fun setTargetGain(gainMb: Int) = enhancer.setTargetGain(gainMb)

        override fun setEnabled(enabled: Boolean) {
            enhancer.setEnabled(enabled)
        }

        override fun release() = enhancer.release()
    }
}

/**
 * Night Mode (Dialogue Boost) for the player's audio session. The effect follows the session and is released with it.
 * Devices that refuse audio effects simply get no boost, so playback is never interrupted.
 */
class DialogueBoost(private val create: (sessionId: Int) -> AudioBoost) {
    private var session = 0
    private var effect: AudioBoost? = null
    private var enabled = false

    fun attach(sessionId: Int) {
        if (sessionId == session) return
        releaseEffect()
        session = sessionId
        if (sessionId > 0) effect = createEffect(sessionId)
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        guarded { effect?.setEnabled(on) }
    }

    fun release() {
        releaseEffect()
        session = 0
    }

    private fun createEffect(sessionId: Int): AudioBoost? {
        val created = try {
            create(sessionId)
        } catch (_: RuntimeException) {
            return null
        }
        guarded {
            created.setTargetGain(TARGET_GAIN_MB)
            created.setEnabled(enabled)
        }
        return created
    }

    private fun releaseEffect() {
        val old = effect ?: return
        effect = null
        guarded { old.setEnabled(false) }
        guarded { old.release() }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: RuntimeException) {
            // The device does not allow this effect on this session.
        }
    }

    companion object {
        /** About 7 dB: enough to lift quiet speech without pushing loud passages into distortion. */
        const val TARGET_GAIN_MB = 700
    }
}
