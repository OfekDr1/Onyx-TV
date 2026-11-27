package com.meridian.data.remote.arr

import java.net.URI

/** A Radarr or Sonarr server that this device can reach directly: its address without a trailing slash, and its key. */
data class ArrConnection(val id: Int, val baseUrl: String, val apiKey: String)

object ArrUrls {
    private const val LOCALHOST = "localhost"
    private const val LOOPBACK = "127.0.0.1"

    /**
     * Builds the address of an Arr server from the host, port and base path that Seerr stores. Seerr stores
     * the host as seen from its own side: `localhost`, a loopback address, a bare Docker container name, or a
     * Docker bridge address (172.16.0.0–172.31.255.255, or 10.x.x.x when Seerr is on 192.168.x.x). None of
     * those reach this device, so the host of the configured Seerr server is used instead. The port and base
     * path are kept. Null when no host can be found.
     */
    fun resolve(hostname: String?, port: Int, useSsl: Boolean, baseUrl: String?, seerrServerUrl: String): String? {
        val host = hostname?.trim().orEmpty()
        val seerr = seerrHost(seerrServerUrl)
        val reachableHost = if (isSeerrSideOnly(host) || isDockerBridge(host, seerr)) seerr else host
        if (reachableHost.isNullOrEmpty()) return null
        val path = baseUrl?.trim()?.trim('/')?.takeIf { it.isNotEmpty() }?.let { "/$it" }.orEmpty()
        val scheme = if (useSsl) "https" else "http"
        return "$scheme://$reachableHost:$port$path"
    }

    /** A name without a dot is a container name or localhost, and a loopback address is Seerr's own machine. */
    private fun isSeerrSideOnly(host: String): Boolean =
        host.equals(LOCALHOST, ignoreCase = true) || host == LOOPBACK || !host.contains('.')

    /**
     * A private address on Docker's bridge network. 172.16.0.0–172.31.255.255 always qualifies; 10.x.x.x
     * qualifies when the Seerr server sits on a 192.168.x.x LAN, where Docker typically hands out 10.x.x.x.
     */
    private fun isDockerBridge(host: String, seerrHost: String?): Boolean {
        val parts = host.split('.')
        if (parts.size != IPV4_PARTS) return false
        val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return false }
        return (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 10 && seerrHost?.startsWith("192.168.") == true)
    }

    private fun seerrHost(serverUrl: String): String? = runCatching { URI(serverUrl.trim()).host }.getOrNull()

    private const val IPV4_PARTS = 4
}
