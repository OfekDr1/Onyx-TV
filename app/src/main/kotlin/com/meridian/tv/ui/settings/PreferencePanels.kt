package com.meridian.tv.ui.settings

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.meridian.domain.model.AppLanguage
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.BufferMode
import com.meridian.domain.model.VodPlayer
import com.meridian.domain.model.KeyAction
import com.meridian.domain.model.KeyBindings
import com.meridian.domain.model.RemoteKey
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.model.StartScreen
import com.meridian.domain.model.SubtitleBackground
import com.meridian.domain.model.SubtitleColor
import com.meridian.domain.model.SubtitleEdge
import com.meridian.domain.model.SubtitleSize
import com.meridian.domain.model.StorageVolume
import com.meridian.tv.R
import com.meridian.tv.player.subtitleBackgroundLabel
import com.meridian.tv.player.subtitleColorLabel
import com.meridian.tv.player.subtitleEdgeLabel
import com.meridian.tv.player.subtitleSizeLabel
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.FocusGate
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.SubtitlePreview
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.accentContent
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.sizeText

/** The preference being edited, each in a dialog of its own. */
internal sealed interface PreferenceDialog {
    data object Language : PreferenceDialog
    data object StartScreenChoice : PreferenceDialog
    data object EpgOffset : PreferenceDialog
    data object Buffer : PreferenceDialog
    data object VodPlayerChoice : PreferenceDialog
    data object Storage : PreferenceDialog
    data object ClearCache : PreferenceDialog
    data object SeerrUserChoice : PreferenceDialog
    data object SubtitleSizeChoice : PreferenceDialog
    data object SubtitleBackgroundChoice : PreferenceDialog
    data object SubtitleEdgeChoice : PreferenceDialog
    data object SubtitleColorChoice : PreferenceDialog
    data class Key(val key: RemoteKey) : PreferenceDialog
}

internal fun languageLabel(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.language_system
    AppLanguage.ENGLISH -> R.string.language_english
    AppLanguage.HEBREW -> R.string.language_hebrew
}

internal fun startScreenLabel(screen: StartScreen): Int = when (screen) {
    StartScreen.LIVE_TV -> R.string.start_live
    StartScreen.LAST_CHANNEL -> R.string.start_last_channel
    StartScreen.GUIDE -> R.string.start_guide
    StartScreen.VOD -> R.string.start_vod
}

internal fun bufferModeLabel(mode: BufferMode): Int = when (mode) {
    BufferMode.FAST_ZAPPING -> R.string.buffer_fast
    BufferMode.LARGE_BUFFER -> R.string.buffer_large
}

internal fun vodPlayerLabel(player: VodPlayer): Int = when (player) {
    VodPlayer.BUILT_IN -> R.string.vod_player_builtin
    VodPlayer.EXTERNAL -> R.string.vod_player_external
}

internal fun remoteKeyLabel(key: RemoteKey): Int = when (key) {
    RemoteKey.DPAD_UP -> R.string.key_dpad_up
    RemoteKey.DPAD_DOWN -> R.string.key_dpad_down
    RemoteKey.DPAD_LEFT -> R.string.key_dpad_left
    RemoteKey.DPAD_RIGHT -> R.string.key_dpad_right
    RemoteKey.OK_SHORT -> R.string.key_ok_short
    RemoteKey.OK_LONG -> R.string.key_ok_long
    RemoteKey.CHANNEL_KEYS -> R.string.key_channel_keys
    RemoteKey.BACK -> R.string.key_back
}

internal fun keyActionLabel(action: KeyAction): Int = when (action) {
    KeyAction.NEXT_CHANNEL -> R.string.keyaction_next_channel
    KeyAction.PREVIOUS_CHANNEL -> R.string.keyaction_previous_channel
    KeyAction.SHOW_HUD -> R.string.keyaction_show_hud
    KeyAction.CHANNEL_LIST -> R.string.keyaction_channel_list
    KeyAction.SEEK_BACK -> R.string.keyaction_seek_back
    KeyAction.SEEK_FORWARD -> R.string.keyaction_seek_forward
    KeyAction.OPEN_GUIDE -> R.string.keyaction_open_guide
    KeyAction.PLAY_PAUSE -> R.string.keyaction_play_pause
    KeyAction.TRACKS -> R.string.keyaction_tracks
    KeyAction.TOGGLE_FAVORITE -> R.string.keyaction_toggle_favorite
    KeyAction.INSTANT_RECORD -> R.string.keyaction_instant_record
    KeyAction.DISABLED -> R.string.keyaction_disabled
    KeyAction.CHANNEL_KEYS_NORMAL -> R.string.keyaction_channel_keys_normal
    KeyAction.CHANNEL_KEYS_INVERTED -> R.string.keyaction_channel_keys_inverted
    KeyAction.CHANNEL_KEYS_SEEK -> R.string.keyaction_channel_keys_seek
    KeyAction.EXIT_PLAYER -> R.string.keyaction_exit_player
    KeyAction.CHANNEL_LIST_THEN_EXIT -> R.string.keyaction_channel_list_then_exit
    KeyAction.LAST_CHANNEL -> R.string.keyaction_last_channel
}

/** Every offset on offer: twelve hours either way in half-hour steps. */
internal val epgOffsetChoices: List<Int> =
    (AppSettings.EPG_OFFSET_RANGE step AppSettings.EPG_OFFSET_STEP_MINUTES).toList()

@Composable
internal fun onOff(enabled: Boolean): String = stringResource(if (enabled) R.string.option_on else R.string.option_off)

@Composable
private fun epgOffsetText(minutes: Int): String =
    if (minutes == 0) stringResource(R.string.epg_offset_none) else stringResource(R.string.epg_offset_value, TimeText.offset(minutes))

@Composable
private fun keyActionText(key: RemoteKey, action: KeyAction): String {
    val label = stringResource(keyActionLabel(action))
    return if (action == KeyBindings.defaultFor(key)) stringResource(R.string.option_default, label) else label
}

@Composable
private fun bufferModeText(mode: BufferMode): String {
    val label = stringResource(bufferModeLabel(mode))
    return if (mode == BufferMode.FAST_ZAPPING) stringResource(R.string.option_default, label) else label
}

@Composable
private fun vodPlayerText(player: VodPlayer): String {
    val label = stringResource(vodPlayerLabel(player))
    return if (player == VodPlayer.BUILT_IN) stringResource(R.string.option_default, label) else label
}

@Composable
private fun recordingLocationText(location: String?): String = when {
    location == null -> stringResource(R.string.storage_internal)
    location.startsWith("content://", ignoreCase = true) ->
        stringResource(R.string.storage_picked_folder) + "  ·  " + Uri.parse(location).lastPathSegment.orEmpty()
    else -> location
}

/** A setting shown as its name and current value. OK opens its choices, or flips a switch. */
@Composable
internal fun ValueRow(title: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListRow(onClick, modifier) {
        Text(
            title,
            style = Type.Body,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = Type.Label,
            color = accentContent(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp),
        )
    }
}

@Composable
internal fun GeneralPanel(settings: AppSettings, onEdit: (PreferenceDialog) -> Unit) {
    Panel(stringResource(R.string.settings_general)) {
        ValueRow(
            stringResource(R.string.settings_language),
            stringResource(languageLabel(settings.language)),
            { onEdit(PreferenceDialog.Language) },
            Modifier.focusMemory("pref:language"),
        )
        ValueRow(
            stringResource(R.string.settings_start_screen),
            stringResource(startScreenLabel(settings.startScreen)),
            { onEdit(PreferenceDialog.StartScreenChoice) },
            Modifier.focusMemory("pref:start"),
        )
    }
}

@Composable
internal fun GuidePanel(settings: AppSettings, cacheCleared: Boolean, onEdit: (PreferenceDialog) -> Unit) {
    Panel(stringResource(R.string.settings_guide)) {
        ValueRow(
            stringResource(R.string.settings_epg_offset),
            epgOffsetText(settings.epgOffsetMinutes),
            { onEdit(PreferenceDialog.EpgOffset) },
            Modifier.focusMemory("pref:epg-offset"),
        )
        MButton(
            text = stringResource(R.string.settings_clear_cache),
            icon = Icons.Rounded.DeleteSweep,
            onClick = { onEdit(PreferenceDialog.ClearCache) },
            modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("pref:clear-cache"),
        )
        if (cacheCleared) {
            Text(
                stringResource(R.string.settings_cache_cleared),
                style = Type.Caption,
                color = Palette.Success,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
    }
}

@Composable
internal fun PlaybackPanel(settings: AppSettings, viewModel: SettingsViewModel, onEdit: (PreferenceDialog) -> Unit) {
    Panel(stringResource(R.string.settings_playback)) {
        ValueRow(
            stringResource(R.string.settings_buffer_mode),
            bufferModeText(settings.bufferMode),
            { onEdit(PreferenceDialog.Buffer) },
            Modifier.focusMemory("pref:buffer"),
        )
        ValueRow(
            stringResource(R.string.settings_vod_player),
            vodPlayerText(settings.vodPlayer),
            { onEdit(PreferenceDialog.VodPlayerChoice) },
            Modifier.focusMemory("pref:vod-player"),
        )
        ValueRow(
            stringResource(R.string.settings_auto_play_next),
            onOff(settings.autoPlayNextEpisode),
            { viewModel.update { it.copy(autoPlayNextEpisode = !it.autoPlayNextEpisode) } },
            Modifier.focusMemory("pref:auto-next"),
        )
        ValueRow(
            stringResource(R.string.settings_show_clock),
            onOff(settings.showLiveClock),
            { viewModel.update { it.copy(showLiveClock = !it.showLiveClock) } },
            Modifier.focusMemory("pref:clock"),
        )
    }
}

/** Subtitle look for the player: each row opens its choices, and the preview shows the result as it is set. */
@Composable
internal fun SubtitlePanel(settings: AppSettings, onEdit: (PreferenceDialog) -> Unit) {
    val appearance = settings.subtitleAppearance
    Panel(stringResource(R.string.player_subtitles)) {
        ValueRow(
            stringResource(R.string.subtitle_size),
            stringResource(subtitleSizeLabel(appearance.size)),
            { onEdit(PreferenceDialog.SubtitleSizeChoice) },
            Modifier.focusMemory("pref:subtitle-size"),
        )
        ValueRow(
            stringResource(R.string.subtitle_background),
            stringResource(subtitleBackgroundLabel(appearance.background)),
            { onEdit(PreferenceDialog.SubtitleBackgroundChoice) },
            Modifier.focusMemory("pref:subtitle-background"),
        )
        ValueRow(
            stringResource(R.string.subtitle_edge),
            stringResource(subtitleEdgeLabel(appearance.edge)),
            { onEdit(PreferenceDialog.SubtitleEdgeChoice) },
            Modifier.focusMemory("pref:subtitle-edge"),
        )
        ValueRow(
            stringResource(R.string.subtitle_color),
            stringResource(subtitleColorLabel(appearance.color)),
            { onEdit(PreferenceDialog.SubtitleColorChoice) },
            Modifier.focusMemory("pref:subtitle-color"),
        )
        SubtitlePreview(appearance, Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
    }
}

@Composable
internal fun RecordingPanel(settings: AppSettings, onEdit: (PreferenceDialog) -> Unit) {
    Panel(stringResource(R.string.settings_recording)) {
        ValueRow(
            stringResource(R.string.settings_recording_location),
            recordingLocationText(settings.recordingLocation),
            { onEdit(PreferenceDialog.Storage) },
            Modifier.focusMemory("pref:storage"),
        )
    }
}

@Composable
internal fun RemotePanel(settings: AppSettings, viewModel: SettingsViewModel, onEdit: (PreferenceDialog) -> Unit) {
    Panel(stringResource(R.string.settings_remote)) {
        Text(
            stringResource(R.string.settings_remote_note),
            style = Type.Caption,
            color = Palette.TextDim,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        for (key in RemoteKey.entries) {
            ValueRow(
                stringResource(remoteKeyLabel(key)),
                keyActionText(key, settings.keys[key]),
                { onEdit(PreferenceDialog.Key(key)) },
                Modifier.focusMemory("pref:key:${key.name}"),
            )
        }
        MButton(
            text = stringResource(R.string.settings_reset_keys),
            icon = Icons.Rounded.RestartAlt,
            onClick = viewModel::resetKeys,
            modifier = Modifier.padding(start = 10.dp, top = 6.dp).focusMemory("pref:reset-keys"),
        )
    }
}

/**
 * Shows the dialog for [dialog]. [onBrowse] opens the system folder picker and returns false
 * when the device has none; [storageError] carries a refused location back into the dialog.
 */
@Composable
internal fun PreferenceDialogs(
    dialog: PreferenceDialog,
    settings: AppSettings,
    viewModel: SettingsViewModel,
    storageError: Int?,
    onStorageError: (Int?) -> Unit,
    onBrowse: () -> Boolean,
    onDismiss: () -> Unit,
    seerrUsers: List<SeerrUser> = emptyList(),
    seerrUserId: Int? = null,
) {
    when (dialog) {
        PreferenceDialog.Language -> ChoiceDialog(
            title = stringResource(R.string.settings_language),
            options = AppLanguage.entries,
            selected = settings.language,
            label = { stringResource(languageLabel(it)) },
            onPick = {
                onDismiss()
                viewModel.setLanguage(it)
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.StartScreenChoice -> ChoiceDialog(
            title = stringResource(R.string.settings_start_screen),
            options = StartScreen.entries,
            selected = settings.startScreen,
            label = { stringResource(startScreenLabel(it)) },
            onPick = { choice ->
                viewModel.update { it.copy(startScreen = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.EpgOffset -> ChoiceDialog(
            title = stringResource(R.string.settings_epg_offset),
            options = epgOffsetChoices,
            selected = settings.epgOffsetMinutes,
            label = { epgOffsetText(it) },
            onPick = { choice ->
                viewModel.update { it.copy(epgOffsetMinutes = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.Buffer -> ChoiceDialog(
            title = stringResource(R.string.settings_buffer_mode),
            note = stringResource(R.string.settings_buffer_note),
            options = BufferMode.entries,
            selected = settings.bufferMode,
            label = { bufferModeText(it) },
            onPick = { choice ->
                viewModel.update { it.copy(bufferMode = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.VodPlayerChoice -> ChoiceDialog(
            title = stringResource(R.string.settings_vod_player),
            options = VodPlayer.entries,
            selected = settings.vodPlayer,
            label = { vodPlayerText(it) },
            onPick = { choice ->
                viewModel.update { it.copy(vodPlayer = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        is PreferenceDialog.Key -> ChoiceDialog(
            title = stringResource(remoteKeyLabel(dialog.key)),
            options = KeyBindings.optionsFor(dialog.key),
            selected = settings.keys[dialog.key],
            label = { keyActionText(dialog.key, it) },
            onPick = {
                viewModel.setKey(dialog.key, it)
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.ClearCache -> MDialog(onDismiss, maxWidth = 560.dp) {
            Text(stringResource(R.string.settings_clear_cache), style = Type.Headline)
            Text(stringResource(R.string.settings_clear_cache_message), style = Type.Body, color = Palette.TextDim)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MButton(stringResource(R.string.action_cancel), onDismiss, Modifier.initialFocus())
                MButton(
                    text = stringResource(R.string.settings_clear_cache_confirm),
                    style = ButtonStyle.DANGER,
                    onClick = {
                        onDismiss()
                        viewModel.clearCaches()
                    },
                )
            }
        }
        PreferenceDialog.SeerrUserChoice -> ChoiceDialog(
            title = stringResource(R.string.settings_seerr_user),
            options = listOf<Int?>(null) + seerrUsers.map { it.id },
            selected = seerrUserId,
            label = { id -> seerrUsers.firstOrNull { it.id == id }?.displayName ?: stringResource(R.string.settings_seerr_user_auto) },
            onPick = {
                viewModel.setSeerrUser(it)
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.SubtitleSizeChoice -> ChoiceDialog(
            title = stringResource(R.string.subtitle_size),
            options = SubtitleSize.entries,
            selected = settings.subtitleAppearance.size,
            label = { stringResource(subtitleSizeLabel(it)) },
            onPick = { choice ->
                viewModel.updateSubtitles { it.copy(size = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.SubtitleBackgroundChoice -> ChoiceDialog(
            title = stringResource(R.string.subtitle_background),
            options = SubtitleBackground.entries,
            selected = settings.subtitleAppearance.background,
            label = { stringResource(subtitleBackgroundLabel(it)) },
            onPick = { choice ->
                viewModel.updateSubtitles { it.copy(background = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.SubtitleEdgeChoice -> ChoiceDialog(
            title = stringResource(R.string.subtitle_edge),
            options = SubtitleEdge.entries,
            selected = settings.subtitleAppearance.edge,
            label = { stringResource(subtitleEdgeLabel(it)) },
            onPick = { choice ->
                viewModel.updateSubtitles { it.copy(edge = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.SubtitleColorChoice -> ChoiceDialog(
            title = stringResource(R.string.subtitle_color),
            options = SubtitleColor.entries,
            selected = settings.subtitleAppearance.color,
            label = { stringResource(subtitleColorLabel(it)) },
            onPick = { choice ->
                viewModel.updateSubtitles { it.copy(color = choice) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
        PreferenceDialog.Storage -> StorageDialog(
            current = settings.recordingLocation,
            viewModel = viewModel,
            error = storageError,
            onError = onStorageError,
            onBrowse = onBrowse,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
) {
    val focusGate = remember { FocusGate() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (options.indexOf(selected) - 3).coerceAtLeast(0),
    )
    MDialog(onDismiss, maxWidth = 560.dp) {
        Text(title, style = Type.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = Type.Caption, color = Palette.TextDim)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
            contentPadding = PaddingValues(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(options) { option ->
                ListRow(
                    onClick = { onPick(option) },
                    selected = option == selected,
                    modifier = Modifier.initialFocus(enabled = option == selected, gate = focusGate),
                ) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        if (option == selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.track_selected),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Text(
                        label(option),
                        style = Type.Label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * Where recordings go: the built-in storage, a detected USB or external drive, a folder path
 * typed by hand, or a folder picked through the system where the device offers a picker.
 */
@Composable
private fun StorageDialog(
    current: String?,
    viewModel: SettingsViewModel,
    error: Int?,
    onError: (Int?) -> Unit,
    onBrowse: () -> Boolean,
    onDismiss: () -> Unit,
) {
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    var path by remember {
        mutableStateOf(current?.takeIf { !it.startsWith("content://", ignoreCase = true) }.orEmpty())
    }
    val focusGate = remember { FocusGate() }
    LaunchedEffect(Unit) {
        onError(null)
        viewModel.loadVolumes()
    }

    fun choose(location: String?) {
        onError(null)
        viewModel.chooseRecordingLocation(location) { accepted ->
            if (accepted) onDismiss() else onError(R.string.storage_not_writable)
        }
    }

    MDialog(onDismiss, maxWidth = 760.dp) {
        Text(stringResource(R.string.settings_recording_location), style = Type.Headline)
        Text(stringResource(R.string.storage_fallback_note), style = Type.Caption, color = Palette.TextDim)
        val list = volumes
        if (list == null) {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { Spinner(size = 32.dp) }
        } else {
            val focusIndex = list.indexOfFirst { it.location == current }.coerceAtLeast(0)
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp).verticalScroll(rememberScrollState()).padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                list.forEachIndexed { index, volume ->
                    VolumeRow(
                        volume = volume,
                        selected = volume.location == current,
                        onClick = { if (volume.writable) choose(volume.location) else onError(R.string.storage_not_writable) },
                        modifier = Modifier.initialFocus(enabled = index == focusIndex, gate = focusGate),
                    )
                }
            }
        }
        TvTextField(
            value = path,
            onValueChange = {
                path = it
                onError(null)
            },
            label = stringResource(R.string.storage_custom_path),
            placeholder = stringResource(R.string.storage_custom_path_hint),
            leadingIcon = Icons.Rounded.FolderOpen,
            isError = error != null,
            supportingText = error?.let { stringResource(it) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(
                text = stringResource(R.string.storage_use_path),
                style = ButtonStyle.PRIMARY,
                enabled = path.isNotBlank(),
                onClick = { choose(path.trim()) },
            )
            MButton(
                text = stringResource(R.string.storage_browse),
                icon = Icons.Rounded.FolderOpen,
                onClick = { if (!onBrowse()) onError(R.string.storage_browse_unsupported) },
            )
            MButton(stringResource(R.string.action_cancel), onDismiss)
        }
    }
}

@Composable
private fun VolumeRow(volume: StorageVolume, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    ListRow(onClick, modifier, selected = selected) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.track_selected), modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val name = volume.name
            Text(
                if (name == null) stringResource(R.string.storage_internal) else stringResource(R.string.storage_removable) + "  ·  " + name,
                style = Type.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.storage_space, context.sizeText(volume.freeBytes), context.sizeText(volume.totalBytes)),
                style = Type.Caption,
                color = dimContent(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (volume.writable) {
            Badge(stringResource(R.string.storage_writable), Palette.Success, contentColor = Palette.OnFocus)
        } else {
            Badge(stringResource(R.string.storage_read_only), Palette.SurfaceBright)
        }
    }
}
