package com.meridian.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasFailure
import com.meridian.tv.R
import com.meridian.tv.ui.components.ActionButtonMinHeight
import com.meridian.tv.ui.components.ActionButtonPadding
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type

/** Recordings copied to a NAS share: whether that happens, what becomes of the device's copy, and where the share is. */
@Composable
internal fun NasPanel(
    settings: NasExportSettings,
    onAutoExport: (Boolean) -> Unit,
    onDeleteLocal: (Boolean) -> Unit,
    onEdit: () -> Unit,
) {
    Panel(stringResource(R.string.settings_nas)) {
        ValueRow(
            stringResource(R.string.nas_auto_export),
            onOff(settings.enabled),
            { onAutoExport(!settings.enabled) },
            Modifier.focusMemory("nas:auto"),
        )
        ValueRow(
            stringResource(R.string.nas_delete_local),
            onOff(settings.deleteLocalAfterUpload),
            { onDeleteLocal(!settings.deleteLocalAfterUpload) },
            Modifier.focusMemory("nas:delete-local"),
        )
        ValueRow(
            stringResource(R.string.nas_server),
            nasServerText(settings),
            onEdit,
            Modifier.focusMemory("nas:server"),
        )
    }
}

@Composable
private fun nasServerText(settings: NasExportSettings): String = when {
    settings.host.isBlank() -> stringResource(R.string.nas_not_set)
    settings.share.isBlank() -> settings.host
    else -> settings.host + "  /  " + settings.share
}

/**
 * The NAS connection. [onTest] checks the values on screen and reports into [test]; [onSave] stores them and closes.
 */
@Composable
internal fun NasEditDialog(
    initial: NasExportSettings,
    test: NasTestState,
    onTest: (NasExportSettings) -> Unit,
    onSave: (NasExportSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var host by remember { mutableStateOf(initial.host) }
    var share by remember { mutableStateOf(initial.share) }
    var baseFolder by remember { mutableStateOf(initial.baseFolder) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    val current = initial.copy(
        host = host.trim(),
        share = share.trim(),
        baseFolder = baseFolder.trim(),
        username = username.trim(),
        password = password,
    )
    // Sized for a 1080p TV. The fields scroll when they do not fit, and the footer stays pinned below them.
    MDialog(
        onDismiss = onDismiss,
        maxWidth = 680.dp,
        modifier = Modifier.widthIn(min = 520.dp, max = 680.dp).heightIn(max = 540.dp),
    ) {
        Text(stringResource(R.string.nas_edit_title), style = Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                // Room inside the scroll area for the focus ring of the field at its edge.
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvTextField(
                value = host,
                onValueChange = { host = it },
                label = stringResource(R.string.nas_host),
                placeholder = stringResource(R.string.nas_host_hint),
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            )
            TvTextField(
                value = share,
                onValueChange = { share = it },
                label = stringResource(R.string.nas_share),
                imeAction = ImeAction.Next,
            )
            TvTextField(
                value = baseFolder,
                onValueChange = { baseFolder = it },
                label = stringResource(R.string.nas_base_folder),
                placeholder = stringResource(R.string.nas_base_folder_hint),
                imeAction = ImeAction.Next,
            )
            TvTextField(
                value = username,
                onValueChange = { username = it },
                label = stringResource(R.string.nas_username),
                imeAction = ImeAction.Next,
            )
            TvTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.nas_password),
                isPassword = true,
            )
            NasTestLine(test)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        ) {
            MButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = ActionButtonMinHeight),
                contentPadding = ActionButtonPadding,
            )
            MButton(
                text = stringResource(R.string.nas_test),
                onClick = { onTest(current) },
                enabled = test != NasTestState.Testing,
                modifier = Modifier.defaultMinSize(minHeight = ActionButtonMinHeight),
                contentPadding = ActionButtonPadding,
            )
            MButton(
                text = stringResource(R.string.action_save),
                style = ButtonStyle.PRIMARY,
                onClick = { onSave(current) },
                modifier = Modifier.defaultMinSize(minHeight = ActionButtonMinHeight),
                contentPadding = ActionButtonPadding,
            )
        }
    }
}

@Composable
private fun NasTestLine(test: NasTestState) {
    val (message, color) = when (test) {
        NasTestState.Idle -> return
        NasTestState.Testing -> stringResource(R.string.nas_testing) to Palette.TextDim
        NasTestState.Passed -> stringResource(R.string.nas_test_passed) to Palette.Success
        is NasTestState.Failed -> stringResource(R.string.nas_test_failed, nasReasonText(test.reason)) to Palette.Live
    }
    Text(message, style = Type.Caption, color = color)
}

@Composable
private fun nasReasonText(reason: NasFailure): String = stringResource(
    when (reason) {
        NasFailure.NOT_CONFIGURED -> R.string.nas_reason_not_configured
        NasFailure.UNREACHABLE -> R.string.nas_reason_unreachable
        NasFailure.TIMED_OUT -> R.string.nas_reason_timed_out
        NasFailure.AUTHENTICATION -> R.string.nas_reason_authentication
        NasFailure.SHARE_NOT_FOUND -> R.string.nas_reason_share_not_found
        NasFailure.ACCESS_DENIED -> R.string.nas_reason_access_denied
        NasFailure.UNKNOWN -> R.string.nas_reason_unknown
    },
)
