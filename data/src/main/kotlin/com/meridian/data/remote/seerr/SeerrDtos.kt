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
    @SerialName("mediaInfo") val mediaInfo: SeerrMediaInfoDto? = null,
)

@Serializable
data class SeerrMediaInfoDto(
    @SerialName("status") val status: Int? = null,
)

@Serializable
data class SeerrGenreDto(
    @SerialName("id") val id: Int,
    @SerialName("name") val name: String,
)

@Serializable
data class SeerrRequestDto(
    @SerialName("mediaType") val mediaType: String,
    @SerialName("mediaId") val mediaId: Int,
)
