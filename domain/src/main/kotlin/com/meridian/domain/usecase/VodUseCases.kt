package com.meridian.domain.usecase

import com.meridian.domain.logic.FeaturedPicker
import com.meridian.domain.logic.GenreShelfBuilder
import com.meridian.domain.logic.SourceInput
import com.meridian.domain.model.AppError
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PlaybackProgress
import com.meridian.domain.model.Season
import com.meridian.domain.model.ShelfKind
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.model.TranscodeReason
import com.meridian.domain.model.VideoQuality
import com.meridian.domain.model.VodTrailer
import com.meridian.domain.model.VodOverview
import com.meridian.domain.model.VodPlayback
import com.meridian.domain.model.VodShelf
import com.meridian.domain.model.asSimilar
import com.meridian.domain.model.getOrNull
import com.meridian.domain.model.map
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.repository.SyncRepository
import com.meridian.domain.util.AppDispatchers
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class ObserveJellyfinSessionUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    operator fun invoke(): Flow<JellyfinSession?> = jellyfin.observeSession()
}

class ConnectJellyfinUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val sync: SyncRepository,
) {
    suspend operator fun invoke(serverUrl: String, username: String, password: String): Outcome<JellyfinSession> {
        val url = SourceInput.normalizeBaseUrl(serverUrl)
        if (!SourceInput.isHttpUrl(url) || username.isBlank()) return Outcome.Err(AppError.InvalidInput)
        val result = jellyfin.connectWithPassword(url, username.trim(), password)
        if (result is Outcome.Ok) sync.request(setOf(SyncTarget.LIBRARY), force = true)
        return result
    }
}

class DisconnectJellyfinUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke() = jellyfin.disconnect()
}

/** The featured / overview section: in-progress items, highlights, and the newest additions. */
class ObserveVodOverviewUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val dispatchers: AppDispatchers,
) {
    operator fun invoke(): Flow<VodOverview> = combine(
        jellyfin.observeContinueWatching(),
        jellyfin.observeRecentlyAdded(MediaType.MOVIE, RECENT_POOL),
        jellyfin.observeRecentlyAdded(MediaType.SERIES, RECENT_POOL),
    ) { continueWatching, movies, series ->
        VodOverview(
            continueWatching = continueWatching,
            featured = FeaturedPicker.pick(movies, series),
            recentMovies = movies.take(RECENT_SHELF),
            recentSeries = series.take(RECENT_SHELF),
        )
    }.flowOn(dispatchers.default)

    private companion object {
        const val RECENT_POOL = 40
        const val RECENT_SHELF = 24
    }
}

/** Browsing shelves for one library: recently added first, then one shelf per genre. */
class ObserveLibraryShelvesUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val dispatchers: AppDispatchers,
) {
    operator fun invoke(type: MediaType): Flow<List<VodShelf>> =
        jellyfin.observeLibrary(type).map { items -> buildShelves(type, items) }.flowOn(dispatchers.default)

    private fun buildShelves(type: MediaType, items: List<MediaItem>): List<VodShelf> {
        if (items.isEmpty()) return emptyList()
        val recent = items.sortedByDescending { it.dateCreatedMs }.take(RECENT_SHELF)
        val kind = if (type == MediaType.SERIES) ShelfKind.RECENT_SERIES else ShelfKind.RECENT_MOVIES
        return listOf(VodShelf("recent", kind, null, recent)) + GenreShelfBuilder.build(items)
    }

    private companion object {
        const val RECENT_SHELF = 24
    }
}

class RefreshContinueWatchingUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(): Outcome<Unit> = jellyfin.refreshContinueWatching()
}

/** The Continue Watching shelf of the Movies screen: movies partway through, past the resume threshold. */
class GetResumableMoviesUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(): Outcome<List<MediaItem>> =
        jellyfin.getResumableMovies().map { movies -> movies.filter { it.type == MediaType.MOVIE && it.canResume } }
}

class GetMediaItemUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): Outcome<MediaItem> = jellyfin.getItem(itemId)
}

class GetSeasonsUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(seriesId: String): Outcome<List<Season>> = jellyfin.getSeasons(seriesId)
}

class GetEpisodesUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(seriesId: String, seasonId: String): Outcome<List<MediaItem>> =
        jellyfin.getEpisodes(seriesId, seasonId)
}

class GetNextEpisodeUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(episode: MediaItem): MediaItem? = jellyfin.getNextEpisode(episode)
}

class GetNextUpUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(): Outcome<List<MediaItem>> = jellyfin.getNextUpEpisodes()
}

class SetItemWatchedUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String, watched: Boolean): Outcome<Unit> =
        jellyfin.setItemWatched(itemId, watched)
}

class GetVodPlaybackUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(
        itemId: String,
        startPositionMs: Long?,
        transcode: TranscodeReason? = null,
        quality: VideoQuality = VideoQuality.AUTO,
    ): Outcome<VodPlayback> = jellyfin.getPlayback(itemId, startPositionMs, transcode, quality)
}

class ResolveExternalVodUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): Outcome<String> = jellyfin.getExternalStreamUrl(itemId)
}

class GetVodTrailerUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): Outcome<VodTrailer?> = jellyfin.getTrailer(itemId)
}

class GetCastUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): Outcome<List<CastMember>> = jellyfin.getCast(itemId)
}

/** The TMDB id of a title, for when its cached copy has none. Seerr's collection and recommendations need it. */
class ResolveTmdbIdUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): Outcome<Int?> = jellyfin.resolveTmdbId(itemId)
}

/**
 * Titles similar to a Jellyfin movie or show. Seerr's recommendations for its TMDB id come first, and they open
 * in Seerr. Jellyfin's own similar titles fill in when there is no TMDB id, or Seerr has none or cannot be reached.
 */
class GetSimilarUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val seerr: SeerrRepository,
) {
    suspend operator fun invoke(itemId: String): Outcome<List<SimilarItem>> {
        val item = jellyfin.getItem(itemId).getOrNull()
        val type = when (item?.type) {
            MediaType.MOVIE -> DiscoverMediaType.MOVIE
            MediaType.SERIES -> DiscoverMediaType.TV
            else -> null
        }
        val tmdbId = item?.tmdbId
        if (type != null && tmdbId != null) {
            val recommended = seerr.recommendations(type, tmdbId).getOrNull().orEmpty()
            if (recommended.isNotEmpty()) return Outcome.Ok(recommended.map { it.asSimilar() })
        }
        return jellyfin.getSimilar(itemId)
    }
}

class GetIntroSegmentUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): IntroSegment? = jellyfin.getIntroSegment(itemId)
}

class GetRecapSegmentUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend operator fun invoke(itemId: String): IntroSegment? = jellyfin.getRecapSegment(itemId)
}

/** Keeps the server's resume position in step with what is actually being watched. */
class ReportPlaybackUseCase @Inject constructor(private val jellyfin: JellyfinRepository) {
    suspend fun started(progress: PlaybackProgress) = jellyfin.reportStart(progress)

    suspend fun progress(progress: PlaybackProgress) = jellyfin.reportProgress(progress)

    suspend fun stopped(progress: PlaybackProgress) {
        jellyfin.reportStopped(progress)
        jellyfin.refreshContinueWatching()
    }
}
