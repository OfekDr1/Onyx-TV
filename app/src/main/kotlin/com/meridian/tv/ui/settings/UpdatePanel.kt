package com.meridian.tv.ui.settings

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.meridian.domain.model.AppRelease
import com.meridian.tv.BuildConfig
import com.meridian.tv.R
import com.meridian.tv.ui.components.ActionButtonMinHeight
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

/** The installed version, and a check of GitHub for a newer release that can be installed from here. */
@Composable
internal fun UpdatePanel(state: UpdateUiState, onCheck: () -> Unit, onInstall: (AppRelease) -> Unit) {
    val busy = state == UpdateUiState.Checking || state is UpdateUiState.Downloading
    Panel(stringResource(R.string.settings_about)) {
        Text(
            stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            style = Type.Body,
            color = Palette.TextDim,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        MButton(
            text = stringResource(R.string.update_check),
            icon = Icons.Rounded.Refresh,
            onClick = onCheck,
            enabled = !busy,
            modifier = Modifier
                .defaultMinSize(minHeight = ActionButtonMinHeight)
                .padding(start = 10.dp, top = 6.dp)
                .focusMemory("update:check"),
        )
        UpdateStatus(state, onInstall)
    }
}

@Composable
private fun UpdateStatus(state: UpdateUiState, onInstall: (AppRelease) -> Unit) {
    val context = LocalContext.current
    when (state) {
        UpdateUiState.Idle -> Unit
        UpdateUiState.Checking -> UpdateLine(stringResource(R.string.update_checking), Palette.TextDim)
        UpdateUiState.UpToDate -> UpdateLine(stringResource(R.string.update_up_to_date, BuildConfig.VERSION_NAME), Palette.Success)
        is UpdateUiState.CheckFailed ->
            UpdateLine(stringResource(R.string.update_check_failed, context.errorText(state.error)), Palette.Live)
        is UpdateUiState.Available -> {
            UpdateLine(stringResource(R.string.update_available, state.release.tag), Palette.Success)
            if (state.release.notes.isNotEmpty()) {
                Text(
                    state.release.notes,
                    style = Type.Caption,
                    color = Palette.TextDim,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
            if (state.release.apk != null) {
                MButton(
                    text = stringResource(R.string.update_install),
                    icon = Icons.Rounded.Download,
                    style = ButtonStyle.PRIMARY,
                    onClick = { onInstall(state.release) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = ActionButtonMinHeight)
                        .padding(start = 10.dp, top = 6.dp)
                        .focusMemory("update:install"),
                )
            } else {
                UpdateLine(stringResource(R.string.update_no_package), Palette.TextDim)
            }
        }
        is UpdateUiState.Downloading -> {
            val progress = state.progress
            UpdateLine(
                if (progress == null) {
                    stringResource(R.string.update_downloading_unknown)
                } else {
                    stringResource(R.string.update_downloading, (progress * 100).toInt())
                },
                Palette.TextDim,
            )
            ProgressLine(
                fraction = progress ?: 0.05f,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                color = Palette.Accent,
            )
        }
        is UpdateUiState.DownloadFailed ->
            UpdateLine(stringResource(R.string.update_download_failed, context.errorText(state.error)), Palette.Live)
        is UpdateUiState.Opened -> UpdateLine(stringResource(R.string.update_opened), Palette.Success)
        is UpdateUiState.InstallBlocked -> UpdateLine(stringResource(R.string.update_install_blocked), Palette.Live)
    }
}

@Composable
private fun UpdateLine(message: String, color: Color) {
    Text(message, style = Type.Caption, color = color, modifier = Modifier.padding(horizontal = 10.dp))
}
