package com.meridian.data.remote.jellyfin

import java.net.URLEncoder

/** Makes a Jellyfin stream address usable by apps that cannot send the session's auth header. */
object ExternalStreamUrl {
    private const val API_KEY = "api_key"

    /** Appends the token as `api_key`, unless the address already carries one. */
    fun withAccessToken(url: String, token: String): String {
        val query = url.substringAfter('?', "")
        if (query.split('&').any { it.substringBefore('=').equals(API_KEY, ignoreCase = true) }) return url
        val encoded = URLEncoder.encode(token, "UTF-8")
        return if (url.contains('?')) "$url&$API_KEY=$encoded" else "$url?$API_KEY=$encoded"
    }
}
