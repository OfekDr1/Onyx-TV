package com.meridian.tv.ui.guide

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.ProgramAction
import com.meridian.domain.model.ProgramTiming
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.usecase.CancelSeriesRecordingUseCase
import com.meridian.domain.usecase.DeleteRecordingUseCase
import com.meridian.domain.usecase.FindProgramRecordingUseCase
import com.meridian.domain.usecase.FindSeriesRecordingRuleUseCase
import com.meridian.domain.usecase.GetProgramActionsUseCase
import com.meridian.domain.usecase.ScheduleProgramRecordingUseCase
import com.meridian.domain.usecase.ScheduleRecordingResult
import com.meridian.domain.usecase.ScheduleSeriesRecordingUseCase
import com.meridian.domain.usecase.ScheduleSeriesResult
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.durationText
import com.meridian.tv.ui.util.rememberNow
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProgramSelection(val channel: Channel, val program: EpgProgram)

data class ProgramSheetState(
    val selection: ProgramSelection? = null,
    val recording: Recording? = null,
    /** The series rule the programme's show is recorded under. Null when it is not a series being recorded. */
    val series: SeriesRecordingRule? = null,
    @param:StringRes val message: Int? = null,
)

@HiltViewModel
class ProgramSheetViewModel @Inject constructor(
    private val getProgramActions: GetProgramActionsUseCase,
    private val findRecording: FindProgramRecordingUseCase,
    private val scheduleRecording: ScheduleProgramRecordingUseCase,
    private val deleteRecording: DeleteRecordingUseCase,
    private val findSeriesRule: FindSeriesRecordingRuleUseCase,
    private val scheduleSeries: ScheduleSeriesRecordingUseCase,
    private val cancelSeries: CancelSeriesRecordingUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(ProgramSheetState())
    val state: StateFlow<ProgramSheetState> = _state.asStateFlow()

    fun open(selection: ProgramSelection) {
        if (_state.value.selection == selection) return
        _state.value = ProgramSheetState(selection)
        viewModelScope.launch {
            val pending = findRecording(selection.channel.id, selection.program)
            val series = findSeriesRule(selection.program)
            _state.update { if (it.selection == selection) it.copy(recording = pending, series = series) else it }
        }
    }

    fun close() {
        _state.value = ProgramSheetState()
    }

    /** What the programme allows right now. Past: catch-up. Airing: live and record. Future: record. */
    fun actionsAt(program: EpgProgram, nowMs: Long): List<ProgramAction> = getProgramActions(program, nowMs)

    fun record() {
        val selection = _state.value.selection ?: return
        viewModelScope.launch {
            val result = scheduleRecording(selection.channel, selection.program)
            _state.update { state ->
                if (state.selection != selection) return@update state
                when (result) {
                    is ScheduleRecordingResult.Scheduled -> state.copy(
                        recording = result.recording,
                        message = R.string.recording_scheduled,
                    )
                    is ScheduleRecordingResult.AlreadyScheduled -> state.copy(
                        recording = result.recording,
                        message = R.string.recording_already_scheduled,
                    )
                    ScheduleRecordingResult.ProgramEnded -> state.copy(message = R.string.recording_program_ended)
                }
            }
        }
    }

    fun cancelRecording() {
        val current = _state.value
        val recording = current.recording ?: return
        viewModelScope.launch {
            deleteRecording(recording.id)
            _state.update { if (it.selection == current.selection) it.copy(recording = null, message = R.string.recording_cancelled) else it }
        }
    }

    fun recordSeries() {
        val selection = _state.value.selection ?: return
        viewModelScope.launch {
            val result = scheduleSeries(selection.channel, selection.program)
            val pending = findRecording(selection.channel.id, selection.program)
            _state.update { state ->
                if (state.selection != selection) return@update state
                when (result) {
                    is ScheduleSeriesResult.Scheduled -> state.copy(
                        series = result.rule,
                        recording = pending,
                        message = R.string.series_recording_set,
                    )
                    is ScheduleSeriesResult.AlreadyRecording -> state.copy(
                        series = result.rule,
                        recording = pending,
                        message = R.string.series_recording_already,
                    )
                    ScheduleSeriesResult.Untitled -> state.copy(message = R.string.series_untitled)
                }
            }
        }
    }

    fun cancelSeriesRecording() {
        val current = _state.value
        val rule = current.series ?: return
        viewModelScope.launch {
            cancelSeries(rule.id)
            val selection = current.selection ?: return@launch
            val pending = findRecording(selection.channel.id, selection.program)
            _state.update {
                if (it.selection == selection) it.copy(series = null, recording = pending, message = R.string.series_recording_cancelled) else it
            }
        }
    }
}

/**
 * The actions for one guide programme. Which buttons appear is decided solely by the domain's
 * programme policy: catch-up for the past, live and record for what is airing, record only for
 * the future.
 */
@Composable
fun ProgramSheet(
    selection: ProgramSelection,
    liveGroup: ChannelGroup,
    onDismiss: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    viewModel: ProgramSheetViewModel = hiltViewModel(),
) {
    LaunchedEffect(selection) { viewModel.open(selection) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by rememberNow(10_000)
    val context = LocalContext.current
    val locale = currentLocale()
    val channel = selection.channel
    val program = selection.program
    val timing = program.timingAt(now)
    val actions = viewModel.actionsAt(program, now)
    val recording = state.recording.takeIf { state.selection == selection }
    val dismiss = {
        viewModel.close()
        onDismiss()
    }

    MDialog(onDismiss = dismiss, maxWidth = 720.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ChannelLogo(channel.logoUrl, channel.name, width = 72.dp, height = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(channel.name, style = Type.Label, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    TimeText.date(program.startMs, locale) + "  ·  " + TimeText.range(program.startMs, program.endMs) +
                        "  ·  " + context.durationText(program.durationMs),
                    style = Type.Caption,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (timing) {
                ProgramTiming.PAST -> Badge(stringResource(R.string.badge_past), Palette.SurfaceBright)
                ProgramTiming.AIRING -> Badge(stringResource(R.string.badge_live), Palette.Live)
                ProgramTiming.FUTURE -> Badge(stringResource(R.string.badge_upcoming), Palette.SurfaceBright)
            }
        }
        Text(program.title.ifBlank { channel.name }, style = Type.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!program.description.isNullOrBlank()) {
            Text(program.description.orEmpty(), style = Type.Body, color = Palette.TextDim, maxLines = 7, overflow = TextOverflow.Ellipsis)
        }
        if (recording != null) {
            val label = if (recording.status == RecordingStatus.RECORDING) R.string.recording_in_progress else R.string.recording_is_scheduled
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(stringResource(R.string.badge_rec), Palette.Live)
                Text(stringResource(label), style = Type.Caption, color = Palette.TextDim)
            }
        }
        // A flow wraps the buttons onto a second line rather than pushing the series button off the dialog.
        FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            actions.forEachIndexed { index, action ->
                val focus = Modifier.initialFocus(enabled = index == 0)
                when (action) {
                    ProgramAction.WATCH_CATCHUP -> MButton(
                        text = stringResource(R.string.action_watch_catchup),
                        icon = Icons.Rounded.History,
                        style = ButtonStyle.PRIMARY,
                        modifier = focus,
                        onClick = {
                            dismiss()
                            onPlay(PlaybackRequest.Catchup(channel.id, program.startMs, program.endMs, program.title))
                        },
                    )

                    ProgramAction.WATCH_LIVE -> MButton(
                        text = stringResource(R.string.action_watch_live),
                        icon = Icons.Rounded.PlayArrow,
                        style = ButtonStyle.PRIMARY,
                        modifier = focus,
                        onClick = {
                            dismiss()
                            onPlay(PlaybackRequest.Live(channel.id, liveGroup))
                        },
                    )

                    // One button that changes its label, so focus stays put when it is pressed.
                    ProgramAction.RECORD -> MButton(
                        text = stringResource(
                            if (recording == null) R.string.action_record else R.string.action_cancel_recording,
                        ),
                        icon = if (recording == null) Icons.Rounded.FiberManualRecord else Icons.Rounded.Close,
                        style = if (recording == null) ButtonStyle.SECONDARY else ButtonStyle.DANGER,
                        modifier = focus,
                        onClick = { if (recording == null) viewModel.record() else viewModel.cancelRecording() },
                    )
                }
            }
            if (ProgramAction.RECORD in actions && program.title.isNotBlank()) {
                val series = state.series.takeIf { state.selection == selection }
                MButton(
                    text = stringResource(if (series == null) R.string.record_series else R.string.action_cancel_series),
                    icon = Icons.Rounded.Refresh,
                    style = if (series == null) ButtonStyle.SECONDARY else ButtonStyle.DANGER,
                    onClick = { if (series == null) viewModel.recordSeries() else viewModel.cancelSeriesRecording() },
                )
            }
        }
        state.message?.let { Text(stringResource(it), style = Type.Caption, color = Palette.Accent) }
    }
}
