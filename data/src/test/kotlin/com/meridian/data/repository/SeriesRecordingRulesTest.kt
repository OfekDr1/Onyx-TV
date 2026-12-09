package com.meridian.data.repository

import com.meridian.data.db.SeriesRecordingRuleEntity
import kotlin.test.assertEquals
import org.junit.Test

class SeriesRecordingRulesTest {
    private fun rule(id: Long, displayTitle: String) = SeriesRecordingRuleEntity(
        id = id,
        normalizedShowTitle = displayTitle.lowercase(),
        displayTitle = displayTitle,
        channelId = null,
        createdAtMs = id,
    )

    @Test
    fun aRuleSavedWithASeasonInItsNameReadsUnderTheShow() {
        val read = rule(1, "הפיג'מות 4").toDomain()

        assertEquals("הפיג'מות", read.normalizedShowTitle)
        assertEquals("הפיג'מות", read.displayTitle)
    }

    @Test
    fun aLegacyRuleWithAnEpisodeNameReadsUnderTheShow() {
        val read = rule(1, "מפלצות קטנות 1 - טלוויזיה").toDomain()

        assertEquals("מפלצות קטנות", read.normalizedShowTitle)
        assertEquals("מפלצות קטנות", read.displayTitle)
    }

    @Test
    fun aRuleWithoutASeasonOrEpisodeKeepsItsName() {
        val read = rule(1, "News Show").toDomain()

        assertEquals("news show", read.normalizedShowTitle)
        assertEquals("News Show", read.displayTitle)
    }

    @Test
    fun aRuleNamedWithADashKeepsItsNameWhenItCarriesNoSeason() {
        val read = rule(1, "Dr. House - Love").toDomain()

        assertEquals("dr. house - love", read.normalizedShowTitle)
        assertEquals("Dr. House - Love", read.displayTitle)
    }

    @Test
    fun seasonRulesOfOneShowCollapseToTheEarliestSaved() {
        val rules = listOf(rule(1, "הפיג'מות 4"), rule(2, "News Show"), rule(3, "הפיג'מות 5")).toSeriesRules()

        assertEquals(listOf(1L, 2L), rules.map { it.id })
        assertEquals(listOf("הפיג'מות", "news show"), rules.map { it.normalizedShowTitle })
    }
}
