package com.meridian.tv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type

/**
 * A text field built for a remote. It is one focus stop like any button; pressing OK starts
 * editing and raises the keyboard, and the keyboard's action key or Back ends editing and puts
 * focus back on the field. The D-pad therefore never gets stuck inside the text.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isError: Boolean = false,
    supportingText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    leadingIcon: ImageVector? = null,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {},
) {
    var editing by remember { mutableStateOf(false) }
    var fieldHadFocus by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val frameFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(12.dp)

    fun stopEditing() {
        keyboard?.hide()
        runCatching { frameFocus.requestFocus() }
        editing = false
    }

    BackHandler(enabled = editing) { stopEditing() }
    LaunchedEffect(editing) {
        if (editing) {
            fieldFocus.requestFocusSafely()
            keyboard?.show()
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.Caption, color = if (isError) Palette.Live else Palette.TextDim)
        val idleBorder = when {
            editing -> Border(BorderStroke(Dimens.FocusBorder, Palette.Accent), shape = shape)
            isError -> Border(BorderStroke(2.dp, Palette.Live), shape = shape)
            else -> Border(BorderStroke(1.dp, Palette.Outline), shape = shape)
        }
        Surface(
            onClick = { editing = true },
            modifier = Modifier.fillMaxWidth().focusRequester(frameFocus),
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Palette.SurfaceHigh,
                contentColor = Palette.Text,
                focusedContainerColor = Palette.SurfaceBright,
                focusedContentColor = Palette.Text,
                pressedContainerColor = Palette.SurfaceBright,
                pressedContentColor = Palette.Text,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f, pressedScale = 1.02f),
            border = ClickableSurfaceDefaults.border(
                border = idleBorder,
                focusedBorder = focusBorder(shape),
                pressedBorder = focusBorder(shape),
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (leadingIcon != null) {
                    Icon(leadingIcon, contentDescription = null, tint = Palette.TextDim, modifier = Modifier.size(22.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = Type.Body, color = Palette.TextFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldFocus)
                            .focusProperties { canFocus = editing }
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    fieldHadFocus = true
                                } else if (fieldHadFocus) {
                                    fieldHadFocus = false
                                    editing = false
                                }
                            },
                        singleLine = true,
                        textStyle = Type.Body.copy(color = Palette.Text),
                        cursorBrush = SolidColor(Palette.Accent),
                        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
                            imeAction = imeAction,
                        ),
                        keyboardActions = KeyboardActions(
                            onAny = {
                                stopEditing()
                                onImeAction()
                            },
                        ),
                    )
                }
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Text(supportingText, style = Type.Caption, color = if (isError) Palette.Live else Palette.TextFaint)
        }
    }
}

/**
 * A modal panel in its own window, so focus cannot leave it and Back always dismisses it.
 * Callers mark the control that should start focused with [initialFocus].
 */
@Composable
fun MDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 620.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Palette.Scrim), contentAlignment = Alignment.Center) {
            Column(
                modifier = modifier
                    .widthIn(min = 420.dp, max = maxWidth)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Palette.Surface)
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}
