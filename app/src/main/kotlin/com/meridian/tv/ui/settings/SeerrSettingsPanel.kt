package com.meridian.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import com.meridian.tv.R
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

/** Seerr (Discover and requests): the server address and key, and a check that they work. */
@Composable
internal fun SeerrPanel(
    seerr: SeerrSettings?,
    test: SeerrTestState,
    users: List<SeerrUser>,
    selectedUserId: Int?,
    onConfigure: () -> Unit,
    onTest: () -> Unit,
    onDisconnect: () -> Unit,
    onPickUser: () -> Unit,
) {
    Panel(stringResource(R.string.settings_seerr)) {
        if (seerr == null) {
            Text(
                stringResource(R.string.settings_seerr_disconnected),
                style = Type.Body,
                color = Palette.TextDim,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
            MButton(
                text = stringResource(R.string.settings_seerr_configure),
                icon = Icons.Rounded.Link,
                style = ButtonStyle.PRIMARY,
                onClick = onConfigure,
                modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("seerr-configure"),
            )
        } else {
            Text(
                seerr.serverUrl,
                style = Type.Caption,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
            Row(Modifier.padding(start = 10.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MButton(
                    text = stringResource(R.string.settings_seerr_edit),
                    onClick = onConfigure,
                    modifier = Modifier.focusMemory("seerr-edit"),
                )
                MButton(
                    text = stringResource(R.string.settings_seerr_test),
                    onClick = onTest,
                    modifier = Modifier.focusMemory("seerr-test"),
                )
                MButton(
                    text = stringResource(R.string.settings_seerr_disconnect),
                    icon = Icons.AutoMirrored.Rounded.Logout,
                    style = ButtonStyle.DANGER,
                    onClick = onDisconnect,
                    modifier = Modifier.focusMemory("seerr-disconnect"),
                )
            }
            ValueRow(
                title = stringResource(R.string.settings_seerr_user),
                value = users.firstOrNull { it.id == selectedUserId }?.displayName
                    ?: stringResource(R.string.settings_seerr_user_auto),
                onClick = onPickUser,
                modifier = Modifier.focusMemory("seerr-user"),
            )
            SeerrTestLine(test)
        }
    }
}

@Composable
private fun SeerrTestLine(test: SeerrTestState) {
    val context = LocalContext.current
    val (message, color) = when (test) {
        SeerrTestState.Idle -> return
        SeerrTestState.Testing -> stringResource(R.string.settings_seerr_testing) to Palette.TextDim
        is SeerrTestState.Connected -> stringResource(
            R.string.settings_seerr_connected,
            test.version?.let { " · v$it" }.orEmpty(),
        ) to Palette.Success
        is SeerrTestState.Failed -> stringResource(R.string.settings_seerr_failed, context.errorText(test.error)) to Palette.Live
    }
    Text(message, style = Type.Caption, color = color, modifier = Modifier.padding(start = 10.dp, top = 4.dp, end = 10.dp))
}

/** Edits the Seerr address and key together. Stays open while the values are not usable. */
@Composable
internal fun SeerrConnectDialog(
    initial: SeerrSettings?,
    onSave: (String, String, (Boolean) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by remember { mutableStateOf(initial?.serverUrl.orEmpty()) }
    var key by remember { mutableStateOf(initial?.apiKey.orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    MDialog(onDismiss = onDismiss, maxWidth = 620.dp) {
        Text(stringResource(R.string.settings_seerr_connect), style = Type.Headline)
        TvTextField(
            value = url,
            onValueChange = {
                url = it
                invalid = false
            },
            label = stringResource(R.string.settings_seerr_url),
            placeholder = stringResource(R.string.settings_seerr_url_example),
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Next,
        )
        TvTextField(
            value = key,
            onValueChange = {
                key = it
                invalid = false
            },
            label = stringResource(R.string.settings_seerr_key),
            isPassword = true,
            imeAction = ImeAction.Done,
        )
        if (invalid) {
            Text(stringResource(R.string.settings_seerr_invalid), style = Type.Caption, color = Palette.Live)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(stringResource(R.string.action_cancel), onDismiss)
            MButton(
                text = stringResource(R.string.action_save),
                style = ButtonStyle.PRIMARY,
                onClick = { onSave(url, key) { saved -> if (saved) onDismiss() else invalid = true } },
            )
        }
    }
}
