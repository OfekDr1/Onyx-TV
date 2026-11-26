package com.meridian.domain.usecase

import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.model.AppError
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SearchAndEpgUseCasesTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_795_000_000_000L
    private val clock = FakeClock(now)

    private val news = Channel(id = "c1", sourceId = 1, number = 1, name = "Star News", epgChannelId = "News.IL")
    private val sport = Channel(id = "c2", sourceId = 1, number = 2, name = "Sport 5", epgChannelId = "sport5")
    private val plain = Channel(id = "c3", sourceId = 1, number = 3, name = "No Guide")

    private fun program(id: Long, key: String, title: String, startMin: Long, endMin: Long) =
        EpgProgram(id, 1, key, title, null, now + startMin * minute, now + endMin * minute)

    private val programs = listOf(
        program(1, "news.il", "Star Wars Marathon", 60, 180),
        program(2, "sport5", "All-Star Game", -30, 30),
        program(3, "news.il", "Morning Star", -300, -240),
        program(4, "orphan", "Star Trek", 0, 60),
    )

    private val library = listOf(
        MediaItem("m1", MediaType.MOVIE, "A Star Is Born"),
        MediaItem("m2", MediaType.MOVIE, "Heat"),
        MediaItem("s1", MediaType.SERIES, "Star Trek: Voyager"),
    )

    private fun search(
        sources: FakeSourceRepository = FakeSourceRepository.withSource(),
        channels: FakeChannelRepository = FakeChannelRepository(listOf(news, sport, plain)),
        jellyfin: FakeJellyfinRepository = FakeJellyfinRepository(library),
    ) = SearchEverythingUseCase(sources, channels, FakeEpgRepository(programs), jellyfin, clock)

    @Test
    fun `one query returns channels programs movies and series together`() = runTest {
        val results = search()("  star ")

        assertEquals("star", results.query)
        assertEquals(listOf("c1"), results.channels.map { it.id })
        assertEquals(listOf("m1"), results.movies.map { it.id })
        assertEquals(listOf("s1"), results.series.map { it.id })
        // Airing first, then upcoming, then past. Programs without a matching channel are dropped.
        assertEquals(listOf(2L, 1L, 3L), results.programs.map { it.program.id })
        assertEquals(listOf("c2", "c1", "c1"), results.programs.map { it.channel.id })
    }

    @Test
    fun `queries shorter than two characters return nothing`() = runTest {
        val results = search()(" s ")

        assertTrue(results.isEmpty)
        assertEquals("s", results.query)
    }

    @Test
    fun `a failing backend does not hide results from the others`() = runTest {
        val jellyfinDown = search(jellyfin = FakeJellyfinRepository(library).apply { searchFails = true })("star")
        assertEquals(listOf("c1"), jellyfinDown.channels.map { it.id })
        assertEquals(3, jellyfinDown.programs.size)
        assertTrue(jellyfinDown.movies.isEmpty() && jellyfinDown.series.isEmpty())

        val channelsDown = search(
            channels = FakeChannelRepository(listOf(news, sport)).apply { searchFails = true },
        )("star")
        assertTrue(channelsDown.channels.isEmpty())
        assertEquals(listOf("m1"), channelsDown.movies.map { it.id })
    }

    @Test
    fun `without an iptv source only the library is searched`() = runTest {
        val results = search(sources = FakeSourceRepository(null))("star")

        assertTrue(results.channels.isEmpty() && results.programs.isEmpty())
        assertEquals(listOf("m1"), results.movies.map { it.id })
        assertEquals(listOf("s1"), results.series.map { it.id })
    }

    @Test
    fun `now playing is keyed by channel id and skips channels without guide data`() = runTest {
        val nowPlaying = GetNowPlayingUseCase(FakeEpgRepository(programs))(1, listOf(news, sport, plain), now)

        assertEquals(setOf("c2"), nowPlaying.keys)
        assertEquals("All-Star Game", nowPlaying["c2"]?.title)
    }

    @Test
    fun `now and next are resolved through the normalized guide key`() = runTest {
        val getNowNext = GetNowAndNextUseCase(FakeEpgRepository(programs))

        val forNews = getNowNext(news, now)
        assertNull(forNews.now)
        assertEquals("Star Wars Marathon", forNews.next?.title)

        val forPlain = getNowNext(plain, now)
        assertNull(forPlain.now)
        assertNull(forPlain.next)
    }

    @Test
    fun `schedule asks the provider once when stored data has no recent past`() = runTest {
        val window = EpgWindow.around(now, ZoneId.of("UTC"))
        val epg = FakeEpgRepository(listOf(program(1, "sport5", "Live Match", -30, 30)))
        epg.refreshResult = Outcome.Ok(1)
        epg.refreshedPrograms = listOf(program(9, "sport5", "Yesterday's Match", -20 * 60, -19 * 60))
        val getSchedule = GetChannelScheduleUseCase(epg, clock)

        val local = getSchedule(sport, window, allowRemote = false)
        assertEquals(listOf(1L), local.map { it.id })
        assertEquals(0, epg.refreshCalls)

        val backfilled = getSchedule(sport, window, allowRemote = true)
        assertEquals(listOf(9L, 1L), backfilled.map { it.id })
        assertEquals(1, epg.refreshCalls)

        // With history present, no further provider calls are made.
        getSchedule(sport, window, allowRemote = true)
        assertEquals(1, epg.refreshCalls)
    }

    @Test
    fun `schedule falls back to stored data when the provider call fails`() = runTest {
        val window = EpgWindow.around(now, ZoneId.of("UTC"))
        val epg = FakeEpgRepository(listOf(program(1, "sport5", "Live Match", -30, 30)))
        epg.refreshResult = Outcome.Err(AppError.Network)
        val getSchedule = GetChannelScheduleUseCase(epg, clock)

        assertEquals(listOf(1L), getSchedule(sport, window, allowRemote = true).map { it.id })
        assertTrue(getSchedule(plain, window, allowRemote = true).isEmpty())
        assertEquals(1, epg.refreshCalls)
        assertTrue(window.durationMs == 72 * hour)
    }
}
