package com.meridian.tv.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.RequestProgress
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.ScreenHeader
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val CardWidth = 150.dp
private val CardHeight = 225.dp
private val HeroHeight = 190.dp
internal val StatusBlue = Color(0xFF2563EB)
internal val StatusAmber = Color(0xFFF59E0B)
/** Keeps a card's badge and progress bar drawn above the poster while the card is focused and lifted. */
private const val FOCUS_OVERLAY_Z = 10f

private const val HERO_COUNT = 5
private const val LOAD_MORE_AHEAD = 4
private const val REQUESTS_REFRESH_MILLIS = 15_000L

/**
 * Seerr's catalogue: a hero spotlight, then rows of titles per tab. Search sits above the tabs and
 * replaces them while a query is shown. Rows page in as the viewer moves towards their end.
 */
@Composable
fun DiscoverScreen(
    actions: HomeActions,
    onOpenSettings: () -> Unit,
    searchFocus: FocusRequester? = null,
    viewModel: DiscoverViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (state.configured) {
        null -> LoadingBox()
        false -> EmptyState(
            icon = Icons.Rounded.Explore,
            title = stringResource(R.string.discover_unconfigured_title),
            message = stringResource(R.string.discover_unconfigured_message),
            actionLabel = stringResource(R.string.open_settings),
            onAction = onOpenSettings,
        )
        true -> DiscoverContent(state, actions, viewModel, searchFocus)
    }
}

@Composable
private fun DiscoverContent(
    state: DiscoverUiState,
    actions: HomeActions,
    viewModel: DiscoverViewModel,
    searchFocus: FocusRequester?,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            viewModel.refreshMyRequests()
            delay(REQUESTS_REFRESH_MILLIS)
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, top = Dimens.SafeVertical, end = Dimens.SafeHorizontal)) {
        ScreenHeader(stringResource(R.string.discover_title))
        TvTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            label = stringResource(R.string.discover_search_label),
            placeholder = stringResource(R.string.discover_search_hint),
            leadingIcon = Icons.Rounded.Search,
            imeAction = ImeAction.Search,
            onImeAction = viewModel::submitSearch,
            modifier = Modifier.fillMaxWidth(0.6f).then(if (searchFocus != null) Modifier.focusRequester(searchFocus) else Modifier),
        )
        LazyRow(
            contentPadding = PaddingValues(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(DiscoverTab.entries, key = { it.name }) { tab ->
                MChip(
                    text = stringResource(tabLabel(tab)),
                    selected = tab == state.tab,
                    onClick = { viewModel.selectTab(tab) },
                )
            }
        }
        state.error?.let { error ->
            Text(
                stringResource(R.string.discover_load_failed, context.errorText(error)),
                style = Type.Caption,
                color = Palette.Live,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val search = state.searchResults
            if (search != null) {
                item(key = "search") {
                    DiscoverShelf("search", stringResource(R.string.discover_search_results, state.searchQuery), search, actions)
                }
            } else {
                val hero = heroItems(state)
                if (hero.isNotEmpty()) {
                    item(key = "hero") { HeroSpotlight(hero, actions) }
                }
                when (state.tab) {
                    DiscoverTab.TRENDING -> {
                        if (state.myRequests.isNotEmpty()) {
                            item(key = "my-requests") { MyRequestsShelf(state.myRequests, actions) }
                        }
                        if (state.recommended.isNotEmpty()) {
                            item(key = "recommended") {
                                DiscoverShelf("recommended", stringResource(R.string.discover_recommended), state.recommended, actions)
                            }
                        }
                        shelf(state, viewModel, actions, DiscoverShelfId.POPULAR_MOVIES, { stringResource(R.string.discover_trending_movies) })
                        shelf(state, viewModel, actions, DiscoverShelfId.POPULAR_TV, { stringResource(R.string.discover_trending_tv) })
                        shelf(state, viewModel, actions, DiscoverShelfId.TOP_MOVIES, { stringResource(R.string.discover_top_movies) })
                        shelf(state, viewModel, actions, DiscoverShelfId.TOP_TV, { stringResource(R.string.discover_top_tv) })
                    }
                    DiscoverTab.MOVIES -> {
                        shelf(state, viewModel, actions, DiscoverShelfId.POPULAR_MOVIES, { stringResource(R.string.discover_popular_movies) })
                        shelf(state, viewModel, actions, DiscoverShelfId.TOP_MOVIES, { stringResource(R.string.discover_top_movies) })
                        shelf(state, viewModel, actions, DiscoverShelfId.UPCOMING_MOVIES, { stringResource(R.string.discover_upcoming_movies) })
                        shelf(state, viewModel, actions, DiscoverShelfId.STUDIO_MARVEL, { stringResource(R.string.discover_studio_marvel) })
                        shelf(state, viewModel, actions, DiscoverShelfId.STUDIO_WARNER, { stringResource(R.string.discover_studio_warner) })
                        shelf(state, viewModel, actions, DiscoverShelfId.STUDIO_UNIVERSAL, { stringResource(R.string.discover_studio_universal) })
                        shelf(state, viewModel, actions, DiscoverShelfId.STUDIO_A24, { stringResource(R.string.discover_studio_a24) })
                        genreBrowse(DiscoverMediaType.MOVIE, state, viewModel, actions)
                    }
                    DiscoverTab.TV -> {
                        shelf(state, viewModel, actions, DiscoverShelfId.POPULAR_TV, { stringResource(R.string.discover_popular_tv) })
                        shelf(state, viewModel, actions, DiscoverShelfId.TOP_TV, { stringResource(R.string.discover_top_tv) })
                        shelf(state, viewModel, actions, DiscoverShelfId.NETWORK_NETFLIX, { stringResource(R.string.discover_network_netflix) })
                        shelf(state, viewModel, actions, DiscoverShelfId.NETWORK_HBO, { stringResource(R.string.discover_network_hbo) })
                        shelf(state, viewModel, actions, DiscoverShelfId.NETWORK_APPLE, { stringResource(R.string.discover_network_apple) })
                        shelf(state, viewModel, actions, DiscoverShelfId.NETWORK_DISNEY, { stringResource(R.string.discover_network_disney) })
                        shelf(state, viewModel, actions, DiscoverShelfId.NETWORK_PRIME, { stringResource(R.string.discover_network_prime) })
                        genreBrowse(DiscoverMediaType.TV, state, viewModel, actions)
                    }
                    DiscoverTab.GENRES -> {
                        item(key = "genre-type") {
                            Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MChip(
                                    text = stringResource(R.string.discover_tab_movies),
                                    selected = state.genresType == DiscoverMediaType.MOVIE,
                                    onClick = { viewModel.setGenresType(DiscoverMediaType.MOVIE) },
                                )
                                MChip(
                                    text = stringResource(R.string.discover_tab_tv),
                                    selected = state.genresType == DiscoverMediaType.TV,
                                    onClick = { viewModel.setGenresType(DiscoverMediaType.TV) },
                                )
                            }
                        }
                        genreBrowse(state.genresType, state, viewModel, actions)
                    }
                }
            }
        }
    }
}

/** The titles the hero spotlight cycles through: the first few with artwork on the current tab. */
private fun heroItems(state: DiscoverUiState): List<DiscoverItem> {
    val titles = when (state.tab) {
        DiscoverTab.TRENDING -> state.trending.orEmpty()
        DiscoverTab.MOVIES -> state.shelves[DiscoverShelfId.POPULAR_MOVIES]?.items.orEmpty()
        DiscoverTab.TV -> state.shelves[DiscoverShelfId.POPULAR_TV]?.items.orEmpty()
        DiscoverTab.GENRES -> emptyList()
    }
    return titles.filter { it.backdropUrl != null }.take(HERO_COUNT)
}

/** A genre filter row followed by the titles of the chosen genre, which page in as they are needed. */
private fun LazyListScope.genreBrowse(
    type: DiscoverMediaType,
    state: DiscoverUiState,
    viewModel: DiscoverViewModel,
    actions: HomeActions,
) {
    val browse = if (type == DiscoverMediaType.MOVIE) state.movieBrowse else state.tvBrowse
    item(key = "genres-$type") {
        GenreRow(browse) { viewModel.selectGenre(type, it) }
    }
    val id = if (type == DiscoverMediaType.MOVIE) DiscoverShelfId.GENRE_MOVIES else DiscoverShelfId.GENRE_TV
    shelf(state, viewModel, actions, id, {
        browse.selected?.name ?: stringResource(
            if (type == DiscoverMediaType.MOVIE) R.string.discover_popular_movies else R.string.discover_popular_tv,
        )
    })
}

/** One row of Discover, loaded from its shelf. [hideWhenEmpty] drops the row once it has loaded with no titles. */
private fun LazyListScope.shelf(
    state: DiscoverUiState,
    viewModel: DiscoverViewModel,
    actions: HomeActions,
    id: DiscoverShelfId,
    title: @Composable () -> String,
    hideWhenEmpty: Boolean = false,
) {
    val shelf = state.shelves[id]
    if (hideWhenEmpty && shelf?.items?.isEmpty() == true) return
    item(key = id.name) {
        DiscoverShelf(
            keyPrefix = id.name,
            title = title(),
            items = shelf?.items,
            actions = actions,
            onLoadMore = { viewModel.loadMore(id) },
        )
    }
}

private fun tabLabel(tab: DiscoverTab): Int = when (tab) {
    DiscoverTab.TRENDING -> R.string.discover_tab_trending
    DiscoverTab.MOVIES -> R.string.discover_tab_movies
    DiscoverTab.TV -> R.string.discover_tab_tv
    DiscoverTab.GENRES -> R.string.discover_tab_genres
}

@Composable
private fun GenreRow(browse: GenreBrowse, onSelect: (com.meridian.domain.model.SeerrGenre?) -> Unit) {
    val genres = browse.genres ?: return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            MChip(stringResource(R.string.discover_all_genres), selected = browse.selected == null, onClick = { onSelect(null) })
        }
        items(genres, key = { it.id }) { genre ->
            MChip(genre.name, selected = browse.selected?.id == genre.id, onClick = { onSelect(genre) })
        }
    }
}

/** The Trending tab's hero: a backdrop with the title, its facts and a button; left and right cycle the titles. */
@Composable
private fun HeroSpotlight(items: List<DiscoverItem>, actions: HomeActions) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val current = items[index.coerceIn(items.indices)]
    Box(
        Modifier
            .fillMaxWidth()
            .height(HeroHeight)
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.SurfaceHigh),
    ) {
        AsyncImage(
            model = current.backdropUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = 0.88f), Color.Black.copy(alpha = 0.55f), Color.Transparent),
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Palette.Background.copy(alpha = 0.85f))),
            ),
        )
        Column(
            Modifier.align(Alignment.CenterStart).padding(14.dp).width(640.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                current.title,
                style = Type.Title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                current.year?.let { Text(it.toString(), style = Type.Caption, color = dimContent()) }
                current.rating?.let { Text(stringResource(R.string.seerr_rating, it), style = Type.Caption, color = dimContent()) }
                StatusPill(current.status)
            }
            current.overview?.let {
                Text(
                    it,
                    style = Type.Body.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.TextDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MButton(
                    text = stringResource(R.string.discover_hero_action),
                    icon = Icons.Rounded.Info,
                    style = ButtonStyle.PRIMARY,
                    onClick = { actions.openDiscover(current.mediaType, current.tmdbId) },
                    modifier = Modifier
                        .focusMemory("discover:hero", default = true)
                        .onPreviewKeyEvent { event ->
                            val step = when (event.key) {
                                Key.DirectionLeft -> -1
                                Key.DirectionRight -> 1
                                else -> 0
                            }
                            if (step != 0 && items.size > 1 && event.type == KeyEventType.KeyDown) {
                                index = (index + step + items.size) % items.size
                                true
                            } else {
                                false
                            }
                        },
                )
                if (items.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items.indices.forEach { i ->
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (i == index) Palette.Accent else Palette.TextFaint),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The viewer's recent requests with their download progress and time left. */
@Composable
private fun MyRequestsShelf(requests: List<MyRequest>, actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.discover_my_requests), Modifier.padding(start = 8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(requests, key = { "${it.mediaType.wire}-${it.tmdbId}" }) { request ->
                MyRequestCard(
                    request = request,
                    memoryKey = "discover:requests:${request.mediaType.wire}:${request.tmdbId}",
                ) { actions.openDiscover(request.mediaType, request.tmdbId) }
            }
        }
    }
}

@Composable
private fun MyRequestCard(request: MyRequest, memoryKey: String, onClick: () -> Unit) {
    Column(Modifier.width(CardWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(onClick = onClick, modifier = Modifier.size(CardWidth, CardHeight).focusMemory(memoryKey)) {
            PosterArt(request.posterUrl, request.title)
            Box(Modifier.align(Alignment.TopEnd).zIndex(FOCUS_OVERLAY_Z).padding(8.dp)) { EtaBadge(request) }
            request.progress?.let {
                DownloadBar(
                    it,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(FOCUS_OVERLAY_Z)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
        Text(
            request.title,
            style = Type.Caption,
            color = dimContent(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(CardWidth),
        )
    }
}

@Composable
private fun EtaBadge(request: MyRequest) {
    val label = requestEtaLabel(request)
    when (request.state) {
        RequestProgress.AVAILABLE -> Badge(label, Palette.Success, contentColor = Color.Black)
        RequestProgress.PENDING, RequestProgress.SEARCHING -> Badge(label, Palette.SurfaceBright)
        RequestProgress.DOWNLOADING -> Badge(
            label,
            if (request.remainingMillis == null && request.progress == null) Palette.SurfaceBright else StatusBlue,
        )
    }
}

/** "Ready", "Queued", "Searching...", or the download's own time left or percentage. */
@Composable
private fun requestEtaLabel(request: MyRequest): String = when (request.state) {
    RequestProgress.AVAILABLE -> stringResource(R.string.request_eta_ready)
    RequestProgress.PENDING -> stringResource(R.string.request_eta_queued)
    RequestProgress.SEARCHING -> stringResource(R.string.request_eta_searching)
    RequestProgress.DOWNLOADING ->
        downloadEtaLabel(request.progress, request.remainingMillis) ?: stringResource(R.string.request_eta_downloading)
}

/**
 * The time left, such as "14m left" or "1h 20m left". Without a time, the percentage that has
 * arrived. Null when neither is known.
 */
@Composable
internal fun downloadEtaLabel(progress: Float?, remainingMillis: Long?): String? {
    if (remainingMillis != null) {
        val minutes = remainingMillis / 60_000L
        return when {
            minutes == 0L -> stringResource(R.string.request_eta_finishing)
            minutes < 60L -> stringResource(R.string.request_eta_minutes, minutes.toInt())
            minutes % 60L == 0L -> stringResource(R.string.request_eta_hours_only, (minutes / 60L).toInt())
            else -> stringResource(R.string.request_eta_hours, (minutes / 60L).toInt(), (minutes % 60L).toInt())
        }
    }
    return progress?.let { stringResource(R.string.request_eta_percent, (it * 100f).roundToInt()) }
}

@Composable
internal fun DownloadBar(progress: Float, modifier: Modifier = Modifier.width(CardWidth)) {
    Box(
        modifier
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Palette.SurfaceHigh),
    ) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Palette.Accent))
    }
}

/** A titled horizontal row of cards. Shows a spinner while loading and a note when empty. */
@Composable
private fun DiscoverShelf(
    keyPrefix: String,
    title: String,
    items: List<DiscoverItem>?,
    actions: HomeActions,
    onLoadMore: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title, Modifier.padding(start = 8.dp))
        when {
            items == null -> Box(Modifier.fillMaxWidth().height(CardHeight), contentAlignment = Alignment.Center) {
                Spinner(size = 36.dp)
            }
            items.isEmpty() -> Text(
                stringResource(R.string.discover_empty),
                style = Type.Body,
                color = Palette.TextDim,
                modifier = Modifier.padding(start = 8.dp),
            )
            else -> PagedRow(keyPrefix, items, actions, onLoadMore)
        }
    }
}

/** Asks for the next page once focus comes within [LOAD_MORE_AHEAD] cards of the end of the row. */
@Composable
private fun PagedRow(keyPrefix: String, items: List<DiscoverItem>, actions: HomeActions, onLoadMore: () -> Unit) {
    val listState = rememberLazyListState()
    val loadMore by rememberUpdatedState(onLoadMore)
    var focused by remember { mutableStateOf(false) }
    val count = items.size
    LaunchedEffect(focused, count) {
        if (!focused) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= count - LOAD_MORE_AHEAD) loadMore() }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.onFocusChanged { focused = it.hasFocus },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(items, key = { _, item -> "${item.mediaType.wire}-${item.tmdbId}" }) { _, item ->
            DiscoverCard(
                item = item,
                memoryKey = "discover:$keyPrefix:${item.mediaType.wire}:${item.tmdbId}",
            ) { actions.openDiscover(item.mediaType, item.tmdbId) }
        }
    }
}

@Composable
private fun DiscoverCard(item: DiscoverItem, memoryKey: String, onClick: () -> Unit) {
    Column(Modifier.width(CardWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(onClick = onClick, modifier = Modifier.size(CardWidth, CardHeight).focusMemory(memoryKey)) {
            PosterArt(item.posterUrl, item.title)
            Box(Modifier.align(Alignment.TopStart).zIndex(FOCUS_OVERLAY_Z).padding(8.dp)) { StatusPill(item.status) }
        }
        Text(
            item.title,
            style = Type.Caption,
            color = dimContent(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(CardWidth),
        )
    }
}

@Composable
private fun PosterArt(url: String?, title: String) {
    if (url != null) {
        AsyncImage(
            model = url,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Box(Modifier.fillMaxSize().background(Palette.SurfaceHigh).padding(10.dp), contentAlignment = Alignment.Center) {
            Text(title, style = Type.Caption, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The request state of a title, as a coloured pill. Unrequested titles show nothing. */
@Composable
fun StatusPill(status: MediaRequestStatus) {
    when (status) {
        MediaRequestStatus.AVAILABLE -> Badge(stringResource(R.string.seerr_status_available), Palette.Success)
        MediaRequestStatus.PARTIALLY_AVAILABLE -> Badge(stringResource(R.string.seerr_status_partial), StatusBlue)
        MediaRequestStatus.REQUESTED -> Badge(stringResource(R.string.seerr_status_requested), StatusAmber, contentColor = Color.Black)
        MediaRequestStatus.NONE -> Unit
    }
}
