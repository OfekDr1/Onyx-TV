package com.meridian.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ProvideTextStyle
import androidx.tv.material3.darkColorScheme

/** Ink-black surfaces, warm amber accents, and pure white reserved for whatever holds focus. */
object Palette {
    val Background = Color(0xFF05070C)
    val Surface = Color(0xFF0F131C)
    val SurfaceHigh = Color(0xFF1A2130)
    val SurfaceBright = Color(0xFF28324A)
    val Outline = Color(0xFF2C3650)
    val Text = Color(0xFFF3F5FA)
    val TextDim = Color(0xFFB1B9CA)
    val TextFaint = Color(0xFF78829A)
    val Accent = Color(0xFFFFB84A)
    val AccentSoft = Color(0x33FFB84A)
    val OnAccent = Color(0xFF1B1203)
    val Live = Color(0xFFFF4B5C)
    val Success = Color(0xFF45D08C)
    val Focus = Color(0xFFFFFFFF)
    val OnFocus = Color(0xFF05070C)
    val Scrim = Color(0xCC05070C)

    val ScreenGradient = Brush.verticalGradient(listOf(Color(0xFF0B1020), Background))
}

object Type {
    val Display = TextStyle(fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold)
    val Headline = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
    val Title = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal)
    val Label = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val Caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val Overline = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}

object Dimens {
    /** Keeps content clear of the part of the panel a TV may crop. */
    val SafeHorizontal = 40.dp
    val SafeVertical = 24.dp
    val FocusBorder = 3.dp
    val RailCollapsed = 72.dp
    val RailExpanded = 228.dp
}

@Composable
fun MeridianTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Palette.OnAccent,
            secondary = Palette.Accent,
            onSecondary = Palette.OnAccent,
            background = Palette.Background,
            onBackground = Palette.Text,
            surface = Palette.Surface,
            onSurface = Palette.Text,
            surfaceVariant = Palette.SurfaceHigh,
            onSurfaceVariant = Palette.TextDim,
            border = Palette.Outline,
            error = Palette.Live,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Palette.Text) {
            ProvideTextStyle(Type.Body, content)
        }
    }
}
