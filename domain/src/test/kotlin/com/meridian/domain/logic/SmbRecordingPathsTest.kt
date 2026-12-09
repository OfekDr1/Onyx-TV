package com.meridian.domain.logic

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class SmbRecordingPathsTest {
    private val jerusalem = ZoneId.of("Asia/Jerusalem")
    private val aired = Instant.parse("2026-12-09T18:05:00Z").toEpochMilli()

    private fun episode(show: String, season: Int, episode: Int, name: String = "") =
        ParsedRecordingTitle(show, season, episode, name)

    @Test
    fun forbiddenCharactersBecomeSpacesAndAreCollapsed() {
        assertEquals("a b c d e f g h i j", SmbRecordingPaths.sanitize("a\\b/c:d*e?f\"g<h>i|j"))
        assertEquals("News Late Edition", SmbRecordingPaths.sanitize("News: \"Late\" / Edition?"))
    }

    @Test
    fun leadingAndTrailingDotsAndSpacesAreDropped() {
        assertEquals("Show", SmbRecordingPaths.sanitize("  ..Show.. "))
        assertEquals("", SmbRecordingPaths.sanitize(" ... "))
    }

    @Test
    fun hebrewNamesAreKept() {
        assertEquals("מפלצות קטנות", SmbRecordingPaths.sanitize("מפלצות קטנות"))
    }

    @Test
    fun episodeWithSeasonAndNumberUsesTheSeasonFolderAndSxxEyy() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("News Show", 1, 2), aired, jerusalem)

        assertEquals("TV Shows/News Show/Season 01/News Show - S01E02.ts", path)
    }

    @Test
    fun seasonWithANameButNoNumberUsesTheSubtitleFormat() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("News Show", 2, 0, "The Dig"), aired, jerusalem)

        assertEquals("TV Shows/News Show/Season 02/News Show - S02 - The Dig.ts", path)
    }

    @Test
    fun movieUsesTheStampedStandaloneFormat() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("The Matrix", 0, 0), aired, jerusalem)

        assertEquals("TV Shows/The Matrix/The Matrix (2026-12-09_20-05).ts", path)
    }

    @Test
    fun seasonWithoutANumberOrNameFallsBackToTheStandaloneFormat() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("News Show", 3, 0), aired, jerusalem)

        assertEquals("TV Shows/News Show/News Show (2026-12-09_20-05).ts", path)
    }

    @Test
    fun episodeNumberWithoutSeasonFallsBackToTheStandaloneFormat() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("News Show", 0, 7, "Name"), aired, jerusalem)

        assertEquals("TV Shows/News Show/News Show (2026-12-09_20-05).ts", path)
    }

    @Test
    fun numbersPadToTwoDigitsAndKeepLongerOnesWhole() {
        val path = SmbRecordingPaths.remotePath("", episode("Long Run", 12, 105), aired, jerusalem)

        assertEquals("Long Run/Season 12/Long Run - S12E105.ts", path)
    }

    @Test
    fun blankBaseFolderPutsTheShowAtTheRoot() {
        val path = SmbRecordingPaths.remotePath("  ", episode("News Show", 1, 2), aired, jerusalem)

        assertEquals("News Show/Season 01/News Show - S01E02.ts", path)
    }

    @Test
    fun baseFolderMayNestWithEitherSeparatorAndDropsEmptyParts() {
        assertEquals(listOf("Media", "TV Shows"), SmbRecordingPaths.baseFolders("/Media\\\\TV Shows//"))
        assertEquals(listOf("Media", "TV Shows"), SmbRecordingPaths.baseFolders("Media/TV: Shows"))
    }

    @Test
    fun illegalCharactersInShowAndSubtitleAreSanitized() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("News: Night/Day", 1, 0, "Who?"), aired, jerusalem)

        assertEquals("TV Shows/News Night Day/Season 01/News Night Day - S01 - Who.ts", path)
    }

    @Test
    fun aShowWithNoUsableNameIsStoredAsRecording() {
        val path = SmbRecordingPaths.remotePath("TV Shows", episode("???", 0, 0), aired, jerusalem)

        assertEquals("TV Shows/Recording/Recording (2026-12-09_20-05).ts", path)
    }
}
