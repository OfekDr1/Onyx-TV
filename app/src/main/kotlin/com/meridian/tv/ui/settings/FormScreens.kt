package com.meridian.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.meridian.domain.model.SourceField
import com.meridian.domain.model.SourceType
import com.meridian.tv.R
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.FocusMemoryScope
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

/** A centred single-column form. Every field and button is one D-pad stop, top to bottom. */
@Composable
private fun FormScaffold(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    FocusMemoryScope {
        Box(Modifier.fillMaxSize().background(Palette.ScreenGradient), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .width(640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 36.dp, horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(title, style = Type.Headline)
                Text(subtitle, style = Type.Body, color = Palette.TextDim)
                content()
            }
        }
    }
}

@Composable
private fun FormStatus(busy: Boolean, busyText: String, error: String?) {
    when {
        busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spinner(size = 24.dp)
            Text(busyText, style = Type.Body, color = Palette.TextDim)
        }
        error != null -> Text(error, style = Type.Body, color = Palette.Live)
    }
}

@Composable
fun SourceEditorScreen(onDone: () -> Unit, viewModel: SourceEditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.saved) { if (state.saved) onDone() }
    if (state.loading) {
        LoadingBox()
        return
    }
    val draft = state.draft
    val required = stringResource(R.string.field_required)

    FormScaffold(
        title = stringResource(if (state.editing) R.string.source_edit_title else R.string.source_add_title),
        subtitle = stringResource(R.string.source_form_subtitle),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MChip(
                text = stringResource(R.string.source_type_xtream),
                selected = draft.type == SourceType.XTREAM,
                onClick = { viewModel.setType(SourceType.XTREAM) },
                modifier = Modifier.focusMemory("type-xtream", default = true),
            )
            MChip(
                text = stringResource(R.string.source_type_m3u),
                selected = draft.type == SourceType.M3U,
                onClick = { viewModel.setType(SourceType.M3U) },
                modifier = Modifier.focusMemory("type-m3u"),
            )
        }
        TvTextField(
            value = draft.name,
            onValueChange = { value -> viewModel.update { it.copy(name = value) } },
            label = stringResource(R.string.field_name),
            placeholder = stringResource(R.string.field_name_hint),
            isError = SourceField.NAME in state.invalid,
            supportingText = required.takeIf { SourceField.NAME in state.invalid },
        )
        if (draft.type == SourceType.XTREAM) {
            TvTextField(
                value = draft.serverUrl,
                onValueChange = { value -> viewModel.update { it.copy(serverUrl = value) } },
                label = stringResource(R.string.field_server_url),
                placeholder = "http://example.com:8080",
                keyboardType = KeyboardType.Uri,
                leadingIcon = Icons.Rounded.Dns,
                isError = SourceField.SERVER_URL in state.invalid,
                supportingText = stringResource(R.string.field_url_invalid).takeIf { SourceField.SERVER_URL in state.invalid },
            )
            TvTextField(
                value = draft.username,
                onValueChange = { value -> viewModel.update { it.copy(username = value) } },
                label = stringResource(R.string.field_username),
                leadingIcon = Icons.Rounded.Person,
                isError = SourceField.USERNAME in state.invalid,
                supportingText = required.takeIf { SourceField.USERNAME in state.invalid },
            )
            TvTextField(
                value = draft.password,
                onValueChange = { value -> viewModel.update { it.copy(password = value) } },
                label = stringResource(R.string.field_password),
                isPassword = true,
                leadingIcon = Icons.Rounded.Lock,
                isError = SourceField.PASSWORD in state.invalid,
                supportingText = required.takeIf { SourceField.PASSWORD in state.invalid },
            )
        } else {
            TvTextField(
                value = draft.playlistUrl,
                onValueChange = { value -> viewModel.update { it.copy(playlistUrl = value) } },
                label = stringResource(R.string.field_playlist_url),
                placeholder = "http://example.com/playlist.m3u",
                keyboardType = KeyboardType.Uri,
                leadingIcon = Icons.Rounded.Link,
                isError = SourceField.PLAYLIST_URL in state.invalid,
                supportingText = stringResource(R.string.field_url_invalid).takeIf { SourceField.PLAYLIST_URL in state.invalid },
            )
            TvTextField(
                value = draft.epgUrl,
                onValueChange = { value -> viewModel.update { it.copy(epgUrl = value) } },
                label = stringResource(R.string.field_epg_url),
                placeholder = "http://example.com/guide.xml",
                keyboardType = KeyboardType.Uri,
                leadingIcon = Icons.Rounded.Link,
                isError = SourceField.EPG_URL in state.invalid,
                supportingText = if (SourceField.EPG_URL in state.invalid) {
                    stringResource(R.string.field_url_invalid)
                } else {
                    stringResource(R.string.field_epg_url_hint)
                },
            )
        }
        FormStatus(state.saving, stringResource(R.string.source_verifying), state.error?.let { context.errorText(it) })
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(
                text = stringResource(R.string.action_save),
                icon = Icons.Rounded.Check,
                style = ButtonStyle.PRIMARY,
                enabled = !state.saving,
                onClick = viewModel::save,
            )
            MButton(stringResource(R.string.action_cancel), onDone)
        }
    }
}

@Composable
fun JellyfinConnectScreen(onDone: () -> Unit, viewModel: JellyfinConnectViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.connected) { if (state.connected) onDone() }

    FormScaffold(
        title = stringResource(R.string.jellyfin_connect_title),
        subtitle = stringResource(R.string.jellyfin_connect_subtitle),
    ) {
        TvTextField(
            value = state.serverUrl,
            onValueChange = viewModel::setServerUrl,
            label = stringResource(R.string.field_server_url),
            placeholder = "http://192.168.1.10:8096",
            keyboardType = KeyboardType.Uri,
            leadingIcon = Icons.Rounded.Dns,
            modifier = Modifier.focusMemory("server", default = true),
        )
        TvTextField(
            value = state.username,
            onValueChange = viewModel::setUsername,
            label = stringResource(R.string.field_username),
            leadingIcon = Icons.Rounded.Person,
        )
        TvTextField(
            value = state.password,
            onValueChange = viewModel::setPassword,
            label = stringResource(R.string.field_password),
            isPassword = true,
            leadingIcon = Icons.Rounded.Lock,
        )
        FormStatus(state.connecting, stringResource(R.string.jellyfin_connecting), state.error?.let { context.errorText(it) })
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(
                text = stringResource(R.string.action_connect),
                icon = Icons.Rounded.Link,
                style = ButtonStyle.PRIMARY,
                enabled = !state.connecting,
                onClick = viewModel::connect,
            )
            MButton(stringResource(R.string.action_cancel), onDone)
        }
    }
}
