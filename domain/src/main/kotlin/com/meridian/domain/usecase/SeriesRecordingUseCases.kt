package com.meridian.domain.usecase

import com.meridian.domain.logic.AiringProgram
import com.meridian.domain.logic.RecordingTitleParser
import com.meridian.domain.logic.SeriesRecordingPlanner
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import com.meridian.domain.model.SeriesRecordingRule
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.repository.RecordingScheduler
import com.meridian.domain.repository.SeriesRecordingRepository
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.util.WallClock
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class GetSeriesRecordingRulesUseCase @Inject constructor(private val rules: SeriesRecordingRepository) {
    operator fun invoke(): Flow<List<SeriesRecordingRule>> = rules.observeRules()
}

/** The series rule a guide programme's show is recorded under, if there is one. */
class FindSeriesRecordingRuleUseCase @Inject constructor(private val rules: SeriesRecordingRepository) {
    suspend operator fun invoke(program: EpgProgram): SeriesRecordingRule? =
        rules.findRule(RecordingTitleParser.parse(program.title).normalizedShowTitle.lowercase())
}

sealed interface ScheduleSeriesResult {
    data class Scheduled(val rule: SeriesRecordingRule, val episodes: Int) : ScheduleSeriesResult
    data class AlreadyRecording(val rule: SeriesRecordingRule) : ScheduleSeriesResult

    /** The programme has no title to match a series by. */
    data object Untitled : ScheduleSeriesResult
}

/**
 * Starts recording a series from one guide programme. The rule covers that channel, and the airings already in the
 * guide are scheduled straight away. Later airings follow with each guide sync.
 */
class ScheduleSeriesRecordingUseCase @Inject constructor(
    private val rules: SeriesRecordingRepository,
    private val applyRules: ApplySeriesRecordingRulesUseCase,
    private val clock: WallClock,
) {
    suspend operator fun invoke(channel: Channel, program: EpgProgram): ScheduleSeriesResult {
        val parsed = RecordingTitleParser.parse(program.title)
        if (program.title.isBlank() || parsed.normalizedShowTitle.isBlank()) return ScheduleSeriesResult.Untitled
        val key = parsed.normalizedShowTitle.lowercase()
        rules.findRule(key)?.let { return ScheduleSeriesResult.AlreadyRecording(it) }
        val rule = rules.add(
            SeriesRecordingRule(
                id = 0,
                normalizedShowTitle = key,
                displayTitle = parsed.normalizedShowTitle,
                channelId = channel.id,
                createdAtMs = clock.now(),
            ),
        )
        return ScheduleSeriesResult.Scheduled(rule, applyRules.forRule(rule, channel.sourceId))
    }
}

/**
 * Starts recording a series from a recording the viewer already has, on the channel it was recorded from. Airings
 * already in the guide are scheduled straight away, as they are when the series starts from the guide.
 */
class ScheduleSeriesFromRecordingUseCase @Inject constructor(
    private val rules: SeriesRecordingRepository,
    private val sources: SourceRepository,
    private val applyRules: ApplySeriesRecordingRulesUseCase,
    private val clock: WallClock,
) {
    suspend operator fun invoke(recording: Recording): ScheduleSeriesResult {
        val parsed = RecordingTitleParser.parse(recording.title)
        if (recording.title.isBlank() || parsed.normalizedShowTitle.isBlank()) return ScheduleSeriesResult.Untitled
        val key = parsed.normalizedShowTitle.lowercase()
        rules.findRule(key)?.let { return ScheduleSeriesResult.AlreadyRecording(it) }
        val rule = rules.add(
            SeriesRecordingRule(
                id = 0,
                normalizedShowTitle = key,
                displayTitle = parsed.normalizedShowTitle,
                channelId = recording.channelId,
                createdAtMs = clock.now(),
            ),
        )
        val sourceId = sources.getActiveSource()?.id ?: return ScheduleSeriesResult.Scheduled(rule, 0)
        return ScheduleSeriesResult.Scheduled(rule, applyRules.forRule(rule, sourceId))
    }
}

/** Removes a series rule and cancels its pending airings. Recordings under way or finished are kept. */
class CancelSeriesRecordingUseCase @Inject constructor(
    private val rules: SeriesRecordingRepository,
    private val recordings: RecordingRepository,
    private val scheduler: RecordingScheduler,
    private val clock: WallClock,
) {
    suspend operator fun invoke(ruleId: Long) {
        val rule = rules.get(ruleId) ?: return
        rules.delete(ruleId)
        val now = clock.now()
        for (recording in recordings.pending()) {
            if (recording.status != RecordingStatus.SCHEDULED || recording.endMs <= now) continue
            if (RecordingTitleParser.key(RecordingTitleParser.parse(recording.title).normalizedShowTitle) != rule.normalizedShowTitle) continue
            scheduler.cancel(recording.id)
            recordings.delete(recording.id)
        }
    }
}

/**
 * Schedules the upcoming airings that the series rules ask for. Runs when the guide has synced, and when a rule is made.
 */
class ApplySeriesRecordingRulesUseCase @Inject constructor(
    private val rules: SeriesRecordingRepository,
    private val recordings: RecordingRepository,
    private val channels: ChannelRepository,
    private val epg: EpgRepository,
    private val scheduleProgram: ScheduleProgramRecordingUseCase,
    private val clock: WallClock,
) {
    /** Schedules the new airings of every rule on [sourceId]. Returns how many recordings were scheduled. */
    suspend operator fun invoke(sourceId: Long): Int {
        var scheduled = 0
        for (rule in rules.rules()) scheduled += forRule(rule, sourceId)
        return scheduled
    }

    /** Schedules the new airings of one rule on [sourceId]. Returns how many recordings were scheduled. */
    suspend fun forRule(rule: SeriesRecordingRule, sourceId: Long): Int {
        val now = clock.now()
        val programs = epg.search(sourceId, rule.displayTitle, now, SEARCH_LIMIT)
        if (programs.isEmpty()) return 0
        val byKey = channels.findByEpgKeys(sourceId, programs.mapTo(HashSet()) { it.channelKey })
        val candidates = programs.mapNotNull { program -> byKey[program.channelKey]?.let { AiringProgram(it, program) } }
        val existing = recordings.observeRecordings().first()
        return SeriesRecordingPlanner.plan(rule, candidates, existing, now).count { airing ->
            scheduleProgram(airing.channel, airing.program) is ScheduleRecordingResult.Scheduled
        }
    }

    private companion object {
        const val SEARCH_LIMIT = 200
    }
}
