package com.meridian.domain.logic

import com.meridian.domain.model.Recording

/** A recording as one episode of its show, with the season and episode numbers read from its title. */
data class RecordingEpisode(
    val recording: Recording,
    val seasonNumber: Int,
    val episodeNumber: Int,
)

/** The recordings of one show. [episodes] run in broadcast order: season, then episode, then start time. */
data class ShowGroup(
    /** The lowercase show key the recordings were grouped by. */
    val key: String,
    /** The show's name as its latest recording spells it. */
    val title: String,
    val episodes: List<RecordingEpisode>,
) {
    val latest: Recording get() = episodes.maxBy { it.recording.startMs }.recording
}

object RecordingLibrary {
    private val broadcastOrder = compareBy<RecordingEpisode>(
        { it.seasonNumber },
        { it.episodeNumber },
        { it.recording.startMs },
    )

    /** The lowercase show key a recording is grouped under, and a series rule is matched by. */
    fun showKey(recording: Recording): String = RecordingTitleParser.showKey(recording.title, recording.description)

    /** The recording with its title in the canonical form, so titles saved in an older form read the same. */
    fun canonicalTitle(recording: Recording): Recording =
        recording.copy(title = formatRecordingTitle(recording.title, recording.description))

    /**
     * Groups recordings whose titles name the same show, by its base name, so every season of a show shares one folder.
     * Groups are ordered as the input first meets them.
     */
    fun groupByShow(recordings: List<Recording>): List<ShowGroup> {
        val parsed = recordings.map { it to RecordingTitleParser.parse(it.title, it.description) }
        return parsed.groupBy { it.second.baseShowTitle.lowercase() }.map { (key, members) ->
            ShowGroup(
                key = key,
                title = members.maxBy { it.first.startMs }.second.baseShowTitle,
                episodes = members.map { (recording, title) ->
                    RecordingEpisode(recording, title.seasonNumber, title.episodeNumber)
                }.sortedWith(broadcastOrder),
            )
        }
    }
}
