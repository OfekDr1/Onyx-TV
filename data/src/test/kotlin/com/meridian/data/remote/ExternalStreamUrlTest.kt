package com.meridian.data.remote

import com.meridian.data.remote.jellyfin.ExternalStreamUrl
import kotlin.test.assertEquals
import org.junit.Test

class ExternalStreamUrlTest {
    @Test
    fun addsTokenAsFirstQueryParameter() {
        val url = ExternalStreamUrl.withAccessToken("https://jf.example/Videos/1/stream?static=true", "abc")
        assertEquals("https://jf.example/Videos/1/stream?static=true&api_key=abc", url)
    }

    @Test
    fun addsTokenWhenNoQueryExists() {
        val url = ExternalStreamUrl.withAccessToken("https://jf.example/Videos/1/master.m3u8", "abc")
        assertEquals("https://jf.example/Videos/1/master.m3u8?api_key=abc", url)
    }

    @Test
    fun keepsAnExistingKeyUnchanged() {
        val original = "https://jf.example/a?API_KEY=old&x=1"
        assertEquals(original, ExternalStreamUrl.withAccessToken(original, "new"))
    }

    @Test
    fun encodesTheToken() {
        val url = ExternalStreamUrl.withAccessToken("https://jf.example/a", "a b&c")
        assertEquals("https://jf.example/a?api_key=a+b%26c", url)
    }
}
