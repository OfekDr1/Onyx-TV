package com.meridian.data.remote.arr

import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.domain.model.ActiveDownload

object ArrMapper {
    /** The TMDB id of the movie or series a queue entry belongs to. Null when Radarr or Sonarr does not name one. */
    fun tmdbIdOf(record: ArrQueueRecordDto): Int? = record.movie?.tmdbId ?: record.series?.tmdbId

    fun downloads(records: List<ArrQueueRecordDto>): List<ActiveDownload> = records.map { record ->
        ActiveDownload(
            size = record.size,
            sizeLeft = record.sizeLeft,
            timeLeft = record.timeLeft,
            estimatedCompletionMillis = SeerrMapper.millisOf(record.estimatedCompletionTime),
            sizeBytes = record.size?.toLong() ?: 0L,
            sizeLeftBytes = record.sizeLeft?.toLong() ?: 0L,
            status = record.status,
        )
    }
}
