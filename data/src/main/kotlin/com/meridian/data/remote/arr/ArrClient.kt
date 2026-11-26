package com.meridian.data.remote.arr

import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.remote.seerr.SeerrApiFactory
import com.meridian.domain.model.SeerrSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * Talks to the Radarr and Sonarr servers that Seerr is set up with, directly rather than through Seerr.
 * Seerr supplies each server's address and key; the device reaches the server over the LAN.
 */
@Singleton
class ArrClient @Inject constructor(
    private val api: ArrApi,
    private val seerr: SeerrApiFactory,
) {
    /** The Radarr (movies) or Sonarr (shows) servers, each at an address this device can reach. */
    suspend fun connections(settings: SeerrSettings, isMovie: Boolean): List<ArrConnection> {
        val servers = seerr.create(settings).let { if (isMovie) it.radarrSettings() else it.sonarrSettings() }
        return servers.mapNotNull { server ->
            val apiKey = server.apiKey?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val port = server.port ?: if (isMovie) RADARR_PORT else SONARR_PORT
            val baseUrl = ArrUrls.resolve(server.hostname, port, server.useSsl, server.baseUrl, settings.serverUrl)
                ?: return@mapNotNull null
            ArrConnection(server.id, baseUrl, apiKey)
        }
    }

    /**
     * The queue entries for [tmdbId] across every server of that kind. A server that cannot be reached,
     * or a Seerr that cannot list its servers, contributes nothing, since the queue is only a fallback.
     */
    suspend fun queuedFor(settings: SeerrSettings, isMovie: Boolean, tmdbId: Int): List<ArrQueueRecordDto> {
        val connections = ignoringFailures(emptyList<ArrConnection>()) { connections(settings, isMovie) }
        return connections.flatMap { connection ->
            ignoringFailures(emptyList<ArrQueueRecordDto>()) { queue(connection, isMovie) }
        }.filter { ArrMapper.tmdbIdOf(it) == tmdbId }
    }

    /**
     * Deletes the title, with its files, from every server that holds it. Deleting cancels its download.
     * A title that no server holds is already removed. Stops at the first failure.
     */
    suspend fun removeTitle(settings: SeerrSettings, isMovie: Boolean, tmdbId: Int) {
        connections(settings, isMovie).forEach { connection ->
            val titles = api.titles(titlesUrl(connection, isMovie, tmdbId), connection.apiKey)
            titles.filter { it.tmdbId == tmdbId }.forEach { title ->
                val id = title.id ?: return@forEach
                val url = "${connection.baseUrl}/api/v3/${kind(isMovie)}/$id?deleteFiles=true"
                val response = api.deleteTitle(url, connection.apiKey)
                if (!response.isSuccessful && response.code() != HTTP_NOT_FOUND) {
                    throw AppException(httpError(response.code()))
                }
            }
        }
    }

    private suspend fun queue(connection: ArrConnection, isMovie: Boolean): List<ArrQueueRecordDto> {
        val include = if (isMovie) "includeUnknownMovieItems" else "includeUnknownSeriesItems"
        val url = "${connection.baseUrl}/api/v3/queue?$include=true&pageSize=$QUEUE_PAGE_SIZE"
        return api.queue(url, connection.apiKey).records
    }

    private fun titlesUrl(connection: ArrConnection, isMovie: Boolean, tmdbId: Int): String =
        if (isMovie) "${connection.baseUrl}/api/v3/movie?tmdbId=$tmdbId" else "${connection.baseUrl}/api/v3/series"

    private fun kind(isMovie: Boolean): String = if (isMovie) "movie" else "series"

    /** Runs [block], giving [fallback] when it fails. Cancellation still propagates. */
    private inline fun <T> ignoringFailures(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fallback
    }

    private companion object {
        const val RADARR_PORT = 7878
        const val SONARR_PORT = 8989
        const val QUEUE_PAGE_SIZE = 50
        const val HTTP_NOT_FOUND = 404
    }
}
