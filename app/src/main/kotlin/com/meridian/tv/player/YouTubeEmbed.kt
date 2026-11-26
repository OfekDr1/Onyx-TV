package com.meridian.tv.player

/** The page that embedded YouTube players are loaded as coming from; without it YouTube refuses with Error 153. */
const val YOUTUBE_REFERER = "https://www.youtube.com"

private val VIDEO_KEY = Regex("""(?:[?&]v=|youtu\.be/|/embed/|/shorts/|/v/)([A-Za-z0-9_-]+)""")

/** The video id of a YouTube watch, short, embed or shorts link. Null for any other address. */
fun youtubeVideoKey(url: String): String? = VIDEO_KEY.find(url)?.groupValues?.get(1)

/** The embed page for [videoKey], set to start playing at once and to hide YouTube's chrome. */
fun youtubeEmbedUrl(videoKey: String): String =
    "https://www.youtube.com/embed/$videoKey?autoplay=1&rel=0&modestbranding=1&playsinline=1"
