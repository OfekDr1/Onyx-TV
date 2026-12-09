package com.meridian.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.asSimilar
import com.meridian.tv.R
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type

/** The other films of the collection a movie belongs to, in release order, under "Part of Collection". */
fun LazyListScope.collectionRow(collection: MovieCollection?, onOpen: (SimilarItem) -> Unit) {
    if (collection == null || collection.parts.isEmpty()) return
    item {
        CreditSection(stringResource(R.string.collection_part_of, collection.name)) {
            SimilarRow(collection.parts.map { it.asSimilar() }, onOpen)
        }
    }
}

/** The cast and similar-title rows of a detail page, each shown only when it has something to show. */
fun LazyListScope.creditRows(
    cast: List<CastMember>,
    similar: List<SimilarItem>,
    onOpenPerson: (CastMember) -> Unit,
    onOpenSimilar: (SimilarItem) -> Unit,
) {
    if (cast.isNotEmpty()) {
        item { CreditSection(stringResource(R.string.credits_cast)) { CastRow(cast, onOpenPerson) } }
    }
    if (similar.isNotEmpty()) {
        item { CreditSection(stringResource(R.string.credits_similar)) { SimilarRow(similar, onOpenSimilar) } }
    }
}

/** A labelled row of cards on a detail page: the cast, or similar titles. */
@Composable
fun CreditSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(title)
        content()
    }
}

/** The actors as a D-pad row of portraits, each with the character played. Pressing one calls [onOpen] with it. */
@Composable
fun CastRow(cast: List<CastMember>, onOpen: (CastMember) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
    ) {
        items(cast, key = { it.id }) { member -> CastCard(member, onClick = { onOpen(member) }) }
    }
}

@Composable
private fun CastCard(member: CastMember, onClick: () -> Unit) {
    FocusCard(onClick = onClick, modifier = Modifier.size(150.dp, 200.dp), focusedScale = 1.04f) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(Palette.SurfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                val portrait = member.profileImageUrl
                if (portrait != null) {
                    AsyncImage(
                        model = portrait,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.size(48.dp))
                }
            }
            Text(member.name, style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            member.character?.let {
                Text(it, style = Type.Caption, color = dimContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Related titles as a D-pad row of posters. Pressing one calls [onOpen] with it. With [focusFirst], the first
 * poster takes focus when the row appears.
 */
@Composable
fun SimilarRow(titles: List<SimilarItem>, onOpen: (SimilarItem) -> Unit, focusFirst: Boolean = false) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
    ) {
        itemsIndexed(titles, key = { _, title -> (if (title.isMovie) "movie-" else "series-") + title.id }) { index, title ->
            SimilarCard(title, onClick = { onOpen(title) }, modifier = Modifier.initialFocus(enabled = focusFirst && index == 0))
        }
    }
}

@Composable
private fun SimilarCard(title: SimilarItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusCard(onClick = onClick, modifier = modifier.size(150.dp, 225.dp), focusedScale = 1.05f) {
            Box(Modifier.fillMaxSize().background(Palette.SurfaceHigh)) {
                val poster = title.posterUrl
                if (poster != null) {
                    AsyncImage(
                        model = poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        title.title,
                        style = Type.Caption,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
        Text(title.title, style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        title.year?.let { Text(it, style = Type.Caption, color = dimContent(), maxLines = 1) }
        if (title.inLibrary) Badge(stringResource(R.string.in_library), Palette.SurfaceBright)
    }
}
