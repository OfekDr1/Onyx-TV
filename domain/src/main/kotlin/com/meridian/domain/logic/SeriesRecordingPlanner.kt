package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule

/** A guide programme and the channel that airs it. */
data class AiringProgram(val channel: Channel, val program: EpgProgram)

object SeriesRecordingPlanner {
    private const val DAY_MS = 86_400_000L

    /**
     * The airings of a rule's show to schedule now. [candidates] are guide programmes; [existing] are recordings already
     * scheduled, under way or finished. Failed recordings do not count, so a failed episode can be tried again.
     *
     * An airing is skipped when its episode is already taken, or when the same channel and start time are. An episode
     * is identified by its season and episode numbers. Without numbers it is identified by its title and air day, so a
     * daily show without numbers still records each day. Within one pass, the earliest airing of an episode wins.
     */
    fun plan(
        rule: SeriesRecordingRule,
        candidates: List<AiringProgram>,
        existing: List<Recording>,
        nowMs: Long,
    ): List<AiringProgram> {
        val taken = HashSet<String>()
        for (recording in existing) {
            if (recording.status == RecordingStatus.FAILED) continue
            val parsed = RecordingTitleParser.parse(recording.title)
            if (parsed.normalizedShowTitle.lowercase() == rule.normalizedShowTitle) {
                taken += episodeKey(parsed.seasonNumber, parsed.episodeNumber, recording.title, recording.startMs)
            }
            taken += slotKey(recording.channelId, recording.startMs)
        }

        val picks = ArrayList<AiringProgram>()
        for (candidate in candidates.sortedBy { it.program.startMs }) {
            val program = candidate.program
            if (!RecordingPlanner.canRecord(program, nowMs)) continue
            if (rule.channelId != null && candidate.channel.id != rule.channelId) continue
            val parsed = RecordingTitleParser.parse(program.title)
            if (parsed.normalizedShowTitle.lowercase() != rule.normalizedShowTitle) continue

            val episode = episodeKey(parsed.seasonNumber, parsed.episodeNumber, program.title, program.startMs)
            val slot = slotKey(candidate.channel.id, program.startMs)
            if (episode in taken || slot in taken) continue
            taken += episode
            taken += slot
            picks += candidate
        }
        return picks
    }

    private fun episodeKey(season: Int, episode: Int, title: String, startMs: Long): String = when {
        season > 0 || episode > 0 -> "episode:$season:$episode"
        else -> "title:${RecordingTitleParser.key(title)}@${startMs / DAY_MS}"
    }

    private fun slotKey(channelId: String, startMs: Long): String = "slot:$channelId@$startMs"
}
