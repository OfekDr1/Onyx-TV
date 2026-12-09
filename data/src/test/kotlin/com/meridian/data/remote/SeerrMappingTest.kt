package com.meridian.data.remote

import com.meridian.data.remote.arr.ArrUrls
import com.meridian.data.remote.seerr.SeerrCollectionDto
import com.meridian.data.remote.seerr.SeerrMapper
import com.meridian.data.remote.seerr.SeerrMediaDto
import com.meridian.data.remote.seerr.SeerrMediaRequestDto
import com.meridian.data.remote.seerr.SeerrPageDto
import com.meridian.data.remote.seerr.SeerrServiceDto
import com.meridian.data.remote.seerr.SeerrVideoDto
import com.meridian.domain.model.ActiveDownload
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DownloadStatus
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.SeerrRootFolder
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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
    fun discoverItemsWithoutMediaTypeTakeTheTypeOfTheirEndpoint() {
        val discover = """
            {"page":1,"totalPages":2,"results":[
              {"id":603,"title":"The Matrix","voteAverage":8.2},
              {"id":604,"mediaType":"","title":"Reloaded"},
              {"id":1399,"name":"Game of Thrones","mediaType":null}
            ]}
        """.trimIndent()
        val dto = json.decodeFromString(SeerrPageDto.serializer(), discover)

        val movies = SeerrMapper.page(dto, DiscoverMediaType.MOVIE).items
        assertEquals(listOf(603, 604, 1399), movies.map { it.tmdbId })
        assertEquals(listOf(DiscoverMediaType.MOVIE, DiscoverMediaType.MOVIE, DiscoverMediaType.MOVIE), movies.map { it.mediaType })
        assertEquals(listOf(DiscoverMediaType.TV, DiscoverMediaType.TV, DiscoverMediaType.TV), SeerrMapper.page(dto, DiscoverMediaType.TV).items.map { it.mediaType })
    }

    @Test
    fun peopleAreLeftOutOfResults() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        assertEquals(listOf(603, 1399, 12, 13), page.items.map { it.tmdbId })
    }

    @Test
    fun showSeasonsExcludeSpecialsAndTakeStatusFromMediaInfo() {
        val show = """
            {"id":1399,"mediaType":"tv","name":"Game of Thrones",
             "seasons":[
               {"id":2,"seasonNumber":2,"name":"Season 2","episodeCount":10,"airDate":"2012-04-01"},
               {"id":0,"seasonNumber":0,"name":"Specials","episodeCount":4,"airDate":null},
               {"id":1,"seasonNumber":1,"name":"Season 1","episodeCount":10,"airDate":"2011-04-17"},
               {"id":3,"seasonNumber":3,"name":"Season 3","episodeCount":10,"airDate":""},
               {"id":4,"seasonNumber":4,"name":"Season 4","episodeCount":10},
               {"id":5,"seasonNumber":5,"name":"Season 5","episodeCount":10}
             ],
             "mediaInfo":{"status":4,"seasons":[
               {"seasonNumber":1,"status":5},{"seasonNumber":2,"status":4},
               {"seasonNumber":3,"status":3},{"seasonNumber":4,"status":1},
               {"seasonNumber":5,"status":null},{"seasonNumber":0,"status":5}
             ]}}
        """.trimIndent()
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), show), DiscoverMediaType.TV)!!

        assertEquals(listOf(1, 2, 3, 4, 5), item.seasons.map { it.seasonNumber })
        assertEquals("Season 1", item.seasons[0].name)
        assertEquals(10, item.seasons[0].episodeCount)
        assertEquals("2011-04-17", item.seasons[0].airDate)
        assertNull(item.seasons[2].airDate)
        assertEquals(
            listOf(
                MediaRequestStatus.AVAILABLE,
                MediaRequestStatus.PARTIALLY_AVAILABLE,
                MediaRequestStatus.REQUESTED,
                MediaRequestStatus.NONE,
                MediaRequestStatus.NONE,
            ),
            item.seasons.map { it.status },
        )
    }

    @Test
    fun activeRequestsCombineDownloadsIntoOneProgressAndEta() {
        val request = """
            {"id":9,"status":2,"media":{"tmdbId":603,"mediaType":"movie","status":3,"downloadStatus":[
              {"title":"A","size":1000,"sizeLeft":250,"status":"downloading","estimatedCompletionTime":"2026-11-26T10:14:00Z"},
              {"title":"B","size":1000,"sizeLeft":750,"status":"downloading","estimatedCompletionTime":"2026-11-26T11:20:00Z"}
            ]}}
        """.trimIndent()
        val dto = json.decodeFromString(SeerrMediaRequestDto.serializer(), request)
        val details = DiscoverItem(DiscoverMediaType.MOVIE, 603, "The Matrix", posterUrl = "p")
        val now = Instant.parse("2026-11-26T10:00:00Z").toEpochMilli()

        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.MOVIE, 603, details, now)

        assertEquals("The Matrix", mapped.title)
        assertEquals("p", mapped.posterUrl)
        assertEquals(RequestProgress.DOWNLOADING, mapped.state)
        assertEquals(0.5f, mapped.progress)
        assertEquals(80L * 60_000L, mapped.remainingMillis)
    }

    @Test
    fun requestWithoutDownloadsIsQueuedWithNoProgress() {
        val dto = json.decodeFromString(SeerrMediaRequestDto.serializer(), """{"media":{"tmdbId":1,"mediaType":"tv","status":2}}""")
        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.TV, 1, null, 0L)
        assertEquals(RequestProgress.PENDING, mapped.state)
        assertNull(mapped.progress)
        assertNull(mapped.remainingMillis)
    }

    @Test
    fun trailerPrefersYouTubeTrailersAndBuildsMissingUrls() {
        val videos = listOf(
            SeerrVideoDto(url = "https://vimeo.com/1", site = "Vimeo", type = "Trailer"),
            SeerrVideoDto(url = "", key = "abc", site = "YouTube", type = "Teaser"),
            SeerrVideoDto(url = "https://www.youtube.com/watch?v=xyz", key = "xyz", site = "YouTube", type = "Trailer"),
        )
        assertEquals("https://www.youtube.com/watch?v=xyz", SeerrMapper.trailerUrl(videos))
        assertEquals("https://www.youtube.com/watch?v=abc", SeerrMapper.trailerUrl(videos.take(2)))
        assertEquals("https://www.youtube.com/watch?v=abc", SeerrMapper.trailerUrl(listOf(videos[1].copy(url = "/relative"))))
        assertNull(SeerrMapper.trailerUrl(listOf(SeerrVideoDto(url = "https://vimeo.com/1", site = "Vimeo", type = "Trailer"))))
        assertNull(SeerrMapper.trailerUrl(null))
    }

    @Test
    fun requestedAndUnrequestedTitlesHaveNoArtworkOrStatusOfAvailable() {
        val page = SeerrMapper.page(json.decodeFromString(SeerrPageDto.serializer(), search))
        assertEquals(MediaRequestStatus.REQUESTED, page.items[2].status)
        assertEquals(MediaRequestStatus.NONE, page.items[3].status)
        assertNull(page.items[3].posterUrl)
        assertNull(page.items[3].rating)
    }

    @Test
    fun onlyPendingAndApprovedRequestsAreKeptForCancelling() {
        val movie = """
            {"id":603,"mediaType":"movie","title":"The Matrix",
             "mediaInfo":{"status":3,"requests":[
               {"id":7,"status":3},{"id":8,"status":1},{"id":9,"status":2},{"id":null,"status":2}
             ]}}
        """.trimIndent()
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie))!!

        assertEquals(listOf(8, 9), item.requestIds)
    }

    @Test
    fun serversKeepTheirProfilesAndFolders() {
        val radarr = """
            {"id":2,"name":"Radarr 4K","isDefault":true,"activeProfileId":6,"activeDirectory":"/movies",
             "profiles":[{"id":6,"name":"HD-1080p"},{"name":"No id"}],
             "rootFolders":[{"id":1,"path":"/movies"}]}
        """.trimIndent()
        val server = SeerrMapper.server(json.decodeFromString(SeerrServiceDto.serializer(), radarr))

        assertEquals("Radarr 4K", server.name)
        assertEquals(true, server.isDefault)
        assertEquals(6, server.activeProfileId)
        assertEquals(listOf(SeerrQualityProfile(6, "HD-1080p")), server.profiles)
        assertEquals(listOf(SeerrRootFolder(1, "/movies")), server.rootFolders)
    }

    @Test
    fun titleDownloadsCountStandardAnd4kCopies() {
        val movie = """
            {"id":603,"mediaType":"movie","title":"The Matrix",
             "mediaInfo":{"status":3,
               "downloadStatus":[{"size":1000,"sizeLeft":500,"timeLeft":"00:14:00"}],
               "downloadStatus4k":[{"size":1000,"sizeLeft":1000,"timeLeft":"1.02:00:00"}]}}
        """.trimIndent()
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie), nowMillis = 0L)!!

        assertEquals(
            DownloadStatus(progress = 0.25f, remainingMillis = 26L * 3_600_000L, sizeBytes = 2000L, sizeLeftBytes = 1500L),
            item.download,
        )
    }

    @Test
    fun liveQueueDownloadsStandInWhenSeerrListsNone() {
        val dto = json.decodeFromString(SeerrMediaRequestDto.serializer(), """{"media":{"tmdbId":1,"mediaType":"movie","status":3}}""")
        val live = listOf(
            ActiveDownload(size = 4_000.0, sizeLeft = 1_000.0, timeLeft = "00:14:00", sizeBytes = 4_000L, sizeLeftBytes = 1_000L),
        )
        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.MOVIE, 1, null, 0L, liveDownloads = live)

        assertEquals(RequestProgress.DOWNLOADING, mapped.state)
        assertEquals(0.75f, mapped.progress)
        assertEquals(14L * 60_000L, mapped.remainingMillis)
    }

    @Test
    fun seerrDownloadsWinOverTheLiveQueue() {
        val dto = json.decodeFromString(
            SeerrMediaRequestDto.serializer(),
            """{"media":{"tmdbId":1,"mediaType":"movie","status":3,"downloadStatus":[{"size":1000,"sizeLeft":500}]}}""",
        )
        val live = listOf(ActiveDownload(size = 1000.0, sizeLeft = 0.0, sizeBytes = 1000L, sizeLeftBytes = 0L))
        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.MOVIE, 1, null, 0L, liveDownloads = live)

        assertEquals(0.5f, mapped.progress)
    }

    @Test
    fun itemProgressShowsSearchingUntilDownloadsAppear() {
        val searching = """{"id":603,"mediaType":"movie","title":"The Matrix","mediaInfo":{"status":3}}"""
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), searching), nowMillis = 0L)!!

        assertEquals(RequestProgress.SEARCHING, item.requestProgress)
    }

    @Test
    fun arrHostsAreResolvedToTheSeerrHostOnlyForSeerrSideNames() {
        val seerr = "http://192.168.68.10:5055"

        assertEquals("http://192.168.68.10:7878", ArrUrls.resolve("localhost", 7878, false, null, seerr))
        assertEquals("http://192.168.68.10:8989/sonarr", ArrUrls.resolve("radarr", 8989, false, "/sonarr/", seerr))
        assertEquals("https://192.168.68.10:7878", ArrUrls.resolve("127.0.0.1", 7878, true, "", seerr))
        assertEquals("http://nas.local:7878/radarr", ArrUrls.resolve("nas.local", 7878, false, "radarr", seerr))
        assertEquals("http://192.168.1.20:7878", ArrUrls.resolve("192.168.1.20", 7878, false, null, seerr))
        assertNull(ArrUrls.resolve("radarr", 7878, false, null, "not a url"))
    }

    @Test
    fun dockerBridgeAddressesAreResolvedToTheSeerrHost() {
        val seerr = "http://192.168.68.10:5055"

        assertEquals("http://192.168.68.10:7878", ArrUrls.resolve("172.17.0.3", 7878, false, null, seerr))
        assertEquals("http://192.168.68.10:8989/sonarr", ArrUrls.resolve("172.31.255.1", 8989, false, "sonarr", seerr))
        assertEquals("http://192.168.68.10:7878", ArrUrls.resolve("10.0.0.7", 7878, false, null, seerr))
        assertEquals("http://10.0.0.7:7878", ArrUrls.resolve("10.0.0.7", 7878, false, null, "http://nas.local:5055"))
        assertEquals("http://172.15.0.2:7878", ArrUrls.resolve("172.15.0.2", 7878, false, null, seerr))
        assertEquals("http://172.32.0.2:7878", ArrUrls.resolve("172.32.0.2", 7878, false, null, seerr))
    }

    @Test
    fun requestsWithoutSizesStillShowTimeLeftAndNoProgress() {
        val dto = json.decodeFromString(
            SeerrMediaRequestDto.serializer(),
            """{"media":{"tmdbId":1,"mediaType":"movie","status":3,"downloadStatus":[{"timeLeft":"01:20:00"}]}}""",
        )
        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.MOVIE, 1, null, 0L)

        assertEquals(RequestProgress.DOWNLOADING, mapped.state)
        assertNull(mapped.progress)
        assertEquals(80L * 60_000L, mapped.remainingMillis)
    }

    @Test
    fun titlesWithoutDownloadsHaveNoDownloadStatus() {
        val movie = """{"id":603,"mediaType":"movie","title":"The Matrix","mediaInfo":{"status":3}}"""
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie), nowMillis = 0L)!!

        assertNull(item.download)
    }

    @Test
    fun mediaInfoIdIsTheRadarrSonarrMediaId() {
        val movie = """{"id":603,"mediaType":"movie","title":"The Matrix","mediaInfo":{"id":4411,"status":5}}"""
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie), nowMillis = 0L)!!

        assertEquals(4411, item.mediaId)
        assertNull(SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), """{"id":1,"mediaType":"movie"}"""))!!.mediaId)
    }

    @Test
    fun snakeCaseDownloadKeysAndDecimalSizesParse() {
        val movie = """
            {"id":603,"mediaType":"movie","title":"The Matrix",
             "mediaInfo":{"status":3,"download_status":[
               {"size":1.5E9,"size_left":7.5E8,"time_left":"00:14:00","estimated_completion_time":"2026-11-26T10:14:00.123+02:00"}
             ]}}
        """.trimIndent()
        val item = SeerrMapper.item(json.decodeFromString(SeerrMediaDto.serializer(), movie), nowMillis = 0L)!!

        assertEquals(0.5f, item.download?.progress)
        assertEquals(Instant.parse("2026-11-26T08:14:00.123Z").toEpochMilli(), item.download?.remainingMillis)
    }

    @Test
    fun estimatedCompletionWithoutOffsetIsReadAsUtc() {
        val dto = json.decodeFromString(
            SeerrMediaRequestDto.serializer(),
            """{"media":{"status":3,"downloadStatus":[{"estimatedCompletionTime":"2026-11-26T10:30:00"}]}}""",
        )
        val now = Instant.parse("2026-11-26T10:00:00Z").toEpochMilli()
        val mapped = SeerrMapper.myRequest(dto, DiscoverMediaType.MOVIE, 1, null, now)

        assertEquals(30L * 60_000L, mapped.remainingMillis)
    }

    @Test
    fun movieDetailsNameTheirCollectionAsCollection() {
        val movie = """
            {"id":603,"mediaType":"movie","title":"The Matrix",
             "collection":{"id":2344,"name":"The Matrix Collection","posterPath":"/c.jpg","backdropPath":"/cb.jpg"}}
        """.trimIndent()

        assertEquals(2344, SeerrMapper.collectionId(json.decodeFromString(SeerrMediaDto.serializer(), movie)))
    }

    @Test
    fun belongsToCollectionIsOnlyTheFallbackForTheCollectionId() {
        val fallback = json.decodeFromString(SeerrMediaDto.serializer(), """{"id":603,"belongs_to_collection":{"id":10,"name":"Saga"}}""")
        val both = json.decodeFromString(SeerrMediaDto.serializer(), """{"id":603,"collection":{"id":2344},"belongs_to_collection":{"id":10}}""")
        val none = json.decodeFromString(SeerrMediaDto.serializer(), """{"id":1,"mediaType":"movie","title":"Solo"}""")

        assertEquals(10, SeerrMapper.collectionId(fallback))
        assertEquals(2344, SeerrMapper.collectionId(both))
        assertNull(SeerrMapper.collectionId(none))
    }

    @Test
    fun collectionEndpointPartsLoadAsCollectionParts() {
        val movie = json.decodeFromString(
            SeerrMediaDto.serializer(),
            """{"id":603,"mediaType":"movie","title":"The Matrix","collection":{"id":2344,"name":"The Matrix Collection"}}""",
        )
        val collectionId = assertNotNull(SeerrMapper.collectionId(movie))
        val endpoint = json.decodeFromString(
            SeerrCollectionDto.serializer(),
            """
                {"id":2344,"name":"The Matrix Collection","parts":[
                  {"id":603,"title":"The Matrix","releaseDate":"1999-03-30","originalLanguage":"en","posterPath":"/p.jpg","voteAverage":8.5},
                  {"id":604,"title":"The Matrix Reloaded","releaseDate":"2003-05-15","originalLanguage":"en"},
                  {"id":605,"title":"  "}
                ]}
            """.trimIndent(),
        )
        val found = SeerrMapper.collection(endpoint, collectionId)

        assertEquals(2344, found.id)
        assertEquals("The Matrix Collection", found.name)
        assertEquals(listOf(603, 604), found.parts.map { it.tmdbId })
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", found.parts[0].posterUrl)
        assertEquals(8.5, found.parts[0].rating)
        assertEquals("2003-05-15", found.parts[1].releaseDate)
    }
}
