package com.meridian.data.remote.seerr

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.ActiveDownload
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.CollectionPart
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DownloadStatus
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.SeerrRootFolder
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.model.TvSeason
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Turns Seerr responses into domain titles. Artwork is served by TMDB at fixed sizes. */
object SeerrMapper {
    private const val POSTER_BASE = "https://image.tmdb.org/t/p/w500"
    private const val BACKDROP_BASE = "https://image.tmdb.org/t/p/w780"
    private const val PROFILE_BASE = "https://image.tmdb.org/t/p/w185"
    private const val PORTRAIT_BASE = "https://image.tmdb.org/t/p/w342"
    private const val CAST_LIMIT = 15

    /** Returns null for anything that is not a movie or show, such as a person in a search. */
    fun item(dto: SeerrMediaDto, fallbackType: DiscoverMediaType? = null, nowMillis: Long = System.currentTimeMillis()): DiscoverItem? {
        val type = DiscoverMediaType.fromWire(dto.mediaType) ?: fallbackType ?: return null
        val tmdbId = dto.id ?: return null
        val info = dto.mediaInfo
        val downloads = activeDownloads(downloadsOf(info))
        return DiscoverItem(
            mediaType = type,
            tmdbId = tmdbId,
            title = dto.title ?: dto.name ?: "",
            overview = dto.overview?.takeIf { it.isNotBlank() },
            year = (dto.releaseDate ?: dto.firstAirDate)?.take(4)?.toIntOrNull(),
            rating = dto.voteAverage?.takeIf { it > 0f },
            posterUrl = dto.posterPath?.let { POSTER_BASE + it },
            backdropUrl = dto.backdropPath?.let { BACKDROP_BASE + it },
            status = DiscoverRules.statusFromSeerr(info?.status),
            genreIds = dto.genreIds ?: dto.genres?.map { it.id }.orEmpty(),
            originalLanguage = dto.originalLanguage?.takeIf { it.isNotBlank() },
            seasons = seasons(dto),
            trailerUrl = trailerUrl(dto.relatedVideos),
            requestIds = info?.requests.orEmpty()
                .filter { DiscoverRules.isActiveRequest(it.status) }
                .mapNotNull { it.id },
            downloads = downloads,
            download = download(downloads, nowMillis),
            mediaId = info?.id,
            requestProgress = DiscoverRules.itemRequestProgress(info?.status, downloads.isNotEmpty()),
            releaseDate = dto.releaseDate?.takeIf { it.isNotBlank() },
            cast = cast(dto.credits),
            jellyfinItemId = info?.jellyfinMediaId?.takeIf { it.isNotBlank() },
        )
    }

    /** The top-billed actors of a title, with their TMDB portraits. Actors without an id or name are left out. */
    fun cast(credits: SeerrCreditsDto?): List<CastMember> = credits?.cast.orEmpty()
        .mapNotNull { dto ->
            val id = dto.id ?: return@mapNotNull null
            val name = dto.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CastMember(
                id = id.toString(),
                name = name,
                character = dto.character?.takeIf { it.isNotBlank() },
                profileImageUrl = dto.profilePath?.takeIf { it.isNotBlank() }?.let { PROFILE_BASE + it },
            )
        }
        .take(CAST_LIMIT)

    /** Every download Seerr lists for a title, in 1080p and 4K. */
    fun downloadsOf(info: SeerrMediaInfoDto?): List<SeerrDownloadDto> =
        info?.downloadStatus.orEmpty() + info?.downloadStatus4k.orEmpty()

    /** The request's own downloads when it lists any, otherwise the title's downloads from its detail call. */
    fun requestDownloads(dto: SeerrMediaRequestDto, detailDownloads: List<SeerrDownloadDto>): List<SeerrDownloadDto> {
        val media = dto.media
        val own = media?.downloadStatus.orEmpty() + media?.downloadStatus4k.orEmpty()
        return own.ifEmpty { detailDownloads }
    }

    fun activeDownloads(dtos: List<SeerrDownloadDto>): List<ActiveDownload> = dtos.map {
        ActiveDownload(
            size = it.size,
            sizeLeft = it.sizeLeft,
            timeLeft = it.timeLeft,
            estimatedCompletionMillis = millisOf(it.estimatedCompletionTime),
            sizeBytes = it.size?.toLong() ?: 0L,
            sizeLeftBytes = it.sizeLeft?.toLong() ?: 0L,
            status = it.status,
        )
    }

    fun user(dto: SeerrUserDto): SeerrUser = SeerrUser(
        id = dto.id,
        displayName = listOf(dto.displayName, dto.username, dto.jellyfinUsername, dto.email)
            .firstOrNull { !it.isNullOrBlank() } ?: "#${dto.id}",
        username = dto.username?.takeIf { it.isNotBlank() },
        jellyfinUsername = dto.jellyfinUsername?.takeIf { it.isNotBlank() },
    )

    /** A Radarr or Sonarr server with its profiles and root folders. Entries without an id are left out. */
    fun server(dto: SeerrServiceDto): SeerrServer = SeerrServer(
        id = dto.id,
        name = dto.name.orEmpty(),
        isDefault = dto.isDefault,
        activeProfileId = dto.activeProfileId,
        activeDirectory = dto.activeDirectory?.takeIf { it.isNotBlank() },
        profiles = dto.profiles.ifEmpty { dto.server?.profiles.orEmpty() }.mapNotNull { profile ->
            SeerrQualityProfile(profile.id ?: return@mapNotNull null, profile.name.orEmpty())
        },
        rootFolders = dto.rootFolders.ifEmpty { dto.server?.rootFolders.orEmpty() }.mapNotNull { folder ->
            SeerrRootFolder(folder.id ?: return@mapNotNull null, folder.path.orEmpty())
        },
    )

    /**
     * The best YouTube trailer: a trailer first, then a teaser, then any YouTube video. Seerr may
     * leave the URL empty, so it is built from the key when needed.
     */
    fun trailerUrl(videos: List<SeerrVideoDto>?): String? {
        val list = videos.orEmpty()
        fun youtube(v: SeerrVideoDto) = v.site.equals("YouTube", ignoreCase = true)
        val pick = list.firstOrNull { youtube(it) && it.type.equals("Trailer", ignoreCase = true) }
            ?: list.firstOrNull { youtube(it) && it.type.equals("Teaser", ignoreCase = true) }
            ?: list.firstOrNull(::youtube)
            ?: return null
        val url = pick.url?.takeIf { it.startsWith("http", ignoreCase = true) }
        return url ?: pick.key?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/watch?v=$it" }
    }

    /**
     * Regular seasons only (Specials, number 0, are left out). Names, episode counts and air dates
     * come from the show's season list; each season's availability comes from `mediaInfo.seasons`.
     */
    private fun seasons(dto: SeerrMediaDto): List<TvSeason> {
        val statuses = dto.mediaInfo?.seasons.orEmpty().associate { it.seasonNumber to it.status }
        return dto.seasons.orEmpty()
            .filter { it.seasonNumber >= 1 }
            .sortedBy { it.seasonNumber }
            .map {
                TvSeason(
                    seasonNumber = it.seasonNumber,
                    name = it.name.orEmpty(),
                    episodeCount = it.episodeCount ?: 0,
                    airDate = it.airDate?.takeIf { date -> date.isNotBlank() },
                    status = DiscoverRules.statusFromSeerr(statuses[it.seasonNumber]),
                )
            }
    }

    fun items(dtos: List<SeerrMediaDto>, fallbackType: DiscoverMediaType? = null): List<DiscoverItem> =
        dtos.mapNotNull { item(it, fallbackType) }

    fun page(dto: SeerrPageDto, fallbackType: DiscoverMediaType? = null): DiscoverPage =
        DiscoverPage(items(dto.results, fallbackType), dto.page, dto.totalPages)

    /**
     * An actor's page. Each title appears once, Hebrew originals are left out, and both lists run newest first.
     * Titles without a release year sort last.
     */
    fun person(personId: Int, details: SeerrPersonDto, credits: SeerrCombinedCreditsDto): PersonDetail {
        val titles = items(credits.cast)
            .filterNot { DiscoverRules.isHebrewOriginal(it.originalLanguage) }
            .distinctBy { it.mediaType to it.tmdbId }
            .sortedByDescending { it.year ?: 0 }
        return PersonDetail(
            id = personId,
            name = details.name.orEmpty(),
            biography = details.biography?.trim()?.takeIf { it.isNotEmpty() },
            profileImageUrl = details.profilePath?.takeIf { it.isNotBlank() }?.let { PORTRAIT_BASE + it },
            movies = titles.filter { it.mediaType == DiscoverMediaType.MOVIE },
            tvShows = titles.filter { it.mediaType == DiscoverMediaType.TV },
        )
    }

    /**
     * A request with its download progress. [details] supplies the title and poster, which the
     * request itself does not carry. The request's own downloads are used when it lists any;
     * otherwise [detailDownloads] from the title's detail call are used, and failing those, the
     * [liveDownloads] that Radarr or Sonarr's queue reports.
     */
    fun myRequest(
        dto: SeerrMediaRequestDto,
        mediaType: DiscoverMediaType,
        tmdbId: Int,
        details: DiscoverItem?,
        nowMillis: Long,
        detailDownloads: List<SeerrDownloadDto> = emptyList(),
        liveDownloads: List<ActiveDownload> = emptyList(),
    ): MyRequest {
        val active = activeDownloads(requestDownloads(dto, detailDownloads)).ifEmpty { liveDownloads }
        val download = download(active, nowMillis)
        return MyRequest(
            mediaType = mediaType,
            tmdbId = tmdbId,
            title = details?.title.orEmpty(),
            posterUrl = details?.posterUrl,
            state = DiscoverRules.requestProgressFromSeerr(dto.media?.status ?: dto.status, hasDownloads = active.isNotEmpty()),
            progress = download?.progress,
            remainingMillis = download?.remainingMillis,
        )
    }

    /**
     * The downloads of a title as one figure. Progress counts only downloads whose size and bytes
     * left are both known, so a missing size cannot read as a finished file. The time left is the
     * longest of the downloads' own estimates. Null when nothing is downloading or nothing is known.
     */
    fun download(downloads: List<ActiveDownload>, nowMillis: Long): DownloadStatus? {
        val sized = downloads.filter { it.sizeBytes > 0L && it.sizeLeft != null }
        val totalBytes = sized.sumOf { it.sizeBytes }
        val bytesLeft = sized.sumOf { it.sizeLeftBytes }
        val progress = DiscoverRules.downloadProgress(totalBytes = totalBytes.toDouble(), bytesLeft = bytesLeft.toDouble())
        val remaining = downloads.mapNotNull {
            DiscoverRules.downloadRemainingMillis(it.estimatedCompletionMillis, it.timeLeft, nowMillis)
        }.maxOrNull()
        return if (progress == null && remaining == null) {
            null
        } else {
            DownloadStatus(progress, remaining, sizeBytes = totalBytes, sizeLeftBytes = bytesLeft)
        }
    }

    /** Reads an ISO-8601 timestamp with or without an offset (UTC when none); null when it does not parse. */
    internal fun millisOf(timestamp: String?): Long? {
        val text = timestamp?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli() }
            .getOrNull()
    }

    /** A collection's part as a card. A part without a TMDB id or a title cannot be opened, so it is dropped. */
    fun collectionPart(dto: SeerrMediaDto): CollectionPart? {
        val id = dto.id ?: return null
        val title = dto.title?.takeIf { it.isNotBlank() } ?: return null
        return CollectionPart(
            tmdbId = id,
            title = title,
            releaseDate = dto.releaseDate?.takeIf { it.isNotBlank() },
            originalLanguage = dto.originalLanguage,
            posterUrl = dto.posterPath?.let { POSTER_BASE + it },
            rating = dto.voteAverage?.toDouble(),
        )
    }

    /** The id of the collection a movie's page names, or null when the movie belongs to none. */
    fun collectionId(movie: SeerrMediaDto): Int? = movie.collection?.id ?: movie.belongsToCollection?.id

    /** A collection as the collection endpoint gives it. Parts that cannot be opened are left out. */
    fun collection(dto: SeerrCollectionDto, fallbackId: Int): MovieCollection = MovieCollection(
        id = dto.id ?: fallbackId,
        name = dto.name.orEmpty(),
        parts = dto.parts.mapNotNull { collectionPart(it) },
    )
}
