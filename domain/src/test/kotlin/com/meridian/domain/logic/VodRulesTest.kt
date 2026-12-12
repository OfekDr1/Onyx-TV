package com.meridian.domain.logic

import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.ShelfKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VodRulesTest {
    private fun movie(
        id: String,
        genres: List<String> = emptyList(),
        rating: Float? = null,
        created: Long = 0,
        backdrop: Boolean = true,
        played: Boolean = false,
    ) = MediaItem(
        id = id,
        type = MediaType.MOVIE,
        name = "Movie $id",
        genres = genres,
        communityRating = rating,
        dateCreatedMs = created,
        backdropUrl = if (backdrop) "http://img/$id" else null,
        played = played,
    )

    private fun offer(
        positionMs: Long,
        durationMs: Long? = 1_500_000,
        isEpisode: Boolean = true,
        intro: IntroSegment? = null,
        lookupFinished: Boolean = true,
        estimateUsed: Boolean = false,
        recap: IntroSegment? = null,
    ) = IntroSkipPolicy.offerAt(positionMs, durationMs, isEpisode, intro, lookupFinished, estimateUsed, recap)

    @Test
    fun `items are shelved under every genre they carry`() {
        val shelves = GenreShelfBuilder.build(
            listOf(
                movie("a", listOf("Drama", "Comedy")),
                movie("b", listOf("Drama")),
                movie("c", listOf("Sci-Fi")),
            ),
        )

        assertEquals(listOf("Drama", "Comedy", "Sci-Fi"), shelves.map { it.title })
        assertEquals(listOf("a", "b"), shelves[0].items.map { it.id })
        assertEquals(listOf("a"), shelves[1].items.map { it.id })
        assertTrue(shelves.all { it.kind == ShelfKind.GENRE })
        assertEquals(shelves.size, shelves.map { it.key }.toSet().size)
    }

    @Test
    fun `genres are merged case-insensitively and blanks are ignored`() {
        val shelves = GenreShelfBuilder.build(
            listOf(
                movie("a", listOf("Action", " action ", "")),
                movie("b", listOf("ACTION")),
            ),
        )

        assertEquals(1, shelves.size)
        assertEquals("Action", shelves[0].title)
        assertEquals(listOf("a", "b"), shelves[0].items.map { it.id })
    }

    @Test
    fun `items without genres stay reachable on a final shelf`() {
        val shelves = GenreShelfBuilder.build(
            listOf(movie("a", listOf("Drama")), movie("b"), movie("c", listOf("  "))),
        )

        assertEquals(ShelfKind.UNCATEGORIZED, shelves.last().kind)
        assertEquals(listOf("b", "c"), shelves.last().items.map { it.id })
        assertEquals(setOf("a", "b", "c"), shelves.flatMap { it.items }.map { it.id }.toSet())
    }

    @Test
    fun `shelves order items by rating then name`() {
        val shelves = GenreShelfBuilder.build(
            listOf(
                movie("c", listOf("Drama"), rating = 6.1f),
                movie("a", listOf("Drama")),
                movie("b", listOf("Drama"), rating = 8.4f),
                movie("d", listOf("Drama"), rating = 6.1f),
            ),
        )

        assertEquals(listOf("b", "c", "d", "a"), shelves.single().items.map { it.id })
    }

    @Test
    fun `an empty library produces no shelves`() {
        assertTrue(GenreShelfBuilder.build(emptyList()).isEmpty())
    }

    @Test
    fun `featured prefers well rated unwatched titles with artwork`() {
        val featured = FeaturedPicker.pick(
            recentMovies = listOf(
                movie("low", rating = 5f),
                movie("watched", rating = 9.5f, played = true),
                movie("noart", rating = 9.9f, backdrop = false),
            ),
            recentSeries = listOf(movie("top", rating = 9f), movie("mid", rating = 7f)),
            limit = 2,
        )

        assertEquals(listOf("top", "mid"), featured.map { it.id })
    }

    @Test
    fun `featured falls back to watched titles when everything is watched`() {
        val featured = FeaturedPicker.pick(listOf(movie("w", rating = 7f, played = true)), emptyList())

        assertEquals(listOf("w"), featured.map { it.id })
    }

    @Test
    fun `detected intro is offered only inside its range and seeks to its end`() {
        val intro = IntroSegment(startMs = 20_000, endMs = 95_000)

        assertEquals(SkipIntroOffer.None, offer(19_999, intro = intro))
        assertEquals(SkipIntroOffer.Detected(95_000), offer(20_000, intro = intro))
        assertEquals(SkipIntroOffer.Detected(95_000), offer(60_000, intro = intro))
        assertEquals(SkipIntroOffer.None, offer(94_500, intro = intro))
        assertEquals(SkipIntroOffer.None, offer(95_000, intro = intro))
    }

    @Test
    fun `detected intro applies to any item type and suppresses the estimate`() {
        val intro = IntroSegment(startMs = 0, endMs = 40_000)

        assertEquals(SkipIntroOffer.Detected(40_000), offer(1_000, isEpisode = false, intro = intro))
        // Past the detected intro there is nothing to skip, even inside the estimate window.
        assertEquals(SkipIntroOffer.None, offer(60_000, intro = intro))
    }

    @Test
    fun `episodes without intro data get an 85 second skip for the first 180 seconds`() {
        assertEquals(SkipIntroOffer.Estimated(85_000), offer(0))
        assertEquals(SkipIntroOffer.Estimated(175_000), offer(90_000))
        assertEquals(SkipIntroOffer.Estimated(264_999), offer(179_999))
        assertEquals(SkipIntroOffer.None, offer(180_000))
    }

    @Test
    fun `estimated skip is withheld when it does not apply`() {
        assertEquals(SkipIntroOffer.None, offer(10_000, isEpisode = false))
        assertEquals(SkipIntroOffer.None, offer(10_000, lookupFinished = false))
        assertEquals(SkipIntroOffer.None, offer(10_000, estimateUsed = true))
        assertEquals(SkipIntroOffer.None, offer(10_000, durationMs = 100_000))
        assertEquals(SkipIntroOffer.Estimated(95_000), offer(10_000, durationMs = null))
    }

    @Test
    fun `an invalid server segment falls back to the estimate`() {
        val broken = IntroSegment(startMs = 50_000, endMs = 50_000)

        assertEquals(SkipIntroOffer.Estimated(95_000), offer(10_000, intro = broken))
    }

    @Test
    fun `a detected recap is offered as a recap inside its range`() {
        val recap = IntroSegment(startMs = 0, endMs = 60_000)

        assertEquals(SkipIntroOffer.Detected(60_000, SkipKind.RECAP), offer(5_000, recap = recap))
        assertEquals(SkipIntroOffer.None, offer(60_000, recap = recap, estimateUsed = true))
    }

    @Test
    fun `a segment is not offered during its last second`() {
        val intro = IntroSegment(startMs = 20_000, endMs = 95_000)

        assertEquals(SkipIntroOffer.None, offer(94_000, intro = intro))
        assertEquals(SkipIntroOffer.Detected(95_000), offer(93_999, intro = intro))
    }

    @Test
    fun `the estimated segment keeps one key while its target moves with playback`() {
        val early = offer(0)
        val later = offer(90_000)

        assertEquals(early.segmentKey, later.segmentKey)
        assertEquals(null, SkipIntroOffer.None.segmentKey)
    }

    @Test
    fun `an intro and a recap have different segment keys`() {
        val intro = offer(30_000, intro = IntroSegment(startMs = 20_000, endMs = 95_000))
        val recap = offer(5_000, recap = IntroSegment(startMs = 0, endMs = 95_000))

        assertEquals(false, intro.segmentKey == recap.segmentKey)
    }
}
