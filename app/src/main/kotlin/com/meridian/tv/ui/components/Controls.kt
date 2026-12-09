package com.meridian.tv.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.initialsOf

/*
 * One focus language for the whole app:
 *  - controls made of text (buttons, chips, rows, rail items) invert to solid white when focused;
 *  - artwork (posters, stills, logos) gains a solid white border, a slight lift and a soft glow.
 * Nothing else in the interface is ever pure white, so focus cannot be mistaken for anything else.
 */

val CardShape = RoundedCornerShape(12.dp)
val PillShape = RoundedCornerShape(50)
val RowShape = RoundedCornerShape(10.dp)

fun focusBorder(shape: Shape): Border = Border(BorderStroke(Dimens.FocusBorder, Palette.Focus), shape = shape)

private val FocusGlow = Glow(Palette.Focus.copy(alpha = 0.35f), 10.dp)

/** Secondary text colour that stays readable on both dark and focused (white) containers. */
@Composable
fun dimContent(): Color = LocalContentColor.current.copy(alpha = 0.72f)

/** The accent colour, swapped for ink while the surrounding control is focused (white). */
@Composable
fun accentContent(): Color = if (LocalContentColor.current.luminance() < 0.5f) Palette.OnFocus else Palette.Accent

@Composable
fun faintContent(): Color = LocalContentColor.current.copy(alpha = 0.5f)

/** Requests focus once the target is attached, which can take a frame or two after it appears. */
suspend fun FocusRequester.requestFocusSafely(attempts: Int = 12): Boolean {
    repeat(attempts) {
        withFrameNanos { }
        // An unattached requester reports false rather than throwing, so keep trying.
        if (runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)) return true
    }
    return false
}

/**
 * Entering this group with the D-pad lands on [target] rather than on whichever child happens to
 * be nearest. Used where one child is the group's current selection (a tab, a category, a menu
 * entry) and merely passing through must not change that selection.
 */
fun Modifier.focusEnterTarget(target: FocusRequester): Modifier = focusProperties {
    onEnter = { target.requestFocus(FocusDirection.Enter) }
}

/**
 * Makes an initial focus request happen once per container. Without it, a lazy list item that
 * scrolls away and back would be composed afresh and pull focus to itself again.
 */
class FocusGate {
    var used = false
}

/** Gives this element focus when it first appears. With a [gate], only the first time it appears. */
@Composable
fun Modifier.initialFocus(enabled: Boolean = true, gate: FocusGate? = null): Modifier {
    if (!enabled || gate?.used == true) return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (requester.requestFocusSafely()) gate?.used = true
    }
    return focusRequester(requester)
}

/** A focusable container for artwork: white border, lift and glow when focused. */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = CardShape,
    color: Color = Palette.Surface,
    focusedColor: Color = Palette.SurfaceBright,
    focusedScale: Float = 1.05f,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = color,
            contentColor = Palette.Text,
            focusedContainerColor = focusedColor,
            focusedContentColor = Palette.Text,
            pressedContainerColor = focusedColor,
            pressedContentColor = Palette.Text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale, pressedScale = focusedScale),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = focusBorder(shape),
            pressedBorder = focusBorder(shape),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = FocusGlow, pressedGlow = FocusGlow),
        content = content,
    )
}

/** The least height an action button takes, so its label is never squeezed inside a dialog footer. */
val ActionButtonMinHeight = 44.dp

/** The padding inside a dialog footer's action button. */
val ActionButtonPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)

enum class ButtonStyle { PRIMARY, SECONDARY, SUBTLE, DANGER }

@Composable
fun MButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: ButtonStyle = ButtonStyle.SECONDARY,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 11.dp),
) {
    val container = when (style) {
        ButtonStyle.PRIMARY -> Palette.Accent
        ButtonStyle.SECONDARY -> Palette.SurfaceHigh
        ButtonStyle.SUBTLE -> Color.Black.copy(alpha = 0.45f)
        ButtonStyle.DANGER -> Palette.SurfaceHigh
    }
    val content = when (style) {
        ButtonStyle.PRIMARY -> Palette.OnAccent
        ButtonStyle.SECONDARY -> Palette.Text
        ButtonStyle.SUBTLE -> Palette.TextDim
        ButtonStyle.DANGER -> Palette.Live
    }
    val outline = if (style == ButtonStyle.PRIMARY) Color.Transparent else Palette.Outline
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ClickableSurfaceDefaults.shape(PillShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            contentColor = content,
            focusedContainerColor = Palette.Focus,
            focusedContentColor = Palette.OnFocus,
            pressedContainerColor = Palette.Focus,
            pressedContentColor = Palette.OnFocus,
            disabledContainerColor = Palette.Surface,
            disabledContentColor = Palette.TextFaint,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f, pressedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, outline), shape = PillShape),
            focusedBorder = focusBorder(PillShape),
            pressedBorder = focusBorder(PillShape),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = FocusGlow),
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(text, style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
        }
    }
}

@Composable
fun MIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    tint: Color = Palette.Text,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = tint,
            focusedContainerColor = Palette.Focus,
            focusedContentColor = Palette.OnFocus,
            pressedContainerColor = Palette.Focus,
            pressedContentColor = Palette.OnFocus,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.15f, pressedScale = 1.05f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusBorder(CircleShape)),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = FocusGlow),
    ) {
        Icon(icon, contentDescription, modifier = Modifier.align(Alignment.Center).size(size * 0.5f))
    }
}

/** A text control with a persistent selected state: tabs, filter chips, list rows, rail items. */
@Composable
fun SelectableItem(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RowShape,
    color: Color = Color.Transparent,
    focusedScale: Float = 1.03f,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        shape = SelectableSurfaceDefaults.shape(shape),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = color,
            contentColor = Palette.Text,
            selectedContainerColor = Palette.AccentSoft,
            selectedContentColor = Palette.Accent,
            focusedContainerColor = Palette.Focus,
            focusedContentColor = Palette.OnFocus,
            focusedSelectedContainerColor = Palette.Focus,
            focusedSelectedContentColor = Palette.OnFocus,
            pressedContainerColor = Palette.Focus,
            pressedContentColor = Palette.OnFocus,
            pressedSelectedContainerColor = Palette.Focus,
            pressedSelectedContentColor = Palette.OnFocus,
        ),
        scale = SelectableSurfaceDefaults.scale(
            focusedScale = focusedScale,
            focusedSelectedScale = focusedScale,
            pressedScale = 1f,
            pressedSelectedScale = 1f,
        ),
        border = SelectableSurfaceDefaults.border(
            focusedBorder = focusBorder(shape),
            focusedSelectedBorder = focusBorder(shape),
        ),
        glow = SelectableSurfaceDefaults.glow(focusedGlow = FocusGlow, focusedSelectedGlow = FocusGlow),
        content = content,
    )
}

@Composable
fun MChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    SelectableItem(selected, onClick, modifier, shape = PillShape, color = Palette.SurfaceHigh, focusedScale = 1.06f) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = Type.Label, maxLines = 1)
        }
    }
}

/** A full-width list row. [content] is laid out in a [Row] with standard padding. */
@Composable
fun ListRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    color: Color = Color.Transparent,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    SelectableItem(selected, onClick, modifier.fillMaxWidth(), onLongClick, color = color, focusedScale = 1.02f) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
fun ProgressLine(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Palette.Accent,
    track: Color = Color.White.copy(alpha = 0.18f),
    height: Dp = 4.dp,
) {
    Box(modifier.height(height).clip(PillShape).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 44.dp, color: Color = Palette.Accent) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "angle",
    )
    Canvas(modifier.size(size)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = this.size.minDimension * 0.11f, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
}

/** A channel logo on a neutral tile, falling back to the channel's initials. */
@Composable
fun ChannelLogo(url: String?, name: String, modifier: Modifier = Modifier, width: Dp = 64.dp, height: Dp = 44.dp) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier.size(width, height).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1D2433)),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank() || failed) {
            Text(
                text = initialsOf(name),
                style = Type.Label,
                color = Palette.TextDim,
                fontSize = (height.value * 0.36f).sp,
                maxLines = 1,
            )
        } else {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(5.dp),
                contentScale = ContentScale.Fit,
                onError = { failed = true },
            )
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(84.dp).clip(CircleShape).background(Palette.SurfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(40.dp))
            }
            Text(title, style = Type.Headline, textAlign = TextAlign.Center)
            Text(message, style = Type.Body, color = Palette.TextDim, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(8.dp))
                MButton(actionLabel, onAction, style = ButtonStyle.PRIMARY)
            }
        }
    }
}

@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = Type.Caption, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Type.Overline, color = Palette.TextFaint, modifier = modifier)
}

/** A small status tag such as LIVE or REC. */
@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier, contentColor: Color = Color.White) {
    Box(modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 7.dp, vertical = 2.dp)) {
        Text(text, style = Type.Overline, color = contentColor, maxLines = 1)
    }
}
