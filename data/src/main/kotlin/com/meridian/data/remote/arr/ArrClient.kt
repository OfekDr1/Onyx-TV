package com.meridian.data.remote.arr

import android.util.Log
import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.remote.seerr.SeerrApiFactory
import com.meridian.domain.model.SeerrQualityProfile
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

    /** Every quality profile of one Radarr or Sonarr server, read from the server itself. Empty when the server is not reachable. */
    suspend fun qualityProfiles(settings: SeerrSettings, isMovie: Boolean, serverId: Int): List<SeerrQualityProfile> {
        val connection = connections(settings, isMovie).firstOrNull { it.id == serverId } ?: return emptyList()
        return api.qualityProfiles("${connection.baseUrl}/api/v3/qualityprofile", connection.apiKey).mapNotNull { profile ->
            SeerrQualityProfile(profile.id ?: return@mapNotNull null, profile.name.orEmpty())
        }
    }

    /**
     * The queue entries for [tmdbId] across every server of that kind. A server that cannot be reached,
     * or a Seerr that cannot list its servers, contributes nothing, since the queue is only a fallback.
     */
    suspend fun queuedFor(settings: SeerrSettings, isMovie: Boolean, tmdbId: Int): List<ArrQueueRecordDto> {
        val connections = ignoringFailures(emptyList<ArrConnection>()) { connections(settings, isMovie) }
        return connections.flatMap { connection ->
            ignoringFailures(emptyList<ArrQueueRecordDto>()) { queueMatches(connection, isMovie, tmdbId) }
        }
    }

    /**
     * Whether Radarr (movies) or Sonarr (shows) already holds files for [tmdbId] on any server. A movie counts
     * once it has a file on disk; a show counts once one of its episodes has a file. A server that cannot be
     * reached contributes nothing, since this only confirms availability.
     */
    suspend fun hasFiles(settings: SeerrSettings, isMovie: Boolean, tmdbId: Int): Boolean =
        ignoringFailures(false) {
            connections(settings, isMovie).any { connection ->
                titlesOf(connection, isMovie, tmdbId).any { title ->
                    if (isMovie) {
                        title.hasFile == true || (title.sizeOnDisk ?: 0L) > 0L
                    } else {
                        (title.statistics?.episodeFileCount ?: 0) > 0
                    }
                }
            }
        }

    /**
     * Removes the title from every server that holds it, with its files. For each server the title's
     * queue entry is removed first, with its torrent or download, and then the title itself. A step that
     * fails does not stop the others; the first failure is thrown once every server has been tried.
     */
    suspend fun removeTitle(settings: SeerrSettings, isMovie: Boolean, tmdbId: Int) {
        var failure: Throwable? = null
        suspend fun step(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        connections(settings, isMovie).forEach { connection ->
            var queued = emptyList<ArrQueueRecordDto>()
            step { queued = queueMatches(connection, isMovie, tmdbId) }
            queued.forEach { record ->
                record.id?.let { id ->
                    step { delete("${connection.baseUrl}/api/v3/queue/$id?removeFromClient=true&blocklist=false", connection) }
                }
            }
            step {
                titlesOf(connection, isMovie, tmdbId).forEach { title ->
                    title.id?.let { id ->
                        step { delete("${connection.baseUrl}/api/v3/${kind(isMovie)}/$id?deleteFiles=true", connection) }
                    }
                }
            }
        }
        failure?.let { throw it }
    }

    /** The queue entries that belong to [tmdbId] on one server, by its TMDB id or by the server's own id for the title. */
    private suspend fun queueMatches(connection: ArrConnection, isMovie: Boolean, tmdbId: Int): List<ArrQueueRecordDto> {
        val internalId = titlesOf(connection, isMovie, tmdbId).firstOrNull()?.id
        val include = if (isMovie) "includeMovie=true&includeUnknownMovieItems=true" else "includeSeries=true&includeUnknownSeriesItems=true"
        val url = "${connection.baseUrl}/api/v3/queue?$include&pageSize=$QUEUE_PAGE_SIZE"
        val response = api.queue(url, connection.apiKey)
        val records = response.body()?.records.orEmpty()
        val matched = records.filter { record ->
            ArrMapper.tmdbIdOf(record) == tmdbId || (internalId != null && internalIdOf(record, isMovie) == internalId)
        }
        Log.d(
            "SeerrETA",
            "arrUrl=${connection.baseUrl} status=${response.code()} queue=${records.size} " +
                "tmdbId=$tmdbId arrId=$internalId matched=${matched.map { it.id }}",
        )
        if (!response.isSuccessful) {
            Log.e("SeerrETA", "arrUrl=${connection.baseUrl} queue failed with status=${response.code()}")
            throw AppException(httpError(response.code()))
        }
        return matched
    }

    private fun internalIdOf(record: ArrQueueRecordDto, isMovie: Boolean): Int? = if (isMovie) record.movieId else record.seriesId

    /** The titles on one server that match [tmdbId]. Sonarr lists every series, so the TMDB id is checked here too. */
    private suspend fun titlesOf(connection: ArrConnection, isMovie: Boolean, tmdbId: Int): List<ArrTitleDto> =
        api.titles(titlesUrl(connection, isMovie, tmdbId), connection.apiKey).filter { it.tmdbId == tmdbId }

    /** Deletes one item. A 404 means it is already gone, which counts as deleted. */
    private suspend fun delete(url: String, connection: ArrConnection) {
        val response = api.delete(url, connection.apiKey)
        if (!response.isSuccessful && response.code() != HTTP_NOT_FOUND) {
            throw AppException(httpError(response.code()))
        }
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
        Log.e("SeerrETA", "Arr request failed: ${e.message}", e)
        fallback
    }

    private companion object {
        const val RADARR_PORT = 7878
        const val SONARR_PORT = 8989
        const val QUEUE_PAGE_SIZE = 50
        const val HTTP_NOT_FOUND = 404
    }
}
