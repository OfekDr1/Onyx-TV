package com.meridian.tv.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.asSimilar
import com.meridian.tv.R
import com.meridian.tv.ui.components.CreditSection
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.SimilarRow
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.errorText

/**
 * An actor's page: portrait, name and a short biography, then the movies and shows they appear in. Each title
 * opens its Seerr page.
 */
@Composable
fun PersonDetailScreen(
    onBack: () -> Unit,
    onOpenTitle: (DiscoverMediaType, Int) -> Unit,
    viewModel: PersonDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val person = state.person
    val openTitle: (SimilarItem) -> Unit = { title ->
        title.id.toIntOrNull()?.let { onOpenTitle(if (title.isMovie) DiscoverMediaType.MOVIE else DiscoverMediaType.TV, it) }
    }
    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        when {
            person != null -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 56.dp, top = 32.dp, end = 56.dp, bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                item(key = "hero") { PersonHero(person) }
                if (person.movies.isNotEmpty()) {
                    item(key = "movies") {
                        CreditSection(stringResource(R.string.discover_tab_movies)) {
                            SimilarRow(person.movies.map { it.asSimilar() }, openTitle, focusFirst = true)
                        }
                    }
                }
                if (person.tvShows.isNotEmpty()) {
                    item(key = "tv") {
                        CreditSection(stringResource(R.string.discover_tab_tv)) {
                            SimilarRow(person.tvShows.map { it.asSimilar() }, openTitle, focusFirst = person.movies.isEmpty())
                        }
                    }
                }
            }
            state.loading -> LoadingBox()
            else -> EmptyState(
                icon = Icons.Rounded.ErrorOutline,
                title = stringResource(R.string.error_title),
                message = context.errorText(state.error ?: AppError.NotFound),
                actionLabel = stringResource(R.string.action_back),
                onAction = onBack,
            )
        }
    }
}

@Composable
private fun PersonHero(person: PersonDetail) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Box(
            Modifier.size(160.dp, 220.dp).clip(RoundedCornerShape(14.dp)).background(Palette.SurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            val portrait = person.profileImageUrl
            if (portrait != null) {
                AsyncImage(
                    model = portrait,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.size(64.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(person.name, style = Type.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
            person.biography?.let { biography ->
                SectionLabel(stringResource(R.string.person_biography))
                Text(
                    biography,
                    style = Type.Body,
                    color = dimContent(),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(0.85f),
                )
            }
        }
    }
}
