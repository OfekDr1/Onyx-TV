package com.meridian.domain.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingTitleParserTest {
    private fun parsed(show: String, season: Int, episode: Int) = ParsedRecordingTitle(show, season, episode)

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
}
