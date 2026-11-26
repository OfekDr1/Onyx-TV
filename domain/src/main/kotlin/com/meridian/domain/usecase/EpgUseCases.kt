package com.meridian.domain.usecase

import com.meridian.domain.logic.EpgTimeline
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.ProgramActionPolicy
import com.meridian.domain.logic.TimeWindow
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.ProgramAction
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.util.WallClock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

class ObserveEpgRevisionUseCase @Inject constructor(private val epg: EpgRepository) {
    operator fun invoke(): StateFlow<Long> = epg.revision
}

class GetChannelScheduleUseCase @Inject constructor(
    private val epg: EpgRepository,
    private val clock: WallClock,
) {
    /**
     * A channel's programs across the guide window. When the stored schedule is empty or has no
     * recent past, and [allowRemote] is set, the provider is asked for that channel once.
     */
    suspend operator fun invoke(channel: Channel, window: EpgWindow, allowRemote: Boolean): List<EpgProgram> {
        val key = channel.epgKey ?: return emptyList()
        val stored = epg.schedule(channel.sourceId, key, window.startMs, window.endMs)
        if (!allowRemote || !EpgTimeline.lacksHistory(stored, clock.now())) return stored

        val refreshed = epg.refreshChannel(channel)
        if (refreshed !is Outcome.Ok || refreshed.value == 0) return stored
        return epg.schedule(channel.sourceId, key, window.startMs, window.endMs)
    }
}

/** One local day of a channel's stored schedule, as a plain range with no provider fetch. */
class GetChannelDayScheduleUseCase @Inject constructor(private val epg: EpgRepository) {
    suspend operator fun invoke(channel: Channel, range: TimeWindow): List<EpgProgram> {
        val key = channel.epgKey ?: return emptyList()
        return epg.schedule(channel.sourceId, key, range.startMs, range.endMs)
    }
}

class GetEpgWindowUseCase @Inject constructor(
    private val epg: EpgRepository,
    private val clock: WallClock,
) {
    /** The guide window sized to the programmes actually stored for the source. */
    suspend operator fun invoke(sourceId: Long?, zone: ZoneId): EpgWindow {
        val bounds = sourceId?.let { epg.bounds(it) }
        return EpgWindow.spanning(clock.now(), zone, bounds?.startMs, bounds?.endMs)
    }
}

class GetNowPlayingUseCase @Inject constructor(private val epg: EpgRepository) {
    /** The program airing at [atMs] on each channel, keyed by channel id. */
    suspend operator fun invoke(sourceId: Long, channels: List<Channel>, atMs: Long): Map<String, EpgProgram> {
        val keys = channels.mapNotNullTo(LinkedHashSet()) { it.epgKey }
        if (keys.isEmpty()) return emptyMap()
        val byKey = epg.nowPlaying(sourceId, keys, atMs)
        if (byKey.isEmpty()) return emptyMap()
        val result = HashMap<String, EpgProgram>(channels.size)
        for (channel in channels) {
            val program = channel.epgKey?.let(byKey::get) ?: continue
            result[channel.id] = program
        }
        return result
    }
}

class GetNowAndNextUseCase @Inject constructor(private val epg: EpgRepository) {
    suspend operator fun invoke(channel: Channel, atMs: Long): NowNext {
        val key = channel.epgKey ?: return NowNext(null, null)
        return epg.nowAndNext(channel.sourceId, key, atMs)
    }
}

class GetProgramActionsUseCase @Inject constructor() {
    operator fun invoke(program: EpgProgram, nowMs: Long): List<ProgramAction> =
        ProgramActionPolicy.actionsFor(program, nowMs)
}
