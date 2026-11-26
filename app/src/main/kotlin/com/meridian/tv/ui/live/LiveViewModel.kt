package com.meridian.tv.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.SyncState
import com.meridian.domain.usecase.GetNowAndNextUseCase
import com.meridian.domain.usecase.GetNowPlayingUseCase
import com.meridian.domain.usecase.LiveSelectionUseCase
import com.meridian.domain.usecase.ObserveActiveSourceUseCase
import com.meridian.domain.usecase.ObserveCategoriesUseCase
import com.meridian.domain.usecase.ObserveChannelsUseCase
import com.meridian.domain.usecase.ObserveEpgRevisionUseCase
import com.meridian.domain.usecase.ObserveSyncStatusUseCase
import com.meridian.domain.usecase.ToggleFavoriteUseCase
import com.meridian.domain.util.WallClock
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LiveUiState(
    val loading: Boolean = true,
    val source: IptvSource? = null,
    val categories: List<ChannelCategory> = emptyList(),
    val group: ChannelGroup = ChannelGroup.All,
    val channels: List<Channel> = emptyList(),
    val channelsLoaded: Boolean = false,
)

data class ChannelDetail(val channel: Channel, val nowNext: NowNext?)

/**
 * The active source's categories and the channels of the selected group. Shared by the Live TV
 * list and the guide, which browse the same lineup and remember the same group.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LiveViewModel @Inject constructor(
    observeActiveSource: ObserveActiveSourceUseCase,
    private val observeCategories: ObserveCategoriesUseCase,
    private val observeChannels: ObserveChannelsUseCase,
    private val getNowPlaying: GetNowPlayingUseCase,
    private val getNowAndNext: GetNowAndNextUseCase,
    private val toggleFavorite: ToggleFavoriteUseCase,
    private val selection: LiveSelectionUseCase,
    observeEpgRevision: ObserveEpgRevisionUseCase,
    observeSyncStatus: ObserveSyncStatusUseCase,
    private val clock: WallClock,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()

    private val group = MutableStateFlow<ChannelGroup>(ChannelGroup.All)

    private val _detail = MutableStateFlow<ChannelDetail?>(null)
    val detail: StateFlow<ChannelDetail?> = _detail.asStateFlow()
    private var detailJob: Job? = null

    val syncingChannels: StateFlow<Boolean> = observeSyncStatus()
        .map { it.channels is SyncState.Running }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val minuteTicks = flow {
        while (true) {
            emit(clock.now())
            delay(60_000L - clock.now() % 60_000L)
        }
    }

    /** What is on right now, keyed by channel id. */
    val nowPlaying: StateFlow<Map<String, EpgProgram>> = combine(
        _state.map { it.source?.id to it.channels }.distinctUntilChanged(),
        observeEpgRevision(),
        minuteTicks,
    ) { (sourceId, channels), _, now -> Triple(sourceId, channels, now) }
        .mapLatest { (sourceId, channels, now) ->
            if (sourceId == null || channels.isEmpty()) emptyMap() else getNowPlaying(sourceId, channels, now)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        viewModelScope.launch {
            observeActiveSource().distinctUntilChangedBy { it?.id }.collectLatest { source ->
                _detail.value = null
                if (source == null) {
                    _state.value = LiveUiState(loading = false)
                    return@collectLatest
                }
                val saved = selection.group(source.id)
                group.value = saved
                _state.value = LiveUiState(loading = false, source = source, group = saved)
                coroutineScope {
                    launch {
                        observeCategories(source.id).collect { categories ->
                            _state.update { it.copy(categories = categories) }
                        }
                    }
                    launch {
                        group.collectLatest { selected ->
                            observeChannels(source.id, selected).collect { channels ->
                                _state.update { it.copy(group = selected, channels = channels, channelsLoaded = true) }
                            }
                        }
                    }
                }
            }
        }
    }

    fun selectGroup(selected: ChannelGroup) {
        if (group.value == selected) return
        val sourceId = _state.value.source?.id ?: return
        group.value = selected
        _state.update { it.copy(group = selected, channels = emptyList(), channelsLoaded = false) }
        viewModelScope.launch { selection.rememberGroup(sourceId, selected) }
    }

    fun toggleFavorite(channel: Channel) {
        viewModelScope.launch { toggleFavorite.invoke(channel) }
    }

    /** Loads the now/next details of the highlighted channel once the highlight settles. */
    fun focusChannel(channel: Channel) {
        if (_detail.value?.channel?.id == channel.id) return
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            _detail.value = ChannelDetail(channel, null)
            delay(200)
            _detail.value = ChannelDetail(channel, getNowAndNext(channel, clock.now()))
        }
    }
}
