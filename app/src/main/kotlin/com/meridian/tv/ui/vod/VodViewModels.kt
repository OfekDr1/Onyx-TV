package com.meridian.tv.ui.vod

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meridian.domain.model.AppError
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.usecase.GetCastUseCase
import com.meridian.domain.usecase.GetMovieCollectionUseCase
import com.meridian.domain.usecase.GetSimilarUseCase
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.Season
import com.meridian.domain.model.ShelfKind
import com.meridian.domain.model.SyncState
import com.meridian.domain.model.VodShelf
import com.meridian.domain.model.VodTrailer
import com.meridian.domain.model.getOrNull
import com.meridian.domain.usecase.GetEpisodesUseCase
import com.meridian.domain.usecase.GetMediaItemUseCase
import com.meridian.domain.usecase.GetNextUpUseCase
import com.meridian.domain.usecase.GetResumableMoviesUseCase
import com.meridian.domain.usecase.GetSeasonsUseCase
import com.meridian.domain.usecase.GetVodTrailerUseCase
import com.meridian.domain.usecase.SetItemWatchedUseCase
import com.meridian.domain.usecase.ObserveJellyfinSessionUseCase
import com.meridian.domain.usecase.ObserveLibraryShelvesUseCase
import com.meridian.domain.usecase.ObserveSyncStatusUseCase
import com.meridian.domain.usecase.ObserveVodOverviewUseCase
import com.meridian.domain.usecase.RefreshContinueWatchingUseCase
import com.meridian.domain.usecase.ResolveExternalVodUseCase
import com.meridian.domain.usecase.ResolveTmdbIdUseCase
import com.meridian.tv.ui.Routes
import com.meridian.tv.ui.util.isolated
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Shelves for the Home, Movies and Series sections. Null means "not loaded yet". */
@HiltViewModel
class VodViewModel @Inject constructor(
    observeSession: ObserveJellyfinSessionUseCase,
    observeOverview: ObserveVodOverviewUseCase,
    observeShelves: ObserveLibraryShelvesUseCase,
    observeSyncStatus: ObserveSyncStatusUseCase,
    private val refreshContinueWatching: RefreshContinueWatchingUseCase,
    private val getNextUp: GetNextUpUseCase,
    private val getResumableMovies: GetResumableMoviesUseCase,
) : ViewModel() {
    val connected: StateFlow<Boolean?> = observeSession()
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val nextUp = MutableStateFlow<List<MediaItem>>(emptyList())
    private val resumableMovies = MutableStateFlow<List<MediaItem>>(emptyList())

    val featured: StateFlow<List<VodShelf>?> = observeOverview()
        .map { overview ->
            listOf(
                VodShelf("continue", ShelfKind.CONTINUE_WATCHING, null, overview.continueWatching),
                VodShelf("featured", ShelfKind.FEATURED, null, overview.featured),
                VodShelf("recent-movies", ShelfKind.RECENT_MOVIES, null, overview.recentMovies),
                VodShelf("recent-series", ShelfKind.RECENT_SERIES, null, overview.recentSeries),
            ).filter { it.items.isNotEmpty() }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** The Movies screen's shelves. Continue Watching leads them, and is left out when no movie is part way through. */
    val movies: StateFlow<List<VodShelf>?> = combine(observeShelves(MediaType.MOVIE), resumableMovies) { shelves, resume ->
        val resumeShelf = resume.takeIf { it.isNotEmpty() }?.let { VodShelf("resume-movies", ShelfKind.RESUME_MOVIES, null, it) }
        listOfNotNull(resumeShelf) + shelves
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** The Next Up row leads the series shelves, and is left out when there is nothing to continue. */
    val series: StateFlow<List<VodShelf>?> = combine(observeShelves(MediaType.SERIES), nextUp) { shelves, next ->
        val nextShelf = next.takeIf { it.isNotEmpty() }?.let { VodShelf("next-up", ShelfKind.NEXT_UP, null, it) }
        listOfNotNull(nextShelf) + shelves
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val syncing: StateFlow<Boolean> = observeSyncStatus()
        .map { it.library is SyncState.Running }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun shelves(type: MediaType): StateFlow<List<VodShelf>?> = if (type == MediaType.SERIES) series else movies

    /** Picks up progress made on other devices, or a moment ago in the player. */
    fun refreshProgress() {
        viewModelScope.launch { refreshContinueWatching() }
    }

    fun refreshNextUp() {
        viewModelScope.launch {
            nextUp.value = getNextUp().getOrNull().orEmpty()
        }
    }

    /** Re-reads the movies part way through, so one just watched moves to the front of the Movies screen. */
    fun refreshResumableMovies() {
        viewModelScope.launch {
            resumableMovies.value = getResumableMovies().getOrNull().orEmpty()
        }
    }
}

data class MovieUiState(val loading: Boolean = true, val item: MediaItem? = null, val error: AppError? = null)

@HiltViewModel
class MovieDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getMediaItem: GetMediaItemUseCase,
    private val resolveExternalVod: ResolveExternalVodUseCase,
    private val setItemWatched: SetItemWatchedUseCase,
    getTrailer: GetVodTrailerUseCase,
    getCast: GetCastUseCase,
    getSimilar: GetSimilarUseCase,
    getCollection: GetMovieCollectionUseCase,
    private val resolveTmdbId: ResolveTmdbIdUseCase,
) : ViewModel() {
    private val itemId = Routes.itemId(savedStateHandle[Routes.ARG_ID])
    private val _state = MutableStateFlow(MovieUiState())
    val state: StateFlow<MovieUiState> = _state.asStateFlow()

    /** The collection the movie belongs to, once the title's TMDB id is known. A failed lookup leaves the shelf empty. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val collection: StateFlow<MovieCollection?> = _state
        .map { it.item?.tmdbId }
        .distinctUntilChanged()
        .mapLatest { tmdbId -> tmdbId?.let { id -> isolated { getCollection(id).getOrNull() } } }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** The local or web trailer for the title, when the server has one. */
    val trailer: StateFlow<VodTrailer?> = flow { emit(getTrailer(itemId).getOrNull()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val cast: StateFlow<List<CastMember>> = flow { emit(getCast(itemId).getOrNull().orEmpty()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Loads on its own: a failure here leaves the collection and the other shelves as they are. */
    val similar: StateFlow<List<SimilarItem>> = flow { emit(isolated { getSimilar(itemId).getOrNull() }.orEmpty()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** The movie as a plain URL for another video app. */
    suspend fun externalStreamUrl(): Outcome<String> = resolveExternalVod(itemId)

    /** Called whenever the page comes to the front, so the resume point is current. */
    fun refresh() {
        viewModelScope.launch {
            when (val result = getMediaItem(itemId)) {
                is Outcome.Ok -> _state.value = MovieUiState(loading = false, item = withTmdbId(result.value))
                is Outcome.Err -> _state.update { it.copy(loading = false, error = result.error.takeIf { _ -> it.item == null }) }
            }
        }
    }

    /** A cached movie can lack its TMDB id. The single item is asked for it, so Seerr can be queried for the movie. */
    private suspend fun withTmdbId(item: MediaItem): MediaItem {
        if (item.tmdbId != null || item.type != MediaType.MOVIE) return item
        val tmdbId = isolated { resolveTmdbId(item.id).getOrNull() } ?: return item
        return item.copy(tmdbId = tmdbId)
    }

    /** Flips the watched mark at once, and puts it back if the server refuses the change. */
    fun toggleWatched() {
        val item = _state.value.item ?: return
        val watched = !item.played
        _state.update { it.copy(item = item.copy(played = watched, resumePositionMs = if (watched) 0L else item.resumePositionMs)) }
        viewModelScope.launch {
            if (setItemWatched(item.id, watched) is Outcome.Err) {
                _state.update { it.copy(item = item) }
            }
        }
    }
}

data class SeriesUiState(
    val loading: Boolean = true,
    val series: MediaItem? = null,
    val seasons: List<Season> = emptyList(),
    val selectedSeasonId: String? = null,
    /** Episodes of the selected season. Null while they load. */
    val episodes: List<MediaItem>? = null,
    val error: AppError? = null,
)

@HiltViewModel
class SeriesDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getMediaItem: GetMediaItemUseCase,
    private val getSeasons: GetSeasonsUseCase,
    private val getEpisodes: GetEpisodesUseCase,
    private val setItemWatched: SetItemWatchedUseCase,
    getTrailer: GetVodTrailerUseCase,
    getCast: GetCastUseCase,
    getSimilar: GetSimilarUseCase,
) : ViewModel() {
    private val seriesId = Routes.itemId(savedStateHandle[Routes.ARG_ID])
    private val _state = MutableStateFlow(SeriesUiState())
    val state: StateFlow<SeriesUiState> = _state.asStateFlow()

    /** The local or web trailer for the show, when the server has one. */
    val trailer: StateFlow<VodTrailer?> = flow { emit(getTrailer(seriesId).getOrNull()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val cast: StateFlow<List<CastMember>> = flow { emit(getCast(seriesId).getOrNull().orEmpty()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val similar: StateFlow<List<SimilarItem>> = flow { emit(getSimilar(seriesId).getOrNull().orEmpty()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val episodeCache = HashMap<String, List<MediaItem>>()
    private var episodesJob: Job? = null

    init {
        viewModelScope.launch {
            val series = getMediaItem(seriesId)
            val seasons = getSeasons(seriesId)
            if (seasons is Outcome.Err) {
                _state.value = SeriesUiState(loading = false, series = (series as? Outcome.Ok)?.value, error = seasons.error)
                return@launch
            }
            val list = (seasons as Outcome.Ok).value
            // Open on the first season that still has something to watch.
            val start = list.firstOrNull { (it.unplayedCount ?: 1) > 0 && (it.number ?: 0) > 0 }
                ?: list.firstOrNull { (it.number ?: 0) > 0 }
                ?: list.firstOrNull()
            _state.value = SeriesUiState(
                loading = false,
                series = (series as? Outcome.Ok)?.value,
                seasons = list,
                selectedSeasonId = start?.id,
            )
            start?.let { loadEpisodes(it.id, useCache = false) }
        }
    }

    fun selectSeason(seasonId: String) {
        if (_state.value.selectedSeasonId == seasonId) return
        _state.update { it.copy(selectedSeasonId = seasonId, episodes = episodeCache[seasonId]) }
        loadEpisodes(seasonId, useCache = true)
    }

    /** Re-reads the open season so watched marks and progress reflect what was just played. */
    fun refresh() {
        val seasonId = _state.value.selectedSeasonId ?: return
        loadEpisodes(seasonId, useCache = false)
    }

    /** Flips an episode's watched mark at once, and puts it back if the server refuses the change. */
    fun toggleEpisodeWatched(episode: MediaItem) {
        val watched = !episode.played
        replaceEpisode(episode.copy(played = watched, resumePositionMs = if (watched) 0L else episode.resumePositionMs))
        viewModelScope.launch {
            if (setItemWatched(episode.id, watched) is Outcome.Err) replaceEpisode(episode)
        }
    }

    private fun replaceEpisode(episode: MediaItem) {
        val seasonId = _state.value.selectedSeasonId ?: return
        val updated = episodeCache[seasonId]?.map { if (it.id == episode.id) episode else it } ?: return
        episodeCache[seasonId] = updated
        _state.update { it.copy(episodes = updated) }
    }

    private fun loadEpisodes(seasonId: String, useCache: Boolean) {
        episodesJob?.cancel()
        if (useCache && episodeCache.containsKey(seasonId)) return
        episodesJob = viewModelScope.launch {
            when (val result = getEpisodes(seriesId, seasonId)) {
                is Outcome.Ok -> {
                    episodeCache[seasonId] = result.value
                    _state.update {
                        if (it.selectedSeasonId == seasonId) it.copy(episodes = result.value, error = null) else it
                    }
                }
                is Outcome.Err -> _state.update {
                    if (it.selectedSeasonId == seasonId && it.episodes == null) {
                        it.copy(episodes = emptyList(), error = result.error)
                    } else {
                        it
                    }
                }
            }
        }
    }
}
