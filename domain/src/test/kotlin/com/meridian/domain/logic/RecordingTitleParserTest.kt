package com.meridian.domain.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingTitleParserTest {
    private fun parsed(show: String, season: Int, episode: Int, name: String = "") = ParsedRecordingTitle(show, season, episode, name)

    @Test
    fun hebrewEpisodeEndingsAreStripped() {
        assertEquals(parsed("חדשות הערב", 0, 12), RecordingTitleParser.parse("חדשות הערב - פרק 12"))
        assertEquals(parsed("חדשות הערב", 0, 12), RecordingTitleParser.parse("חדשות הערב פרק 12"))
        assertEquals(parsed("חדשות הערב", 2, 5), RecordingTitleParser.parse("חדשות הערב עונה 2 פרק 5"))
    }

    @Test
    fun latinEpisodeEndingsAreStripped() {
        assertEquals(parsed("Show Name", 2, 5), RecordingTitleParser.parse("Show Name S02E05"))
        assertEquals(parsed("Show Name", 2, 5), RecordingTitleParser.parse("Show Name S2 E5"))
        assertEquals(parsed("Show Name", 0, 12), RecordingTitleParser.parse("Show Name E12"))
        assertEquals(parsed("Show Name", 0, 12), RecordingTitleParser.parse("Show Name Ep. 12"))
        assertEquals(parsed("Show Name", 0, 3), RecordingTitleParser.parse("Show Name - Episode 3"))
        assertEquals(parsed("Show Name", 2, 5), RecordingTitleParser.parse("Show Name - Season 2 Episode 5"))
    }

    @Test
    fun numbersInTheNameStay() {
        assertEquals(parsed("2 Broke Girls", 1, 5), RecordingTitleParser.parse("2 Broke Girls S01E05"))
    }

    @Test
    fun trailingSeparatorsAreRemoved() {
        assertEquals(parsed("Show Name", 0, 0), RecordingTitleParser.parse("Show Name -"))
        assertEquals(parsed("Show Name", 1, 2), RecordingTitleParser.parse("Show Name - S01E02 -"))
        assertEquals(parsed("Show Name", 0, 0), RecordingTitleParser.parse("  Show   Name  "))
    }

    @Test
    fun titlesWithoutEpisodeNumbersKeepTheirName() {
        assertEquals(parsed("חדשות הערב", 0, 0), RecordingTitleParser.parse("חדשות הערב"))
        assertEquals(parsed("Dr. House", 0, 0), RecordingTitleParser.parse("Dr. House"))
    }

    @Test
    fun aTitleThatIsOnlyAnEpisodeKeepsItsTextAsTheName() {
        assertEquals(parsed("פרק 12", 0, 12), RecordingTitleParser.parse("פרק 12"))
    }

    @Test
    fun keysIgnoreCaseAndSpacing() {
        assertEquals("show name", RecordingTitleParser.key("  Show   NAME "))
    }

    @Test
    fun aSeasonWithoutAnEpisodeIsRead() {
        assertEquals(parsed("חדשות הערב", 2, 0), RecordingTitleParser.parse("חדשות הערב עונה 2"))
        assertEquals(parsed("Show Name", 3, 0), RecordingTitleParser.parse("Show Name Season 3"))
        assertEquals(parsed("Show Name", 2, 0), RecordingTitleParser.parse("Show Name S2"))
    }

    @Test
    fun aStandaloneSeasonAtTheEndOfTheNameIsTheSeason() {
        assertEquals(parsed("הפיג'מות", 4, 0), RecordingTitleParser.parse("הפיג'מות 4"))
        assertEquals(parsed("מפלצות קטנות", 1, 0), RecordingTitleParser.parse("מפלצות קטנות 1"))
        assertEquals(parsed("מועדון לילה", 5, 0), RecordingTitleParser.parse("מועדון לילה 5"))
        assertEquals(parsed("Show", 30, 0), RecordingTitleParser.parse("Show 30"))
        assertEquals(parsed("Show 31", 0, 0), RecordingTitleParser.parse("Show 31"))
    }

    @Test
    fun yearsAreNeverSeasons() {
        assertEquals(parsed("Show 1984", 0, 0), RecordingTitleParser.parse("Show 1984"))
        assertEquals(parsed("Show 2026", 0, 0), RecordingTitleParser.parse("Show 2026"))
    }

    @Test
    fun anExplicitSeasonWinsOverAStandaloneNumber() {
        assertEquals(parsed("Show 7", 2, 0), RecordingTitleParser.parse("Show 7 Season 2"))
    }

    @Test
    fun aDashedEpisodeNameIsTheEpisodeName() {
        assertEquals(parsed("מפלצות קטנות", 1, 0, "טלוויזיה"), RecordingTitleParser.parse("מפלצות קטנות 1 - טלוויזיה"))
        assertEquals(parsed("Dr. House", 0, 0, "Love Hurts"), RecordingTitleParser.parse("Dr. House – Love Hurts"))
        assertEquals(parsed("Show", 1, 2, "Pilot"), RecordingTitleParser.parse("Show - Pilot - S01E02"))
    }

    @Test
    fun theEpisodeNumberComesFromTheDescriptionWhenTheTitleHasNone() {
        assertEquals(
            parsed("הפיג'מות", 4, 83, "ווקמן מהגיהנום"),
            RecordingTitleParser.parse("הפיג'מות 4", "83. ווקמן מהגיהנום: תיאור הפרק"),
        )
    }

    @Test
    fun theTitlesEpisodeNumberWinsOverTheDescription() {
        assertEquals(parsed("הפיג'מות", 4, 5), RecordingTitleParser.parse("הפיג'מות 4 פרק 5", "83. ווקמן מהגיהנום: תיאור הפרק"))
    }

    @Test
    fun aDescriptionGivesNoNameWithoutAColonOrWithALongOne() {
        assertEquals(parsed("הפיג'מות", 4, 83), RecordingTitleParser.parse("הפיג'מות 4", "83. ווקמן מהגיהנום בלי נקודתיים"))
        assertEquals(parsed("הפיג'מות", 4, 83), RecordingTitleParser.parse("הפיג'מות 4", "83. ${"א".repeat(61)}: תיאור"))
    }

    @Test
    fun aDescriptionNumberNeedsADotAndASpace() {
        assertEquals(parsed("Show", 0, 0), RecordingTitleParser.parse("Show", "1984. A year in review"))
        assertEquals(parsed("Show", 0, 0), RecordingTitleParser.parse("Show", "12.5 ratings"))
    }

    @Test
    fun showKeysIgnoreTheSeasonAndEpisodeDetails() {
        assertEquals("news show", RecordingTitleParser.showKey("News Show S01E02"))
        assertEquals("הפיג'מות", RecordingTitleParser.showKey("הפיג'מות עונה 5 פרק 1", "1. ..."))
    }

    @Test
    fun aChannelNumberAfterANewsOrChannelNameIsNotASeason() {
        assertEquals(parsed("חדשות 11", 0, 0), RecordingTitleParser.parse("חדשות 11"))
        assertEquals(parsed("חדשות 12", 0, 0), RecordingTitleParser.parse("חדשות 12"))
        assertEquals(parsed("חדשות 13", 0, 0), RecordingTitleParser.parse("חדשות 13"))
        assertEquals(parsed("חדשות 14", 0, 0), RecordingTitleParser.parse("חדשות 14"))
        assertEquals(parsed("כאן 11", 0, 0), RecordingTitleParser.parse("כאן 11"))
        assertEquals(parsed("ערוץ 14", 0, 0), RecordingTitleParser.parse("ערוץ 14"))
        assertEquals(parsed("News 12", 0, 0), RecordingTitleParser.parse("News 12"))
        assertEquals(parsed("חדשות 12", 0, 0, "מהדורה"), RecordingTitleParser.parse("חדשות 12 - מהדורה"))
    }

    @Test
    fun anExplicitSeasonStillCountsAfterAChannelNumber() {
        assertEquals(parsed("חדשות 12", 2, 0), RecordingTitleParser.parse("חדשות 12 עונה 2"))
    }
}
