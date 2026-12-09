package com.meridian.data.sync

import com.meridian.data.repository.changesSinceParam
import org.junit.Test
import kotlin.test.assertEquals

class SyncPolicyTest {
    private val hour = 3_600_000L

    @Test
    fun aLibraryNeverSyncedNeedsTheWholeLibrary() {
        assertEquals(LibraryMode.FULL, SyncPolicy.libraryMode(0L))
    }

    @Test
    fun aLibrarySyncedBeforeOnlyNeedsItsChanges() {
        assertEquals(LibraryMode.CHANGES, SyncPolicy.libraryMode(5 * hour))
    }

    @Test
    fun theChangesPullStartsTenMinutesBeforeTheLastSync() {
        // 1_700_000_000_000 ms is 2023-11-14T22:13:20Z.
        assertEquals("2023-11-14T22:03:20Z", changesSinceParam(1_700_000_000_000L))
    }

    @Test
    fun theChangesPullNeverStartsBeforeTheEpoch() {
        assertEquals("1970-01-01T00:00:00Z", changesSinceParam(1_000L))
    }
}
