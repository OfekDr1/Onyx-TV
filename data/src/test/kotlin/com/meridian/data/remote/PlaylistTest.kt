package com.meridian.data.remote

import com.meridian.data.recording.HlsPlaylist
import com.meridian.data.remote.m3u.CatchupUrlBuilder
import com.meridian.data.remote.m3u.M3uItem
import com.meridian.data.remote.m3u.M3uParser
import com.meridian.domain.model.CatchupSpec
import java.time.ZoneOffset
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistTest {
    private val startMs = 1_795_000_000_000L
    private val endMs = startMs + 3_600_000L
    private val nowMs = startMs + 7_200_000L
    private val start = startMs / 1000
    private val now = nowMs / 1000

    private val playlist = "\uFEFF" + """
        #EXTM3U url-tvg="http://epg.example.com/guide.xml.gz" catchup="shift" catchup-days="3"
        #EXTINF:-1 tvg-id="kan11.il" tvg-name="Kan 11" tvg-logo="http://img/kan.png" group-title="Israel, News" tvg-chno="11",כאן 11 HD, Live
        http://host/live/u/p/101.ts

        #EXTINF:-1 tvg-id="" group-title="Sports" catchup="default" catchup-source="http://host/arc/{utc}.m3u8",Sport 5
        #EXTVLCOPT:http-user-agent=VLC/3.0
        http://host/sport5/index.m3u8|Referer=http://ref/
        #EXTINF:-1 group-title="Movies",Some Movie
        http://host/movie/u/p/900.mkv
        #EXTINF:0,Plain
        #EXTGRP:Radio
        http://host/radio
    """.trimIndent()

    private fun build(url: String, spec: CatchupSpec?) =
        CatchupUrlBuilder.build(url, spec, startMs, endMs, nowMs, ZoneOffset.UTC)

    @Test
    fun `playlist header exposes the guide url and default catch-up`() {
        val header = M3uParser.parse(playlist.reader().buffered()).first() as M3uItem.Header

        assertEquals("http://epg.example.com/guide.xml.gz", header.epgUrl)
        assertEquals(CatchupSpec("shift", null, 3), header.catchup)
    }

    @Test
    fun `live entries keep number, name, logo and group while films are skipped`() {
        val entries = M3uParser.parse(playlist.reader().buffered()).filterIsInstance<M3uItem.Entry>().toList()

        assertEquals(listOf("כאן 11 HD, Live", "Sport 5", "Plain"), entries.map { it.name })

        val kan = entries[0]
        assertEquals("kan11.il", kan.tvgId)
        assertEquals("Kan 11", kan.tvgName)
        assertEquals("http://img/kan.png", kan.logoUrl)
        assertEquals("Israel, News", kan.group)
        assertEquals(11, kan.number)
        assertEquals("http://host/live/u/p/101.ts", kan.url)
        assertEquals(CatchupSpec("shift", null, 3), kan.catchup)

        val sport = entries[1]
        assertNull(sport.tvgId)
        assertNull(sport.number)
        assertEquals("http://host/sport5/index.m3u8", sport.url)
        assertEquals("VLC/3.0", sport.userAgent)
        assertEquals("http://ref/", sport.referrer)
        assertEquals(CatchupSpec("default", "http://host/arc/{utc}.m3u8", 0), sport.catchup)

        assertEquals("Radio", entries[2].group)
        assertNull(entries[2].userAgent)
    }

    @Test
    fun `films are kept when live filtering is off`() {
        val entries = M3uParser.parse(playlist.reader().buffered(), liveOnly = false).filterIsInstance<M3uItem.Entry>()

        assertEquals(4, entries.count())
    }

    @Test
    fun `playlist detection accepts m3u and rejects other content`() {
        assertTrue(M3uParser.looksLikePlaylist("\uFEFF#EXTM3U\n#EXTINF:-1,A"))
        assertTrue(M3uParser.looksLikePlaylist("#EXTINF:-1,A\nhttp://a"))
        assertFalse(M3uParser.looksLikePlaylist("<html><body>Login</body></html>"))
    }

    @Test
    fun `catch-up for xtream style urls builds the timeshift url without any declaration`() {
        val candidates = build("http://host/live/u/p/101.ts", null)

        assertEquals("http://host/timeshift/u/p/60/2026-11-18:11-06/101.ts", candidates.first())
        assertTrue(candidates.any { "timeshift.php" in it })
        assertEquals("http://host/live/u/p/101.ts?utc=$start&lutc=$now", candidates.last())
    }

    @Test
    fun `catch-up templates are expanded`() {
        assertEquals(
            listOf("http://host/arc/$start-3600.m3u8?now=$now&off=7200"),
            build("http://x/live", CatchupSpec("default", "http://host/arc/\${start}-\${duration}.m3u8?now={lutc}&off={offset}", 7)),
        )
        assertEquals(
            listOf("http://x/live?utc=$start&end=${start + 3600}"),
            build("http://x/live", CatchupSpec("append", "?utc={utc}&end={utcend}", 7)),
        )
        assertEquals(
            listOf("http://x/arc/2026/11/18/11-06-40.ts"),
            build("http://x/live", CatchupSpec("default", "http://x/arc/{Y}/{m}/{d}/{H}-{M}-{S}.ts", 7)),
        )
    }

    @Test
    fun `shift and flussonic catch-up follow their conventions`() {
        assertEquals(listOf("http://x/live?utc=$start&lutc=$now"), build("http://x/live", CatchupSpec("shift", null, 3)))
        assertEquals(
            listOf("http://x/live?token=1&utc=$start&lutc=$now"),
            build("http://x/live?token=1", CatchupSpec("shift", null, 3)),
        )
        assertEquals(
            listOf("http://x/ch/index-$start-3600.m3u8?token=1"),
            build("http://x/ch/index.m3u8?token=1", CatchupSpec("flussonic", null, 3)),
        )
        assertEquals(
            listOf("http://x/ch/timeshift_abs-$start.ts"),
            build("http://x/ch/mpegts", CatchupSpec("fs", null, 3)),
        )
    }

    @Test
    fun `a catch-up url is produced even when the channel declares nothing`() {
        assertEquals(listOf("http://x/unknown/stream?utc=$start&lutc=$now"), build("http://x/unknown/stream", null))
        // Only an archive depth is declared: the URL shape decides the scheme.
        assertEquals(
            "http://x/ch/video-$start-3600.m3u8",
            build("http://x/ch/video.m3u8", CatchupSpec("", null, 5)).first(),
        )
    }

    @Test
    fun `hls master playlist picks the highest bitrate variant`() {
        val master = HlsPlaylist.parse(
            """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=2000000,BANDWIDTH=2500000
            http://cdn.example.com/high/index.m3u8
            """.trimIndent(),
            "http://host/live/master.m3u8?token=1",
        )

        assertTrue(master.isMaster)
        assertEquals("http://host/live/low/index.m3u8", master.variants[0].url)
        assertEquals("http://cdn.example.com/high/index.m3u8", master.bestVariant?.url)
        assertEquals(2_500_000, master.bestVariant?.bandwidth)
    }

    @Test
    fun `hls media playlist numbers and resolves its segments`() {
        val media = HlsPlaylist.parse(
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXT-X-MEDIA-SEQUENCE:120
            #EXTINF:4.0,
            seg120.ts
            #EXTINF:3.5,
            /abs/seg121.ts?x=1
            """.trimIndent(),
            "http://host/live/ch1/index.m3u8",
        )

        assertFalse(media.isMaster)
        assertEquals(4.0, media.targetDurationSec)
        assertEquals(listOf(120L, 121L), media.segments.map { it.sequence })
        assertEquals("http://host/live/ch1/seg120.ts", media.segments[0].url)
        assertEquals("http://host/abs/seg121.ts?x=1", media.segments[1].url)
        assertEquals(3.5, media.segments[1].durationSec)
        assertFalse(media.endList || media.encrypted || media.usesInitSegment)
    }

    @Test
    fun `hls flags that prevent plain capture are detected`() {
        val encrypted = HlsPlaylist.parse("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST", "http://h/p.m3u8")
        val clear = HlsPlaylist.parse("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\na.m4s", "http://h/p.m3u8")

        assertTrue(encrypted.encrypted && encrypted.endList)
        assertFalse(clear.encrypted)
        assertTrue(clear.usesInitSegment)
        assertTrue(HlsPlaylist.looksLikePlaylist("\n#EXTM3U\n"))
        assertFalse(HlsPlaylist.looksLikePlaylist("G@\u0000\u0010"))
    }
}
