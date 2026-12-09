package com.meridian.domain.logic

/**
 * A title split into the show's base name and what the title and description say about the episode. A zero season or
 * episode number means none is given; a blank [episodeSubtitle] means the episode has no name.
 */
data class ParsedRecordingTitle(
    val baseShowTitle: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeSubtitle: String,
)

/**
 * Reads a show's base name, season, episode number and episode name from a guide title and its description.
 *
 * The title is read from its end, one step at a time: an episode or season ending is removed ("פרק 12", "עונה 2 פרק 5",
 * "עונה 2", "S02E05", "S2", "Season 2 Episode 5", "Season 2", "E12", "Ep. 12"), and so is a last " - Name" that is not
 * an episode marker, which is the episode's name. A season number from 1 to 30 left at the end of the name ("הפיג'מות 4")
 * is the season too, unless the title already gave one; years such as 2026 never are. When the title gives no episode
 * number, a description that starts with "83. " gives it, and "83. Name: ..." gives the name as well.
 */
object RecordingTitleParser {
    private const val SEPARATOR = """[\s\-–—:|,•·]"""
    private const val MAX_STEPS = 5
    private const val MAX_NAME_LENGTH = 60

    private class Ending(val pattern: Regex, val hasSeason: Boolean, val hasEpisode: Boolean)

    private val endings = listOf(
        Ending(Regex("""(?:^|$SEPARATOR)\s*עונה\s*(\d{1,3})\s*[\-–—:,|]?\s*פרק\s*(\d{1,4})\s*$"""), hasSeason = true, hasEpisode = true),
        Ending(Regex("""(?:^|$SEPARATOR)\s*S(\d{1,3})\s*\.?\s*E(\d{1,4})\s*$""", RegexOption.IGNORE_CASE), hasSeason = true, hasEpisode = true),
        Ending(
            Regex("""(?:^|$SEPARATOR)\s*Season\s*(\d{1,3})\s*[\-,:]?\s*Episode\s*(\d{1,4})\s*$""", RegexOption.IGNORE_CASE),
            hasSeason = true,
            hasEpisode = true,
        ),
        Ending(Regex("""(?:^|$SEPARATOR)\s*פרק\s*(\d{1,4})\s*$"""), hasSeason = false, hasEpisode = true),
        Ending(Regex("""(?:^|$SEPARATOR)\s*(?:Episode|Ep\.?|E)\s*(\d{1,4})\s*$""", RegexOption.IGNORE_CASE), hasSeason = false, hasEpisode = true),
        Ending(Regex("""(?:^|$SEPARATOR)\s*עונה\s*(\d{1,3})\s*$"""), hasSeason = true, hasEpisode = false),
        Ending(Regex("""(?:^|$SEPARATOR)\s*Season\s*(\d{1,3})\s*$""", RegexOption.IGNORE_CASE), hasSeason = true, hasEpisode = false),
        Ending(Regex("""(?:^|$SEPARATOR)\s*S(\d{1,2})\s*$""", RegexOption.IGNORE_CASE), hasSeason = true, hasEpisode = false),
    )

    private val episodeNameSplit = Regex("""^(.*\S)\s[-–]\s(\S.*)$""")
    private val standaloneSeason = Regex("""\s0?(30|[12]\d|[1-9])$""")

    /** News and channel names. A number after one of them is a channel number, such as "חדשות 12", not a season. */
    private val channelNames = Regex("""(?:^|\s)(?:חדשות|כאן|ערוץ|news|channel|kan)$""", RegexOption.IGNORE_CASE)
    private val leadingEpisode = Regex("""^\s*(\d{1,3})\.\s+""")
    private val bareNumber = Regex("""\d{1,3}""")
    private val trailingSeparators = Regex("""[\s\-–—:|,•·]+$""")
    private val whitespace = Regex("""\s+""")

    fun parse(title: String, description: String? = null): ParsedRecordingTitle {
        val original = clean(title)
        var text = original.replace(trailingSeparators, "")
        var season = 0
        var episode = 0
        var episodeName = ""
        var nameChecked = false
        for (step in 0 until MAX_STEPS) {
            val found = endings.firstNotNullOfOrNull { candidate -> candidate.pattern.find(text)?.let { candidate to it } }
            if (found != null) {
                val (ending, match) = found
                val numbers = match.groupValues.drop(1).map { it.toInt() }
                var next = 0
                if (ending.hasSeason) {
                    if (season == 0) season = numbers[next]
                    next++
                }
                if (ending.hasEpisode && episode == 0) episode = numbers[next]
                text = text.substring(0, match.range.first).replace(trailingSeparators, "")
            } else if (nameChecked) {
                break
            } else {
                nameChecked = true
                val split = episodeNameSplit.find(text) ?: break
                if (isEpisodeMarker(split.groupValues[2])) break
                text = split.groupValues[1].replace(trailingSeparators, "")
                episodeName = split.groupValues[2]
            }
        }
        if (season == 0) {
            standaloneSeason.find(text)?.let { match ->
                val before = text.substring(0, match.range.first)
                if (!channelNames.containsMatchIn(before)) {
                    season = match.groupValues[1].toInt()
                    text = before
                }
            }
        }
        val show = clean(text.replace(trailingSeparators, ""))
        if (episode == 0 && description != null) {
            leadingEpisode.find(description)?.let { match ->
                episode = match.groupValues[1].toInt()
                if (episodeName.isEmpty()) episodeName = nameBeforeColon(description.substring(match.range.last + 1))
            }
        }
        return ParsedRecordingTitle(
            baseShowTitle = show.ifEmpty { original },
            seasonNumber = season,
            episodeNumber = episode,
            episodeSubtitle = episodeName,
        )
    }

    /** The key a show's airings and recordings are matched by: their base show name, cleaned and in lowercase. */
    fun showKey(title: String, description: String? = null): String = key(parse(title, description).baseShowTitle)

    /** The title with its whitespace collapsed to single spaces and its ends trimmed. */
    fun clean(text: String): String = text.replace(whitespace, " ").trim()

    /** The key two titles are compared by: the cleaned title, ignoring case. */
    fun key(text: String): String = clean(text).lowercase()

    /** Whether the text after a dash is an episode or season marker rather than an episode name. */
    private fun isEpisodeMarker(segment: String): Boolean =
        bareNumber.matches(segment) || endings.any { it.pattern.containsMatchIn(segment) }

    /** The text before a description's first colon, when it is short enough to be an episode name. */
    private fun nameBeforeColon(text: String): String {
        val name = clean(text.substringBefore(':', ""))
        return if (name.length in 1..MAX_NAME_LENGTH) name else ""
    }
}
