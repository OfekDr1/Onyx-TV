package com.meridian.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.ProgramTiming
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.usecase.DeleteRecordingUseCase
import com.meridian.domain.usecase.GetChannelDayScheduleUseCase
import com.meridian.domain.usecase.GetEpgWindowUseCase
import com.meridian.domain.usecase.ObserveEpgRevisionUseCase
import com.meridian.domain.usecase.ObserveRecordingsUseCase
import com.meridian.domain.usecase.ScheduleProgramRecordingUseCase
import com.meridian.domain.usecase.StopRecordingUseCase
import com.meridian.domain.util.WallClock
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.requestFocusSafely
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.rememberNow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val PanelColor = Color(0xF005070C)

data class ChannelEpgState(
    val channel: Channel? = null,
    val window: EpgWindow? = null,
    val dayOffset: Int = 0,
    /** The channel's programmes for [dayOffset]. Null while they load. */
    val programs: List<EpgProgram>? = null,
    /** Recordings of this channel still to be made, or being made now. */
    val pending: List<Recording> = emptyList(),
)

/** The schedule of the channel highlighted in the quick list, one day at a time. */
@HiltViewModel
class ChannelEpgViewModel @Inject constructor(
    private val getWindow: GetEpgWindowUseCase,
    private val getDaySchedule: GetChannelDayScheduleUseCase,
    private val observeRecordings: ObserveRecordingsUseCase,
    observeEpgRevision: ObserveEpgRevisionUseCase,
    private val scheduleRecording: ScheduleProgramRecordingUseCase,
    private val stopRecording: StopRecordingUseCase,
    private val deleteRecording: DeleteRecordingUseCase,
    private val clock: WallClock,
) : ViewModel() {
    private val _state = MutableStateFlow(ChannelEpgState())
    val state: StateFlow<ChannelEpgState> = _state.asStateFlow()

    private var allPending: List<Recording> = emptyList()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            observeRecordings().collect { recordings ->
                allPending = recordings.filter {
                    it.status == RecordingStatus.SCHEDULED || it.status == RecordingStatus.RECORDING
                }
                publishPending()
            }
        }
        viewModelScope.launch {
            observeEpgRevision().drop(1).collect { if (_state.value.channel != null) loadDay() }
        }
    }

    fun open(channel: Channel) {
        if (_state.value.channel?.id == channel.id) return
        loadJob?.cancel()
        _state.value = ChannelEpgState(channel = channel)
        publishPending()
        viewModelScope.launch {
            val window = getWindow(channel.sourceId, ZoneId.systemDefault())
            _state.update { if (it.channel?.id == channel.id) it.copy(window = window) else it }
            loadDay()
        }
    }

    fun selectDay(dayOffset: Int) {
        if (dayOffset == _state.value.dayOffset) return
        _state.update { it.copy(dayOffset = dayOffset) }
        loadDay()
    }

    /** Records a programme, or cancels its recording. A recording in progress is stopped and kept. */
    fun toggleRecord(program: EpgProgram) {
        val channel = _state.value.channel ?: return
        val pending = _state.value.pending.firstOrNull { it.startMs == program.startMs }
        viewModelScope.launch {
            when {
                pending == null -> scheduleRecording(channel, program)
                pending.status == RecordingStatus.RECORDING -> stopRecording(pending.id)
                else -> deleteRecording(pending.id)
            }
        }
    }

    private fun loadDay() {
        val channel = _state.value.channel ?: return
        val offset = _state.value.dayOffset
        _state.update { if (it.channel?.id == channel.id) it.copy(programs = null) else it }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val range = EpgWindow.dayRange(clock.now(), ZoneId.systemDefault(), offset)
            val programs = getDaySchedule(channel, range)
            _state.update {
                if (it.channel?.id == channel.id && it.dayOffset == offset) it.copy(programs = programs) else it
            }
        }
    }

    private fun publishPending() {
        val channelId = _state.value.channel?.id
        _state.update { it.copy(pending = allPending.filter { recording -> recording.channelId == channelId }) }
    }
}

/**
 * A secondary panel beside the quick channel list, showing one channel's schedule. Past
 * programmes open catch-up, the programme on air is watched live, and a programme that has
 * not started can be set to record (or the recording cancelled) by holding OK on it.
 *
 * Left (Right in a right-to-left layout), pressed at the panel's edge, returns to the list.
 */
@Composable
internal fun VerticalEpgPanel(
    channel: Channel,
    focusRequester: FocusRequester,
    onCatchup: (EpgProgram) -> Unit,
    onWatchLive: (EpgProgram) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ChannelEpgViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by rememberNow(10_000)
    val locale = currentLocale()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val towardsChannels = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val window = state.window
    val programs = state.programs
    val rowsReady = programs != null && programs.isNotEmpty()
    // The programme on air is where focus lands; with no rows, the selected day chip takes it.
    val focusRow = remember(programs) {
        programs?.indexOfFirst { it.timingAt(now) == ProgramTiming.AIRING }?.takeIf { it >= 0 } ?: 0
    }
    var entered by remember(channel.id) { mutableStateOf(false) }
    val ready = window != null && programs != null

    LaunchedEffect(channel.id) { viewModel.open(channel) }
    LaunchedEffect(ready) {
        if (ready && !entered) {
            entered = true
            focusRequester.requestFocusSafely()
        }
    }

    Column(modifier.fillMaxHeight().width(560.dp).background(PanelColor).padding(top = 28.dp)) {
        Text(
            stringResource(R.string.player_epg_title),
            style = Type.Headline,
            color = Color.White,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp),
        )
        Text(
            channel.name,
            style = Type.Caption,
            color = Palette.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 2.dp),
        )
        Text(
            stringResource(R.string.player_epg_hint),
            style = Type.Caption,
            color = Palette.TextFaint,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 12.dp),
        )
        if (window != null) {
            LazyRow(
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(window.dayOffsets.toList()) { index, offset ->
                    MChip(
                        text = dayLabel(offset, window, locale),
                        selected = offset == state.dayOffset,
                        onClick = { viewModel.selectDay(offset) },
                        modifier = Modifier
                            .then(
                                if (offset == state.dayOffset && !rowsReady) Modifier.focusRequester(focusRequester) else Modifier,
                            )
                            .onKeyEvent { event ->
                                if (index == 0 && event.pressed(towardsChannels)) {
                                    onLeave()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                programs == null -> Spinner(Modifier.align(Alignment.Center))
                programs.isEmpty() -> Text(
                    stringResource(R.string.player_epg_empty),
                    style = Type.Body,
                    color = Palette.TextDim,
                    modifier = Modifier.align(Alignment.Center).padding(28.dp),
                )
                else -> {
                    val listState = key(state.dayOffset) { rememberLazyListState(initialFirstVisibleItemIndex = focusRow) }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.focusRestorer(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = Dimens.SafeVertical),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(programs, key = { _, program -> program.startMs }) { index, program ->
                            val timing = program.timingAt(now)
                            val recorded = state.pending.firstOrNull { it.startMs == program.startMs }
                            val toggle = { viewModel.toggleRecord(program) }
                            ListRow(
                                modifier = Modifier
                                    .then(if (index == focusRow) Modifier.focusRequester(focusRequester) else Modifier)
                                    .onKeyEvent { event ->
                                        if (event.pressed(towardsChannels)) {
                                            onLeave()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                onClick = {
                                    when (timing) {
                                        ProgramTiming.PAST -> onCatchup(program)
                                        ProgramTiming.AIRING -> onWatchLive(program)
                                        ProgramTiming.FUTURE -> toggle()
                                    }
                                },
                                onLongClick = if (timing == ProgramTiming.PAST) null else toggle,
                                color = Palette.Surface.copy(alpha = 0.6f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    TimeText.range(program.startMs, program.endMs),
                                    style = Type.Label,
                                    color = dimContent(),
                                    maxLines = 1,
                                    modifier = Modifier.width(168.dp),
                                )
                                Text(
                                    program.title.ifBlank { channel.name },
                                    style = Type.Body,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    when (timing) {
                                        ProgramTiming.PAST -> Badge(stringResource(R.string.badge_past), Palette.SurfaceBright)
                                        ProgramTiming.AIRING -> Badge(stringResource(R.string.badge_live), Palette.Live)
                                        ProgramTiming.FUTURE -> Badge(stringResource(R.string.badge_upcoming), Palette.SurfaceBright)
                                    }
                                    if (recorded != null) Badge(stringResource(R.string.badge_rec), Palette.Live)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun KeyEvent.pressed(target: Key): Boolean = type == KeyEventType.KeyDown && key == target

@Composable
private fun dayLabel(offset: Int, window: EpgWindow, locale: Locale): String = when (offset) {
    0 -> stringResource(R.string.day_today)
    -1 -> stringResource(R.string.day_yesterday)
    1 -> stringResource(R.string.day_tomorrow)
    else -> TimeText.date(window.startOfDay(offset), locale)
}
