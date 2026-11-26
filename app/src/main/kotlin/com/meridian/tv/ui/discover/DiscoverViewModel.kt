package com.meridian.tv.ui.discover

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.errorOrNull
import com.meridian.domain.model.getOrNull
import com.meridian.domain.usecase.DiscoverCatalogUseCase
import com.meridian.domain.usecase.ObserveSeerrSettingsUseCase
import com.meridian.domain.usecase.RecommendedForYouUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiscoverTab { TRENDING, MOVIES, TV, GENRES }

/** One kind of title browsed by genre. A null [selected] genre shows the popular titles. */
data class GenreBrowse(
    val genres: List<SeerrGenre>? = null,
    val selected: SeerrGenre? = null,
    val items: List<DiscoverItem>? = null,
)

data class DiscoverUiState(
    /** Null until Seerr settings have been read. */
    val configured: Boolean? = null,
    val tab: DiscoverTab = DiscoverTab.TRENDING,
    val query: String = "",
    /** Null while no search is shown. */
    val searchResults: List<DiscoverItem>? = null,
    val searchQuery: String = "",
    val recommended: List<DiscoverItem> = emptyList(),
    val trendingMovies: List<DiscoverItem>? = null,
    val trendingTv: List<DiscoverItem>? = null,
    val popularMovies: List<DiscoverItem>? = null,
    val upcomingMovies: List<DiscoverItem>? = null,
    val popularTv: List<DiscoverItem>? = null,
    val upcomingTv: List<DiscoverItem>? = null,
    val movieBrowse: GenreBrowse = GenreBrowse(),
    val tvBrowse: GenreBrowse = GenreBrowse(),
    val genresType: DiscoverMediaType = DiscoverMediaType.MOVIE,
    val error: AppError? = null,
)

/** Browses Seerr's catalogue for the Discover screen. Shelves load in parallel as they arrive. */
@HiltViewModel
class DiscoverViewModel @Inject constructor(
    observeSettings: ObserveSeerrSettingsUseCase,
    private val catalog: DiscoverCatalogUseCase,
    private val recommended: RecommendedForYouUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            observeSettings.configured().distinctUntilChanged().collect { configured ->
                _state.update { it.copy(configured = configured) }
                if (configured) loadAll()
            }
        }
    }

    fun selectTab(tab: DiscoverTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun setGenresType(type: DiscoverMediaType) {
        _state.update { it.copy(genresType = type) }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        if (query.isBlank()) clearSearch()
    }

    /** Runs the typed search, shown above the tabs until it is cleared. */
    fun submitSearch() {
        val query = _state.value.query.trim()
        if (query.length < MIN_QUERY) {
            clearSearch()
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val result = catalog.search(query)
            _state.update {
                it.copy(
                    searchQuery = query,
                    searchResults = result.getOrNull()?.items.orEmpty(),
                    error = result.errorOrNull(),
                )
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _state.update { it.copy(query = "", searchResults = null, searchQuery = "") }
    }

    /** Shows the titles of [genre] for [type]; a null genre goes back to the popular titles. */
    fun selectGenre(type: DiscoverMediaType, genre: SeerrGenre?) {
        updateBrowse(type) { it.copy(selected = genre, items = null) }
        viewModelScope.launch {
            val items = if (genre == null) {
                popularOf(type)
            } else {
                catalog.popular(type, genre.id).getOrNull()?.items.orEmpty()
            }
            updateBrowse(type) { if (it.selected == genre) it.copy(items = items) else it }
        }
    }

    private fun loadAll() {
        viewModelScope.launch {
            val result = catalog.trending()
            val items = result.getOrNull()?.items.orEmpty()
            _state.update {
                it.copy(
                    trendingMovies = items.filter { item -> item.mediaType == DiscoverMediaType.MOVIE },
                    trendingTv = items.filter { item -> item.mediaType == DiscoverMediaType.TV },
                    error = result.errorOrNull(),
                )
            }
        }
        viewModelScope.launch {
            val items = recommended().take(RECOMMENDED_COUNT)
            _state.update { it.copy(recommended = items) }
        }
        loadShelf(DiscoverMediaType.MOVIE)
        loadShelf(DiscoverMediaType.TV)
        loadGenres(DiscoverMediaType.MOVIE)
        loadGenres(DiscoverMediaType.TV)
    }

    private fun loadShelf(type: DiscoverMediaType) {
        viewModelScope.launch {
            val popular = catalog.popular(type).getOrNull()?.items.orEmpty()
            val upcoming = catalog.upcoming(type).getOrNull()?.items.orEmpty()
            _state.update {
                if (type == DiscoverMediaType.MOVIE) {
                    it.copy(popularMovies = popular, upcomingMovies = upcoming)
                } else {
                    it.copy(popularTv = popular, upcomingTv = upcoming)
                }
            }
            // Browsing by genre starts on the popular titles, so keep them in the browse state too.
            updateBrowse(type) { if (it.selected == null) it.copy(items = popular) else it }
        }
    }

    private fun loadGenres(type: DiscoverMediaType) {
        viewModelScope.launch {
            val genres = catalog.genres(type).getOrNull().orEmpty()
            updateBrowse(type) { it.copy(genres = genres) }
        }
    }

    private fun popularOf(type: DiscoverMediaType): List<DiscoverItem>? =
        if (type == DiscoverMediaType.MOVIE) _state.value.popularMovies else _state.value.popularTv

    private fun updateBrowse(type: DiscoverMediaType, transform: (GenreBrowse) -> GenreBrowse) {
        _state.update {
            if (type == DiscoverMediaType.MOVIE) it.copy(movieBrowse = transform(it.movieBrowse)) else it.copy(tvBrowse = transform(it.tvBrowse))
        }
    }

    private companion object {
        const val MIN_QUERY = 2
        const val RECOMMENDED_COUNT = 20
    }
}

/** The Seerr title page. Movie and show pages share one route, told apart by [mediaType]. */
data class SeerrDetailUiState(
    val loading: Boolean = true,
    val item: DiscoverItem? = null,
    val error: AppError? = null,
    val requesting: Boolean = false,
    val requested: Boolean = false,
    val requestError: AppError? = null,
    val selectedSeasons: Set<Int> = emptySet(),
    val confirmingSeasons: Boolean = false,
)

@HiltViewModel
class SeerrDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: DiscoverCatalogUseCase,
) : ViewModel() {
    private val type = DiscoverMediaType.fromWire(savedStateHandle[ARG_MEDIA_TYPE]) ?: DiscoverMediaType.MOVIE
    private val tmdbId: Int = savedStateHandle.get<String>(ARG_TMDB_ID)?.toIntOrNull() ?: 0

    private val _state = MutableStateFlow(SeerrDetailUiState())
    val state: StateFlow<SeerrDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            when (val result = catalog.details(type, tmdbId)) {
                is Outcome.Ok -> _state.update { it.copy(loading = false, item = result.value) }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = result.error) }
            }
        }
    }

    /** Only movies can be requested here; shows request the seasons picked in the selector. */
    fun requestMovie() {
        val current = _state.value
        if (current.requesting || current.requested || type != DiscoverMediaType.MOVIE) return
        _state.update { it.copy(requesting = true, requestError = null) }
        viewModelScope.launch {
            when (val result = catalog.request(type, tmdbId)) {
                is Outcome.Ok -> _state.update {
                    it.copy(requesting = false, requested = true, item = it.item?.copy(status = MediaRequestStatus.REQUESTED))
                }
                is Outcome.Err -> _state.update { it.copy(requesting = false, requestError = result.error) }
            }
        }
    }

    fun toggleSeason(seasonNumber: Int) {
        _state.update { state ->
            val season = state.item?.seasons?.firstOrNull { it.seasonNumber == seasonNumber } ?: return@update state
            if (state.requesting || !DiscoverRules.isSeasonRequestable(season.status)) return@update state
            val selected = if (seasonNumber in state.selectedSeasons) {
                state.selectedSeasons - seasonNumber
            } else {
                state.selectedSeasons + seasonNumber
            }
            state.copy(selectedSeasons = selected)
        }
    }

    /** Sends the selected seasons, or asks first when more than two are selected. */
    fun requestSelectedSeasons() {
        val current = _state.value
        if (current.requesting || current.selectedSeasons.isEmpty() || type != DiscoverMediaType.TV) return
        if (DiscoverRules.needsMultiSeasonWarning(current.selectedSeasons.size)) {
            _state.update { it.copy(confirmingSeasons = true) }
        } else {
            submitSeasons()
        }
    }

    fun dismissSeasonWarning() {
        _state.update { it.copy(confirmingSeasons = false) }
    }

    fun confirmSeasonWarning() {
        _state.update { it.copy(confirmingSeasons = false) }
        submitSeasons()
    }

    private fun submitSeasons() {
        val seasons = _state.value.selectedSeasons.sorted()
        _state.update { it.copy(requesting = true, requestError = null) }
        viewModelScope.launch {
            when (val result = catalog.request(type, tmdbId, seasons)) {
                is Outcome.Ok -> _state.update { state ->
                    state.copy(
                        requesting = false,
                        requested = true,
                        selectedSeasons = emptySet(),
                        item = state.item?.let { item ->
                            item.copy(
                                status = if (item.status == MediaRequestStatus.NONE) MediaRequestStatus.REQUESTED else item.status,
                                seasons = item.seasons.map {
                                    if (it.seasonNumber in seasons) it.copy(status = MediaRequestStatus.REQUESTED) else it
                                },
                            )
                        },
                    )
                }
                is Outcome.Err -> _state.update { it.copy(requesting = false, requestError = result.error) }
            }
        }
    }

    companion object {
        const val ARG_MEDIA_TYPE = "mediaType"
        const val ARG_TMDB_ID = "tmdbId"
    }
}
