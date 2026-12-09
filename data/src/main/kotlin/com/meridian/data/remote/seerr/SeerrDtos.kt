@file:OptIn(ExperimentalSerializationApi::class)

package com.meridian.data.remote.seerr

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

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
    @SerialName("originalLanguage") val originalLanguage: String? = null,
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
    @SerialName("credits") val credits: SeerrCreditsDto? = null,
    /** The collection a movie belongs to: its id, name and artwork. Its `parts` come from the collection endpoint. */
    @SerialName("collection") val collection: SeerrCollectionDto? = null,
    /** TMDB's name for the same reference, read when [collection] gives no id. */
    @SerialName("belongs_to_collection") val belongsToCollection: SeerrCollectionDto? = null,
)

/** A movie collection as Seerr returns it: `parts` is filled in by the collection endpoint, not by a movie's page. */
@Serializable
data class SeerrCollectionDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("parts") val parts: List<SeerrMediaDto> = emptyList(),
)

/** The cast list of a title's detail page. */
@Serializable
data class SeerrCreditsDto(
    @SerialName("cast") val cast: List<SeerrCastDto> = emptyList(),
)

/** An actor's TMDB details. [profilePath] is the portrait path. Seerr gives no credits here. */
@Serializable
data class SeerrPersonDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("biography") val biography: String? = null,
    @SerialName("profilePath") val profilePath: String? = null,
)

/** Everything an actor appears in. Only [cast] is shown, as the films and shows they played in. */
@Serializable
data class SeerrCombinedCreditsDto(
    @SerialName("cast") val cast: List<SeerrMediaDto> = emptyList(),
)

/** One actor: [character] is the role played and [profilePath] the TMDB portrait path. */
@Serializable
data class SeerrCastDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("character") val character: String? = null,
    @SerialName("profilePath") val profilePath: String? = null,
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

/** Seerr's record of a title. [id] is the media id that Radarr or Sonarr is told to delete. */
@Serializable
data class SeerrMediaInfoDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("status") val status: Int? = null,
    /** The Jellyfin item the title is in the library as, once Seerr has synced it. */
    @SerialName("jellyfinMediaId") val jellyfinMediaId: String? = null,
    @SerialName("seasons") val seasons: List<SeerrSeasonStatusDto>? = null,
    @SerialName("requests") val requests: List<SeerrRequestRefDto>? = null,
    @SerialName("downloadStatus") @JsonNames("download_status") val downloadStatus: List<SeerrDownloadDto>? = null,
    @SerialName("downloadStatus4k") @JsonNames("download_status_4k") val downloadStatus4k: List<SeerrDownloadDto>? = null,
)

/** A request the viewer or anyone else made for a title, as listed in `mediaInfo.requests`. */
@Serializable
data class SeerrRequestRefDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("status") val status: Int? = null,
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
    @SerialName("downloadStatus") @JsonNames("download_status") val downloadStatus: List<SeerrDownloadDto>? = null,
    @SerialName("downloadStatus4k") @JsonNames("download_status_4k") val downloadStatus4k: List<SeerrDownloadDto>? = null,
)

/** One active download. Sizes are in bytes, which can exceed 2 GB; the estimate is an ISO-8601 timestamp. */
@Serializable
data class SeerrDownloadDto(
    @SerialName("title") val title: String? = null,
    @SerialName("size") val size: Double? = null,
    @SerialName("sizeLeft") @JsonNames("size_left") val sizeLeft: Double? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("timeLeft") @JsonNames("time_left") val timeLeft: String? = null,
    @SerialName("estimatedCompletionTime") @JsonNames("estimated_completion_time") val estimatedCompletionTime: String? = null,
)

@Serializable
data class SeerrRequestDto(
    @SerialName("mediaType") val mediaType: String,
    @SerialName("mediaId") val mediaId: Int,
    @SerialName("seasons") val seasons: List<Int>? = null,
    @SerialName("serverId") val serverId: Int? = null,
    @SerialName("profileId") val profileId: Int? = null,
    @SerialName("rootFolder") val rootFolder: String? = null,
    /** The Seerr user the request is made as. Null lets Seerr use its default. */
    @SerialName("userId") val userId: Int? = null,
)

@Serializable
data class SeerrUserPageDto(
    @SerialName("results") val results: List<SeerrUserDto> = emptyList(),
)

@Serializable
data class SeerrUserDto(
    @SerialName("id") val id: Int,
    @SerialName("username") val username: String? = null,
    @SerialName("displayName") val displayName: String? = null,
    @SerialName("jellyfinUsername") val jellyfinUsername: String? = null,
    @SerialName("email") val email: String? = null,
)

/**
 * A Radarr or Sonarr server. The list endpoint leaves out [profiles] and [rootFolders]; the detail endpoint fills them.
 * The settings endpoint also gives the connection fields, which tell the app where the server listens and its API key.
 */
@Serializable
data class SeerrServiceDto(
    @SerialName("id") val id: Int,
    @SerialName("name") val name: String? = null,
    @SerialName("isDefault") val isDefault: Boolean = false,
    @SerialName("activeProfileId") val activeProfileId: Int? = null,
    @SerialName("activeDirectory") val activeDirectory: String? = null,
    @SerialName("profiles") val profiles: List<SeerrQualityProfileDto> = emptyList(),
    @SerialName("rootFolders") val rootFolders: List<SeerrRootFolderDto> = emptyList(),
    @SerialName("server") val server: SeerrServiceBodyDto? = null,
    @SerialName("hostname") val hostname: String? = null,
    @SerialName("port") val port: Int? = null,
    @SerialName("useSsl") val useSsl: Boolean = false,
    @SerialName("baseUrl") val baseUrl: String? = null,
    @SerialName("apiKey") val apiKey: String? = null,
)

/** A nested `server` object some Seerr versions wrap the profiles and folders in. */
@Serializable
data class SeerrServiceBodyDto(
    @SerialName("profiles") val profiles: List<SeerrQualityProfileDto> = emptyList(),
    @SerialName("rootFolders") val rootFolders: List<SeerrRootFolderDto> = emptyList(),
)

@Serializable
data class SeerrQualityProfileDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("name") val name: String? = null,
)

@Serializable
data class SeerrRootFolderDto(
    @SerialName("id") val id: Int? = null,
    @SerialName("path") val path: String? = null,
)
