package com.meridian.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified

/** True inside Live TV and the guide while Simple Viewing Mode is on. There, text and row spacing are enlarged. */
val LocalLiteMode = compositionLocalOf { false }

/** The factor Simple Viewing Mode applies to type and spacing in Live TV and the guide. */
const val LITE_SCALE = 1.3f

/** [style] with its size enlarged in Simple Viewing Mode, and unchanged otherwise. */
@Composable
@ReadOnlyComposable
fun liteText(style: TextStyle): TextStyle {
    if (!LocalLiteMode.current) return style
    return style.copy(
        fontSize = if (style.fontSize.isSpecified) style.fontSize * LITE_SCALE else style.fontSize,
        lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * LITE_SCALE else style.lineHeight,
    )
}

/** [normal] in the usual layout, [lite] in Simple Viewing Mode. */
@Composable
@ReadOnlyComposable
fun liteDp(normal: Dp, lite: Dp): Dp = if (LocalLiteMode.current) lite else normal
