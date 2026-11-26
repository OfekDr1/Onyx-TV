package com.meridian.data.remote

import com.meridian.data.di.DataModule
import com.meridian.data.remote.xtream.XtreamAccount
import com.meridian.data.remote.xtream.XtreamApi
import com.meridian.data.remote.xtream.XtreamClient
import com.meridian.data.remote.xtream.XtreamEpgListingDto
import com.meridian.data.remote.xtream.XtreamStreamDto
import com.meridian.data.remote.xtream.XtreamUrls
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import okio.ByteString.Companion.encodeUtf8

class XtreamTest {
    private val minute = 60_000L
    private val account = XtreamAccount("http://tv.example.com:8080", "user", "p@ss/word")
    private val jerusalem = ZoneId.of("Asia/Jerusalem")
    private val london = ZoneId.of("Europe/London")
    private val start = ZonedDateTime.of(2026, 11, 25, 20, 0, 0, 0, jerusalem).toInstant().toEpochMilli()
    private val json = DataModule.json()

    private val client = XtreamClient(
        object : XtreamApi {
            override suspend fun get(url: String): JsonElement = error("unused")
            override suspend fun stream(url: String): ResponseBody = error("unused")
        },
        json,
    )

    @Test
    fun `timeshift url carries stream id, server-local start and duration`() {
        assertEquals(
            "http://tv.example.com:8080/timeshift/user/p%40ss%2Fword/45/2026-11-25:18-00/123.ts",
            XtreamUrls.timeshift(account, 123, start, start + 45 * minute, london),
        )
        // The same instant is formatted in whatever zone the panel runs in.
        assertEquals(
            "http://tv.example.com:8080/timeshift/user/p%40ss%2Fword/45/2026-11-25:20-00/123.ts",
            XtreamUrls.timeshift(account, 123, start, start + 45 * minute, jerusalem),
        )
    }

    @Test
    fun `timeshift candidates cover the path, query and hls forms`() {
        val candidates = XtreamUrls.timeshiftCandidates(account, 123, start, start + 45 * minute, london)

        assertEquals(3, candidates.size)
        assertEquals(XtreamUrls.timeshift(account, 123, start, start + 45 * minute, london), candidates[0])
        assertEquals(
            "http://tv.example.com:8080/streaming/timeshift.php?username=user&password=p%40ss%2Fword" +
                "&stream=123&start=2026-11-25:18-00&duration=45",
            candidates[1],
        )
        assertEquals(true, candidates[2].endsWith("/123.m3u8"))
    }

    @Test
    fun `duration is rounded up to whole minutes and never zero`() {
        assertEquals(45, XtreamUrls.durationMinutes(start, start + 45 * minute))
        assertEquals(45, XtreamUrls.durationMinutes(start, start + 44 * minute + 1_000))
        assertEquals(1, XtreamUrls.durationMinutes(start, start))
        assertEquals(1, XtreamUrls.durationMinutes(start, start - minute))
    }

    @Test
    fun `api and live urls encode credentials`() {
        assertEquals(
            "http://tv.example.com:8080/player_api.php?username=user&password=p%40ss%2Fword&action=get_live_streams",
            XtreamUrls.playerApi(account, "get_live_streams"),
        )
        assertEquals("http://tv.example.com:8080/live/user/p%40ss%2Fword/123.ts", XtreamUrls.live(account, 123))
        assertEquals("http://tv.example.com:8080/xmltv.php?username=user&password=p%40ss%2Fword", XtreamUrls.xmltv(account))
    }

    @Test
    fun `server zone is taken from its name or derived from its clock`() {
        assertEquals(london, XtreamUrls.zoneOrNull(" Europe/London "))
        assertNull(XtreamUrls.zoneOrNull("Not/AZone"))
        assertNull(XtreamUrls.zoneOrNull(null))

        val epochSeconds = start / 1000
        assertEquals("+02:00", XtreamUrls.zoneFromServerClock("2026-11-25 20:00:07", epochSeconds))
        assertEquals("Z", XtreamUrls.zoneFromServerClock("2026-11-25 17:59:58", epochSeconds))
        assertNull(XtreamUrls.zoneFromServerClock("garbage", epochSeconds))
        assertNull(XtreamUrls.zoneFromServerClock("2026-11-25 20:00:07", null))
    }

    @Test
    fun `xtream stream urls inside playlists are recognized`() {
        val modern = assertNotNull(XtreamUrls.parseStreamUrl("http://h.tv:80/live/jo%40n/secret/101.ts"))
        assertEquals(XtreamAccount("http://h.tv:80", "jo@n", "secret"), modern.account)
        assertEquals(101, modern.streamId)

        assertEquals(55, XtreamUrls.parseStreamUrl("https://h.tv/u/p/55")?.streamId)
        assertEquals("live", XtreamUrls.parseStreamUrl("http://h.tv/live/p/55")?.account?.username)
        assertNull(XtreamUrls.parseStreamUrl("http://h.tv/movie/u/p/55.mp4"))
        assertNull(XtreamUrls.parseStreamUrl("http://h.tv/channels/news/index.m3u8"))
    }

    @Test
    fun `stream list tolerates inconsistent field types`() {
        val streams = json.decodeFromString(
            ListSerializer(XtreamStreamDto.serializer()),
            """[{"num":"5","name":"Kan 11","stream_id":"12","stream_icon":null,"epg_channel_id":[],
                "category_id":7,"tv_archive":"1","tv_archive_duration":3.0,"extra":{"a":1}},
                {"num":6,"name":7,"stream_id":13,"epg_channel_id":"","tv_archive":0}]""",
        )

        assertEquals(XtreamStreamDto(5, "Kan 11", 12, null, null, "7", 1, 3), streams[0])
        assertEquals(XtreamStreamDto(6, "7", 13, null, "", null, 0, null), streams[1])
    }

    @Test
    fun `guide text is decoded from base64 but plain text is kept`() {
        assertEquals("חדשות הערב", XtreamClient.decodeText("חדשות הערב".encodeUtf8().base64()))
        assertEquals("News at 8", XtreamClient.decodeText("News at 8"))
        assertEquals("News", XtreamClient.decodeText("News"))
        assertNull(XtreamClient.decodeText(null))
    }

    @Test
    fun `guide listings use epoch timestamps and fall back to server-local clock times`() {
        val title = "Show".encodeUtf8().base64()
        val epoch = client.toListing(
            XtreamEpgListingDto(title = title, startTimestamp = start / 1000, stopTimestamp = start / 1000 + 3600),
            london,
        )
        assertEquals(start, epoch?.startMs)
        assertEquals(start + 60 * minute, epoch?.endMs)
        assertEquals("Show", epoch?.title)

        val clock = client.toListing(
            XtreamEpgListingDto(title = title, start = "2026-11-25 18:00:00", end = "2026-11-25 18:30:00"),
            london,
        )
        assertEquals(start, clock?.startMs)
        assertEquals(start + 30 * minute, clock?.endMs)

        assertNull(client.toListing(XtreamEpgListingDto(title = title, startTimestamp = 10, stopTimestamp = 10), london))
        assertNull(client.toListing(XtreamEpgListingDto(title = "", startTimestamp = 10, stopTimestamp = 20), london))
    }
}
