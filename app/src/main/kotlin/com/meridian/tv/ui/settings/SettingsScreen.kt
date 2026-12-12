package com.meridian.tv.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.SourceType
import com.meridian.domain.model.SyncState
import com.meridian.domain.model.SyncTarget
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.ScreenHeader
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.accentContent
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.errorText

@Composable
fun SettingsScreen(actions: HomeActions, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sync by viewModel.syncStatus.collectAsStateWithLifecycle()
    var selectedSourceId by remember { mutableStateOf<Long?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val settings by viewModel.preferences.collectAsStateWithLifecycle()
    val cacheCleared by viewModel.cacheCleared.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<PreferenceDialog?>(null) }
    var storageError by remember { mutableStateOf<Int?>(null) }
    var seerrEditing by remember { mutableStateOf(false) }
    val seerr by viewModel.seerr.collectAsStateWithLifecycle()
    val seerrTest by viewModel.seerrTest.collectAsStateWithLifecycle()
    val seerrUsers by viewModel.seerrUserList.collectAsStateWithLifecycle()
    val seerrUserId by viewModel.seerrUserId.collectAsStateWithLifecycle()
    val nas by viewModel.nas.collectAsStateWithLifecycle()
    val nasTest by viewModel.nasTest.collectAsStateWithLifecycle()
    val updates: UpdateViewModel = hiltViewModel()
    val update by updates.state.collectAsStateWithLifecycle()
    var nasEditing by remember { mutableStateOf(false) }
    var enablingSimple by remember { mutableStateOf(false) }
    var exitingSimple by remember { mutableStateOf(false) }
    var wrongSimplePin by remember { mutableStateOf(false) }
    LaunchedEffect(seerr != null) {
        if (seerr != null) viewModel.loadSeerrUsers()
    }
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Without a persisted grant the folder would be unreachable after a restart.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.chooseRecordingLocation(uri.toString()) { accepted ->
                if (accepted) editing = null else storageError = R.string.storage_not_writable
            }
        }
    }
    // Many TV devices ship without the system folder picker, and launching it there throws.
    val browseFolders: () -> Boolean = {
        try {
            folderPicker.launch(null)
            true
        } catch (_: Exception) {
            false
        }
    }

    if (!state.loaded) {
        LoadingBox()
        return
    }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, top = Dimens.SafeVertical, end = Dimens.SafeHorizontal)) {
        ScreenHeader(stringResource(R.string.settings_title))
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Panel(stringResource(R.string.settings_sources)) {
                    if (state.sources.isEmpty()) {
                        Text(stringResource(R.string.settings_no_sources), style = Type.Body, color = Palette.TextDim, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                    for (source in state.sources) {
                        SourceRow(
                            source = source,
                            active = source.id == state.activeSourceId,
                            onClick = { selectedSourceId = source.id },
                            modifier = Modifier.focusMemory("source:${source.id}"),
                        )
                    }
                    MButton(
                        text = stringResource(R.string.settings_add_source),
                        icon = Icons.Rounded.Add,
                        style = ButtonStyle.PRIMARY,
                        onClick = { actions.editSource(null) },
                        modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("add-source"),
                    )
                }
                GeneralPanel(settings) { editing = it }
                SimpleModePanel(settings.simpleMode) {
                    if (settings.simpleMode) {
                        wrongSimplePin = false
                        exitingSimple = true
                    } else {
                        enablingSimple = true
                    }
                }
                GuidePanel(settings, cacheCleared) { editing = it }
                RecordingPanel(settings) { editing = it }
                NasPanel(
                    settings = nas,
                    onAutoExport = viewModel::setNasAutoExport,
                    onDeleteLocal = viewModel::setNasDeleteLocal,
                    onEdit = {
                        viewModel.resetNasTest()
                        nasEditing = true
                    },
                )
                UpdatePanel(state = update, onCheck = updates::check, onInstall = updates::install)
            }
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Panel(stringResource(R.string.settings_jellyfin)) {
                    val session = state.session
                    if (session == null) {
                        Text(stringResource(R.string.settings_jellyfin_disconnected), style = Type.Body, color = Palette.TextDim, modifier = Modifier.padding(horizontal = 10.dp))
                        MButton(
                            text = stringResource(R.string.settings_jellyfin_connect),
                            icon = Icons.Rounded.Link,
                            style = ButtonStyle.PRIMARY,
                            onClick = actions.connectJellyfin,
                            modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("jellyfin-connect"),
                        )
                    } else {
                        Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Palette.Success, modifier = Modifier.size(20.dp))
                                Text(
                                    session.serverName.ifBlank { session.serverUrl },
                                    style = Type.Body,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                stringResource(R.string.settings_jellyfin_user, session.userName) + "  ·  " + session.serverUrl,
                                style = Type.Caption,
                                color = Palette.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        MButton(
                            text = stringResource(R.string.settings_jellyfin_disconnect),
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            style = ButtonStyle.DANGER,
                            onClick = { confirmDisconnect = true },
                            modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("jellyfin-disconnect"),
                        )
                    }
                }
                SeerrPanel(
                    seerr = seerr,
                    test = seerrTest,
                    users = seerrUsers,
                    selectedUserId = seerrUserId,
                    onConfigure = { seerrEditing = true },
                    onTest = viewModel::testSeerrConnection,
                    onDisconnect = viewModel::disconnectSeerr,
                    onPickUser = { editing = PreferenceDialog.SeerrUserChoice },
                )
                Panel(stringResource(R.string.settings_sync)) {
                    ListRow({ viewModel.setAutoSync(!settings.autoSyncOnLaunch) }, Modifier.focusMemory("auto-sync")) {
                        Text(
                            stringResource(R.string.settings_auto_sync),
                            style = Type.Body,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(if (settings.autoSyncOnLaunch) R.string.option_on else R.string.option_off),
                            style = Type.Label,
                            color = accentContent(),
                            maxLines = 1,
                        )
                    }
                    SyncRow(stringResource(R.string.sync_channels), sync.channels, R.plurals.count_channels, { viewModel.syncNow(SyncTarget.CHANNELS) }, Modifier.focusMemory("sync-channels"))
                    SyncRow(stringResource(R.string.sync_epg), sync.epg, R.plurals.count_programs, { viewModel.syncNow(SyncTarget.EPG) }, Modifier.focusMemory("sync-epg"))
                    SyncRow(stringResource(R.string.sync_library), sync.library, R.plurals.count_titles, { viewModel.syncNow(SyncTarget.LIBRARY) }, Modifier.focusMemory("sync-library"))
                    MButton(
                        text = stringResource(R.string.sync_everything),
                        icon = Icons.Rounded.Sync,
                        onClick = viewModel::syncEverything,
                        modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("sync-all"),
                    )
                }
                PlaybackPanel(settings, viewModel) { editing = it }
                SubtitlePanel(settings) { editing = it }
                RemotePanel(settings, viewModel) { editing = it }
            }
        }
    }

    val selected = state.sources.firstOrNull { it.id == selectedSourceId }
    if (selected != null) {
        SourceDialog(
            source = selected,
            active = selected.id == state.activeSourceId,
            onDismiss = { selectedSourceId = null },
            onActivate = {
                viewModel.activate(selected.id)
                selectedSourceId = null
            },
            onSync = {
                viewModel.syncSource(selected.id)
                selectedSourceId = null
            },
            onEdit = {
                selectedSourceId = null
                actions.editSource(selected.id)
            },
            onDelete = {
                selectedSourceId = null
                viewModel.delete(selected.id)
            },
        )
    }
    editing?.let { dialog ->
        PreferenceDialogs(
            dialog = dialog,
            settings = settings,
            viewModel = viewModel,
            storageError = storageError,
            onStorageError = { storageError = it },
            onBrowse = browseFolders,
            onDismiss = { editing = null },
            seerrUsers = seerrUsers,
            seerrUserId = seerrUserId,
        )
    }
    if (seerrEditing) {
        SeerrConnectDialog(
            initial = seerr,
            onSave = viewModel::saveSeerrSettings,
            onDismiss = { seerrEditing = false },
        )
    }
    if (nasEditing) {
        NasEditDialog(
            initial = nas,
            test = nasTest,
            onTest = viewModel::testNas,
            onSave = {
                viewModel.saveNas(it)
                nasEditing = false
            },
            onDismiss = { nasEditing = false },
        )
    }
    if (enablingSimple) {
        SimpleModeSetupDialog(
            onConfirm = { pin -> viewModel.enableSimpleMode(pin) { if (it) enablingSimple = false } },
            onDismiss = { enablingSimple = false },
        )
    }
    if (exitingSimple) {
        SimpleModeExitDialog(
            wrongPin = wrongSimplePin,
            onSubmit = { pin ->
                viewModel.exitSimpleMode(pin) { left ->
                    if (left) {
                        exitingSimple = false
                    } else {
                        wrongSimplePin = true
                    }
                }
            },
            onDismiss = { exitingSimple = false },
        )
    }
    if (confirmDisconnect) {
        MDialog(onDismiss = { confirmDisconnect = false }, maxWidth = 520.dp) {
            Text(stringResource(R.string.settings_jellyfin_disconnect), style = Type.Headline)
            Text(stringResource(R.string.settings_jellyfin_disconnect_message), style = Type.Body, color = Palette.TextDim)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MButton(stringResource(R.string.action_cancel), { confirmDisconnect = false }, Modifier.initialFocus())
                MButton(
                    text = stringResource(R.string.settings_jellyfin_disconnect),
                    style = ButtonStyle.DANGER,
                    onClick = {
                        confirmDisconnect = false
                        viewModel.disconnect()
                    },
                )
            }
        }
    }
}

@Composable
internal fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionLabel(title, Modifier.padding(start = 10.dp, bottom = 6.dp))
        content()
    }
}

@Composable
private fun SourceRow(source: IptvSource, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    ListRow(onClick, modifier, selected = active) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(source.name, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val synced = if (source.lastChannelSyncMs > 0) {
                stringResource(R.string.source_last_sync, TimeText.dateTime(source.lastChannelSyncMs, locale))
            } else {
                stringResource(R.string.source_never_synced)
            }
            Text(
                pluralStringResource(R.plurals.count_channels, source.channelCount, source.channelCount) + "  ·  " + synced,
                style = Type.Caption,
                color = dimContent(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Badge(
            stringResource(if (source.type == SourceType.XTREAM) R.string.source_type_xtream else R.string.source_type_m3u),
            Palette.SurfaceBright,
        )
        if (active) Badge(stringResource(R.string.source_active), Palette.Accent, contentColor = Palette.OnAccent)
    }
}

@Composable
private fun SourceDialog(
    source: IptvSource,
    active: Boolean,
    onDismiss: () -> Unit,
    onActivate: () -> Unit,
    onSync: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmingDelete by remember { mutableStateOf(false) }
    MDialog(onDismiss, maxWidth = 560.dp) {
        Text(source.name, style = Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (source.type == SourceType.XTREAM) source.serverUrl else source.playlistUrl,
            style = Type.Caption,
            color = Palette.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!active) {
                MButton(stringResource(R.string.source_use), onActivate, Modifier.fillMaxWidth().initialFocus(), Icons.Rounded.CheckCircle, ButtonStyle.PRIMARY)
            }
            MButton(stringResource(R.string.source_sync_now), onSync, Modifier.fillMaxWidth().initialFocus(active), Icons.Rounded.Sync)
            MButton(stringResource(R.string.source_edit), onEdit, Modifier.fillMaxWidth(), Icons.Rounded.Edit)
            MButton(
                text = stringResource(if (confirmingDelete) R.string.action_confirm_delete else R.string.source_delete),
                onClick = { if (confirmingDelete) onDelete() else confirmingDelete = true },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Delete,
                style = ButtonStyle.DANGER,
            )
        }
    }
}

@Composable
private fun SyncRow(title: String, state: SyncState, countLabel: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    ListRow(onClick, modifier) {
        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = when (state) {
                SyncState.Idle -> stringResource(R.string.sync_idle)
                is SyncState.Running -> state.progress?.let { stringResource(R.string.sync_running_percent, (it * 100).toInt()) }
                    ?: stringResource(R.string.sync_running)
                is SyncState.Done -> stringResource(R.string.sync_done, TimeText.clock(state.atMs), pluralStringResource(countLabel, state.count, state.count))
                is SyncState.Failed -> stringResource(R.string.sync_failed, context.errorText(state.error))
            }
            Text(status, style = Type.Caption, color = dimContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state is SyncState.Running) {
                Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                    ProgressLine(state.progress ?: 0.05f, Modifier.fillMaxWidth(), color = accentContent(), track = dimContent().copy(alpha = 0.25f))
                }
            }
        }
    }
}
