package com.meridian.tv.ui.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.TimelineScale
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.usecase.GetChannelScheduleUseCase
import com.meridian.domain.usecase.GetEpgWindowUseCase
import com.meridian.domain.usecase.ObserveEpgRevisionUseCase
import com.meridian.domain.util.WallClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@HiltViewModel
class GuideViewModel @Inject constructor(
    private val getSchedule: GetChannelScheduleUseCase,
    private val getWindow: GetEpgWindowUseCase,
    observeEpgRevision: ObserveEpgRevisionUseCase,
    private val clock: WallClock,
) : ViewModel() {
    /**
     * The days the timeline covers: as many as the stored guide reaches, up to a week each way,
     * and yesterday to tomorrow while nothing is stored. Replaced when the stored guide changes
     * and when local midnight passes.
     */
    var window by mutableStateOf(EpgWindow.around(clock.now(), ZoneId.systemDefault()))
        private set

    /** The instant every row's highlight is derived from. */
    var cursorMs by mutableLongStateOf(clock.now())
        private set

    /** Timeline scroll offset in pixels the grid should settle on. Negative until first laid out. */
    var scrollTarget by mutableFloatStateOf(-1f)
        private set

    var focusedChannelId by mutableStateOf<String?>(null)
        private set

    /** Bumped whenever stored guide data changes, which makes visible rows reload. */
    var generation by mutableLongStateOf(0L)
        private set

    val schedules = mutableStateMapOf<String, List<EpgProgram>>()

    private val loadedGeneration = HashMap<String, Long>()
    private val askedProvider = HashSet<String>()
    private var dwellJob: Job? = null
    private var sourceId: Long? = null
    private var laidOutOriginMs = Long.MIN_VALUE

    init {
        viewModelScope.launch {
            observeEpgRevision().drop(1).collect {
                generation++
                refreshWindow()
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                val now = clock.now()
                if (now >= window.tomorrowStartMs || now < window.todayStartMs) {
                    scrollTarget = -1f
                    refreshWindow()
                }
            }
        }
    }

    /** Points the guide at a source, whose stored programmes decide how many days are shown. */
    fun bind(sourceId: Long?) {
        if (this.sourceId == sourceId) return
        this.sourceId = sourceId
        viewModelScope.launch { refreshWindow() }
    }

    private suspend fun refreshWindow() {
        val next = getWindow(sourceId, ZoneId.systemDefault())
        if (next == window) return
        window = next
        // Rows hold programmes for the old range of days.
        generation++
    }

    /** Loads a row's programmes from storage, once per data generation. */
    fun load(channel: Channel) {
        val wanted = generation
        if (loadedGeneration[channel.id] == wanted) return
        loadedGeneration[channel.id] = wanted
        val range = window
        viewModelScope.launch {
            schedules[channel.id] = getSchedule(channel, range, allowRemote = false)
        }
    }

    /** Places the cursor on [timeMs] and scrolls it into view. Used on first layout and by the day tabs. */
    fun jumpTo(timeMs: Long, scale: TimelineScale, viewport: Float) {
        val target = timeMs.coerceIn(window.startMs, window.endMs - 1)
        cursorMs = target
        scrollTarget = scale.scrollTo(target, viewport, GuideCursor.ANCHOR)
    }

    /** Jumps to the same time of day on another day, given as an offset from today. */
    fun jumpToDay(dayOffset: Int, scale: TimelineScale, viewport: Float) {
        jumpTo(clock.now() + dayOffset * DAY_MS, scale, viewport)
    }

    /** Makes sure a usable scroll offset exists for the current window and viewport. */
    fun ensureLaidOut(scale: TimelineScale, viewport: Float) {
        scrollTarget = when {
            scrollTarget < 0f || cursorMs !in window -> {
                jumpTo(clock.now(), scale, viewport)
                scrollTarget
            }
            // The window grew or shrank, so the same instant now sits at a different offset.
            scale.originMs != laidOutOriginMs -> scale.scrollTo(cursorMs, viewport, GuideCursor.ANCHOR)
            else -> scale.clampScroll(scrollTarget, viewport)
        }
        laidOutOriginMs = scale.originMs
    }

    /**
     * Steps the cursor one programme along [channel]'s row. Returns false when there is nothing
     * further that way, so the caller can let focus leave the grid.
     */
    fun step(channel: Channel, forward: Boolean, scale: TimelineScale, viewport: Float): Boolean {
        val programs = schedules[channel.id].orEmpty()
        val next = GuideCursor.step(programs, cursorMs, forward, window) ?: return false
        cursorMs = next
        val program = GuideCursor.focusProgram(programs, next) ?: return true
        scrollTarget = GuideCursor.scrollFor(scale, program, scrollTarget.coerceAtLeast(0f), viewport)
        return true
    }

    fun onRowFocused(channel: Channel) {
        focusedChannelId = channel.id
        dwellJob?.cancel()
        // A row that is merely passed over is not worth a network request; one that is dwelt on is.
        if (channel.id in askedProvider) return
        dwellJob = viewModelScope.launch {
            delay(DWELL_MS)
            askedProvider += channel.id
            val range = window
            schedules[channel.id] = getSchedule(channel, range, allowRemote = true)
        }
    }

    private companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val DWELL_MS = 700L
    }
}
