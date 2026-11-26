package com.meridian.domain.logic

import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceField
import com.meridian.domain.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceInputTest {
    @Test
    fun `server urls gain a scheme and lose trailing noise`() {
        assertEquals("http://tv.example.com:8080", SourceInput.normalizeXtreamUrl(" tv.example.com:8080/ "))
        assertEquals("https://tv.example.com", SourceInput.normalizeXtreamUrl("https://tv.example.com///"))
        assertEquals(
            "http://tv.example.com:8080",
            SourceInput.normalizeXtreamUrl("http://tv.example.com:8080/player_api.php?username=a&password=b"),
        )
        assertEquals(
            "http://tv.example.com/panel",
            SourceInput.normalizeXtreamUrl("http://tv.example.com/panel/get.php?username=a"),
        )
        assertEquals("", SourceInput.normalizeXtreamUrl("   "))
        assertEquals("http://192.168.1.10:8096/jellyfin", SourceInput.normalizeBaseUrl("192.168.1.10:8096/jellyfin/"))
    }

    @Test
    fun `credentials are read from a pasted playlist link`() {
        val parsed = SourceInput.parseXtreamUrl(
            "http://tv.example.com:8080/get.php?username=jo%40n&password=p%26ss&type=m3u_plus&output=ts",
        )

        assertEquals(XtreamCredentials("http://tv.example.com:8080", "jo@n", "p&ss"), parsed)
        assertNull(SourceInput.parseXtreamUrl("http://tv.example.com:8080"))
        assertNull(SourceInput.parseXtreamUrl("http://tv.example.com/get.php?username=only"))
    }

    @Test
    fun `xtream draft fills credentials and name from a pasted link`() {
        val draft = SourceInput.normalize(
            SourceDraft(
                type = SourceType.XTREAM,
                serverUrl = "http://tv.example.com:8080/get.php?username=joan&password=secret&type=m3u_plus",
            ),
        )

        assertEquals("http://tv.example.com:8080", draft.serverUrl)
        assertEquals("joan", draft.username)
        assertEquals("secret", draft.password)
        assertEquals("tv.example.com", draft.name)
        assertTrue(SourceInput.validate(draft).isEmpty())
    }

    @Test
    fun `typed credentials win over ones embedded in the url`() {
        val draft = SourceInput.normalize(
            SourceDraft(
                name = " Home ",
                type = SourceType.XTREAM,
                serverUrl = "tv.example.com/get.php?username=old&password=old",
                username = " new ",
                password = " keep spaces ",
            ),
        )

        assertEquals("Home", draft.name)
        assertEquals("new", draft.username)
        assertEquals(" keep spaces ", draft.password)
    }

    @Test
    fun `playlist draft keeps its query string and clears xtream fields`() {
        val draft = SourceInput.normalize(
            SourceDraft(
                type = SourceType.M3U,
                serverUrl = "leftover",
                username = "leftover",
                playlistUrl = " lists.example.org/tv.m3u?token=abc ",
                epgUrl = "epg.example.org/guide.xml.gz",
            ),
        )

        assertEquals("http://lists.example.org/tv.m3u?token=abc", draft.playlistUrl)
        assertEquals("http://epg.example.org/guide.xml.gz", draft.epgUrl)
        assertEquals("", draft.serverUrl)
        assertEquals("", draft.username)
        assertEquals("lists.example.org", draft.name)
        assertTrue(SourceInput.validate(draft).isEmpty())
    }

    @Test
    fun `missing and malformed fields are reported`() {
        val xtream = SourceInput.normalize(SourceDraft(type = SourceType.XTREAM))
        assertEquals(
            setOf(SourceField.NAME, SourceField.SERVER_URL, SourceField.USERNAME, SourceField.PASSWORD),
            SourceInput.validate(xtream),
        )

        val playlist = SourceInput.normalize(
            SourceDraft(name = "Lists", type = SourceType.M3U, playlistUrl = "ftp://x/y.m3u", epgUrl = "ht tp://bad"),
        )
        assertEquals(setOf(SourceField.PLAYLIST_URL, SourceField.EPG_URL), SourceInput.validate(playlist))
    }

    @Test
    fun `only http and https urls with a host are accepted`() {
        assertTrue(SourceInput.isHttpUrl("http://a.b/c"))
        assertTrue(SourceInput.isHttpUrl("HTTPS://a.b"))
        assertFalse(SourceInput.isHttpUrl("rtmp://a.b/c"))
        assertFalse(SourceInput.isHttpUrl("http://"))
        assertFalse(SourceInput.isHttpUrl("not a url"))
        assertFalse(SourceInput.isHttpUrl(""))
    }
}
