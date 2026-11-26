package com.meridian.data.remote

import com.meridian.data.recording.StoragePaths
import com.meridian.data.remote.jellyfin.TranscodeUrl
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QualityAndStorageTest {
    private fun queryOf(url: String): Map<String, String> =
        url.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test
    fun `quality cap replaces the server's bitrate parameters whatever their spelling`() {
        val server = "http://jf.local:8096/videos/abc/master.m3u8?DeviceId=d1&MediaSourceId=abc" +
            "&VideoCodec=h264&AudioCodec=aac&AudioBitrate=384000&VideoBitrate=139616000" +
            "&maxStreamingBitrate=140000000&PlaySessionId=s1&api_key=k#frag"

        val capped = TranscodeUrl.withCap(server, 4_000_000, 720)
        val query = queryOf(capped)

        assertTrue(capped.startsWith("http://jf.local:8096/videos/abc/master.m3u8?"))
        assertEquals("4000000", query["MaxStreamingBitrate"])
        assertEquals("3616000", query["VideoBitRate"])
        assertEquals("720", query["MaxHeight"])
        assertEquals("384000", query["AudioBitrate"])
        assertEquals("s1", query["PlaySessionId"])
        assertEquals("k", query["api_key"])
        assertFalse("VideoBitrate" in query)
        assertFalse("maxStreamingBitrate" in query)
        assertFalse('#' in capped)
    }

    @Test
    fun `quality cap is idempotent and assumes stereo audio when the url names none`() {
        val once = TranscodeUrl.withCap("http://h/Videos/1/master.m3u8?MediaSourceId=1", 1_500_000, 480)
        val twice = TranscodeUrl.withCap(once, 1_500_000, 480)

        assertEquals(once, twice)
        assertEquals("1308000", queryOf(once)["VideoBitRate"])
        assertNull(queryOf(TranscodeUrl.withCap(once, 8_000_000, null))["MaxHeight"])
    }

    @Test
    fun `video bitrate never drops to nothing`() {
        assertEquals(19_808_000, TranscodeUrl.videoBitrate(20_000_000, 192_000))
        assertEquals(300_000, TranscodeUrl.videoBitrate(400_000, 384_000))
        assertEquals(200_000, TranscodeUrl.videoBitrate(200_000, 384_000))
    }

    @Test
    fun `fallback transcode url is a capped hls master playlist`() {
        val url = TranscodeUrl.build("http://jf.local:8096/", "item 1", "src", "dev/1", "ps", 8_000_000, 1080)
        val query = queryOf(url)

        assertTrue(url.startsWith("http://jf.local:8096/Videos/item 1/master.m3u8?"))
        assertEquals("src", query["MediaSourceId"])
        assertEquals("dev%2F1", query["DeviceId"])
        assertEquals("ps", query["PlaySessionId"])
        assertEquals("8000000", query["MaxStreamingBitrate"])
        assertEquals("7808000", query["VideoBitRate"])
        assertEquals("1080", query["MaxHeight"])
        assertEquals("ts", query["SegmentContainer"])
    }

    @Test
    fun `recording locations are told apart and volumes derived from app directories`() {
        assertTrue(StoragePaths.isContentUri("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ADVR"))
        assertTrue(StoragePaths.isContentUri("  CONTENT://x/tree/y"))
        assertFalse(StoragePaths.isContentUri("/storage/1A2B-3C4D/DVR"))

        assertEquals(
            "/storage/1A2B-3C4D",
            StoragePaths.volumeRoot("/storage/1A2B-3C4D/Android/data/com.meridian.tv/files"),
        )
        assertEquals(
            "/storage/emulated/0",
            StoragePaths.volumeRoot("/storage/emulated/0/Android/data/com.meridian.tv/files"),
        )
        assertNull(StoragePaths.volumeRoot("/data/user/0/com.meridian.tv/files"))
    }

    @Test
    fun `only real volumes under storage are offered`() {
        assertTrue(StoragePaths.isVolumeName("1A2B-3C4D"))
        assertTrue(StoragePaths.isVolumeName("usb0"))
        assertFalse(StoragePaths.isVolumeName("emulated"))
        assertFalse(StoragePaths.isVolumeName("self"))
        assertFalse(StoragePaths.isVolumeName(".hidden"))
        assertFalse(StoragePaths.isVolumeName(""))
    }

    @Test
    fun `an interrupted capture finds its own document again`() {
        val name = "News - Kan 11 - 20261126-2000 [7].ts"
        assertTrue(StoragePaths.matchesDocument(name, name))
        assertTrue(StoragePaths.matchesDocument("News - Kan 11 - 20261126-2000 [7].ts.ts", name))
        assertFalse(StoragePaths.matchesDocument("News - Kan 11 - 20261126-2000 [8].ts", name))
        assertFalse(StoragePaths.matchesDocument("News - Kan 11 - 20261126-2000 [70].ts", name))
    }
}
