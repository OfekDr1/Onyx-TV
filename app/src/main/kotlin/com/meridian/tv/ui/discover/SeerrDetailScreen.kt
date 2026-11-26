package com.meridian.tv.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.tv.R
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.theme.Palette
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
                            if (item.status == MediaRequestStatus.NONE) {
                                MButton(
                                    text = stringResource(R.string.seerr_request_movie),
                                    icon = Icons.Rounded.Add,
                                    style = ButtonStyle.PRIMARY,
                                    onClick = viewModel::requestMovie,
                                    modifier = Modifier.padding(top = 6.dp).initialFocus(),
                                    enabled = !state.requesting,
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
                        } else {
                            Text(stringResource(R.string.seerr_tv_later), style = Type.Caption, color = Palette.TextFaint)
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
}
