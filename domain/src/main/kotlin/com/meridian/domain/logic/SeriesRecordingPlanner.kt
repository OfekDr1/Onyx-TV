package com.meridian.domain.logic

import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule

/** A guide programme and the channel that airs it. */
data class AiringProgram(val channel: Channel, val program: EpgProgram)

private const val MIN_DESCRIPTION_LENGTH = 15

object SeriesRecordingPlanner {
    /**
     * The airings of a rule's show to schedule now. [candidates] are guide programmes; [existing] are recordings already
     * scheduled, under way or finished. Failed recordings do not count, so a failed episode can be tried again.
     *
     * An airing is skipped when a recording or timer already covers it:
     * - the same channel and start time, whatever the show;
     * - the same season and episode number, when the airing has an episode number;
     * - the same season and episode name, when the airing has an episode name;
     * - the same description, when the airing has neither a number nor a name and its description is at least 15
     *   characters long.
     * The last three only count recordings of this show. Within one pass, the earliest airing of an episode wins.
     */
    fun plan(
        rule: SeriesRecordingRule,
        candidates: List<AiringProgram>,
        existing: List<Recording>,
        nowMs: Long,
    ): List<AiringProgram> {
        val taken = TakenAirings()
        for (recording in existing) {
            if (recording.status == RecordingStatus.FAILED) continue
            taken.slots += slotKey(recording.channelId, recording.startMs)
            val parsed = RecordingTitleParser.parse(recording.title, recording.description)
            if (RecordingTitleParser.key(parsed.baseShowTitle) == rule.normalizedShowTitle) {
                taken.add(parsed, recording.description)
            }
        }

        val picks = ArrayList<AiringProgram>()
        for (candidate in candidates.sortedBy { it.program.startMs }) {
            val program = candidate.program
            if (!RecordingPlanner.canRecord(program, nowMs)) continue
            if (rule.channelId != null && candidate.channel.id != rule.channelId) continue
            val parsed = RecordingTitleParser.parse(program.title, program.description)
            if (RecordingTitleParser.key(parsed.baseShowTitle) != rule.normalizedShowTitle) continue

            val slot = slotKey(candidate.channel.id, program.startMs)
            if (slot in taken.slots || taken.covers(parsed, program.description)) continue
            taken.slots += slot
            taken.add(parsed, program.description)
            picks += candidate
        }
        return picks
    }

    private fun slotKey(channelId: String, startMs: Long): String = "$channelId@$startMs"
}

/** The airings already taken for a show, kept under each tier they can be matched by. */
private class TakenAirings {
    val slots = HashSet<String>()
    private val episodes = HashSet<String>()
    private val subtitles = HashSet<String>()
    private val descriptions = HashSet<String>()

    fun add(title: ParsedRecordingTitle, description: String?) {
        episodeKey(title)?.let(episodes::add)
        subtitleKey(title)?.let(subtitles::add)
        descriptionKey(description)?.let(descriptions::add)
    }

    /** Whether an airing repeats one already taken, judged only by the tiers it has the details for. */
    fun covers(title: ParsedRecordingTitle, description: String?): Boolean {
        val numberless = title.episodeNumber == 0 && title.episodeSubtitle.isBlank()
        return episodeKey(title)?.let { it in episodes } == true ||
            subtitleKey(title)?.let { it in subtitles } == true ||
            (numberless && descriptionKey(description)?.let { it in descriptions } == true)
    }

    private fun episodeKey(title: ParsedRecordingTitle): String? =
        if (title.episodeNumber > 0) "${title.seasonNumber}:${title.episodeNumber}" else null

    private fun subtitleKey(title: ParsedRecordingTitle): String? =
        title.episodeSubtitle.takeIf { it.isNotBlank() }?.let { "${title.seasonNumber}:${RecordingTitleParser.key(it)}" }

    private fun descriptionKey(description: String?): String? =
        description?.let { RecordingTitleParser.key(it) }?.takeIf { it.length >= MIN_DESCRIPTION_LENGTH }
}
