package com.meridian.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeEmbedTest {
    @Test
    fun videoKeyComesFromWatchShortEmbedAndShorts() {
        assertEquals("xyz", youtubeVideoKey("https://www.youtube.com/watch?v=xyz"))
        assertEquals("xyz", youtubeVideoKey("https://www.youtube.com/watch?feature=share&v=xyz&t=10"))
        assertEquals("abc_-9", youtubeVideoKey("https://youtu.be/abc_-9?si=tracking"))
        assertEquals("abc", youtubeVideoKey("https://www.youtube.com/embed/abc?rel=0"))
        assertEquals("abc", youtubeVideoKey("https://www.youtube.com/shorts/abc"))
    }

    @Test
    fun otherAddressesHaveNoVideoKey() {
        assertNull(youtubeVideoKey("https://vimeo.com/1"))
        assertNull(youtubeVideoKey("https://www.youtube.com/"))
    }

    @Test
    fun embedPlaysAtOnceWithoutChrome() {
        assertEquals(
            "https://www.youtube.com/embed/xyz?autoplay=1&rel=0&modestbranding=1&playsinline=1",
            youtubeEmbedUrl("xyz"),
        )
    }
}
