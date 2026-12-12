package com.meridian.data.sync

import com.meridian.data.repository.JellyfinRepositoryImpl
import com.meridian.data.repository.changesSinceParam
import org.junit.Test
import kotlin.test.assertEquals

class SyncPolicyTest {
    private val hour = 3_600_000L
    private val now = 10 * hour

    @Test
    fun aLibraryNeverSyncedNeedsTheWholeLibrary() {
        assertEquals(LibraryMode.FULL, SyncPolicy.libraryMode(0L, cachedItems = 40, nowMs = now))
    }

    @Test
    fun aLibrarySyncedBeforeOnlyNeedsItsChanges() {
        assertEquals(LibraryMode.CHANGES, SyncPolicy.libraryMode(5 * hour, cachedItems = 40, nowMs = now))
    }

    @Test
    fun anEmptyCacheNeedsTheWholeLibraryEvenWhenSyncedBefore() {
        assertEquals(LibraryMode.FULL, SyncPolicy.libraryMode(5 * hour, cachedItems = 0, nowMs = now))
    }

    @Test
    fun aSyncTimeAheadOfTheClockNeedsTheWholeLibrary() {
        assertEquals(LibraryMode.FULL, SyncPolicy.libraryMode(now + hour, cachedItems = 40, nowMs = now))
    }

    @Test
    fun theChangesPullStartsSixtySecondsBeforeTheLastSync() {
        // 1_700_000_000_000 ms is 2023-11-14T22:13:20Z.
        assertEquals("2023-11-14T22:12:20Z", changesSinceParam(1_700_000_000_000L))
    }

    @Test
    fun theChangesPullNeverStartsBeforeTheEpoch() {
        assertEquals("1970-01-01T00:00:00Z", changesSinceParam(1_000L))
    }

    @Test
    fun theEpisodePassAsksOnlyForSeriesIdsOfEpisodesSavedSinceTheLastSync() {
        val query = JellyfinRepositoryImpl.episodeSeriesQuery("u1", "2023-11-14T22:12:20Z")

        assertEquals("Episode", query["includeItemTypes"])
        assertEquals("2023-11-14T22:12:20Z", query["minDateLastSaved"])
        assertEquals("SeriesId,DateLastSaved", query["fields"])
    }

    @Test
    fun thePruningPassListsIdsOnlyForMoviesAndSeries() {
        val query = JellyfinRepositoryImpl.libraryIdsQuery("u1")

        assertEquals("Movie,Series", query["includeItemTypes"])
        assertEquals("true", query["recursive"])
        assertEquals(null, query["minDateLastSaved"])
        assertEquals(null, query["fields"])
    }
}
