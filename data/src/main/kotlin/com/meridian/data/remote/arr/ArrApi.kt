package com.meridian.data.remote.arr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Url

/**
 * The Radarr and Sonarr v3 API. Every call takes the full URL, since each server has its own address,
 * and the key that Seerr stores for it. See [ArrClient].
 */
interface ArrApi {
    @GET
    suspend fun titles(@Url url: String, @Header(API_KEY_HEADER) apiKey: String): List<ArrTitleDto>

    @GET
    suspend fun queue(@Url url: String, @Header(API_KEY_HEADER) apiKey: String): Response<ArrQueuePageDto>

    @GET
    suspend fun qualityProfiles(@Url url: String, @Header(API_KEY_HEADER) apiKey: String): List<ArrQualityProfileDto>

    @DELETE
    suspend fun delete(@Url url: String, @Header(API_KEY_HEADER) apiKey: String): Response<Void>
}

private const val API_KEY_HEADER = "X-Api-Key"

/**
 * A movie or series as Radarr or Sonarr lists it. [id] is the server's own id; [tmdbId] identifies the title.
 * A movie's files show in [hasFile] and [sizeOnDisk]; a series' in its [statistics].
 */
@Serializable
data class ArrTitleDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("tmdbId") val tmdbId: Int? = null,
    @SerialName("hasFile") val hasFile: Boolean? = null,
    @SerialName("sizeOnDisk") val sizeOnDisk: Long? = null,
    @SerialName("statistics") val statistics: ArrStatisticsDto? = null,
)

/** A series' file counts. [episodeFileCount] is the number of episodes that have a file. */
@Serializable
data class ArrStatisticsDto(
    @SerialName("episodeFileCount") val episodeFileCount: Int? = null,
)

/** A quality profile as Radarr or Sonarr lists it. Only its id and name are read. */
@Serializable
data class ArrQualityProfileDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("name") val name: String? = null,
)

/** One page of a download queue. Only its records are read. */
@Serializable
data class ArrQueuePageDto(
    @SerialName("records") val records: List<ArrQueueRecordDto> = emptyList(),
)

/**
 * One download in a queue. [id] is the queue entry's own id, which removes it. Sizes are in bytes; the movie or
 * series it belongs to is named by [movie] or [series] when Radarr or Sonarr knows it, or by [movieId] or [seriesId].
 */
@Serializable
data class ArrQueueRecordDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("movieId") val movieId: Int? = null,
    @SerialName("seriesId") val seriesId: Int? = null,
    @SerialName("size") val size: Double? = null,
    @SerialName("sizeleft") val sizeLeft: Double? = null,
    @SerialName("timeleft") val timeLeft: String? = null,
    @SerialName("estimatedCompletionTime") val estimatedCompletionTime: String? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("movie") val movie: ArrTitleDto? = null,
    @SerialName("series") val series: ArrTitleDto? = null,
)
