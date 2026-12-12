package com.meridian.data.remote

import com.meridian.data.di.DataModule
import com.meridian.data.remote.jellyfin.BaseItemDto
import com.meridian.data.remote.jellyfin.DeviceProfileFactory
import com.meridian.data.remote.jellyfin.IntroTimestampsDto
import com.meridian.data.remote.jellyfin.ItemsResponseDto
import com.meridian.data.remote.jellyfin.JellyfinAuth
import com.meridian.data.remote.jellyfin.JellyfinMapper
import com.meridian.data.remote.jellyfin.MediaSegmentDto
import com.meridian.data.remote.jellyfin.MediaSegmentsDto
import com.meridian.data.repository.normalizeChannelName
import com.meridian.data.repository.normalizeEpgKey
import com.meridian.data.repository.stableHash
import com.meridian.data.sync.SyncPolicy
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.MediaType
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class JellyfinTest {
    private val json = DataModule.json()
    private val mapper = JellyfinMapper("http://jf.local:8096/")

    private val itemsJson = """
        {"Items":[
          {"Id":"m1","Name":"Arrival","SortName":"arrival","Type":"Movie","Overview":" First contact. ",
           "ProductionYear":2016,"RunTimeTicks":69600000000,"Genres":["Sci-Fi","Drama"],"CommunityRating":7.9,
           "OfficialRating":"PG-13","DateCreated":"2026-11-20T08:15:30.1234567Z",
           "ImageTags":{"Primary":"p1","Thumb":"t1"},"BackdropImageTags":["b1","b2"],
           "UserData":{"PlaybackPositionTicks":12000000000,"Played":false,"PlayedPercentage":17.2,"Key":"x"},
           "UnknownField":{"nested":true}},
          {"Id":"e1","Name":"Pilot","Type":"Episode","SeriesId":"s1","SeriesName":"The Show","SeasonId":"se1",
           "IndexNumber":1,"ParentIndexNumber":2,"ImageTags":{"Primary":"ep1"},"SeriesPrimaryImageTag":"sp1",
           "ParentBackdropItemId":"s1","ParentBackdropImageTags":["sb1"],"UserData":{"Played":true}},
          {"Id":"x1","Name":"Some Folder","Type":"Folder"}
        ],"TotalRecordCount":3,"StartIndex":0}
    """.trimIndent()

    private val items = json.decodeFromString(ItemsResponseDto.serializer(), itemsJson)

    @Test
    fun `movie payload maps to a media item with artwork and resume position`() {
        val movie = assertNotNull(mapper.toMediaItem(items.items[0]))

        assertEquals(MediaType.MOVIE, movie.type)
        assertEquals("Arrival", movie.name)
        assertEquals("First contact.", movie.overview)
        assertEquals(2016, movie.year)
        assertEquals(6_960_000L, movie.runtimeMs)
        assertEquals(listOf("Sci-Fi", "Drama"), movie.genres)
        assertEquals(1_200_000L, movie.resumePositionMs)
        assertFalse(movie.played)
        assertEquals("http://jf.local:8096/Items/m1/Images/Primary?tag=p1&maxWidth=400&quality=90", movie.posterUrl)
        assertEquals("http://jf.local:8096/Items/m1/Images/Backdrop?tag=b1&maxWidth=1280&quality=90", movie.backdropUrl)
        assertEquals("http://jf.local:8096/Items/m1/Images/Thumb?tag=t1&maxWidth=480&quality=90", movie.thumbUrl)
        assertEquals(
            ZonedDateTime.of(2026, 11, 20, 8, 15, 30, 123_000_000, ZoneOffset.UTC).toInstant().toEpochMilli(),
            movie.dateCreatedMs,
        )
    }

    @Test
    fun `episode payload uses series artwork for its poster and its own still as thumbnail`() {
        val episode = assertNotNull(mapper.toMediaItem(items.items[1]))

        assertEquals(MediaType.EPISODE, episode.type)
        assertEquals("s1", episode.seriesId)
        assertEquals("The Show", episode.seriesName)
        assertEquals(2, episode.seasonNumber)
        assertEquals(1, episode.episodeNumber)
        assertTrue(episode.played)
        assertEquals("http://jf.local:8096/Items/s1/Images/Primary?tag=sp1&maxWidth=400&quality=90", episode.posterUrl)
        assertEquals("http://jf.local:8096/Items/e1/Images/Primary?tag=ep1&maxWidth=480&quality=90", episode.thumbUrl)
        assertEquals("http://jf.local:8096/Items/s1/Images/Backdrop?tag=sb1&maxWidth=1280&quality=90", episode.backdropUrl)
    }

    @Test
    fun `unsupported item types are ignored and episodes are not cached as library items`() {
        assertNull(mapper.toMediaItem(items.items[2]))
        assertNull(mapper.toEntity(items.items[1], 1))
        assertNull(mapper.toMediaItem(BaseItemDto(name = "No id", type = "Movie")))
    }

    @Test
    fun `cached library rows round trip to the same media item`() {
        val entity = assertNotNull(mapper.toEntity(items.items[0], syncStamp = 42))

        assertEquals("MOVIE", entity.type)
        assertEquals(42, entity.syncStamp)
        assertEquals(mapper.toMediaItem(items.items[0]), mapper.toMediaItem(entity))
    }

    @Test
    fun `dates are parsed with or without a zone`() {
        val expected = ZonedDateTime.of(2026, 11, 20, 8, 15, 30, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

        assertEquals(expected, JellyfinMapper.parseDate("2026-11-20T08:15:30Z"))
        assertEquals(expected, JellyfinMapper.parseDate("2026-11-20T10:15:30+02:00"))
        assertEquals(expected, JellyfinMapper.parseDate("2026-11-20T08:15:30"))
        assertEquals(0, JellyfinMapper.parseDate("yesterday"))
        assertEquals(0, JellyfinMapper.parseDate(null))
    }

    @Test
    fun `intro comes from media segments or from the intro skipper plugin`() {
        val segments = MediaSegmentsDto(
            listOf(
                MediaSegmentDto("Outro", 900_000_0000, 950_000_0000),
                MediaSegmentDto("Intro", 150_000_000, 1_000_000_000),
            ),
        )
        assertEquals(IntroSegment(15_000, 100_000), JellyfinMapper.introFromSegments(segments))
        assertNull(JellyfinMapper.introFromSegments(MediaSegmentsDto()))
        assertNull(JellyfinMapper.introFromSegments(MediaSegmentsDto(listOf(MediaSegmentDto("Intro", 5, 5)))))

        assertEquals(IntroSegment(12_500, 97_500), JellyfinMapper.introFromPlugin(IntroTimestampsDto(true, 12.5, 97.5)))
        assertNull(JellyfinMapper.introFromPlugin(IntroTimestampsDto(valid = false, introStart = 1.0, introEnd = 9.0)))
        assertNull(JellyfinMapper.introFromPlugin(IntroTimestampsDto()))
        assertNull(JellyfinMapper.introFromPlugin(null))
    }

    @Test
    fun recapIsReadOnlyFromRecapSegmentsAndNeverTakenForAnIntro() {
        val segments = MediaSegmentsDto(
            listOf(
                MediaSegmentDto("Intro", 150_000_000, 1_000_000_000),
                MediaSegmentDto("Recap", 0, 600_000_000),
            ),
        )
        assertEquals(IntroSegment(0, 60_000), JellyfinMapper.segmentFromSegments(segments, "Recap"))
        assertEquals(IntroSegment(15_000, 100_000), JellyfinMapper.introFromSegments(segments))
        assertNull(JellyfinMapper.segmentFromSegments(MediaSegmentsDto(listOf(MediaSegmentDto("Recap", 9, 9))), "Recap"))
    }

    @Test
    fun `device profile lists only codecs the device can decode`() {
        val full = DeviceProfileFactory.build(
            setOf("video/avc", "video/hevc", "audio/mp4a-latm", "audio/ac3", "audio/eac3"),
            DeviceProfileFactory.DIRECT_PLAY_BITRATE,
        )
        val direct = full["DirectPlayProfiles"]!!.jsonArray[0].jsonObject
        assertEquals("h264,hevc", direct["VideoCodec"]!!.jsonPrimitive.content)
        assertEquals("aac,mp3,ac3,eac3,pcm_s16le", direct["AudioCodec"]!!.jsonPrimitive.content)

        val transcode = full["TranscodingProfiles"]!!.jsonArray[0].jsonObject
        assertEquals("hls", transcode["Protocol"]!!.jsonPrimitive.content)
        assertEquals("h264", transcode["VideoCodec"]!!.jsonPrimitive.content)
        assertEquals("aac,mp3,ac3", transcode["AudioCodec"]!!.jsonPrimitive.content)

        // When the codec list cannot be read, only universally available decoders are claimed.
        assertEquals(listOf("h264"), DeviceProfileFactory.supportedVideoCodecs(emptySet()))
        assertFalse("dts" in DeviceProfileFactory.supportedAudioCodecs(emptySet()))

        val subtitleFormats = full["SubtitleProfiles"]!!.jsonArray.map { it.jsonObject["Format"]!!.jsonPrimitive.content }
        assertTrue("srt" in subtitleFormats && "pgssub" in subtitleFormats)
    }

    @Test
    fun `authorization header identifies the client and stays header-safe`() {
        assertEquals(
            "MediaBrowser Client=\"Onyx TV\", Device=\"SHIELD TV\", DeviceId=\"abc-123\", Version=\"1.0.0\", Token=\"tok\"",
            JellyfinAuth.header("abc-123", "SHIELD \"TV\"", "1.0.0", "tok"),
        )
        val anonymous = JellyfinAuth.header("abc-123", "טלוויזיה", "1.0.0", null)
        assertFalse("Token" in anonymous)
        assertTrue(anonymous.all { it in ' '..'~' })
        assertTrue("Device=\"Android TV\"" in anonymous)
    }

    @Test
    fun `sync staleness follows the configured ages`() {
        val now = 1_795_000_000_000L

        assertTrue(SyncPolicy.isStale(0, now, SyncPolicy.EPG_MAX_AGE_MS))
        assertFalse(SyncPolicy.isStale(now - SyncPolicy.EPG_MAX_AGE_MS + 1, now, SyncPolicy.EPG_MAX_AGE_MS))
        assertTrue(SyncPolicy.isStale(now - SyncPolicy.EPG_MAX_AGE_MS, now, SyncPolicy.EPG_MAX_AGE_MS))
        // A timestamp in the future means the clock changed; resync rather than wait it out.
        assertTrue(SyncPolicy.isStale(now + 60_000, now, SyncPolicy.CHANNELS_MAX_AGE_MS))
    }

    @Test
    fun `channel identity helpers are stable and normalize consistently`() {
        assertEquals(stableHash("kan11.il|כאן 11"), stableHash("kan11.il|כאן 11"))
        assertNotEquals(stableHash("kan11.il|כאן 11 HD"), stableHash("kan11.il|כאן 11"))
        assertEquals("kan11.il", normalizeEpgKey("  Kan11.IL "))
        assertNull(normalizeEpgKey("   "))
        assertEquals("כאן11hd", normalizeChannelName("כאן 11 - HD!"))
    }
}
