package com.meridian.tv.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.ScreenHeader
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

private val CardWidth = 150.dp
private val CardHeight = 225.dp
internal val StatusBlue = Color(0xFF2563EB)
internal val StatusAmber = Color(0xFFF59E0B)

/**
 * Seerr's catalogue, split by kind so the screen stays calm: trending on one tab, movies and
 * shows on their own tabs, and a genre browser. Search sits above the tabs and replaces them
 * while a query is shown.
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
    val context = androidx.compose.ui.platform.LocalContext.current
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
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = Dimens.SafeVertical),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val search = state.searchResults
            if (search != null) {
                item(key = "search") {
                    DiscoverShelf(stringResource(R.string.discover_search_results, state.searchQuery), search, actions)
                }
            } else {
                when (state.tab) {
                    DiscoverTab.TRENDING -> {
                        if (state.recommended.isNotEmpty()) {
                            item(key = "recommended") {
                                DiscoverShelf(stringResource(R.string.discover_recommended), state.recommended, actions)
                            }
                        }
                        item(key = "trending-movies") {
                            DiscoverShelf(stringResource(R.string.discover_trending_movies), state.trendingMovies, actions)
                        }
                        item(key = "trending-tv") {
                            DiscoverShelf(stringResource(R.string.discover_trending_tv), state.trendingTv, actions)
                        }
                    }
                    DiscoverTab.MOVIES -> {
                        item(key = "popular-movies") {
                            DiscoverShelf(stringResource(R.string.discover_popular_movies), state.popularMovies, actions)
                        }
                        item(key = "upcoming-movies") {
                            DiscoverShelf(stringResource(R.string.discover_upcoming_movies), state.upcomingMovies, actions)
                        }
                        genreBrowse(DiscoverMediaType.MOVIE, state.movieBrowse, viewModel, actions)
                    }
                    DiscoverTab.TV -> {
                        item(key = "popular-tv") {
                            DiscoverShelf(stringResource(R.string.discover_popular_tv), state.popularTv, actions)
                        }
                        item(key = "upcoming-tv") {
                            DiscoverShelf(stringResource(R.string.discover_upcoming_tv), state.upcomingTv, actions)
                        }
                        genreBrowse(DiscoverMediaType.TV, state.tvBrowse, viewModel, actions)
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
                        val browse = if (state.genresType == DiscoverMediaType.MOVIE) state.movieBrowse else state.tvBrowse
                        genreBrowse(state.genresType, browse, viewModel, actions)
                    }
                }
            }
        }
    }
}

/** A genre filter row followed by the titles of the chosen genre. */
private fun androidx.compose.foundation.lazy.LazyListScope.genreBrowse(
    type: DiscoverMediaType,
    browse: GenreBrowse,
    viewModel: DiscoverViewModel,
    actions: HomeActions,
) {
    item(key = "genres-$type") {
        GenreRow(browse) { viewModel.selectGenre(type, it) }
    }
    item(key = "browse-$type") {
        val title = browse.selected?.name ?: stringResource(
            if (type == DiscoverMediaType.MOVIE) R.string.discover_popular_movies else R.string.discover_popular_tv,
        )
        DiscoverShelf(title, browse.items, actions)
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

/** A titled horizontal row of cards. Shows a spinner while loading and a note when empty. */
@Composable
private fun DiscoverShelf(title: String, items: List<DiscoverItem>?, actions: HomeActions) {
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
            else -> LazyRow(
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(items, key = { _, item -> "${item.mediaType.wire}-${item.tmdbId}" }) { _, item ->
                    DiscoverCard(item) { actions.openDiscover(item.mediaType, item.tmdbId) }
                }
            }
        }
    }
}

@Composable
private fun DiscoverCard(item: DiscoverItem, onClick: () -> Unit) {
    Column(Modifier.width(CardWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(onClick = onClick, modifier = Modifier.size(CardWidth, CardHeight)) {
            val poster = item.posterUrl
            if (poster != null) {
                AsyncImage(
                    model = poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(Palette.SurfaceHigh).padding(10.dp), contentAlignment = Alignment.Center) {
                    Text(item.title, style = Type.Caption, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { StatusPill(item.status) }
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
