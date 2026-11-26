package com.meridian.domain.logic

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.TitleRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DiscoverRulesTest {
    private fun item(id: Int, status: MediaRequestStatus = MediaRequestStatus.NONE, type: DiscoverMediaType = DiscoverMediaType.MOVIE) =
        DiscoverItem(mediaType = type, tmdbId = id, title = "T$id", status = status)

    @Test
    fun seerrStatusCodesMapToRequestStates() {
        assertEquals(MediaRequestStatus.AVAILABLE, DiscoverRules.statusFromSeerr(5))
        assertEquals(MediaRequestStatus.PARTIALLY_AVAILABLE, DiscoverRules.statusFromSeerr(4))
        assertEquals(MediaRequestStatus.REQUESTED, DiscoverRules.statusFromSeerr(2))
        assertEquals(MediaRequestStatus.REQUESTED, DiscoverRules.statusFromSeerr(3))
        assertEquals(MediaRequestStatus.NONE, DiscoverRules.statusFromSeerr(1))
        assertEquals(MediaRequestStatus.NONE, DiscoverRules.statusFromSeerr(null))
    }

    @Test
    fun onlyNotRequestedAndPartialSeasonsCanBeRequested() {
        assertEquals(true, DiscoverRules.isSeasonRequestable(MediaRequestStatus.NONE))
        assertEquals(true, DiscoverRules.isSeasonRequestable(MediaRequestStatus.PARTIALLY_AVAILABLE))
        assertEquals(false, DiscoverRules.isSeasonRequestable(MediaRequestStatus.AVAILABLE))
        assertEquals(false, DiscoverRules.isSeasonRequestable(MediaRequestStatus.REQUESTED))
    }

    @Test
    fun warningAppearsOnlyAboveTwoSeasons() {
        assertEquals(false, DiscoverRules.needsMultiSeasonWarning(2))
        assertEquals(true, DiscoverRules.needsMultiSeasonWarning(3))
    }

    @Test
    fun downloadProgressIsTheShareThatArrived() {
        assertEquals(0.25f, DiscoverRules.downloadProgress(totalBytes = 400.0, bytesLeft = 300.0))
        assertEquals(1f, DiscoverRules.downloadProgress(totalBytes = 400.0, bytesLeft = 0.0))
        assertNull(DiscoverRules.downloadProgress(totalBytes = 0.0, bytesLeft = 0.0))
    }

    @Test
    fun remainingTimeNeverGoesNegative() {
        assertEquals(600L, DiscoverRules.remainingMillis(estimatedCompletionMillis = 1_600L, nowMillis = 1_000L))
        assertEquals(0L, DiscoverRules.remainingMillis(estimatedCompletionMillis = 500L, nowMillis = 1_000L))
        assertNull(DiscoverRules.remainingMillis(estimatedCompletionMillis = null, nowMillis = 1_000L))
    }

    @Test
    fun requestMediaStatusMapsToDownloadStates() {
        assertEquals(RequestProgress.AVAILABLE, DiscoverRules.requestProgressFromSeerr(5))
        assertEquals(RequestProgress.DOWNLOADING, DiscoverRules.requestProgressFromSeerr(3))
        assertEquals(RequestProgress.PENDING, DiscoverRules.requestProgressFromSeerr(2))
        assertEquals(RequestProgress.PENDING, DiscoverRules.requestProgressFromSeerr(null))
    }

    @Test
    fun recommendationsInterleaveSeedsAndDropWatchedAndAvailable() {
        val first = listOf(item(1), item(2, MediaRequestStatus.AVAILABLE), item(3))
        val second = listOf(item(4), item(1), item(5))
        val watched = listOf(TitleRef(DiscoverMediaType.MOVIE, 3))

        val merged = DiscoverRules.recommendedFor(listOf(first, second), watched, limit = 10)

        assertEquals(listOf(1, 4, 5), merged.map { it.tmdbId })
    }

    @Test
    fun recommendationsStopAtTheLimit() {
        val lists = listOf(listOf(item(1), item(2)), listOf(item(3), item(4)))
        val merged = DiscoverRules.recommendedFor(lists, emptyList(), limit = 3)
        assertEquals(listOf(1, 3, 2), merged.map { it.tmdbId })
    }

    @Test
    fun sameIdInAMovieAndAShowAreDifferentTitles() {
        val lists = listOf(listOf(item(7, type = DiscoverMediaType.MOVIE), item(7, type = DiscoverMediaType.TV)))
        assertEquals(2, DiscoverRules.recommendedFor(lists, emptyList(), limit = 10).size)
    }
}
