package com.meridian.tv.ui.recordings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.meridian.domain.logic.RecordingLibrary
import com.meridian.domain.logic.ShowGroup
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.model.StorageInfo
import com.meridian.domain.usecase.CancelSeriesRecordingUseCase
import com.meridian.domain.usecase.DeleteRecordingUseCase
import com.meridian.domain.usecase.GetRecordingStorageUseCase
import com.meridian.domain.usecase.GetSeriesRecordingRulesUseCase
import com.meridian.domain.usecase.ObserveRecordingsUseCase
import com.meridian.domain.usecase.ScheduleSeriesFromRecordingUseCase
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
    observeSeriesRules: GetSeriesRecordingRulesUseCase,
    private val getStorage: GetRecordingStorageUseCase,
    private val deleteRecording: DeleteRecordingUseCase,
    private val stopRecording: StopRecordingUseCase,
    private val cancelSeriesRecording: CancelSeriesRecordingUseCase,
    private val scheduleSeriesFromRecording: ScheduleSeriesFromRecordingUseCase,
) : ViewModel() {
    val recordings: StateFlow<List<Recording>?> = observeRecordings()
        .map { list -> list.map { RecordingLibrary.canonicalTitle(it) } }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val seriesRules: StateFlow<List<SeriesRecordingRule>> = observeSeriesRules()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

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

    fun cancelSeries(ruleId: Long) {
        viewModelScope.launch { cancelSeriesRecording(ruleId) }
    }

    fun recordSeries(recording: Recording) {
        viewModelScope.launch { scheduleSeriesFromRecording(recording) }
    }
}

private val statusOrder = listOf(
    RecordingStatus.RECORDING,
    RecordingStatus.SCHEDULED,
    RecordingStatus.COMPLETED,
    RecordingStatus.FAILED,
)

/**
 * One row of a status section: a single recording, or a Show Folder of several episodes of one show. The key carries
 * the section's status, because the same show can have a folder in more than one section.
 */
internal sealed interface RecordingEntry {
    val status: RecordingStatus
    val key: String
    val sortMs: Long

    data class Single(val recording: Recording, override val status: RecordingStatus) : RecordingEntry {
        override val key: String get() = "rec:${status.name}:${recording.id}"
        override val sortMs: Long get() = recording.startMs
    }

    data class Folder(val group: ShowGroup, override val status: RecordingStatus) : RecordingEntry {
        override val key: String get() = "folder:${status.name}:${group.key}"
        override val sortMs: Long get() = group.latest.startMs
    }
}

/** The Show Folder open on screen, by its status section and its show key. */
private data class OpenFolder(val status: RecordingStatus, val show: String)

/** Shows of two or more episodes become folders; a lone recording stays a row of its own. */
private fun entriesOf(status: RecordingStatus, recordings: List<Recording>): List<RecordingEntry> =
    RecordingLibrary.groupByShow(recordings).flatMap { group ->
        if (group.episodes.size > 1) {
            listOf(RecordingEntry.Folder(group, status))
        } else {
            group.episodes.map { RecordingEntry.Single(it.recording, status) }
        }
    }

/** Scheduled recordings come soonest first; everything else, the most recent first. */
private fun sortEntries(status: RecordingStatus, entries: List<RecordingEntry>): List<RecordingEntry> =
    if (status == RecordingStatus.SCHEDULED) entries.sortedBy { it.sortMs } else entries.sortedByDescending { it.sortMs }

/** The non-empty status sections of the list, in display order, each with its rows already sorted. */
internal fun recordingSections(recordings: List<Recording>): List<Pair<RecordingStatus, List<RecordingEntry>>> =
    statusOrder.mapNotNull { status ->
        val items = recordings.filter { it.status == status }
        if (items.isEmpty()) null else status to sortEntries(status, entriesOf(status, items))
    }

@Composable
fun RecordingsScreen(actions: HomeActions, viewModel: RecordingsViewModel = hiltViewModel()) {
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val seriesRules by viewModel.seriesRules.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var openFolder by remember { mutableStateOf<OpenFolder?>(null) }
    var confirmingRuleId by remember { mutableStateOf<Long?>(null) }
    val list = recordings

    val sections = remember(list) { recordingSections(list.orEmpty()) }
    val folderGroup = remember(list, openFolder) {
        openFolder?.let { open ->
            list?.let { all -> RecordingLibrary.groupByShow(all.filter { it.status == open.status }).firstOrNull { it.key == open.show } }
        }
    }
    // A folder whose last episode was deleted closes itself.
    LaunchedEffect(openFolder, folderGroup, list) {
        if (openFolder != null && folderGroup == null && list != null) openFolder = null
    }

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
            list.isEmpty() && seriesRules.isEmpty() -> EmptyState(
                icon = Icons.Rounded.FiberManualRecord,
                title = stringResource(R.string.recordings_empty_title),
                message = stringResource(R.string.recordings_empty_message),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (seriesRules.isNotEmpty()) {
                    item(key = "header-series", contentType = "header") {
                        SectionLabel(stringResource(R.string.series_recordings_title), Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp))
                    }
                    items(seriesRules, key = { "series-${it.id}" }, contentType = { "series" }) { rule ->
                        SeriesRuleRow(
                            rule = rule,
                            confirming = confirmingRuleId == rule.id,
                            onCancel = {
                                if (confirmingRuleId == rule.id) {
                                    confirmingRuleId = null
                                    viewModel.cancelSeries(rule.id)
                                } else {
                                    confirmingRuleId = rule.id
                                }
                            },
                        )
                    }
                }
                for ((status, entries) in sections) {
                    item(key = "header-${status.name}", contentType = "header") {
                        SectionLabel(stringResource(statusLabel(status)), Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp))
                    }
                    items(entries, key = { it.key }, contentType = { it::class.simpleName }) { entry ->
                        when (entry) {
                            is RecordingEntry.Single -> RecordingRow(
                                entry.recording,
                                { selectedId = entry.recording.id },
                                Modifier.focusMemory(entry.key),
                            )
                            is RecordingEntry.Folder -> ShowFolderRow(
                                entry.group,
                                { openFolder = OpenFolder(status, entry.group.key) },
                                Modifier.focusMemory(entry.key),
                            )
                        }
                    }
                }
            }
        }
    }

    folderGroup?.let { group ->
        val series = seriesRules.firstOrNull { it.normalizedShowTitle == group.key }
        ShowFolderDialog(
            group = group,
            series = series,
            onRecordSeries = { viewModel.recordSeries(group.latest) },
            onCancelSeries = { series?.let { viewModel.cancelSeries(it.id) } },
            onDismiss = { openFolder = null },
            onOpen = { selectedId = it },
        )
    }
    val selected = list?.firstOrNull { it.id == selectedId }
    if (selected != null) {
        val series = seriesRules.firstOrNull { it.normalizedShowTitle == RecordingLibrary.showKey(selected) }
        RecordingDialog(
            recording = selected,
            series = series,
            onRecordSeries = { viewModel.recordSeries(selected) },
            onCancelSeries = { series?.let { viewModel.cancelSeries(it.id) } },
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

/** A show with several recordings in one status. Its card shows the latest recording's date and the episode count. */
@Composable
private fun ShowFolderRow(group: ShowGroup, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val latest = group.latest
    val count = group.episodes.size
    ListRow(onClick, modifier, color = Palette.Surface.copy(alpha = 0.6f)) {
        ChannelLogo(latest.channelLogoUrl, latest.channelName)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(group.title, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.recording_latest, TimeText.date(latest.startMs, currentLocale())),
                style = Type.Caption,
                color = dimContent(),
                maxLines = 1,
            )
        }
        Badge(pluralStringResource(R.plurals.recording_episode_count, count, count), Palette.SurfaceBright)
    }
}

/** A Show Folder's episodes in broadcast order. Pressing one opens it, to play or delete it. */
@Composable
private fun ShowFolderDialog(
    group: ShowGroup,
    series: SeriesRecordingRule?,
    onRecordSeries: () -> Unit,
    onCancelSeries: () -> Unit,
    onDismiss: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    val latest = group.latest
    val count = group.episodes.size
    MDialog(onDismiss, maxWidth = 760.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelLogo(latest.channelLogoUrl, latest.channelName, width = 72.dp, height = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(group.title, style = Type.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.recording_episode_count, count, count) + "  ·  " +
                        stringResource(R.string.recording_latest, TimeText.date(latest.startMs, currentLocale())),
                    style = Type.Caption,
                    color = dimContent(),
                    maxLines = 1,
                )
            }
        }
        if (group.key.isNotBlank()) {
            SeriesButton(series, onRecordSeries, onCancelSeries)
        }
        LazyColumn(
            modifier = Modifier.heightIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(group.episodes, key = { _, episode -> episode.recording.id }) { index, episode ->
                RecordingRow(
                    episode.recording,
                    onClick = { onOpen(episode.recording.id) },
                    modifier = Modifier.initialFocus(enabled = index == 0),
                )
            }
        }
    }
}

/** A series rule with its cancel button. Cancelling takes two presses of the same button, as deleting does. */
@Composable
private fun SeriesRuleRow(rule: SeriesRecordingRule, confirming: Boolean, onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface.copy(alpha = 0.6f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(rule.displayTitle, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.series_rule_caption), style = Type.Caption, color = dimContent(), maxLines = 1)
        }
        MButton(
            text = stringResource(if (confirming) R.string.series_confirm_cancel else R.string.action_cancel_series),
            onClick = onCancel,
            modifier = Modifier.focusMemory("series:${rule.id}"),
            icon = Icons.Rounded.Close,
            style = ButtonStyle.DANGER,
        )
    }
}

/** Starts automatic recording of every episode of a show, or cancels the rule that does it. */
@Composable
private fun SeriesButton(series: SeriesRecordingRule?, onRecord: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    MButton(
        text = stringResource(if (series == null) R.string.record_series else R.string.action_cancel_series),
        onClick = { if (series == null) onRecord() else onCancel() },
        modifier = modifier,
        icon = Icons.Rounded.Refresh,
        style = if (series == null) ButtonStyle.SECONDARY else ButtonStyle.DANGER,
    )
}

@Composable
private fun RecordingDialog(
    recording: Recording,
    series: SeriesRecordingRule?,
    onRecordSeries: () -> Unit,
    onCancelSeries: () -> Unit,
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
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            if (RecordingLibrary.showKey(recording).isNotBlank()) {
                SeriesButton(series, onRecordSeries, onCancelSeries)
            }
        }
    }
}
