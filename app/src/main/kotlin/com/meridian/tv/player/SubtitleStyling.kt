package com.meridian.tv.player

import android.graphics.Color
import androidx.annotation.StringRes
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.SubtitleBackground
import com.meridian.domain.model.SubtitleColor
import com.meridian.domain.model.SubtitleEdge
import com.meridian.domain.model.SubtitleSize
import com.meridian.tv.R

/**
 * Applies [appearance] to the player's subtitles. The window colour is always transparent, so the
 * background only ever sits behind the text itself and never as a box across the whole caption block.
 */
internal fun SubtitleView.applyAppearance(appearance: SubtitleAppearance) {
    setStyle(
        CaptionStyleCompat(
            textArgb(appearance.color),
            backgroundArgb(appearance.background),
            Color.TRANSPARENT,
            edgeType(appearance.edge),
            Color.BLACK,
            null,
        ),
    )
    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * appearance.size.scale)
}

internal fun textArgb(color: SubtitleColor): Int = when (color) {
    SubtitleColor.WHITE -> Color.WHITE
    SubtitleColor.YELLOW -> 0xFFFFD54F.toInt()
}

internal fun backgroundArgb(background: SubtitleBackground): Int = when (background) {
    SubtitleBackground.NONE -> Color.TRANSPARENT
    SubtitleBackground.SEMI_TRANSPARENT -> 0x80000000.toInt()
    SubtitleBackground.SOLID -> Color.BLACK
}

internal fun edgeType(edge: SubtitleEdge): Int = when (edge) {
    SubtitleEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
    SubtitleEdge.DROP_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
    SubtitleEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
}

@StringRes
internal fun subtitleSizeLabel(size: SubtitleSize): Int = when (size) {
    SubtitleSize.SMALL -> R.string.subtitle_size_small
    SubtitleSize.NORMAL -> R.string.subtitle_size_normal
    SubtitleSize.LARGE -> R.string.subtitle_size_large
    SubtitleSize.EXTRA_LARGE -> R.string.subtitle_size_extra_large
}

@StringRes
internal fun subtitleBackgroundLabel(background: SubtitleBackground): Int = when (background) {
    SubtitleBackground.NONE -> R.string.subtitle_background_none
    SubtitleBackground.SEMI_TRANSPARENT -> R.string.subtitle_background_semi
    SubtitleBackground.SOLID -> R.string.subtitle_background_solid
}

@StringRes
internal fun subtitleEdgeLabel(edge: SubtitleEdge): Int = when (edge) {
    SubtitleEdge.OUTLINE -> R.string.subtitle_edge_outline
    SubtitleEdge.DROP_SHADOW -> R.string.subtitle_edge_shadow
    SubtitleEdge.NONE -> R.string.subtitle_edge_none
}

@StringRes
internal fun subtitleColorLabel(color: SubtitleColor): Int = when (color) {
    SubtitleColor.WHITE -> R.string.subtitle_color_white
    SubtitleColor.YELLOW -> R.string.subtitle_color_yellow
}

/** The option after this one, wrapping round to the first. Lets a single row step through a setting. */
internal inline fun <reified T : Enum<T>> T.next(): T {
    val options = enumValues<T>()
    return options[(ordinal + 1) % options.size]
}
