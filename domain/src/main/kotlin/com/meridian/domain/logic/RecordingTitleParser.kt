package com.meridian.domain.logic

/** A title split into the show's name and the episode's place in its series. Zero means the title does not give it. */
data class ParsedRecordingTitle(
    val normalizedShowTitle: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
)

/**
 * Reads the show's name and the episode number from a guide or recording title. Recognised endings, removed with the
 * separators in front of them: " - פרק 12", "פרק 12", "עונה 2 פרק 5", "S02E05", "Season 2 Episode 5", "E12" and
 * "Ep. 12". Separators left behind at the end are removed too.
 */
object RecordingTitleParser {
    private const val SEPARATOR = """[\s\-–—:|,•·]"""
    private const val MAX_ENDINGS = 3

    private class Ending(val pattern: Regex, val hasSeason: Boolean)

    private val endings = listOf(
        Ending(Regex("""(?:^|$SEPARATOR)\s*עונה\s*(\d{1,3})\s*[\-–—:,|]?\s*פרק\s*(\d{1,4})\s*$"""), hasSeason = true),
        Ending(Regex("""(?:^|$SEPARATOR)\s*S(\d{1,3})\s*\.?\s*E(\d{1,4})\s*$""", RegexOption.IGNORE_CASE), hasSeason = true),
        Ending(
            Regex("""(?:^|$SEPARATOR)\s*Season\s*(\d{1,3})\s*[\-,:]?\s*Episode\s*(\d{1,4})\s*$""", RegexOption.IGNORE_CASE),
            hasSeason = true,
        ),
        Ending(Regex("""(?:^|$SEPARATOR)\s*פרק\s*(\d{1,4})\s*$"""), hasSeason = false),
        Ending(Regex("""(?:^|$SEPARATOR)\s*(?:Episode|Ep\.?|E)\s*(\d{1,4})\s*$""", RegexOption.IGNORE_CASE), hasSeason = false),
    )

    private val trailingSeparators = Regex("""[\s\-–—:|,•·]+$""")
    private val whitespace = Regex("""\s+""")

    fun parse(title: String): ParsedRecordingTitle {
        val original = clean(title)
        var text = original
        var season = 0
        var episode = 0
        for (round in 0 until MAX_ENDINGS) {
            text = text.replace(trailingSeparators, "")
            val (ending, match) = endings.firstNotNullOfOrNull { candidate ->
                candidate.pattern.find(text)?.let { candidate to it }
            } ?: break
            val numbers = match.groupValues.drop(1)
            if (ending.hasSeason) {
                if (season == 0) season = numbers[0].toInt()
                if (episode == 0) episode = numbers[1].toInt()
            } else if (episode == 0) {
                episode = numbers[0].toInt()
            }
            text = text.substring(0, match.range.first)
        }
        val show = clean(text.replace(trailingSeparators, ""))
        return ParsedRecordingTitle(
            normalizedShowTitle = show.ifEmpty { original },
            seasonNumber = season,
            episodeNumber = episode,
        )
    }

    /** The title with its whitespace collapsed to single spaces and its ends trimmed. */
    fun clean(text: String): String = text.replace(whitespace, " ").trim()

    /** The key two titles are compared by: the cleaned title, ignoring case. */
    fun key(text: String): String = clean(text).lowercase()
}
