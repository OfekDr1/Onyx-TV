package com.meridian.domain.logic

/**
 * The title a recording is saved and shown under. A title with a season, an episode number or an episode name is written
 * in one canonical form, so the same episode reads the same wherever it appears: "הפיג'מות עונה 4 פרק 83" for Hebrew
 * titles and "Show S4E83" otherwise. A title with none of those keeps its text.
 */
fun formatRecordingTitle(rawTitle: String, description: String?, isHebrew: Boolean = containsHebrew(rawTitle)): String {
    if (isOnlyEpisodeMarkers(rawTitle)) return rawTitle
    val parsed = RecordingTitleParser.parse(rawTitle, description)
    val show = parsed.baseShowTitle
    val season = parsed.seasonNumber
    val episode = parsed.episodeNumber
    val name = parsed.episodeSubtitle
    val formatted = if (isHebrew) {
        when {
            season > 0 && episode > 0 -> "$show עונה $season פרק $episode"
            season == 0 && episode > 0 -> "$show פרק $episode"
            season > 0 && episode == 0 && name.isNotBlank() -> "$show עונה $season - $name"
            season > 0 && episode == 0 -> "$show עונה $season"
            season == 0 && episode == 0 && name.isNotBlank() -> "$show - $name"
            else -> null
        }
    } else {
        when {
            season > 0 && episode > 0 -> "$show S${season}E$episode"
            season == 0 && episode > 0 -> "$show E$episode"
            season > 0 && episode == 0 && name.isNotBlank() -> "$show S$season - $name"
            season > 0 && episode == 0 -> "$show S$season"
            season == 0 && episode == 0 && name.isNotBlank() -> "$show - $name"
            else -> null
        }
    }
    return if (formatted == null || show.isBlank()) rawTitle else formatted
}

/** A title made of episode markers alone ("פרק 12", "S01E02") names no show, so it keeps its text. */
private fun isOnlyEpisodeMarkers(rawTitle: String): Boolean {
    val alone = RecordingTitleParser.parse(rawTitle)
    return alone.baseShowTitle == RecordingTitleParser.clean(rawTitle) && (alone.seasonNumber > 0 || alone.episodeNumber > 0)
}

private fun containsHebrew(text: String): Boolean = text.any { it in '\u0590'..'\u05FF' }
