package com.meridian.domain.logic

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.TitleRef
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoverRulesTest {
    private fun item(id: Int, status: MediaRequestStatus = MediaRequestStatus.NONE, type: DiscoverMediaType = DiscoverMediaType.MOVIE) =
        DiscoverItem(mediaType = type, tmdbId = id, title = "T$id", status = status)

    private val today = LocalDate.of(2026, 11, 27)

    @Test
    fun downloadCompletionIsAnActiveDownloadBecomingAvailable() {
        assertTrue(DiscoverRules.downloadCompleted(RequestProgress.PENDING, RequestProgress.AVAILABLE))
        assertTrue(DiscoverRules.downloadCompleted(RequestProgress.SEARCHING, RequestProgress.AVAILABLE))
        assertTrue(DiscoverRules.downloadCompleted(RequestProgress.DOWNLOADING, RequestProgress.AVAILABLE))
        assertFalse(DiscoverRules.downloadCompleted(RequestProgress.AVAILABLE, RequestProgress.AVAILABLE))
        assertFalse(DiscoverRules.downloadCompleted(null, RequestProgress.AVAILABLE))
        assertFalse(DiscoverRules.downloadCompleted(RequestProgress.DOWNLOADING, RequestProgress.DOWNLOADING))
    }

    @Test
    fun syncLibraryShowsOnlyForRequestedDownloadingOrAvailableTitles() {
        assertFalse(DiscoverRules.canSyncLibrary(MediaRequestStatus.NONE, emptyList(), null))
        assertTrue(DiscoverRules.canSyncLibrary(MediaRequestStatus.REQUESTED, emptyList(), null))
        assertTrue(DiscoverRules.canSyncLibrary(MediaRequestStatus.NONE, listOf(7), null))
        assertTrue(DiscoverRules.canSyncLibrary(MediaRequestStatus.NONE, emptyList(), RequestProgress.DOWNLOADING))
        assertTrue(DiscoverRules.canSyncLibrary(MediaRequestStatus.AVAILABLE, emptyList(), null))
    }

    @Test
    fun upcomingMovieGetsUpcomingNotice() {
        assertEquals(
            DiscoverRules.ReleaseNotice.UPCOMING,
            DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "2026-12-01", watchable = false, today = today),
        )
    }

    @Test
    fun movieReleasedWithinSeventyFiveDaysGetsRecentNotice() {
        assertEquals(
            DiscoverRules.ReleaseNotice.RECENT_THEATRICAL,
            DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "2026-11-27", watchable = false, today = today),
        )
        assertEquals(
            DiscoverRules.ReleaseNotice.RECENT_THEATRICAL,
            DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "2026-09-13", watchable = false, today = today),
        )
    }

    @Test
    fun olderOrAvailableOrUnparseableReleasesGetNoNotice() {
        assertNull(DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "2026-09-12", watchable = false, today = today))
        assertNull(DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "2026-12-01", watchable = true, today = today))
        assertNull(DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, "soon", watchable = false, today = today))
        assertNull(DiscoverRules.releaseNotice(DiscoverMediaType.MOVIE, null, watchable = false, today = today))
    }

    @Test
    fun noticesAreForMoviesOnly() {
        assertNull(DiscoverRules.releaseNotice(DiscoverMediaType.TV, "2026-12-01", watchable = false, today = today))
    }

    @Test
    fun availabilityCountsSeerrJellyfinAndArrFiles() {
        assertTrue(DiscoverRules.isAvailable(mediaStatus = 5, jellyfinItemId = null, arrHasFiles = false))
        assertTrue(DiscoverRules.isAvailable(mediaStatus = 3, jellyfinItemId = "abc", arrHasFiles = false))
        assertTrue(DiscoverRules.isAvailable(mediaStatus = 3, jellyfinItemId = null, arrHasFiles = true))
        assertFalse(DiscoverRules.isAvailable(mediaStatus = 3, jellyfinItemId = null, arrHasFiles = false))
    }

    @Test
    fun watchableWhenAvailableOrInJellyfin() {
        assertTrue(DiscoverRules.isWatchable(RequestProgress.AVAILABLE, null))
        assertTrue(DiscoverRules.isWatchable(RequestProgress.SEARCHING, "abc"))
        assertFalse(DiscoverRules.isWatchable(RequestProgress.SEARCHING, null))
    }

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
    fun pendingRequestsNeedApprovalAndOnlyOpenRequestsCanBeCancelled() {
        assertEquals(true, DiscoverRules.needsApproval(1))
        assertEquals(false, DiscoverRules.needsApproval(2))
        assertEquals(true, DiscoverRules.isActiveRequest(1))
        assertEquals(true, DiscoverRules.isActiveRequest(2))
        assertEquals(false, DiscoverRules.isActiveRequest(3))
        assertEquals(false, DiscoverRules.isActiveRequest(null))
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
    fun timeLeftReadsHoursMinutesSecondsWithOptionalDays() {
        assertEquals(14L * 60_000L + 5_000L, DiscoverRules.timeLeftMillis("00:14:05"))
        assertEquals(86_400_000L + 2 * 3_600_000L + 3 * 60_000L + 4_000L, DiscoverRules.timeLeftMillis("1.02:03:04"))
        assertEquals(60_000L, DiscoverRules.timeLeftMillis("00:01:00.5000000"))
        assertNull(DiscoverRules.timeLeftMillis("soon"))
        assertNull(DiscoverRules.timeLeftMillis(null))
    }

    @Test
    fun remainingTimePrefersTheEstimateAndFallsBackToTimeLeft() {
        assertEquals(600L, DiscoverRules.downloadRemainingMillis(1_600L, "00:30:00", nowMillis = 1_000L))
        assertEquals(120_000L, DiscoverRules.downloadRemainingMillis(null, "00:02:00", nowMillis = 1_000L))
        assertNull(DiscoverRules.downloadRemainingMillis(null, null, nowMillis = 1_000L))
    }

    @Test
    fun hebrewLocalesGetHebrewSeerrContent() {
        assertEquals("he", DiscoverRules.seerrLanguage("he"))
        assertEquals("he", DiscoverRules.seerrLanguage("iw"))
        assertEquals("en", DiscoverRules.seerrLanguage("en"))
        assertEquals("en", DiscoverRules.seerrLanguage(null))
    }

    @Test
    fun onlyHebrewOriginalsAreExcluded() {
        assertTrue(DiscoverRules.isHebrewOriginal("he"))
        assertTrue(DiscoverRules.isHebrewOriginal("IW"))
        assertFalse(DiscoverRules.isHebrewOriginal("en"))
        assertFalse(DiscoverRules.isHebrewOriginal(null))
    }

    @Test
    fun requestMediaStatusMapsToDownloadStates() {
        assertEquals(RequestProgress.AVAILABLE, DiscoverRules.requestProgressFromSeerr(5))
        assertEquals(RequestProgress.DOWNLOADING, DiscoverRules.requestProgressFromSeerr(3, hasDownloads = true))
        assertEquals(RequestProgress.DOWNLOADING, DiscoverRules.requestProgressFromSeerr(2, hasDownloads = true))
        assertEquals(RequestProgress.SEARCHING, DiscoverRules.requestProgressFromSeerr(3))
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

    @Test
    fun itemProgressFollowsSeerrsStatusAndDownloads() {
        assertEquals(RequestProgress.PENDING, DiscoverRules.itemRequestProgress(2, hasDownloads = false))
        assertEquals(RequestProgress.SEARCHING, DiscoverRules.itemRequestProgress(3, hasDownloads = false))
        assertEquals(RequestProgress.DOWNLOADING, DiscoverRules.itemRequestProgress(3, hasDownloads = true))
        assertEquals(RequestProgress.AVAILABLE, DiscoverRules.itemRequestProgress(5, hasDownloads = true))
        assertNull(DiscoverRules.itemRequestProgress(4, hasDownloads = false))
        assertNull(DiscoverRules.itemRequestProgress(null, hasDownloads = false))
    }

    @Test
    fun onlyQueuedSearchingAndDownloadingTitlesAreInProgress() {
        assertTrue(DiscoverRules.isInProgress(RequestProgress.PENDING))
        assertTrue(DiscoverRules.isInProgress(RequestProgress.SEARCHING))
        assertTrue(DiscoverRules.isInProgress(RequestProgress.DOWNLOADING))
        assertFalse(DiscoverRules.isInProgress(RequestProgress.AVAILABLE))
        assertFalse(DiscoverRules.isInProgress(null))
    }

    @Test
    fun liveQueueIsAskedOnlyWhenSeerrListsNoDownloadForAnActiveTitle() {
        assertTrue(DiscoverRules.needsLiveQueue(hasSeerrDownloads = false, hasActiveRequest = false, mediaStatus = 3))
        assertTrue(DiscoverRules.needsLiveQueue(hasSeerrDownloads = false, hasActiveRequest = true, mediaStatus = 4))
        assertFalse(DiscoverRules.needsLiveQueue(hasSeerrDownloads = true, hasActiveRequest = true, mediaStatus = 3))
        assertFalse(DiscoverRules.needsLiveQueue(hasSeerrDownloads = false, hasActiveRequest = false, mediaStatus = 5))
    }

    @Test
    fun qualityProfilesAreTieredByName() {
        fun tier(name: String, id: Int = 1, active: Int? = null) =
            DiscoverRules.qualityTier(SeerrQualityProfile(id, name), active)

        assertEquals(DiscoverRules.QualityTier.HIGH, tier("Ultra-HD 4K"))
        assertEquals(DiscoverRules.QualityTier.HIGH, tier("Remux"))
        assertEquals(DiscoverRules.QualityTier.MEDIUM, tier("HD-1080p"))
        assertEquals(DiscoverRules.QualityTier.MEDIUM, tier("Standard"))
        assertEquals(DiscoverRules.QualityTier.LOW, tier("SD - 480p"))
        assertEquals(DiscoverRules.QualityTier.LOW, tier("Fast 720"))
        assertEquals(DiscoverRules.QualityTier.CUSTOM, tier("My Anime"))
        assertEquals(DiscoverRules.QualityTier.MEDIUM, tier("My Anime", id = 7, active = 7))
        assertEquals(DiscoverRules.QualityTier.LOW, tier("Low", id = 7, active = 7))
    }

    @Test
    fun recommendedProfilePrefersActiveMediumProfile() {
        val profiles = listOf(
            SeerrQualityProfile(1, "Remux"),
            SeerrQualityProfile(2, "HD-1080p"),
            SeerrQualityProfile(3, "Standard"),
        )

        assertEquals(3, DiscoverRules.recommendedProfileId(profiles, activeProfileId = 3))
        assertEquals(2, DiscoverRules.recommendedProfileId(profiles, activeProfileId = 1))
        assertEquals(2, DiscoverRules.recommendedProfileId(profiles, activeProfileId = null))
        assertEquals(1, DiscoverRules.recommendedProfileId(listOf(SeerrQualityProfile(1, "Remux")), activeProfileId = 1))
        assertNull(DiscoverRules.recommendedProfileId(emptyList(), activeProfileId = null))
    }
}
