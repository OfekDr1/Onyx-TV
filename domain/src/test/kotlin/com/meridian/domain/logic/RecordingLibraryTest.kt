package com.meridian.domain.logic

import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingLibraryTest {
    private fun recording(id: Long, title: String, startMs: Long) = Recording(
        id = id,
        channelId = "c1",
        channelName = "Channel",
        channelLogoUrl = null,
        title = title,
        description = null,
        startMs = startMs,
        endMs = startMs + 1_000,
        status = RecordingStatus.COMPLETED,
    )

    @Test
    fun recordingsOfOneShowFormAFolderInBroadcastOrder() {
        val groups = RecordingLibrary.groupByShow(
            listOf(
                recording(1, "Show S01E10", 500),
                recording(2, "Show - פרק 2", 100),
                recording(3, "Show S01E02", 300),
                recording(4, "Other", 400),
                recording(5, "Show S01E02", 200),
            ),
        )

        val show = groups.first { it.key == "show" }
        assertEquals(listOf(2L, 5L, 3L, 1L), show.episodes.map { it.recording.id })
        assertEquals(listOf(0 to 2, 1 to 2, 1 to 2, 1 to 10), show.episodes.map { it.seasonNumber to it.episodeNumber })
        assertEquals(1L, show.episodes.last().recording.id)
        assertEquals("Show", show.title)
    }

    @Test
    fun theLatestRecordingIsTheOneStartedLast() {
        val show = RecordingLibrary.groupByShow(
            listOf(recording(1, "Show S01E01", 100), recording(2, "Show S01E02", 900)),
        ).single()

        assertEquals(2L, show.latest.id)
        assertEquals(900L, show.latest.startMs)
    }
}
