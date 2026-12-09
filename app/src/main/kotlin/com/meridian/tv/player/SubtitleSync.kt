@file:OptIn(UnstableApi::class)

package com.meridian.tv.player

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import java.util.Locale

/** The viewer's subtitle timing, in steps of [STEP_MS] and kept within [LIMIT_MS] either way. */
object SubtitleSync {
    const val STEP_MS = 500L
    const val LIMIT_MS = 10_000L

    fun nudge(currentMs: Long, stepMs: Long): Long = (currentMs + stepMs).coerceIn(-LIMIT_MS, LIMIT_MS)

    /** "0.0s", "+0.5s" or "-1.5s". A positive offset shows subtitles later. */
    fun label(offsetMs: Long): String =
        if (offsetMs == 0L) "0.0s" else String.format(Locale.ROOT, "%+.1fs", offsetMs / 1000.0)
}

/**
 * Renderers that move the subtitles by the delay returned from [delayUs]: a positive delay shows them later, a negative
 * one earlier. The delay is read on every render pass, so it changes during playback without reloading the stream.
 */
class SubtitleSyncRenderersFactory(
    context: Context,
    private val delayUs: () -> Long,
) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (index in out.indices) {
            val renderer = out[index]
            if (renderer.trackType == C.TRACK_TYPE_TEXT) out[index] = SubtitleDelayRenderer(renderer, delayUs)
        }
    }
}

/** Renders the text track as if the playback position were earlier by the delay. */
private class SubtitleDelayRenderer(
    delegate: Renderer,
    private val delayUs: () -> Long,
) : ForwardingRenderer(delegate) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - delayUs(), elapsedRealtimeUs)
    }
}
