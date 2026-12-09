package com.meridian.tv.ui.discover

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DownloadStatus
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.TvSeason
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.CardShape
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.FocusGate
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.collectionRow
import com.meridian.tv.ui.components.creditRows
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.TrailerOverlayDialog
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusBorder
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.components.rememberTrailerOverlay
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText
import com.meridian.tv.ui.util.sizeText
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PROGRESS_REFRESH_MILLIS = 10_000L

/**
 * A Seerr title: artwork, facts, availability, a request button for movies, and once it is in the library a Watch Now
 * button that opens it in Jellyfin. Its cast and similar titles follow the actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SeerrDetailScreen(
    onBack: () -> Unit,
    onWatch: (isMovie: Boolean, itemId: String) -> Unit,
    onSearchLibrary: () -> Unit,
    onOpenTitle: (DiscoverMediaType, Int) -> Unit,
    onOpenPerson: (CastMember) -> Unit,
    viewModel: SeerrDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = state.item
    val trailerOverlay = rememberTrailerOverlay()
    val today = remember { LocalDate.now() }
    val watchable = item != null && DiscoverRules.isWatchable(item.requestProgress, item.jellyfinItemId)
    val notice = item?.let { DiscoverRules.releaseNotice(it.mediaType, it.releaseDate, watchable, today) }
    val watchNow: (isMovie: Boolean) -> Unit = { isMovie ->
        scope.launch {
            val id = viewModel.watchItemId()
            if (id != null) onWatch(isMovie, id) else onSearchLibrary()
        }
    }
    val inProgress = DiscoverRules.isInProgress(item?.requestProgress)
    val canSync = item != null && DiscoverRules.canSyncLibrary(item.status, item.requestIds, item.requestProgress)
    val listState = rememberLazyListState()
    val defaultBringIntoView = LocalBringIntoViewSpec.current
    val topHold = remember(defaultBringIntoView) { TopHoldBringIntoViewSpec(defaultBringIntoView) }
    val scrollToTop: () -> Unit = { scope.launch { listState.animateScrollToItem(0) } }
    LaunchedEffect(inProgress) {
        while (inProgress) {
            delay(PROGRESS_REFRESH_MILLIS)
            viewModel.refreshProgress()
        }
    }
    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        when {
            item != null -> {
                item.backdropUrl?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().alpha(0.35f),
                    )
                }
                CompositionLocalProvider(LocalBringIntoViewSpec provides topHold) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) topHold.holdTop = false
                            false
                        },
                        contentPadding = PaddingValues(start = 56.dp, top = 16.dp, end = 56.dp, bottom = Dimens.SafeVertical),
                        verticalArrangement = Arrangement.spacedBy(40.dp),
                    ) {
                        item(key = "hero") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(36.dp),
                            ) {
                                item.posterUrl?.let {
                                    AsyncImage(
                                        model = it,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(160.dp, 240.dp).clip(RoundedCornerShape(14.dp)),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(item.title, style = Type.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        item.year?.let { Text(it.toString(), style = Type.Caption, color = dimContent()) }
                                        item.rating?.let { Text(stringResource(R.string.seerr_rating, it), style = Type.Caption, color = dimContent()) }
                                        if (watchable) AvailableToWatchPill() else StatusPill(item.status)
                                    }
                                    item.overview?.let {
                                        Text(
                                            it,
                                            style = Type.Body,
                                            color = Palette.TextDim,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth(0.85f),
                                        )
                                    }
                                    notice?.let { ReleaseNoticeBanner(it) }
                                    if (!watchable) {
                                        item.requestProgress?.takeIf(DiscoverRules::isInProgress)?.let { progress ->
                                            DownloadProgressCard(progress, item.download)
                                        }
                                    }
                                    if (item.mediaType == DiscoverMediaType.MOVIE) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) scrollToTop()
                                                false
                                            },
                                        ) {
                                            if (watchable) {
                                                WatchNowButton(onClick = { watchNow(true) })
                                            } else if (item.status == MediaRequestStatus.NONE) {
                                                MButton(
                                                    text = stringResource(R.string.seerr_request_movie),
                                                    icon = Icons.Rounded.Add,
                                                    style = ButtonStyle.PRIMARY,
                                                    onClick = viewModel::requestMovie,
                                                    modifier = Modifier.initialFocus(),
                                                    enabled = !state.requesting && !state.loadingServers,
                                                )
                                            }
                                            item.trailerUrl?.let { url ->
                                                MButton(
                                                    text = stringResource(R.string.action_watch_trailer),
                                                    icon = Icons.Rounded.Movie,
                                                    onClick = { trailerOverlay.play(context, url) },
                                                    modifier = Modifier.focusRequester(trailerOverlay.buttonFocus),
                                                )
                                            }
                                            if (canSync) SyncLibraryButton(state, viewModel::syncLibrary)
                                        }
                                    } else {
                                        if (watchable || canSync) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                modifier = Modifier.onPreviewKeyEvent { event ->
                                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) scrollToTop()
                                                    false
                                                },
                                            ) {
                                                if (watchable) WatchNowButton(onClick = { watchNow(false) })
                                                if (canSync) SyncLibraryButton(state, viewModel::syncLibrary)
                                            }
                                        }
                                        SeasonSelector(
                                            seasons = item.seasons,
                                            selected = state.selectedSeasons,
                                            requesting = state.requesting || state.loadingServers,
                                            trailerUrl = item.trailerUrl,
                                            trailerFocus = trailerOverlay.buttonFocus,
                                            onToggle = viewModel::toggleSeason,
                                            onRequest = viewModel::requestSelectedSeasons,
                                            onTrailer = { trailerOverlay.play(context, it) },
                                            focusFirstOpen = !watchable,
                                            rowBringIntoView = defaultBringIntoView,
                                            modifier = Modifier.onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) scrollToTop()
                                                false
                                            },
                                        )
                                    }
                                    if (DiscoverRules.canRemoveTitle(item.requestIds, item.mediaId, item.status)) {
                                        MButton(
                                            text = stringResource(
                                                if (item.requestIds.isNotEmpty()) R.string.seerr_cancel_request else R.string.seerr_delete_media,
                                            ),
                                            style = ButtonStyle.DANGER,
                                            onClick = viewModel::askCancelRequest,
                                            enabled = !state.cancelling,
                                        )
                                    }
                                    if (state.requested) {
                                        Text(stringResource(R.string.seerr_request_sent), style = Type.Caption, color = Palette.Success)
                                    }
                                    state.requestError?.let {
                                        Text(
                                            stringResource(R.string.seerr_request_failed, context.errorText(it)),
                                            style = Type.Caption,
                                            color = Palette.Live,
                                        )
                                    }
                                }
                            }
                        }
                        creditRows(item.cast, state.similar, onOpenPerson) { title ->
                            title.id.toIntOrNull()?.let { onOpenTitle(if (title.isMovie) DiscoverMediaType.MOVIE else DiscoverMediaType.TV, it) }
                        }
                        collectionRow(state.collection) { title ->
                            title.id.toIntOrNull()?.let { onOpenTitle(DiscoverMediaType.MOVIE, it) }
                        }
                    }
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
    if (state.confirmingSeasons) {
        MultiSeasonWarningDialog(onCancel = viewModel::dismissSeasonWarning, onContinue = viewModel::confirmSeasonWarning)
    }
    state.qualityServers?.let { servers ->
        QualityProfileDialog(servers, onConfirm = viewModel::confirmQuality, onDismiss = viewModel::dismissQualityPicker)
    }
    if (state.confirmingCancel) {
        CancelRequestDialog(
            hasRequests = item?.requestIds?.isNotEmpty() == true,
            onKeep = viewModel::dismissCancelRequest,
            onCancelOnly = { viewModel.cancelRequest(fromArr = false) },
            onCancelAndDelete = { viewModel.cancelRequest(fromArr = true) },
        )
    }
    trailerOverlay.url.value?.let { url ->
        TrailerOverlayDialog(title = item?.title.orEmpty(), trailerUrl = url, onClose = trailerOverlay::close)
    }
}

/**
 * The title's live request state while it is queued, searched for or downloaded: the phase, the time left,
 * a bar and the figures behind it. The bar fills only once a download's size is known, and until then it moves
 * back and forth.
 */
@Composable
private fun DownloadProgressCard(progress: RequestProgress, download: DownloadStatus?) {
    val context = LocalContext.current
    val fraction = download?.takeIf { progress == RequestProgress.DOWNLOADING && it.sizeBytes > 0L }?.progress
    val phase = stringResource(
        when (progress) {
            RequestProgress.SEARCHING -> R.string.download_card_searching
            RequestProgress.DOWNLOADING -> R.string.download_card_downloading
            else -> R.string.download_card_queued
        },
    )
    val remaining = downloadEtaLabel(progress = null, remainingMillis = download?.remainingMillis)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth(0.85f)
            .clip(shape)
            .background(Palette.SurfaceHigh)
            .border(2.dp, Palette.Accent, shape)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(phase, style = Type.Label, color = Palette.Text, modifier = Modifier.weight(1f))
            remaining?.let { Text(it, style = Type.Label, color = Palette.Accent) }
        }
        val bar = Modifier.fillMaxWidth().height(10.dp)
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = bar,
                color = Palette.Accent,
                trackColor = Palette.SurfaceBright,
                strokeCap = StrokeCap.Round,
            )
        } else {
            LinearProgressIndicator(
                modifier = bar,
                color = Palette.Accent,
                trackColor = Palette.SurfaceBright,
                strokeCap = StrokeCap.Round,
            )
        }
        val percent = fraction?.let { stringResource(R.string.request_eta_percent, (it * 100f).roundToInt()) }
        val size = download?.takeIf { it.sizeBytes > 0L }?.let {
            stringResource(
                R.string.download_card_size,
                context.sizeText(it.sizeBytes - it.sizeLeftBytes),
                context.sizeText(it.sizeBytes),
            )
        }
        if (percent != null || size != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(percent.orEmpty(), style = Type.Caption, color = Palette.Text)
                Text(size.orEmpty(), style = Type.Caption, color = Palette.TextDim)
            }
        }
    }
}

/** The green pill shown once the title can be watched in Jellyfin. */
@Composable
private fun AvailableToWatchPill() {
    Badge(stringResource(R.string.seerr_available_to_watch), Palette.Success)
}

/**
 * Asks Jellyfin to rescan its libraries now. While the request runs, and until the library link is checked
 * again, the button reads as syncing; a confirmation or a failure shows beside it.
 */
@Composable
private fun SyncLibraryButton(state: SeerrDetailUiState, onClick: () -> Unit) {
    val context = LocalContext.current
    MButton(
        text = stringResource(if (state.syncingLibrary) R.string.seerr_syncing else R.string.seerr_sync_library),
        icon = Icons.Rounded.Refresh,
        onClick = onClick,
        enabled = !state.syncingLibrary,
    )
    if (state.librarySyncStarted) {
        Text(stringResource(R.string.seerr_library_sync_started), style = Type.Caption, color = Palette.Success)
    }
    state.librarySyncError?.let {
        Text(stringResource(R.string.sync_failed, context.errorText(it)), style = Type.Caption, color = Palette.Live)
    }
}

/** The primary button that opens the title in Jellyfin. It takes focus when it first appears. */
@Composable
private fun WatchNowButton(onClick: () -> Unit) {
    MButton(
        text = stringResource(R.string.action_watch_now),
        icon = Icons.Rounded.PlayArrow,
        style = ButtonStyle.PRIMARY,
        onClick = onClick,
        modifier = Modifier.initialFocus(),
    )
}

/**
 * Keeps the title page at its top until the viewer first presses Down. Focusing the hero's buttons would otherwise
 * slide the list down and clip the title. Rows that start below the top edge still scroll into view as usual.
 */
@OptIn(ExperimentalFoundationApi::class)
private class TopHoldBringIntoViewSpec(private val base: BringIntoViewSpec) : BringIntoViewSpec {
    var holdTop = true

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (holdTop && offset < containerSize) 0f else base.calculateScrollDistance(offset, size, containerSize)
}

/** A prominent note on a title that is not out online yet, or only just left the cinemas. */
@Composable
private fun ReleaseNoticeBanner(notice: DiscoverRules.ReleaseNotice) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth(0.85f)
            .clip(shape)
            .background(Palette.SurfaceHigh)
            .border(2.dp, Palette.Accent, shape)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Rounded.Info, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(28.dp))
        Text(
            stringResource(
                when (notice) {
                    DiscoverRules.ReleaseNotice.UPCOMING -> R.string.seerr_notice_upcoming
                    DiscoverRules.ReleaseNotice.RECENT_THEATRICAL -> R.string.seerr_notice_recent_theatrical
                },
            ),
            style = Type.Body,
            color = Palette.Text,
        )
    }
}

/**
 * A show's regular seasons as a D-pad row, with the button that requests the picked ones. [rowBringIntoView] is the
 * default scrolling rule: the page's top lock would stop this row from scrolling sideways.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonSelector(
    seasons: List<TvSeason>,
    selected: Set<Int>,
    requesting: Boolean,
    trailerUrl: String?,
    trailerFocus: FocusRequester,
    onToggle: (Int) -> Unit,
    onRequest: () -> Unit,
    onTrailer: (String) -> Unit,
    focusFirstOpen: Boolean,
    rowBringIntoView: BringIntoViewSpec,
    modifier: Modifier = Modifier,
) {
    val gate = remember { FocusGate() }
    val firstOpen = seasons.indexOfFirst { DiscoverRules.isSeasonRequestable(it.status) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.seerr_seasons))
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
            ) {
                itemsIndexed(seasons, key = { _, season -> season.seasonNumber }) { index, season ->
                    SeasonCard(
                        season = season,
                        selected = season.seasonNumber in selected,
                        onClick = { onToggle(season.seasonNumber) },
                        modifier = Modifier.initialFocus(enabled = focusFirstOpen && index == firstOpen, gate = gate),
                    )
                }
            }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(
                text = stringResource(R.string.seerr_request_seasons, selected.size),
                icon = Icons.Rounded.Add,
                style = ButtonStyle.PRIMARY,
                onClick = onRequest,
                enabled = selected.isNotEmpty() && !requesting,
            )
            trailerUrl?.let { url ->
                MButton(
                    text = stringResource(R.string.action_watch_trailer),
                    icon = Icons.Rounded.Movie,
                    onClick = { onTrailer(url) },
                    modifier = Modifier.focusRequester(trailerFocus),
                )
            }
        }
    }
}

@Composable
private fun SeasonCard(season: TvSeason, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val requestable = DiscoverRules.isSeasonRequestable(season.status)
    FocusCard(
        onClick = onClick,
        modifier = modifier.size(200.dp, 128.dp),
        enabled = requestable,
        focusedScale = 1.04f,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (requestable) 1f else 0.6f)
                .then(if (selected) Modifier.border(3.dp, Palette.Accent, CardShape) else Modifier)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (requestable) SeasonCheckbox(checked = selected)
                Text(
                    season.name.ifBlank { stringResource(R.string.seerr_season_number, season.seasonNumber) },
                    style = Type.Label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(stringResource(R.string.seerr_season_episodes, season.episodeCount), style = Type.Caption, color = dimContent())
            if (season.status == MediaRequestStatus.NONE) {
                Text(stringResource(R.string.seerr_status_none), style = Type.Caption, color = Palette.TextFaint)
            } else {
                StatusPill(season.status)
            }
        }
    }
}

@Composable
private fun SeasonCheckbox(checked: Boolean) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(if (checked) Palette.Accent else Color.Transparent, shape)
            .border(2.dp, if (checked) Palette.Accent else Palette.TextFaint, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = Palette.OnAccent)
        }
    }
}

/**
 * Picks the quality profile a request is sent with. The server's active profile is focused, so OK
 * sends the request at once. With several servers, a chip row switches between them.
 */
@Composable
private fun QualityProfileDialog(
    servers: List<SeerrServer>,
    onConfirm: (serverId: Int, profileId: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val fallback = servers.firstOrNull { it.isDefault } ?: servers.first()
    var serverId by rememberSaveable { mutableIntStateOf(fallback.id) }
    val server = servers.firstOrNull { it.id == serverId } ?: fallback
    val gate = remember { FocusGate() }
    val recommendedId = DiscoverRules.recommendedProfileId(server.profiles, server.activeProfileId)
    val recommendedIndex = server.profiles.indexOfFirst { it.id == recommendedId }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (recommendedIndex - 1).coerceAtLeast(0))
    MDialog(onDismiss = onDismiss, maxWidth = 620.dp) {
        Text(stringResource(R.string.seerr_quality_title), style = Type.Headline)
        if (servers.size > 1) {
            SectionLabel(stringResource(R.string.seerr_quality_server))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                servers.forEach { option ->
                    MChip(option.name, selected = option.id == server.id, onClick = { serverId = option.id })
                }
            }
        }
        if (server.profiles.isEmpty()) {
            Text(stringResource(R.string.seerr_quality_none), style = Type.Body, color = Palette.TextDim)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(server.profiles, key = { it.id }) { profile ->
                QualityProfileCard(
                    profile = profile,
                    tier = DiscoverRules.qualityTier(profile, server.activeProfileId),
                    recommended = profile.id == recommendedId,
                    onClick = { onConfirm(server.id, profile.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .initialFocus(enabled = profile.id == recommendedId, gate = gate),
                )
            }
        }
        MButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
    }
}

/** A quality profile as a two-line card: its tier title in bold, then what the tier means for download time. */
@Composable
private fun QualityProfileCard(
    profile: SeerrQualityProfile,
    tier: DiscoverRules.QualityTier,
    recommended: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = when (tier) {
        DiscoverRules.QualityTier.HIGH -> stringResource(R.string.seerr_quality_high_title, profile.name)
        DiscoverRules.QualityTier.MEDIUM -> stringResource(R.string.seerr_quality_medium_title, profile.name)
        DiscoverRules.QualityTier.LOW -> stringResource(R.string.seerr_quality_low_title, profile.name)
        DiscoverRules.QualityTier.CUSTOM -> profile.name
    }
    val subtitle = when (tier) {
        DiscoverRules.QualityTier.HIGH -> stringResource(R.string.seerr_quality_high_subtitle)
        DiscoverRules.QualityTier.MEDIUM -> stringResource(R.string.seerr_quality_medium_subtitle)
        DiscoverRules.QualityTier.LOW -> stringResource(R.string.seerr_quality_low_subtitle)
        DiscoverRules.QualityTier.CUSTOM -> stringResource(R.string.seerr_quality_custom_subtitle)
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(CardShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (recommended) Palette.Accent else Palette.SurfaceHigh,
            contentColor = if (recommended) Palette.OnAccent else Palette.Text,
            focusedContainerColor = Palette.Focus,
            focusedContentColor = Palette.OnFocus,
            pressedContainerColor = Palette.Focus,
            pressedContentColor = Palette.OnFocus,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f, pressedScale = 1.03f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = focusBorder(CardShape),
            pressedBorder = focusBorder(CardShape),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = Type.Title.copy(fontWeight = FontWeight.Bold))
            Text(subtitle, style = Type.Label.copy(fontStyle = FontStyle.Italic))
        }
    }
}

/**
 * Confirms before a title is removed. "Keep" is focused, so a stray OK changes nothing. With active
 * requests the viewer may also cancel only the Seerr requests and leave Radarr or Sonarr alone.
 */
@Composable
private fun CancelRequestDialog(
    hasRequests: Boolean,
    onKeep: () -> Unit,
    onCancelOnly: () -> Unit,
    onCancelAndDelete: () -> Unit,
) {
    MDialog(onDismiss = onKeep, maxWidth = 620.dp) {
        Text(
            stringResource(if (hasRequests) R.string.seerr_cancel_title else R.string.seerr_delete_title),
            style = Type.Headline,
        )
        Text(stringResource(R.string.seerr_delete_message), style = Type.Body, color = Palette.TextDim)
        Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MButton(
                text = stringResource(if (hasRequests) R.string.seerr_cancel_delete else R.string.seerr_delete_media),
                onClick = onCancelAndDelete,
                style = ButtonStyle.DANGER,
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasRequests) {
                MButton(
                    text = stringResource(R.string.seerr_cancel_only),
                    onClick = onCancelOnly,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            MButton(
                text = stringResource(R.string.seerr_cancel_keep),
                onClick = onKeep,
                modifier = Modifier.fillMaxWidth().initialFocus(),
            )
        }
    }
}

@Composable
private fun MultiSeasonWarningDialog(onCancel: () -> Unit, onContinue: () -> Unit) {
    MDialog(onDismiss = onCancel, maxWidth = 620.dp) {
        Text(stringResource(R.string.seerr_multi_warning_title), style = Type.Headline)
        Text(stringResource(R.string.seerr_multi_warning_message), style = Type.Body, color = Palette.TextDim)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(
                text = stringResource(R.string.seerr_multi_warning_cancel),
                onClick = onCancel,
                modifier = Modifier.initialFocus(),
            )
            MButton(
                text = stringResource(R.string.seerr_multi_warning_continue),
                onClick = onContinue,
                style = ButtonStyle.PRIMARY,
            )
        }
    }
}
