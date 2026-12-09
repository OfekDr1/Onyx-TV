package com.meridian.tv.ui.vod

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.Season
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.VodTrailer
import com.meridian.tv.R
import com.meridian.tv.player.openInExternalPlayer
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusMemoryScope
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.TrailerOverlay
import com.meridian.tv.ui.components.TrailerOverlayDialog
import com.meridian.tv.ui.components.accentContent
import com.meridian.tv.ui.components.collectionRow
import com.meridian.tv.ui.components.creditRows
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusEnterTarget
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.rememberTrailerOverlay
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.durationText
import com.meridian.tv.ui.util.errorText
import kotlinx.coroutines.launch

@Composable
fun MovieDetailScreen(
    onPlay: (PlaybackRequest) -> Unit,
    onBack: () -> Unit,
    onOpenSimilar: (SimilarItem) -> Unit,
    onOpenPerson: (CastMember) -> Unit,
    viewModel: MovieDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val trailer by viewModel.trailer.collectAsStateWithLifecycle()
    val cast by viewModel.cast.collectAsStateWithLifecycle()
    val similar by viewModel.similar.collectAsStateWithLifecycle()
    val collection by viewModel.collection.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val item = state.item
    val trailerOverlay = rememberTrailerOverlay()
    FocusMemoryScope {
        Box(Modifier.fillMaxSize().background(Palette.Background)) {
            trailerOverlay.url.value?.let { url ->
                TrailerOverlayDialog(title = item?.name.orEmpty(), trailerUrl = url, onClose = trailerOverlay::close)
            }
            when {
                item != null -> {
                    Backdrop(item.backdropUrl ?: item.thumbUrl, heightFraction = 1f)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 56.dp, top = 40.dp, end = 56.dp, bottom = Dimens.SafeVertical),
                        verticalArrangement = Arrangement.spacedBy(40.dp),
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().fillParentMaxHeight(0.8f),
                                horizontalArrangement = Arrangement.spacedBy(36.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                if (item.posterUrl != null) {
                                    AsyncImage(
                                        model = item.posterUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(200.dp, 300.dp).clip(RoundedCornerShape(14.dp)),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(item.name, style = Type.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    MediaMeta(item)
                                    Text(
                                        item.overview.orEmpty(),
                                        style = Type.Body,
                                        color = Palette.TextDim,
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(0.85f),
                                    )
                                    item.progressFraction?.let { ProgressLine(it, Modifier.fillMaxWidth(0.5f)) }
                                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        // The first button always exists and keeps its place, so focus is stable.
                                        MButton(
                                            text = if (item.canResume) {
                                                stringResource(R.string.action_resume_from, TimeText.position(item.resumePositionMs))
                                            } else {
                                                stringResource(R.string.action_play)
                                            },
                                            icon = Icons.Rounded.PlayArrow,
                                            style = ButtonStyle.PRIMARY,
                                            onClick = { onPlay(PlaybackRequest.Vod(item.id, fromStart = false)) },
                                            modifier = Modifier.focusMemory("play", default = true),
                                        )
                                        MButton(
                                            text = stringResource(R.string.action_open_external),
                                            icon = Icons.Rounded.OpenInNew,
                                            onClick = {
                                                scope.launch {
                                                    when (val result = viewModel.externalStreamUrl()) {
                                                        is Outcome.Ok -> context.openInExternalPlayer(result.value, item.name)
                                                        is Outcome.Err -> Toast.makeText(
                                                            context,
                                                            context.errorText(result.error),
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.focusMemory("external"),
                                        )
                                        trailer?.let { target ->
                                            MButton(
                                                text = stringResource(R.string.action_watch_trailer),
                                                icon = Icons.Rounded.Movie,
                                                onClick = { context.playTrailer(target, onPlay, trailerOverlay) },
                                                modifier = Modifier.focusMemory("trailer").focusRequester(trailerOverlay.buttonFocus),
                                            )
                                        }
                                        if (item.canResume) {
                                            MButton(
                                                text = stringResource(R.string.action_play_from_start),
                                                icon = Icons.Rounded.RestartAlt,
                                                onClick = { onPlay(PlaybackRequest.Vod(item.id, fromStart = true)) },
                                                modifier = Modifier.focusMemory("restart"),
                                            )
                                        }
                                        MButton(
                                            text = stringResource(
                                                if (item.played) R.string.action_mark_unwatched else R.string.action_mark_watched,
                                            ),
                                            icon = Icons.Rounded.CheckCircle,
                                            onClick = viewModel::toggleWatched,
                                            modifier = Modifier.focusMemory("watched"),
                                        )
                                    }
                                }
                            }
                        }
                        creditRows(cast, similar, onOpenPerson, onOpenSimilar)
                        collectionRow(collection, onOpenSimilar)
                    }
                }
                state.loading -> LoadingBox()
                else -> EmptyState(
                    icon = Icons.Rounded.ErrorOutline,
                    title = stringResource(R.string.error_title),
                    message = context.errorText(state.error ?: com.meridian.domain.model.AppError.NotFound),
                    actionLabel = stringResource(R.string.action_back),
                    onAction = onBack,
                )
            }
        }
    }
}

@Composable
fun SeriesDetailScreen(
    onPlay: (PlaybackRequest) -> Unit,
    onBack: () -> Unit,
    onOpenSimilar: (SimilarItem) -> Unit,
    onOpenPerson: (CastMember) -> Unit,
    viewModel: SeriesDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val trailer by viewModel.trailer.collectAsStateWithLifecycle()
    val cast by viewModel.cast.collectAsStateWithLifecycle()
    val similar by viewModel.similar.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val trailerOverlay = rememberTrailerOverlay()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    FocusMemoryScope {
        Box(Modifier.fillMaxSize().background(Palette.Background)) {
            val series = state.series
            trailerOverlay.url.value?.let { url ->
                TrailerOverlayDialog(title = series?.name.orEmpty(), trailerUrl = url, onClose = trailerOverlay::close)
            }
            when {
                state.loading -> LoadingBox()
                state.seasons.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.ErrorOutline,
                    title = series?.name ?: stringResource(R.string.error_title),
                    message = state.error?.let { context.errorText(it) } ?: stringResource(R.string.series_no_seasons),
                    actionLabel = stringResource(R.string.action_back),
                    onAction = onBack,
                )
                else -> {
                    Backdrop(series?.backdropUrl ?: series?.thumbUrl, heightFraction = 0.8f)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 56.dp, top = 32.dp, end = 56.dp, bottom = Dimens.SafeVertical),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (series != null) {
                            item {
                                Column {
                                    Text(series.name, style = Type.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    MediaMeta(series, Modifier.padding(top = 6.dp))
                                    Text(
                                        series.overview.orEmpty(),
                                        style = Type.Body,
                                        color = Palette.TextDim,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(0.7f).padding(top = 8.dp),
                                    )
                                    trailer?.let { target ->
                                        MButton(
                                            text = stringResource(R.string.action_watch_trailer),
                                            icon = Icons.Rounded.Movie,
                                            onClick = { context.playTrailer(target, onPlay, trailerOverlay) },
                                            modifier = Modifier.padding(top = 8.dp).focusMemory("trailer").focusRequester(trailerOverlay.buttonFocus),
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            Column {
                                Spacer(Modifier.height(10.dp))
                                SeasonTabs(state.seasons, state.selectedSeasonId, viewModel::selectSeason)
                            }
                        }
                        item {
                            // Bounded, so the episodes scroll on their own and the rows below stay reachable.
                            Box(Modifier.fillParentMaxHeight(0.6f)) {
                                EpisodeList(
                                    seasonId = state.selectedSeasonId,
                                    episodes = state.episodes,
                                    error = state.error?.let { context.errorText(it) },
                                    onPlay = { onPlay(PlaybackRequest.Vod(it.id, fromStart = false)) },
                                    onToggleWatched = viewModel::toggleEpisodeWatched,
                                )
                            }
                        }
                        creditRows(cast, similar, onOpenPerson, onOpenSimilar)
                    }
                }
            }
        }
    }
}

/** A local trailer plays in the built-in player; a remote one plays in the trailer overlay. */
private fun Context.playTrailer(trailer: VodTrailer, onPlay: (PlaybackRequest) -> Unit, overlay: TrailerOverlay) {
    when (trailer) {
        is VodTrailer.Local -> onPlay(PlaybackRequest.Vod(trailer.itemId, fromStart = true))
        is VodTrailer.Remote -> overlay.play(this, trailer.url)
    }
}

@Composable
private fun SeasonTabs(seasons: List<Season>, selectedId: String?, onSelect: (String) -> Unit) {
    val selectedRequester = remember { FocusRequester() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = seasons.indexOfFirst { it.id == selectedId }.coerceAtLeast(0),
    )
    LazyRow(
        state = listState,
        // Moving up from the episodes always returns to the season being shown.
        modifier = Modifier.fillMaxWidth().focusEnterTarget(selectedRequester),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(seasons, key = { it.id }) { season ->
            val selected = season.id == selectedId
            MChip(
                text = season.name.ifBlank { stringResource(R.string.season_number, season.number ?: 0) },
                selected = selected,
                onClick = { onSelect(season.id) },
                modifier = Modifier
                    .then(if (selected) Modifier.focusRequester(selectedRequester) else Modifier)
                    // Seasons behave like tabs: highlighting one shows its episodes.
                    .onFocusChanged { if (it.isFocused) onSelect(season.id) }
                    .focusMemory("season:${season.id}", default = selected),
            )
        }
    }
}

@Composable
private fun EpisodeList(
    seasonId: String?,
    episodes: List<MediaItem>?,
    error: String?,
    onPlay: (MediaItem) -> Unit,
    onToggleWatched: (MediaItem) -> Unit,
) {
    when {
        episodes == null -> LoadingBox()
        episodes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(error ?: stringResource(R.string.series_no_episodes), color = Palette.TextDim)
        }
        else -> {
            val listState = key(seasonId) { rememberLazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(episodes, key = { it.id }) { episode ->
                    EpisodeRow(
                        episode = episode,
                        onClick = { onPlay(episode) },
                        onToggleWatched = { onToggleWatched(episode) },
                        modifier = Modifier.focusMemory("episode:${episode.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: MediaItem, onClick: () -> Unit, onToggleWatched: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    ListRow(onClick, modifier.weight(1f), color = Palette.Surface.copy(alpha = 0.72f), contentPadding = PaddingValues(10.dp)) {
        Box(Modifier.size(176.dp, 99.dp).clip(RoundedCornerShape(8.dp)).background(Palette.SurfaceHigh)) {
            if (episode.thumbUrl != null) {
                AsyncImage(
                    model = episode.thumbUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            episode.progressFraction?.let {
                ProgressLine(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), track = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f), height = 5.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                episode.episodeNumber?.let {
                    Text(
                        stringResource(R.string.episode_number, it),
                        style = Type.Label,
                        fontWeight = FontWeight.Bold,
                        color = accentContent(),
                        maxLines = 1,
                    )
                }
                Text(
                    episode.name,
                    style = Type.Title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                episode.runtimeMs?.takeIf { it > 0 }?.let {
                    Text(context.durationText(it), style = Type.Caption, color = dimContent(), maxLines = 1)
                }
            }
            Text(
                episode.overview ?: stringResource(R.string.episode_no_description),
                style = Type.Caption,
                color = dimContent(),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (episode.played) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = stringResource(R.string.watched),
                tint = if (accentContent() == Palette.OnFocus) Palette.OnFocus else Palette.Success,
                modifier = Modifier.size(24.dp),
            )
        }
    }
    MButton(
        text = stringResource(if (episode.played) R.string.action_mark_unwatched else R.string.action_mark_watched),
        onClick = onToggleWatched,
        modifier = Modifier.focusMemory("watched:${episode.id}"),
    )
    }
}
