package com.meridian.data.remote

import com.meridian.data.remote.jellyfin.BaseItemDto
import com.meridian.data.remote.jellyfin.JellyfinMapper
import com.meridian.data.remote.jellyfin.PersonDto
import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrMediaDto
import com.meridian.domain.model.DiscoverMediaType
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class CreditsMappingTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val movie = """
        {"id":603,"title":"The Matrix","releaseDate":"2026-11-20","posterPath":"/p.jpg",
         "mediaInfo":{"status":3,"jellyfinMediaId":"abc123"},
         "credits":{"cast":[
           {"id":6384,"name":"Keanu Reeves","character":"Neo","profilePath":"/k.jpg"},
           {"id":2,"name":"","character":"Nobody"},
           {"id":3,"name":"Carrie-Anne Moss","character":" ","profilePath":null}
         ]}}
    """.trimIndent()

    @Test
    fun seerrDetailCarriesCastReleaseDateAndJellyfinId() {
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie), DiscoverMediaType.MOVIE)!!

        assertEquals("2026-11-20", item.releaseDate)
        assertEquals("abc123", item.jellyfinItemId)
        assertEquals(2, item.cast.size)
        assertEquals("6384", item.cast[0].id)
        assertEquals("Keanu Reeves", item.cast[0].name)
        assertEquals("Neo", item.cast[0].character)
        assertEquals("https://image.tmdb.org/t/p/w185/k.jpg", item.cast[0].profileImageUrl)
        assertNull(item.cast[1].character)
        assertNull(item.cast[1].profileImageUrl)
    }

    @Test
    fun seerrCastIsCappedAtFifteen() {
        val many = (1..20).joinToString(",") { """{"id":$it,"name":"Actor $it"}""" }
        val dto = json.decodeFromString(SeerrMediaDto.serializer(), """{"id":1,"credits":{"cast":[$many]}}""")

        assertEquals(15, SeerrMapper.cast(dto.credits).size)
    }

    @Test
    fun jellyfinPeopleKeepOnlyActorsWithPortraits() {
        val mapper = JellyfinMapper("https://jf.example/")
        val actor = PersonDto(id = "p1", name = "Ann", role = "Lead", type = "Actor")
        val director = PersonDto(id = "p2", name = "Dir", role = null, type = "Director")

        val cast = listOfNotNull(actor, director).mapNotNull(mapper::toCast)

        assertEquals(1, cast.size)
        assertEquals("Lead", cast[0].character)
        assertEquals("https://jf.example/Items/p1/Images/Primary?maxWidth=240&quality=85", cast[0].profileImageUrl)
    }

    @Test
    fun jellyfinSimilarListsMoviesAndShowsOnly() {
        val mapper = JellyfinMapper("https://jf.example")
        val movie = BaseItemDto(id = "m1", name = "Film", type = "Movie", productionYear = 2001, communityRating = 7.5f)
        val show = BaseItemDto(id = "s1", name = "Show", type = "Series")
        val episode = BaseItemDto(id = "e1", name = "Pilot", type = "Episode")

        val similar = listOf(movie, show, episode).mapNotNull(mapper::toSimilar)

        assertEquals(listOf("m1", "s1"), similar.map { it.id })
        assertEquals("2001", similar[0].year)
        assertEquals(7.5, similar[0].rating)
        assertEquals(true, similar[0].isMovie)
        assertEquals(false, similar[1].isMovie)
    }
}
