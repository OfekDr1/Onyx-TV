package com.meridian.data.remote

import com.meridian.data.remote.jellyfin.BaseItemDto
import com.meridian.data.remote.jellyfin.JellyfinMapper
import com.meridian.data.remote.seerr.SeerrCombinedCreditsDto
import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrPersonDto
import com.meridian.domain.model.DiscoverMediaType
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class PersonAndTmdbMappingTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val details = json.decodeFromString(
        SeerrPersonDto.serializer(),
        """{"id":287,"name":"Brad Pitt","biography":"  An actor.  ","profilePath":"/bp.jpg"}""",
    )

    private val credits = json.decodeFromString(
        SeerrCombinedCreditsDto.serializer(),
        """
        {"cast":[
          {"id":1,"mediaType":"movie","title":"Old Film","releaseDate":"1995-01-01","originalLanguage":"en"},
          {"id":2,"mediaType":"movie","title":"New Film","releaseDate":"2019-07-26","originalLanguage":"en"},
          {"id":2,"mediaType":"movie","title":"New Film","releaseDate":"2019-07-26","originalLanguage":"en"},
          {"id":3,"mediaType":"movie","title":"Hebrew Film","releaseDate":"2020-01-01","originalLanguage":"he"},
          {"id":4,"mediaType":"tv","name":"A Show","firstAirDate":"2010-05-05","originalLanguage":"en"},
          {"id":5,"mediaType":"tv","name":"Undated Show"}
        ]}
        """.trimIndent(),
    )

    @Test
    fun personPageSplitsTitlesIntoMoviesAndShowsNewestFirst() {
        val person = SeerrMapper.person(287, details, credits)

        assertEquals(287, person.id)
        assertEquals("Brad Pitt", person.name)
        assertEquals("An actor.", person.biography)
        assertEquals("https://image.tmdb.org/t/p/w342/bp.jpg", person.profileImageUrl)
        assertEquals(listOf("New Film", "Old Film"), person.movies.map { it.title })
        assertEquals(listOf(DiscoverMediaType.MOVIE, DiscoverMediaType.MOVIE), person.movies.map { it.mediaType })
        assertEquals(listOf("A Show", "Undated Show"), person.tvShows.map { it.title })
    }

    @Test
    fun blankBiographyAndPortraitAreMissing() {
        val blank = SeerrPersonDto(id = 287, name = "Brad Pitt", biography = " ", profilePath = "")
        val person = SeerrMapper.person(287, blank, SeerrCombinedCreditsDto())

        assertNull(person.biography)
        assertNull(person.profileImageUrl)
        assertEquals(emptyList(), person.movies)
        assertEquals(emptyList(), person.tvShows)
    }

    @Test
    fun jellyfinItemsKeepTheirTmdbId() {
        val mapper = JellyfinMapper("http://jf.local:8096")
        val withId = BaseItemDto(id = "m1", name = "Film", type = "Movie", providerIds = mapOf("Tmdb" to "603", "Imdb" to "tt0133093"))
        val badId = BaseItemDto(id = "m2", name = "Film", type = "Movie", providerIds = mapOf("Tmdb" to "not-a-number"))
        val noIds = BaseItemDto(id = "m3", name = "Film", type = "Movie")

        assertEquals(603, mapper.toMediaItem(withId)?.tmdbId)
        assertNull(mapper.toMediaItem(badId)?.tmdbId)
        assertNull(mapper.toMediaItem(noIds)?.tmdbId)
    }
}
