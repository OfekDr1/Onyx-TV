package com.meridian.tv.ui.discover

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverCompanies
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverSort
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.errorOrNull
import com.meridian.domain.model.getOrNull
import com.meridian.domain.usecase.DiscoverCatalogUseCase
import com.meridian.domain.usecase.GetMovieCollectionUseCase
import com.meridian.domain.usecase.GetPersonUseCase
import com.meridian.domain.usecase.ObserveSeerrSettingsUseCase
import com.meridian.domain.usecase.RecommendedForYouUseCase
import com.meridian.tv.ui.Routes
import com.meridian.tv.ui.util.isolated
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiscoverTab { TRENDING, MOVIES, TV, GENRES }

/**
 * The rows of Discover. A row has one source wherever it appears, so a row shared by two tabs
 * loads once; the tab decides only its title.
 */
enum class DiscoverShelfId {
    POPULAR_MOVIES, TOP_MOVIES, UPCOMING_MOVIES,
    STUDIO_MARVEL, STUDIO_WARNER, STUDIO_UNIVERSAL, STUDIO_A24,
    POPULAR_TV, TOP_TV,
    NETWORK_NETFLIX, NETWORK_HBO, NETWORK_APPLE, NETWORK_DISNEY, NETWORK_PRIME,
    GENRE_MOVIES, GENRE_TV,
}

/** A row's source and the pages loaded so far. [items] is null until the first page arrives. */
data class DiscoverShelfState(
    val source: DiscoverSource,
    val items: List<DiscoverItem>? = null,
    val page: Int = 0,
    val totalPages: Int = 1,
    val loadingMore: Boolean = false,
)

/** The genre chips of one kind of title. The titles themselves live in the genre shelf. */
data class GenreBrowse(
    val genres: List<SeerrGenre>? = null,
    val selected: SeerrGenre? = null,
)

data class DiscoverUiState(
    /** Null until Seerr settings have been read. */
    val configured: Boolean? = null,
    val tab: DiscoverTab = DiscoverTab.TRENDING,
    val query: String = "",
    /** Null while no search is shown. */
    val searchResults: List<DiscoverItem>? = null,
    val searchQuery: String = "",
    /** Trending titles, which the Trending tab's hero spotlight cycles through. */
    val trending: List<DiscoverItem>? = null,
    val myRequests: List<MyRequest> = emptyList(),
    val recommended: List<DiscoverItem> = emptyList(),
    val shelves: Map<DiscoverShelfId, DiscoverShelfState> = emptyMap(),
    val movieBrowse: GenreBrowse = GenreBrowse(),
    val tvBrowse: GenreBrowse = GenreBrowse(),
    val genresType: DiscoverMediaType = DiscoverMediaType.MOVIE,
    val error: AppError? = null,
)

/** Browses Seerr's catalogue for the Discover screen. Rows load when their tab opens and page on demand. */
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
        if (tab == DiscoverTab.GENRES) {
            openFirstGenre(_state.value.genresType)
        } else {
            loadShelves(shelvesOf(tab, _state.value.genresType))
        }
    }

    fun setGenresType(type: DiscoverMediaType) {
        _state.update { it.copy(genresType = type) }
        openFirstGenre(type)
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

    /** Shows the titles of [genre] for [type]; a null genre shows all popular titles of that kind. */
    fun selectGenre(type: DiscoverMediaType, genre: SeerrGenre?) {
        updateBrowse(type) { it.copy(selected = genre) }
        val source = if (type == DiscoverMediaType.MOVIE) {
            DiscoverSource.Movies(genreId = genre?.id)
        } else {
            DiscoverSource.Shows(genreId = genre?.id)
        }
        openShelf(genreShelf(type), source)
    }

    /** Loads the next page of [id] when the viewer nears the end of its row. Stops at [MAX_PAGES]. */
    fun loadMore(id: DiscoverShelfId) {
        val shelf = _state.value.shelves[id] ?: return
        if (shelf.items == null || shelf.loadingMore || shelf.page >= minOf(shelf.totalPages, MAX_PAGES)) return
        val source = shelf.source
        val next = shelf.page + 1
        _state.update { it.withShelf(id) { s -> s.copy(loadingMore = true) } }
        viewModelScope.launch {
            val page = catalog.feed(source, next).getOrNull()
            _state.update { state ->
                state.withShelf(id) { current ->
                    if (current.source != source) {
                        current
                    } else if (page == null) {
                        current.copy(loadingMore = false)
                    } else {
                        current.copy(
                            items = (current.items.orEmpty() + page.items).distinctBy { "${it.mediaType.wire}-${it.tmdbId}" },
                            page = next,
                            totalPages = page.totalPages,
                            loadingMore = false,
                        )
                    }
                }
            }
        }
    }

    /** Fetches the viewer's requests and their download progress. Called on a timer while Discover is shown. */
    fun refreshMyRequests() {
        viewModelScope.launch {
            catalog.myRequests().getOrNull()?.let { requests ->
                _state.update { it.copy(myRequests = requests) }
            }
        }
    }

    private fun loadAll() {
        viewModelScope.launch {
            val result = catalog.trending()
            _state.update { it.copy(trending = result.getOrNull()?.items.orEmpty(), error = result.errorOrNull()) }
        }
        viewModelScope.launch {
            val items = recommended().take(RECOMMENDED_COUNT)
            _state.update { it.copy(recommended = items) }
        }
        loadGenres(DiscoverMediaType.MOVIE)
        loadGenres(DiscoverMediaType.TV)
        loadShelves(shelvesOf(_state.value.tab, _state.value.genresType))
    }

    /** Opens each row of [ids] that has not been opened yet. */
    private fun loadShelves(ids: List<DiscoverShelfId>) {
        val current = _state.value
        if (current.configured != true) return
        ids.filter { current.shelves[it] == null }.forEach { openShelf(it, defaultSource(it)) }
    }

    private fun openShelf(id: DiscoverShelfId, source: DiscoverSource) {
        _state.update { it.copy(shelves = it.shelves + (id to DiscoverShelfState(source = source))) }
        viewModelScope.launch {
            val result = catalog.feed(source, 1)
            val page = result.getOrNull()
            _state.update { state ->
                state.withShelf(id) { current ->
                    if (current.source != source) {
                        current
                    } else {
                        current.copy(
                            items = page?.items.orEmpty(),
                            page = 1,
                            totalPages = page?.totalPages ?: 1,
                        )
                    }
                }.let { if (result.errorOrNull() != null) it.copy(error = result.errorOrNull()) else it }
            }
        }
    }

    private fun loadGenres(type: DiscoverMediaType) {
        viewModelScope.launch {
            val result = catalog.genres(type)
            updateBrowse(type) { it.copy(genres = result.getOrNull().orEmpty()) }
            result.errorOrNull()?.let { error -> _state.update { it.copy(error = error) } }
            if (_state.value.tab == DiscoverTab.GENRES && _state.value.genresType == type) openFirstGenre(type)
        }
    }

    /** The Genres tab opens on its first genre, so its grid is filtered from the start. */
    private fun openFirstGenre(type: DiscoverMediaType) {
        val browse = if (type == DiscoverMediaType.MOVIE) _state.value.movieBrowse else _state.value.tvBrowse
        val first = browse.genres?.firstOrNull()
        if (browse.selected == null && first != null) {
            selectGenre(type, first)
        } else {
            loadShelves(listOf(genreShelf(type)))
        }
    }

    private fun updateBrowse(type: DiscoverMediaType, transform: (GenreBrowse) -> GenreBrowse) {
        _state.update {
            if (type == DiscoverMediaType.MOVIE) it.copy(movieBrowse = transform(it.movieBrowse)) else it.copy(tvBrowse = transform(it.tvBrowse))
        }
    }

    private fun DiscoverUiState.withShelf(id: DiscoverShelfId, transform: (DiscoverShelfState) -> DiscoverShelfState): DiscoverUiState {
        val shelf = shelves[id] ?: return this
        return copy(shelves = shelves + (id to transform(shelf)))
    }

    private fun genreShelf(type: DiscoverMediaType) =
        if (type == DiscoverMediaType.MOVIE) DiscoverShelfId.GENRE_MOVIES else DiscoverShelfId.GENRE_TV

    private fun shelvesOf(tab: DiscoverTab, genresType: DiscoverMediaType): List<DiscoverShelfId> = when (tab) {
        DiscoverTab.TRENDING -> listOf(
            DiscoverShelfId.POPULAR_MOVIES,
            DiscoverShelfId.POPULAR_TV,
            DiscoverShelfId.TOP_MOVIES,
            DiscoverShelfId.TOP_TV,
        )
        DiscoverTab.MOVIES -> listOf(
            DiscoverShelfId.POPULAR_MOVIES,
            DiscoverShelfId.TOP_MOVIES,
            DiscoverShelfId.UPCOMING_MOVIES,
            DiscoverShelfId.STUDIO_MARVEL,
            DiscoverShelfId.STUDIO_WARNER,
            DiscoverShelfId.STUDIO_UNIVERSAL,
            DiscoverShelfId.STUDIO_A24,
            DiscoverShelfId.GENRE_MOVIES,
        )
        DiscoverTab.TV -> listOf(
            DiscoverShelfId.POPULAR_TV,
            DiscoverShelfId.TOP_TV,
            DiscoverShelfId.NETWORK_NETFLIX,
            DiscoverShelfId.NETWORK_HBO,
            DiscoverShelfId.NETWORK_APPLE,
            DiscoverShelfId.NETWORK_DISNEY,
            DiscoverShelfId.NETWORK_PRIME,
            DiscoverShelfId.GENRE_TV,
        )
        DiscoverTab.GENRES -> listOf(genreShelf(genresType))
    }

    private fun defaultSource(id: DiscoverShelfId): DiscoverSource = when (id) {
        DiscoverShelfId.POPULAR_MOVIES, DiscoverShelfId.GENRE_MOVIES -> DiscoverSource.Movies()
        DiscoverShelfId.TOP_MOVIES -> DiscoverSource.Movies(sort = DiscoverSort.TOP_RATED)
        DiscoverShelfId.UPCOMING_MOVIES -> DiscoverSource.Upcoming(DiscoverMediaType.MOVIE)
        DiscoverShelfId.STUDIO_MARVEL -> DiscoverSource.Studio(DiscoverCompanies.MARVEL)
        DiscoverShelfId.STUDIO_WARNER -> DiscoverSource.Studio(DiscoverCompanies.WARNER_BROS)
        DiscoverShelfId.STUDIO_UNIVERSAL -> DiscoverSource.Studio(DiscoverCompanies.UNIVERSAL)
        DiscoverShelfId.STUDIO_A24 -> DiscoverSource.Studio(DiscoverCompanies.A24)
        DiscoverShelfId.POPULAR_TV, DiscoverShelfId.GENRE_TV -> DiscoverSource.Shows()
        DiscoverShelfId.TOP_TV -> DiscoverSource.Shows(sort = DiscoverSort.TOP_RATED)
        DiscoverShelfId.NETWORK_NETFLIX -> DiscoverSource.Network(DiscoverCompanies.NETFLIX)
        DiscoverShelfId.NETWORK_HBO -> DiscoverSource.Network(DiscoverCompanies.HBO)
        DiscoverShelfId.NETWORK_APPLE -> DiscoverSource.Network(DiscoverCompanies.APPLE_TV)
        DiscoverShelfId.NETWORK_DISNEY -> DiscoverSource.Network(DiscoverCompanies.DISNEY)
        DiscoverShelfId.NETWORK_PRIME -> DiscoverSource.Network(DiscoverCompanies.PRIME_VIDEO)
    }

    private companion object {
        const val MIN_QUERY = 2
        const val MAX_PAGES = 5
        const val RECOMMENDED_COUNT = 20
    }
}

/** The Seerr title page. Movie and show pages share one route, told apart by [mediaType]. */
data class SeerrDetailUiState(
    val loading: Boolean = true,
    val item: DiscoverItem? = null,
    val error: AppError? = null,
    /** Whether the Radarr or Sonarr servers are being loaded before the quality picker opens. */
    val loadingServers: Boolean = false,
    /** The servers the quality picker offers. Null while the picker is closed. */
    val qualityServers: List<SeerrServer>? = null,
    val requesting: Boolean = false,
    val requested: Boolean = false,
    val requestError: AppError? = null,
    val selectedSeasons: Set<Int> = emptySet(),
    val confirmingSeasons: Boolean = false,
    val confirmingCancel: Boolean = false,
    val cancelling: Boolean = false,
    /** Titles similar to this one, as Seerr recommends them. */
    val similar: List<SimilarItem> = emptyList(),
    /** The movie collection this title belongs to, with its parts in release order. */
    val collection: MovieCollection? = null,
    val syncingLibrary: Boolean = false,
    val librarySyncStarted: Boolean = false,
    val librarySyncError: AppError? = null,
)

@HiltViewModel
class SeerrDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val catalog: DiscoverCatalogUseCase,
    private val getCollection: GetMovieCollectionUseCase,
) : ViewModel() {
    private val type = DiscoverMediaType.fromWire(savedStateHandle[ARG_MEDIA_TYPE]) ?: DiscoverMediaType.MOVIE
    private val tmdbId: Int = savedStateHandle.get<String>(ARG_TMDB_ID)?.toIntOrNull() ?: 0

    private val _state = MutableStateFlow(SeerrDetailUiState())
    val state: StateFlow<SeerrDetailUiState> = _state.asStateFlow()

    /** Set once a finished download has asked Jellyfin to rescan, so it happens once per screen. */
    private var downloadSyncStarted = false

    init {
        viewModelScope.launch {
            when (val result = catalog.details(type, tmdbId)) {
                is Outcome.Ok -> {
                    _state.update { it.copy(loading = false, item = result.value) }
                    if (result.value.requestProgress == RequestProgress.AVAILABLE && result.value.jellyfinItemId == null) {
                        syncAfterDownload()
                    }
                }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = result.error) }
            }
        }
        // Similar titles and the collection load side by side, and each writes only its own field of the state.
        viewModelScope.launch {
            val similar = isolated { catalog.similar(type, tmdbId).getOrNull() }.orEmpty()
            _state.update { it.copy(similar = similar) }
        }
        viewModelScope.launch {
            if (type == DiscoverMediaType.MOVIE) {
                val collection = isolated { getCollection(tmdbId).getOrNull() }
                _state.update { it.copy(collection = collection) }
            }
        }
    }

    /**
     * The Jellyfin item that Watch Now opens. When the title is not in the library yet, the server is asked to scan
     * and the library is searched once more. Null while Jellyfin still lacks the title.
     */
    suspend fun watchItemId(): String? {
        _state.value.item?.jellyfinItemId?.let { return it }
        val found = catalog.findInLibraryAfterScan(type, tmdbId) ?: return null
        _state.update { state -> state.copy(item = state.item?.copy(jellyfinItemId = found)) }
        return found
    }

    /** Only movies can be requested here; shows request the seasons picked in the selector. */
    fun requestMovie() {
        val current = _state.value
        if (current.requesting || current.loadingServers || current.requested || type != DiscoverMediaType.MOVIE) return
        openQualityPicker()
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
        if (current.requesting || current.loadingServers || current.selectedSeasons.isEmpty() || type != DiscoverMediaType.TV) return
        if (DiscoverRules.needsMultiSeasonWarning(current.selectedSeasons.size)) {
            _state.update { it.copy(confirmingSeasons = true) }
        } else {
            openQualityPicker()
        }
    }

    fun dismissSeasonWarning() {
        _state.update { it.copy(confirmingSeasons = false) }
    }

    fun confirmSeasonWarning() {
        _state.update { it.copy(confirmingSeasons = false) }
        openQualityPicker()
    }

    /** Loads the Radarr or Sonarr servers and opens the quality picker. With no server, Seerr's defaults apply. */
    private fun openQualityPicker() {
        _state.update { it.copy(loadingServers = true, requestError = null) }
        viewModelScope.launch {
            when (val result = catalog.requestServers(type)) {
                is Outcome.Ok -> if (result.value.isEmpty()) {
                    submit(SeerrRequestOptions())
                } else {
                    _state.update { it.copy(loadingServers = false, qualityServers = result.value) }
                }
                is Outcome.Err -> _state.update { it.copy(loadingServers = false, requestError = result.error) }
            }
        }
    }

    fun dismissQualityPicker() {
        _state.update { it.copy(qualityServers = null) }
    }

    /** Sends the request with the picked server and profile, into that server's active folder. */
    fun confirmQuality(serverId: Int, profileId: Int) {
        val server = _state.value.qualityServers?.firstOrNull { it.id == serverId }
        val folder = server?.activeDirectory ?: server?.rootFolders?.firstOrNull()?.path
        submit(SeerrRequestOptions(serverId = serverId, profileId = profileId, rootFolder = folder))
    }

    private fun submit(options: SeerrRequestOptions) {
        val seasons = if (type == DiscoverMediaType.TV) _state.value.selectedSeasons.sorted() else emptyList()
        _state.update { it.copy(qualityServers = null, loadingServers = false, requesting = true, requestError = null) }
        viewModelScope.launch {
            when (val result = catalog.request(type, tmdbId, seasons, options)) {
                is Outcome.Ok -> _state.update { state ->
                    val createdId = result.value.id
                    state.copy(
                        requesting = false,
                        requested = true,
                        selectedSeasons = emptySet(),
                        item = state.item?.let { item ->
                            item.copy(
                                status = if (item.status == MediaRequestStatus.NONE) MediaRequestStatus.REQUESTED else item.status,
                                requestProgress = item.requestProgress ?: RequestProgress.PENDING,
                                seasons = item.seasons.map {
                                    if (it.seasonNumber in seasons) it.copy(status = MediaRequestStatus.REQUESTED) else it
                                },
                                requestIds = (item.requestIds + listOfNotNull(createdId)).distinct(),
                            )
                        },
                    )
                }
                is Outcome.Err -> _state.update { it.copy(requesting = false, requestError = result.error) }
            }
        }
    }

    /** Asks before removing this title. Offered while it has requests or a Seerr media record. */
    fun askCancelRequest() {
        val item = _state.value.item ?: return
        if (!DiscoverRules.canRemoveTitle(item.requestIds, item.mediaId, item.status)) return
        _state.update { it.copy(confirmingCancel = true) }
    }

    fun dismissCancelRequest() {
        _state.update { it.copy(confirmingCancel = false) }
    }

    /**
     * Deletes the active requests for this title and, when [fromArr] is set, the title from Radarr or
     * Sonarr, which aborts its download. The Arr removal runs even if deleting a request failed, so the
     * download is always stopped. Then reloads the title so it shows its current state.
     */
    fun cancelRequest(fromArr: Boolean) {
        val current = _state.value
        val item = current.item ?: return
        val ids = item.requestIds
        if (current.cancelling || (ids.isEmpty() && !fromArr)) return
        _state.update { it.copy(confirmingCancel = false, cancelling = true, requestError = null) }
        viewModelScope.launch {
            val requestError = catalog.cancel(ids).errorOrNull()
            val arrError = if (fromArr) {
                catalog.deleteFromArr(item.mediaId, item.tmdbId, type == DiscoverMediaType.MOVIE).errorOrNull()
            } else {
                null
            }
            if (fromArr && arrError == null) launch { catalog.refreshLibrary() }
            val error = arrError ?: requestError
            _state.update { state ->
                state.copy(
                    cancelling = false,
                    requested = false,
                    requestError = error,
                    item = if (error == null) state.item?.copy(requestIds = emptyList()) else state.item,
                )
            }
            val refreshed = catalog.details(type, tmdbId)
            if (refreshed is Outcome.Ok) _state.update { it.copy(item = refreshed.value) }
        }
    }

    /**
     * Reloads the progress of a title that is queued, searched for or downloading, so its bar and time
     * left stay live. The rest of the title keeps its local state. A download that just completed asks
     * Jellyfin to rescan.
     */
    fun refreshProgress() {
        val before = _state.value.item?.requestProgress
        if (!DiscoverRules.isInProgress(before)) return
        viewModelScope.launch {
            val refreshed = catalog.details(type, tmdbId).getOrNull() ?: return@launch
            _state.update { state ->
                state.copy(
                    item = state.item?.copy(
                        status = refreshed.status,
                        downloads = refreshed.downloads,
                        download = refreshed.download,
                        requestProgress = refreshed.requestProgress,
                        jellyfinItemId = refreshed.jellyfinItemId ?: state.item.jellyfinItemId,
                    ),
                )
            }
            if (DiscoverRules.downloadCompleted(before, refreshed.requestProgress)) syncAfterDownload()
        }
    }

    /** Asks Jellyfin to rescan now, shows the state, and re-checks the library link after a short wait. */
    fun syncLibrary() {
        if (_state.value.syncingLibrary) return
        _state.update { it.copy(syncingLibrary = true, librarySyncStarted = false, librarySyncError = null) }
        viewModelScope.launch {
            when (val result = catalog.refreshLibrary()) {
                is Outcome.Ok -> _state.update { it.copy(librarySyncStarted = true) }
                is Outcome.Err -> {
                    _state.update { it.copy(syncingLibrary = false, librarySyncError = result.error) }
                    return@launch
                }
            }
            delay(LIBRARY_RECHECK_MILLIS)
            reloadLibraryLink()
            _state.update { it.copy(syncingLibrary = false) }
        }
    }

    /** Asks Jellyfin to rescan once, then re-checks the library link after it has indexed the new file and subtitles. */
    private fun syncAfterDownload() {
        if (downloadSyncStarted) return
        downloadSyncStarted = true
        viewModelScope.launch {
            catalog.refreshLibrary()
            delay(DOWNLOAD_INDEX_MILLIS)
            reloadLibraryLink()
        }
    }

    private suspend fun reloadLibraryLink() {
        val refreshed = catalog.details(type, tmdbId).getOrNull() ?: return
        _state.update { state ->
            state.copy(item = state.item?.copy(jellyfinItemId = refreshed.jellyfinItemId ?: state.item.jellyfinItemId))
        }
    }

    companion object {
        const val ARG_MEDIA_TYPE = "mediaType"
        const val ARG_TMDB_ID = "tmdbId"
        /** How long Jellyfin gets to index a finished download and its subtitles before the title is read again. */
        const val DOWNLOAD_INDEX_MILLIS = 60_000L
        /** How long after a manual sync the library link is checked again. */
        const val LIBRARY_RECHECK_MILLIS = 10_000L
    }
}

/** An actor's page: the portrait and biography, and the movies and shows they appear in. */
data class PersonUiState(
    val loading: Boolean = true,
    val person: PersonDetail? = null,
    val error: AppError? = null,
)

@HiltViewModel
class PersonDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getPerson: GetPersonUseCase,
) : ViewModel() {
    private val castId = Routes.itemId(savedStateHandle[Routes.ARG_ID])
    private val name = Routes.itemId(savedStateHandle[Routes.ARG_NAME])

    private val _state = MutableStateFlow(PersonUiState())
    val state: StateFlow<PersonUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = when (val result = getPerson(castId, name)) {
                is Outcome.Ok -> PersonUiState(loading = false, person = result.value)
                is Outcome.Err -> PersonUiState(loading = false, error = result.error)
            }
        }
    }
}
