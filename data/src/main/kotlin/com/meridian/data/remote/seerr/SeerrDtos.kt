package com.meridian.data.remote.seerr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SeerrStatusDto(
    @SerialName("version") val version: String? = null,
)

@Serializable
data class SeerrPageDto(
    @SerialName("page") val page: Int = 1,
    @SerialName("totalPages") val totalPages: Int = 1,
    @SerialName("results") val results: List<SeerrMediaDto> = emptyList(),
)

/** A movie or show as Seerr returns it in lists (`genreIds`) and in its detail pages (`genres`). */
@Serializable
data class SeerrMediaDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("mediaType") val mediaType: String? = null,
    @SerialName("title") val title: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("overview") val overview: String? = null,
    @SerialName("posterPath") val posterPath: String? = null,
    @SerialName("backdropPath") val backdropPath: String? = null,
    @SerialName("releaseDate") val releaseDate: String? = null,
    @SerialName("firstAirDate") val firstAirDate: String? = null,
    @SerialName("voteAverage") val voteAverage: Float? = null,
    @SerialName("genreIds") val genreIds: List<Int>? = null,
    @SerialName("genres") val genres: List<SeerrGenreDto>? = null,
    @SerialName("seasons") val seasons: List<SeerrSeasonDto>? = null,
    @SerialName("relatedVideos") val relatedVideos: List<SeerrVideoDto>? = null,
    @SerialName("mediaInfo") val mediaInfo: SeerrMediaInfoDto? = null,
)

/** A trailer or other video Seerr lists for a title. [url] is empty for some sites, which [key] identifies. */
@Serializable
data class SeerrVideoDto(
    @SerialName("url") val url: String? = null,
    @SerialName("key") val key: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("site") val site: String? = null,
    @SerialName("type") val type: String? = null,
)

@Serializable
data class SeerrSeasonDto(
    @SerialName("seasonNumber") val seasonNumber: Int = 0,
    @SerialName("name") val name: String? = null,
    @SerialName("episodeCount") val episodeCount: Int? = null,
    @SerialName("airDate") val airDate: String? = null,
)

@Serializable
data class SeerrMediaInfoDto(
    @SerialName("status") val status: Int? = null,
    @SerialName("seasons") val seasons: List<SeerrSeasonStatusDto>? = null,
)

/** Seerr's own record of one season: its number and availability code. */
@Serializable
data class SeerrSeasonStatusDto(
    @SerialName("seasonNumber") val seasonNumber: Int = 0,
    @SerialName("status") val status: Int? = null,
)

@Serializable
data class SeerrGenreDto(
    @SerialName("id") val id: Int,
    @SerialName("name") val name: String,
)

@Serializable
data class SeerrRequestPageDto(
    @SerialName("results") val results: List<SeerrMediaRequestDto> = emptyList(),
)

/** One request in the viewer's list. Seerr only names the title by its TMDB id here. */
@Serializable
data class SeerrMediaRequestDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("status") val status: Int? = null,
    @SerialName("media") val media: SeerrRequestMediaDto? = null,
)

@Serializable
data class SeerrRequestMediaDto(
    @SerialName("tmdbId") val tmdbId: Int? = null,
    @SerialName("mediaType") val mediaType: String? = null,
    @SerialName("status") val status: Int? = null,
    @SerialName("downloadStatus") val downloadStatus: List<SeerrDownloadDto>? = null,
)

/** One active download. Sizes are in bytes; the estimate is an ISO-8601 timestamp. */
@Serializable
data class SeerrDownloadDto(
    @SerialName("title") val title: String? = null,
    @SerialName("size") val size: Double? = null,
    @SerialName("sizeLeft") val sizeLeft: Double? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("timeLeft") val timeLeft: String? = null,
    @SerialName("estimatedCompletionTime") val estimatedCompletionTime: String? = null,
)

@Serializable
data class SeerrRequestDto(
    @SerialName("mediaType") val mediaType: String,
    @SerialName("mediaId") val mediaId: Int,
    @SerialName("seasons") val seasons: List<Int>? = null,
)
