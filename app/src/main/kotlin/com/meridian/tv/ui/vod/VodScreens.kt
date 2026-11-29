package com.meridian.tv.ui.vod

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.ShelfKind
import com.meridian.domain.model.VodShelf
import com.meridian.tv.R
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.durationText
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun FeaturedScreen(actions: HomeActions, onOpenSettings: () -> Unit, viewModel: VodViewModel = hiltViewModel()) {
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val shelves by viewModel.featured.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshProgress()
        onPauseOrDispose { }
    }
    VodSection(connected, shelves, syncing, combined = true, actions = actions, onOpenSettings = onOpenSettings)
}

@Composable
fun LibraryScreen(
    type: MediaType,
    actions: HomeActions,
    onOpenSettings: () -> Unit,
    viewModel: VodViewModel = hiltViewModel(),
) {
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val shelves by viewModel.shelves(type).collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    LifecycleResumeEffect(type) {
        if (type == MediaType.SERIES) viewModel.refreshNextUp()
        if (type == MediaType.MOVIE) viewModel.refreshResumableMovies()
        onPauseOrDispose { }
    }
    VodSection(connected, shelves, syncing, combined = false, actions = actions, onOpenSettings = onOpenSettings)
}

@Composable
private fun VodSection(
    connected: Boolean?,
    shelves: List<VodShelf>?,
    syncing: Boolean,
    combined: Boolean,
    actions: HomeActions,
    onOpenSettings: () -> Unit,
) {
    when {
        connected == null -> LoadingBox()
        connected == false -> EmptyState(
            icon = Icons.Rounded.VideoLibrary,
            title = stringResource(R.string.vod_not_connected_title),
            message = stringResource(R.string.vod_not_connected_message),
            actionLabel = stringResource(R.string.open_settings),
            onAction = onOpenSettings,
        )
        shelves == null -> LoadingBox()
        shelves.isEmpty() && syncing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Spinner()
                Text(stringResource(R.string.vod_syncing), color = Palette.TextDim)
            }
        }
        shelves.isEmpty() -> EmptyState(
            icon = Icons.Rounded.Movie,
            title = stringResource(R.string.vod_empty_title),
            message = stringResource(R.string.vod_empty_message),
        )
        else -> ShelfBrowser(shelves, combined, actions::openMedia)
    }
}

/** Shelves of artwork under a spotlight that describes whichever title is highlighted. */
@Composable
private fun ShelfBrowser(shelves: List<VodShelf>, combined: Boolean, onOpen: (MediaItem) -> Unit) {
    var focusedItem by remember { mutableStateOf(shelves.firstOrNull()?.items?.firstOrNull()) }
    var spotlight by remember { mutableStateOf(focusedItem) }
    // Racing along a shelf should not reload the backdrop for every title passed.
    LaunchedEffect(focusedItem) {
        delay(160)
        spotlight = focusedItem
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop(spotlight?.backdropUrl ?: spotlight?.thumbUrl)
        Column(Modifier.fillMaxSize()) {
            Spotlight(spotlight, Modifier.fillMaxWidth().height(206.dp))
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shelves, key = { it.key }, contentType = { it.kind == ShelfKind.CONTINUE_WATCHING || it.kind == ShelfKind.FEATURED }) { shelf ->
                    Column {
                        Text(
                            shelfTitle(shelf, combined),
                            style = Type.Title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 20.dp, end = Dimens.SafeHorizontal),
                        )
                        val wide = shelf.kind == ShelfKind.CONTINUE_WATCHING || shelf.kind == ShelfKind.FEATURED ||
                            shelf.kind == ShelfKind.NEXT_UP
                        LazyRow(
                            // Returning to a shelf lands on the title last highlighted in it.
                            modifier = Modifier.fillMaxWidth().focusRestorer(),
                            contentPadding = PaddingValues(start = 20.dp, end = Dimens.SafeHorizontal, top = 12.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(shelf.items, key = { it.id }) { item ->
                                val modifier = Modifier
                                    .onFocusChanged { if (it.isFocused) focusedItem = item }
                                    .focusMemory("${shelf.key}:${item.id}")
                                when {
                                    shelf.kind == ShelfKind.RESUME_MOVIES -> ResumeCard(item, { onOpen(item) }, modifier)
                                    wide -> WideCard(item, { onOpen(item) }, modifier)
                                    else -> PosterCard(item, { onOpen(item) }, modifier)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun shelfTitle(shelf: VodShelf, combined: Boolean): String = when (shelf.kind) {
    ShelfKind.CONTINUE_WATCHING, ShelfKind.RESUME_MOVIES -> stringResource(R.string.shelf_continue_watching)
    ShelfKind.NEXT_UP -> stringResource(R.string.shelf_next_up)
    ShelfKind.FEATURED -> stringResource(R.string.shelf_featured)
    ShelfKind.RECENT_MOVIES ->
        stringResource(if (combined) R.string.shelf_recent_movies else R.string.shelf_recently_added)
    ShelfKind.RECENT_SERIES ->
        stringResource(if (combined) R.string.shelf_recent_series else R.string.shelf_recently_added)
    ShelfKind.GENRE -> shelf.title.orEmpty()
    ShelfKind.UNCATEGORIZED -> stringResource(R.string.shelf_uncategorized)
}

/** Artwork bleeding in from the top corner and dissolving into the background. */
@Composable
fun Backdrop(url: String?, modifier: Modifier = Modifier, heightFraction: Float = 0.72f) {
    Box(modifier.fillMaxSize()) {
        Crossfade(targetState = url, animationSpec = tween(350), label = "backdrop") { current ->
            if (current != null) {
                AsyncImage(
                    model = current,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(heightFraction),
                )
            }
        }
        // Text sits on the start side, which is the right-hand side in a right-to-left layout.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val solid = Palette.Background
        val stops = if (rtl) {
            arrayOf(0f to solid.copy(alpha = 0.25f), 0.55f to solid.copy(alpha = 0.82f), 1f to solid)
        } else {
            arrayOf(0f to solid, 0.45f to solid.copy(alpha = 0.82f), 1f to solid.copy(alpha = 0.25f))
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*stops)))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Transparent, heightFraction * 0.55f to Palette.Background.copy(alpha = 0.55f), heightFraction to Palette.Background),
            ),
        )
    }
}

@Composable
private fun Spotlight(item: MediaItem?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(start = 20.dp, top = Dimens.SafeVertical, end = Dimens.SafeHorizontal),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (item == null) return@Column
        val episode = item.type == MediaType.EPISODE
        Text(
            text = if (episode) item.seriesName ?: item.name else item.name,
            style = Type.Display,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(0.7f),
        )
        if (episode) {
            Text(episodeLabel(item), style = Type.Title, color = Palette.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MediaMeta(item)
        Text(
            item.overview.orEmpty(),
            style = Type.Body,
            color = Palette.TextDim,
            maxLines = if (episode) 2 else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(0.58f),
        )
    }
}

@Composable
fun episodeLabel(item: MediaItem): String {
    val season = item.seasonNumber
    val number = item.episodeNumber
    val code = when {
        season != null && number != null -> stringResource(R.string.episode_code, season, number)
        number != null -> stringResource(R.string.episode_number, number)
        else -> null
    }
    return listOfNotNull(code, item.name.takeIf { it.isNotBlank() }).joinToString("  ·  ")
}

/** Year, runtime, age rating, score and genres on one line. */
@Composable
fun MediaMeta(item: MediaItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        item.communityRating?.takeIf { it > 0f }?.let { rating ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
                Text(String.format(Locale.ROOT, "%.1f", rating), style = Type.Label, color = Palette.Text)
            }
        }
        item.year?.let { Text(it.toString(), style = Type.Label, color = Palette.TextDim) }
        item.runtimeMs?.takeIf { it > 0 }?.let { Text(context.durationText(it), style = Type.Label, color = Palette.TextDim) }
        item.officialRating?.let { rating ->
            Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).background(Palette.SurfaceBright).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(rating, style = Type.Caption, color = Palette.Text)
            }
        }
        if (item.genres.isNotEmpty()) {
            Text(
                item.genres.take(3).joinToString("  ·  "),
                style = Type.Label,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun PosterCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(onClick, modifier.size(124.dp, 186.dp), focusedScale = 1.08f) {
        Artwork(item.posterUrl ?: item.thumbUrl, item.name)
        CardStatus(item)
    }
}

/** A movie part way through: its poster with the playback line along the bottom, and its title beneath. */
@Composable
private fun ResumeCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(Modifier.width(124.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusCard(onClick, modifier.size(124.dp, 186.dp), focusedScale = 1.08f) {
            Artwork(item.posterUrl ?: item.thumbUrl, item.name)
            CardStatus(item)
        }
        Text(item.name, style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun WideCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(onClick, modifier.size(248.dp, 140.dp), focusedScale = 1.06f) {
        Artwork(item.thumbUrl ?: item.backdropUrl ?: item.posterUrl, item.name)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f)),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            Text(
                text = if (item.type == MediaType.EPISODE) item.seriesName ?: item.name else item.name,
                style = Type.Label,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.type == MediaType.EPISODE) {
                Text(episodeLabel(item), style = Type.Caption, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        CardStatus(item)
    }
}

@Composable
private fun Artwork(url: String?, name: String) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        Box(Modifier.fillMaxSize().background(Palette.SurfaceHigh).padding(10.dp), contentAlignment = Alignment.Center) {
            Text(name, style = Type.Label, color = Palette.TextDim, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    } else {
        AsyncImage(
            model = url,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onError = { failed = true },
        )
    }
}

/** Watched tick in the corner, or a progress line along the bottom edge. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CardStatus(item: MediaItem) {
    if (item.played) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(Palette.Success),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.watched), tint = Color.Black, modifier = Modifier.size(15.dp))
        }
    }
    item.progressFraction?.let { fraction ->
        ProgressLine(fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), track = Color.Black.copy(alpha = 0.55f), height = 5.dp)
    }
}
