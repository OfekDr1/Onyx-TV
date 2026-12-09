package com.meridian.tv.ui.recordings

import com.meridian.domain.model.Recording
import com.meridian.domain.model.RecordingStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingsKeysTest {
    private val hour = 3_600_000L

    private fun recording(id: Long, title: String, status: RecordingStatus) = Recording(
        id = id,
        channelId = "a",
        channelName = "Channel A",
        channelLogoUrl = null,
        title = title,
        description = null,
        startMs = id * hour,
        endMs = id * hour + hour,
        status = status,
    )

    @Test
    fun showFoldersOfTheSameShowInDifferentSectionsHaveDistinctKeys() {
        val sections = recordingSections(
            listOf(
                recording(1, "News Show S01E01", RecordingStatus.COMPLETED),
                recording(2, "News Show S01E02", RecordingStatus.COMPLETED),
                recording(3, "News Show S01E01", RecordingStatus.FAILED),
                recording(4, "News Show S01E02", RecordingStatus.FAILED),
            ),
        )

        val keys = sections.flatMap { (_, entries) -> entries.map { it.key } }

        assertEquals(listOf("folder:COMPLETED:news show", "folder:FAILED:news show"), keys)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun aLoneRecordingKeepsItsOwnKeyPerSection() {
        val sections = recordingSections(
            listOf(
                recording(7, "News Show S01E01", RecordingStatus.SCHEDULED),
                recording(8, "Other Show", RecordingStatus.SCHEDULED),
                recording(9, "News Show S01E01", RecordingStatus.FAILED),
            ),
        )

        val keys = sections.flatMap { (_, entries) -> entries.map { it.key } }

        assertEquals(listOf("rec:SCHEDULED:7", "rec:SCHEDULED:8", "rec:FAILED:9"), keys)
    }
}
