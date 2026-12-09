package com.meridian.domain.logic

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingTitleFormatterTest {
    private val description = "83. ווקמן מהגיהנום: ..."

    @Test
    fun aSeasonInTheNameAndAnEpisodeInTheDescriptionFormatToTheCanonicalTitle() {
        assertEquals("הפיג'מות עונה 4 פרק 83", formatRecordingTitle("הפיג'מות 4", description))
    }

    @Test
    fun aFormattedTitleFormatsToItself() {
        val once = formatRecordingTitle("הפיג'מות 4", description)

        assertEquals(once, formatRecordingTitle(once, description))
    }

    @Test
    fun aSeasonWithAnEpisodeNameFormatsWithTheNameAfterADash() {
        assertEquals("מפלצות קטנות עונה 1 - טלוויזיה", formatRecordingTitle("מפלצות קטנות 1 - טלוויזיה", null))
    }

    @Test
    fun hebrewTitlesKeepEachKindOfEpisodeDetail() {
        assertEquals("חדשות הערב פרק 12", formatRecordingTitle("חדשות הערב - פרק 12", null))
        assertEquals("חדשות הערב עונה 2", formatRecordingTitle("חדשות הערב עונה 2", null))
        assertEquals("הפיג'מות עונה 4 - ווקמן", formatRecordingTitle("הפיג'מות 4 - ווקמן", null))
        assertEquals("מפלצות קטנות - טלוויזיה", formatRecordingTitle("מפלצות קטנות - טלוויזיה", null))
    }

    @Test
    fun englishTitlesUseTheSeasonAndEpisodeCodes() {
        assertEquals("Show Name S2E5", formatRecordingTitle("Show Name S02E05", null))
        assertEquals("Show Name E12", formatRecordingTitle("Show Name Ep. 12", null))
        assertEquals("Show Name S2", formatRecordingTitle("Show Name Season 2", null))
        assertEquals("Show Name - Pilot", formatRecordingTitle("Show Name - Pilot", null))
        assertEquals("Dr. House E1", formatRecordingTitle("Dr. House", "1. Pilot: the first case"))
    }

    @Test
    fun titlesWithoutEpisodeDetailsKeepTheirText() {
        assertEquals("Evening News", formatRecordingTitle("Evening News", "Headlines"))
        assertEquals("פרק 12", formatRecordingTitle("פרק 12", null))
        assertEquals("S01E02", formatRecordingTitle("S01E02", null))
        assertEquals("עונה 4", formatRecordingTitle("עונה 4", null))
        assertEquals("  ", formatRecordingTitle("  ", null))
    }

    @Test
    fun aNewsChannelTitleKeepsItsNumber() {
        assertEquals("חדשות 12", formatRecordingTitle("חדשות 12", null))
        assertEquals("חדשות 12 - מהדורה", formatRecordingTitle("חדשות 12 - מהדורה", null))
    }

    @Test
    fun theLanguageFollowsTheTitleUnlessTheCallerChoosesOtherwise() {
        assertEquals("Show עונה 4 פרק 83", formatRecordingTitle("Show 4", description, isHebrew = true))
        assertEquals("הפיג'מות S4E83", formatRecordingTitle("הפיג'מות 4", description, isHebrew = false))
    }
}
