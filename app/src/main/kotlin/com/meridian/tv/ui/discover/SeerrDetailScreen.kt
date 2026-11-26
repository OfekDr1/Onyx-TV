package com.meridian.tv.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.TvSeason
import com.meridian.tv.R
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.CardShape
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.FocusGate
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.player.openTrailer
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

/** A Seerr title: artwork, facts, availability and, for movies, a request button. */
@Composable
fun SeerrDetailScreen(onBack: () -> Unit, viewModel: SeerrDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val item = state.item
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
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    item.posterUrl?.let {
                        AsyncImage(
                            model = it,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(200.dp, 300.dp).clip(RoundedCornerShape(14.dp)),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(item.title, style = Type.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            item.year?.let { Text(it.toString(), style = Type.Caption, color = dimContent()) }
                            item.rating?.let { Text(stringResource(R.string.seerr_rating, it), style = Type.Caption, color = dimContent()) }
                            StatusPill(item.status)
                        }
                        item.overview?.let {
                            Text(
                                it,
                                style = Type.Body,
                                color = Palette.TextDim,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(0.85f),
                            )
                        }
                        if (item.mediaType == DiscoverMediaType.MOVIE) {
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (item.status == MediaRequestStatus.NONE) {
                                    MButton(
                                        text = stringResource(R.string.seerr_request_movie),
                                        icon = Icons.Rounded.Add,
                                        style = ButtonStyle.PRIMARY,
                                        onClick = viewModel::requestMovie,
                                        modifier = Modifier.initialFocus(),
                                        enabled = !state.requesting,
                                    )
                                }
                                item.trailerUrl?.let { url ->
                                    MButton(
                                        text = stringResource(R.string.action_watch_trailer),
                                        icon = Icons.Rounded.Movie,
                                        onClick = { context.openTrailer(url) },
                                    )
                                }
                            }
                        } else {
                            SeasonSelector(
                                seasons = item.seasons,
                                selected = state.selectedSeasons,
                                requesting = state.requesting,
                                trailerUrl = item.trailerUrl,
                                onToggle = viewModel::toggleSeason,
                                onRequest = viewModel::requestSelectedSeasons,
                                onTrailer = { context.openTrailer(it) },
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
}

/** A show's regular seasons as a D-pad row, with the button that requests the picked ones. */
@Composable
private fun SeasonSelector(
    seasons: List<TvSeason>,
    selected: Set<Int>,
    requesting: Boolean,
    trailerUrl: String?,
    onToggle: (Int) -> Unit,
    onRequest: () -> Unit,
    onTrailer: (String) -> Unit,
) {
    val gate = remember { FocusGate() }
    val firstOpen = seasons.indexOfFirst { DiscoverRules.isSeasonRequestable(it.status) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.seerr_seasons))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        ) {
            itemsIndexed(seasons, key = { _, season -> season.seasonNumber }) { index, season ->
                SeasonCard(
                    season = season,
                    selected = season.seasonNumber in selected,
                    onClick = { onToggle(season.seasonNumber) },
                    modifier = Modifier.initialFocus(enabled = index == firstOpen, gate = gate),
                )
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
