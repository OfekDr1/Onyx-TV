package com.meridian.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.meridian.domain.logic.PinCode
import com.meridian.tv.R
import com.meridian.tv.ui.components.ActionButtonMinHeight
import com.meridian.tv.ui.components.ActionButtonPadding
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type

/** Simple Viewing Mode: a switch in Settings. Turning it on or off both need a PIN, set when it is first turned on. */
@Composable
internal fun SimpleModePanel(enabled: Boolean, onToggle: () -> Unit) {
    Panel(stringResource(R.string.settings_simple_mode)) {
        Text(
            stringResource(R.string.simple_mode_note),
            style = Type.Caption,
            color = Palette.TextDim,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        ValueRow(
            stringResource(R.string.simple_mode_enabled),
            onOff(enabled),
            onToggle,
            Modifier.focusMemory("simple:toggle"),
        )
    }
}

/**
 * Four digits entered on a keypad that works with the D-pad. The entry clears as soon as it is submitted, so a wrong
 * PIN can be typed again straight away.
 */
@Composable
internal fun PinDialog(
    title: String,
    message: String?,
    error: String?,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var entered by remember { mutableStateOf("") }
    MDialog(onDismiss = onDismiss, maxWidth = 460.dp) {
        Text(title, style = Type.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (message != null) Text(message, style = Type.Body, color = Palette.TextDim)
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(PinCode.LENGTH) { index ->
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (index < entered.length) Palette.Accent else Palette.SurfaceBright),
                )
            }
        }
        if (error != null) Text(error, style = Type.Caption, color = Palette.Live)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { digit ->
                        PinKey(digit, Modifier.initialFocus(enabled = digit == "1")) { entered = entered.withDigit(digit) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PinKey(stringResource(R.string.pin_delete)) { entered = entered.dropLast(1) }
                PinKey("0") { entered = entered.withDigit("0") }
                PinKey(stringResource(R.string.pin_ok), enabled = entered.length == PinCode.LENGTH) {
                    val pin = entered
                    entered = ""
                    onSubmit(pin)
                }
            }
        }
        MButton(
            text = stringResource(R.string.action_cancel),
            onClick = onDismiss,
            modifier = Modifier.defaultMinSize(minHeight = ActionButtonMinHeight),
            contentPadding = ActionButtonPadding,
        )
    }
}

/** Setting Simple Viewing Mode up: the new PIN is entered twice, and [onConfirm] gets it once both entries match. */
@Composable
internal fun SimpleModeSetupDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val mismatch = stringResource(R.string.simple_mode_mismatch)
    val pending = first
    if (pending == null) {
        PinDialog(
            title = stringResource(R.string.simple_mode_setup_title),
            message = stringResource(R.string.simple_mode_setup_message),
            error = error,
            onSubmit = { entered ->
                first = entered
                error = null
            },
            onDismiss = onDismiss,
        )
    } else {
        PinDialog(
            title = stringResource(R.string.simple_mode_confirm_title),
            message = null,
            error = error,
            onSubmit = { entered ->
                if (entered == pending) {
                    onConfirm(entered)
                } else {
                    first = null
                    error = mismatch
                }
            },
            onDismiss = onDismiss,
        )
    }
}

/** Asks for the PIN that leaves Simple Viewing Mode. [wrongPin] shows that the last attempt did not match. */
@Composable
internal fun SimpleModeExitDialog(wrongPin: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    PinDialog(
        title = stringResource(R.string.simple_mode_exit_title),
        message = stringResource(R.string.simple_mode_exit_message),
        error = if (wrongPin) stringResource(R.string.simple_mode_wrong_pin) else null,
        onSubmit = onSubmit,
        onDismiss = onDismiss,
    )
}

@Composable
private fun PinKey(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    MButton(
        text = label,
        onClick = onClick,
        modifier = modifier.width(96.dp).defaultMinSize(minHeight = ActionButtonMinHeight),
        enabled = enabled,
        contentPadding = ActionButtonPadding,
    )
}

private fun String.withDigit(digit: String): String = if (length < PinCode.LENGTH) this + digit else this
