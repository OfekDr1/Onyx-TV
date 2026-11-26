package com.meridian.domain.logic

import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceField
import com.meridian.domain.model.SourceType
import java.net.URI
import java.net.URLDecoder

data class XtreamCredentials(val serverUrl: String, val username: String, val password: String)

/** Cleans up what people actually type or paste into the source and server forms. */
object SourceInput {
    private val xtreamEndpoints = listOf("/player_api.php", "/panel_api.php", "/get.php", "/xmltv.php")

    /** Adds a missing scheme and removes any query, fragment and trailing slash. */
    fun normalizeBaseUrl(input: String): String {
        var url = input.trim()
        if (url.isEmpty()) return ""
        if (!url.contains("://")) url = "http://$url"
        url = url.substringBefore('#').substringBefore('?')
        return url.trimEnd('/')
    }

    /** [normalizeBaseUrl], additionally cutting a pasted Xtream endpoint back to the panel root. */
    fun normalizeXtreamUrl(input: String): String {
        var url = normalizeBaseUrl(input)
        val lower = url.lowercase()
        for (endpoint in xtreamEndpoints) {
            val index = lower.indexOf(endpoint)
            if (index >= 0) {
                url = url.substring(0, index)
                break
            }
        }
        return url.trimEnd('/')
    }

    /** Reads the credentials out of a pasted `get.php?username=…&password=…` style link. */
    fun parseXtreamUrl(input: String): XtreamCredentials? {
        val query = input.trim().substringBefore('#').substringAfter('?', "")
        if (query.isEmpty()) return null
        val params = HashMap<String, String>()
        for (pair in query.split('&')) {
            val key = pair.substringBefore('=').lowercase()
            if (key.isEmpty() || !pair.contains('=')) continue
            params[key] = decode(pair.substringAfter('='))
        }
        val username = params["username"].orEmpty()
        val password = params["password"].orEmpty()
        if (username.isEmpty() || password.isEmpty()) return null
        return XtreamCredentials(normalizeXtreamUrl(input), username, password)
    }

    fun isHttpUrl(value: String): Boolean = try {
        val uri = URI(value.trim())
        val scheme = uri.scheme?.lowercase()
        (scheme == "http" || scheme == "https") && !uri.host.isNullOrEmpty()
    } catch (_: Exception) {
        false
    }

    fun hostOf(url: String): String? = try {
        URI(url.trim()).host?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun normalize(draft: SourceDraft): SourceDraft = when (draft.type) {
        SourceType.XTREAM -> {
            val pasted = if (draft.username.isBlank() || draft.password.isBlank()) {
                parseXtreamUrl(draft.serverUrl)
            } else {
                null
            }
            val serverUrl = normalizeXtreamUrl(draft.serverUrl)
            draft.copy(
                name = draft.name.trim().ifEmpty { hostOf(serverUrl).orEmpty() },
                serverUrl = serverUrl,
                username = draft.username.trim().ifEmpty { pasted?.username.orEmpty() },
                password = draft.password.ifBlank { pasted?.password.orEmpty() },
                playlistUrl = "",
                epgUrl = withScheme(draft.epgUrl),
            )
        }

        SourceType.M3U -> {
            val playlistUrl = withScheme(draft.playlistUrl)
            draft.copy(
                name = draft.name.trim().ifEmpty { hostOf(playlistUrl).orEmpty() },
                serverUrl = "",
                username = "",
                password = "",
                playlistUrl = playlistUrl,
                epgUrl = withScheme(draft.epgUrl),
            )
        }
    }

    /** Fields of an already normalized draft that cannot be used as they are. */
    fun validate(draft: SourceDraft): Set<SourceField> {
        val invalid = LinkedHashSet<SourceField>()
        if (draft.name.isBlank()) invalid += SourceField.NAME
        when (draft.type) {
            SourceType.XTREAM -> {
                if (!isHttpUrl(draft.serverUrl)) invalid += SourceField.SERVER_URL
                if (draft.username.isBlank()) invalid += SourceField.USERNAME
                if (draft.password.isBlank()) invalid += SourceField.PASSWORD
            }

            SourceType.M3U -> {
                if (!isHttpUrl(draft.playlistUrl)) invalid += SourceField.PLAYLIST_URL
            }
        }
        if (draft.epgUrl.isNotBlank() && !isHttpUrl(draft.epgUrl)) invalid += SourceField.EPG_URL
        return invalid
    }

    private fun withScheme(input: String): String {
        val url = input.trim()
        return if (url.isEmpty() || url.contains("://")) url else "http://$url"
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }
}
