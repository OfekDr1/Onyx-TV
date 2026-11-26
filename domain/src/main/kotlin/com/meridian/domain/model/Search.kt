package com.meridian.domain.model

data class ProgramHit(val program: EpgProgram, val channel: Channel)

data class SearchResults(
    val query: String = "",
    val channels: List<Channel> = emptyList(),
    val programs: List<ProgramHit> = emptyList(),
    val movies: List<MediaItem> = emptyList(),
    val series: List<MediaItem> = emptyList(),
) {
    val isEmpty: Boolean
        get() = channels.isEmpty() && programs.isEmpty() && movies.isEmpty() && series.isEmpty()
}
