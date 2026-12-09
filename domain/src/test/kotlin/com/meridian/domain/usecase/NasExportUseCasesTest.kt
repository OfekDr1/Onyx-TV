package com.meridian.domain.usecase

import com.meridian.domain.model.ExportResult
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.NasFailure
import com.meridian.domain.model.NasOutcome
import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class NasExportUseCasesTest {
    private val startMs = 1_795_000_000_000L
    private val episodePath = "TV Shows/News Show/Season 01/News Show - S01E02.ts"
    private val recordings = FakeRecordingRepository()
    private val jellyfin = FakeJellyfinRepository()
    private val nas = FakeNasExportRepository(
        NasExportSettings(enabled = true, host = "nas.local", share = "media", baseFolder = "TV Shows"),
    )
    private val export = ExportRecordingUseCase(recordings, nas, jellyfin)

    private fun completed(status: RecordingStatus = RecordingStatus.COMPLETED) = Recording(
        id = 1,
        channelId = "1:x:10",
        channelName = "News",
        channelLogoUrl = null,
        title = "News Show S01E02",
        description = null,
        startMs = startMs,
        endMs = startMs + 60_000L,
        status = status,
        filePath = "/storage/news.ts",
        sizeBytes = 900_000,
    )

    @Test
    fun nothingIsSentWhileExportIsOff() = runTest {
        nas.settings = nas.settings.copy(enabled = false)
        recordings.put(completed())

        assertEquals(ExportResult.Skipped, export(1))
        assertTrue(nas.uploads.isEmpty())
    }

    @Test
    fun aCompletedRecordingIsUploadedAndKeptOnTheDevice() = runTest {
        recordings.put(completed())

        assertEquals(ExportResult.Exported(episodePath), export(1))
        assertEquals(listOf("/storage/news.ts" to episodePath), nas.uploads)
        val stored = requireNotNull(recordings.rows[1L])
        assertEquals(episodePath, stored.exportedPath)
        assertEquals("/storage/news.ts", stored.filePath)
        assertEquals(1, jellyfin.libraryScans)
    }

    @Test
    fun theDeviceCopyIsRemovedWhenTheSettingAsksForIt() = runTest {
        nas.settings = nas.settings.copy(deleteLocalAfterUpload = true)
        recordings.put(completed())

        export(1)

        val stored = requireNotNull(recordings.rows[1L])
        assertEquals(episodePath, stored.exportedPath)
        assertNull(stored.filePath)
    }

    @Test
    fun aFailedUploadLeavesTheRecordingAloneAndSkipsTheScan() = runTest {
        nas.uploadResult = NasOutcome.Failed(NasFailure.UNREACHABLE)
        recordings.put(completed())

        assertEquals(ExportResult.Failed(NasFailure.UNREACHABLE), export(1))
        val stored = requireNotNull(recordings.rows[1L])
        assertNull(stored.exportedPath)
        assertEquals("/storage/news.ts", stored.filePath)
        assertEquals(0, jellyfin.libraryScans)
    }

    @Test
    fun aRecordingAlreadyExportedIsNotSentAgain() = runTest {
        recordings.put(completed().copy(exportedPath = episodePath))

        assertEquals(ExportResult.Skipped, export(1))
        assertTrue(nas.uploads.isEmpty())
    }

    @Test
    fun onlyFinishedRecordingsAreExported() = runTest {
        recordings.put(completed(RecordingStatus.RECORDING))

        assertEquals(ExportResult.Skipped, export(1))
        assertTrue(nas.uploads.isEmpty())
    }

    @Test
    fun queueingNeedsExportOnAndAServerNamed() = runTest {
        val scheduler = FakeRecordingExportScheduler()
        val queue = QueueRecordingExportUseCase(nas, scheduler)

        nas.settings = NasExportSettings(enabled = false, host = "nas.local", share = "media")
        queue(1)
        nas.settings = NasExportSettings(enabled = true, host = "", share = "media")
        queue(2)
        assertTrue(scheduler.queued.isEmpty())

        nas.settings = NasExportSettings(enabled = true, host = "nas.local", share = "media")
        queue(3)
        assertEquals(listOf(3L), scheduler.queued)
    }
}
