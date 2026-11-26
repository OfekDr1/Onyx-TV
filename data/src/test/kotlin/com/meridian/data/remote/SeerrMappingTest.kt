package com.meridian.data.remote

import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrPageDto
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class SeerrMappingTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val search = """
        {"page":1,"totalPages":3,"results":[
          {"id":603,"mediaType":"movie","title":"The Matrix","releaseDate":"1999-03-30",
           "posterPath":"/p.jpg","backdropPath":"/b.jpg","voteAverage":8.2,"genreIds":[28,878],
           "mediaInfo":{"status":5}},
          {"id":1399,"mediaType":"tv","name":"Game of Thrones","firstAirDate":"2011-04-17",
           "mediaInfo":{"status":4}},
          {"id":287,"mediaType":"person","name":"Brad Pitt"},
          {"id":12,"mediaType":"movie","title":"Requested","mediaInfo":{"status":3}},
          {"id":13,"mediaType":"movie","title":"Plain"}
        ]}
    """.trimIndent()

    @Test
    fun mapsArtworkYearAndStatusFromSeerrResults() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        val matrix = page.items.first()

        assertEquals("The Matrix", matrix.title)
        assertEquals(1999, matrix.year)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", matrix.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", matrix.backdropUrl)
        assertEquals(MediaRequestStatus.AVAILABLE, matrix.status)
        assertEquals(listOf(28, 878), matrix.genreIds)
        assertEquals(3, page.totalPages)
    }

    @Test
    fun partlyAvailableShowsAreRecognised() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        val show = page.items[1]
        assertEquals(DiscoverMediaType.TV, show.mediaType)
        assertEquals("Game of Thrones", show.title)
        assertEquals(2011, show.year)
        assertEquals(MediaRequestStatus.PARTIALLY_AVAILABLE, show.status)
    }

    @Test
    fun peopleAreLeftOutOfResults() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        assertEquals(listOf(603, 1399, 12, 13), page.items.map { it.tmdbId })
    }

    @Test
    fun requestedAndUnrequestedTitlesHaveNoArtworkOrStatusOfAvailable() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        assertEquals(MediaRequestStatus.REQUESTED, page.items[2].status)
        assertEquals(MediaRequestStatus.NONE, page.items[3].status)
        assertNull(page.items[3].posterUrl)
        assertNull(page.items[3].rating)
    }
}
