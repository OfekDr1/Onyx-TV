package com.meridian.tv.ui.recordings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.usecase.DeleteRecordingUseCase
import com.meridian.domain.usecase.GetRecordingStorageUseCase
import com.meridian.domain.usecase.ObserveRecordingsUseCase
import com.meridian.domain.usecase.StopRecordingUseCase
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.ScreenHeader
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.recordingErrorText
import com.meridian.tv.ui.util.sizeText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    observeRecordings: ObserveRecordingsUseCase,
    private val getStorage: GetRecordingStorageUseCase,
    private val deleteRecording: DeleteRecordingUseCase,
    private val stopRecording: StopRecordingUseCase,
) : ViewModel() {
    val recordings: StateFlow<List<Recording>?> = observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** Recomputed whenever the set of recordings or their states change, not on every size tick. */
    val storage: StateFlow<StorageInfo?> = observeRecordings()
        .map { list -> list.map { it.id to it.status } }
        .distinctUntilChanged()
        .map { getStorage() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(recordingId: Long) {
        viewModelScope.launch { deleteRecording(recordingId) }
    }

    fun stop(recordingId: Long) = stopRecording(recordingId)
}

private val statusOrder = listOf(
    RecordingStatus.RECORDING,
    RecordingStatus.SCHEDULED,
    RecordingStatus.COMPLETED,
    RecordingStatus.FAILED,
)

@Composable
fun RecordingsScreen(actions: HomeActions, viewModel: RecordingsViewModel = hiltViewModel()) {
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val list = recordings

    Column(Modifier.fillMaxSize().padding(start = 20.dp, top = Dimens.SafeVertical, end = Dimens.SafeHorizontal)) {
        ScreenHeader(
            title = stringResource(R.string.recordings_title),
            subtitle = storage?.let {
                stringResource(
                    R.string.recordings_storage,
                    context.sizeText(it.freeBytes),
                    context.sizeText(it.totalBytes),
                    context.sizeText(it.usedByRecordingsBytes),
                )
            },
        )
        when {
            list == null -> LoadingBox()
            list.isEmpty() -> EmptyState(
                icon = Icons.Rounded.FiberManualRecord,
                title = stringResource(R.string.recordings_empty_title),
                message = stringResource(R.string.recordings_empty_message),
            )
            else -> {
                val grouped = remember(list) {
                    statusOrder.mapNotNull { status ->
                        val items = list.filter { it.status == status }
                        if (items.isEmpty()) null else status to if (status == RecordingStatus.SCHEDULED) items.sortedBy { it.startMs } else items.sortedByDescending { it.startMs }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = Dimens.SafeVertical),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for ((status, items) in grouped) {
                        item(key = "header-${status.name}", contentType = "header") {
                            SectionLabel(stringResource(statusLabel(status)), Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp))
                        }
                        items(items, key = { it.id }, contentType = { "recording" }) { recording ->
                            RecordingRow(recording, { selectedId = recording.id }, Modifier.focusMemory("recording:${recording.id}"))
                        }
                    }
                }
            }
        }
    }

    val selected = list?.firstOrNull { it.id == selectedId }
    if (selected != null) {
        RecordingDialog(
            recording = selected,
            onDismiss = { selectedId = null },
            onPlay = {
                selectedId = null
                actions.play(PlaybackRequest.RecordingFile(selected.id))
            },
            onStop = { viewModel.stop(selected.id) },
            onDelete = {
                selectedId = null
                viewModel.delete(selected.id)
            },
        )
    }
}

private fun statusLabel(status: RecordingStatus): Int = when (status) {
    RecordingStatus.SCHEDULED -> R.string.recording_status_scheduled
    RecordingStatus.RECORDING -> R.string.recording_status_recording
    RecordingStatus.COMPLETED -> R.string.recording_status_completed
    RecordingStatus.FAILED -> R.string.recording_status_failed
}

@Composable
private fun StatusBadge(status: RecordingStatus) {
    val color = when (status) {
        RecordingStatus.SCHEDULED -> Palette.SurfaceBright
        RecordingStatus.RECORDING -> Palette.Live
        RecordingStatus.COMPLETED -> Palette.Success
        RecordingStatus.FAILED -> Color(0xFF7A2E38)
    }
    Badge(
        stringResource(statusLabel(status)),
        color,
        contentColor = if (status == RecordingStatus.COMPLETED) Color.Black else Color.White,
    )
}

@Composable
private fun recordingTimeText(recording: Recording): String =
    TimeText.date(recording.startMs, currentLocale()) + "  ·  " + TimeText.range(recording.startMs, recording.endMs)

@Composable
private fun RecordingRow(recording: Recording, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    ListRow(onClick, modifier, color = Palette.Surface.copy(alpha = 0.6f)) {
        ChannelLogo(recording.channelLogoUrl, recording.channelName)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(recording.title, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                recording.channelName + "  ·  " + recordingTimeText(recording),
                style = Type.Caption,
                color = dimContent(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            recording.error?.let {
                Text(context.recordingErrorText(it), style = Type.Caption, color = dimContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (recording.sizeBytes > 0) {
            Text(context.sizeText(recording.sizeBytes), style = Type.Caption, color = dimContent(), maxLines = 1)
        }
        StatusBadge(recording.status)
    }
}

@Composable
private fun RecordingDialog(
    recording: Recording,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var confirmingDelete by remember { mutableStateOf(false) }
    MDialog(onDismiss, maxWidth = 680.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelLogo(recording.channelLogoUrl, recording.channelName, width = 72.dp, height = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(recording.channelName, style = Type.Label, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(recordingTimeText(recording), style = Type.Caption, color = Palette.TextDim, maxLines = 1)
            }
            StatusBadge(recording.status)
        }
        Text(recording.title, style = Type.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!recording.description.isNullOrBlank()) {
            Text(recording.description.orEmpty(), style = Type.Body, color = Palette.TextDim, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        recording.error?.let {
            Text(context.recordingErrorText(it), style = Type.Caption, color = Palette.Accent)
        }
        if (recording.sizeBytes > 0) {
            Text(context.sizeText(recording.sizeBytes), style = Type.Caption, color = Palette.TextFaint)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            var focusClaimed = false
            if (recording.isPlayable) {
                MButton(stringResource(R.string.action_play), onPlay, Modifier.initialFocus(), Icons.Rounded.PlayArrow, ButtonStyle.PRIMARY)
                focusClaimed = true
            }
            if (recording.status == RecordingStatus.RECORDING) {
                MButton(stringResource(R.string.action_stop_recording), onStop, Modifier.initialFocus(!focusClaimed), Icons.Rounded.Stop)
                focusClaimed = true
            }
            // Deleting takes two presses of the same button, so focus never has to move to confirm.
            MButton(
                text = stringResource(
                    when {
                        confirmingDelete -> R.string.action_confirm_delete
                        recording.status == RecordingStatus.SCHEDULED -> R.string.action_cancel_recording
                        else -> R.string.action_delete
                    },
                ),
                onClick = { if (confirmingDelete) onDelete() else confirmingDelete = true },
                modifier = Modifier.initialFocus(!focusClaimed),
                icon = Icons.Rounded.Delete,
                style = ButtonStyle.DANGER,
            )
        }
    }
}
