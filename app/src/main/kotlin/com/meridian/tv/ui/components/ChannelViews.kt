package com.meridian.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.tv.R
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.theme.liteDp
import com.meridian.tv.ui.theme.liteText

/** Number, logo, name and the programme on air: the same row in Live TV and the player overlay. */
@Composable
fun RowScope.ChannelRowContent(channel: Channel, program: EpgProgram?, nowMs: Long, nameMaxLines: Int = 1) {
    Text(
        text = channel.number.toString(),
        style = liteText(Type.Label),
        color = dimContent(),
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.width(liteDp(46.dp, 62.dp)),
    )
    ChannelLogo(channel.logoUrl, channel.name)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(channel.name, style = liteText(Type.Body), fontWeight = FontWeight.SemiBold, maxLines = nameMaxLines, overflow = TextOverflow.Ellipsis)
        if (program != null) {
            Text(program.title, style = liteText(Type.Caption), color = dimContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ProgressLine(
                fraction = program.progressAt(nowMs),
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                color = accentContent(),
                track = LocalContentColor.current.copy(alpha = 0.18f),
                height = 3.dp,
            )
        } else {
            Text(
                stringResource(R.string.epg_no_information),
                style = Type.Caption,
                color = faintContent(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (channel.isFavorite) {
        Icon(
            Icons.Rounded.Star,
            contentDescription = stringResource(R.string.favorite),
            tint = accentContent(),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** The groups a lineup can be browsed by, in display order: favourites, everything, categories. */
fun channelGroupsOf(categories: List<ChannelCategory>): List<ChannelGroup> =
    listOf(ChannelGroup.Favorites, ChannelGroup.All) + categories.map { ChannelGroup.Category(it.id) }

@Composable
fun channelGroupLabel(group: ChannelGroup, categories: List<ChannelCategory>): String = when (group) {
    ChannelGroup.All -> stringResource(R.string.group_all)
    ChannelGroup.Favorites -> stringResource(R.string.group_favorites)
    is ChannelGroup.Category ->
        categories.firstOrNull { it.id == group.categoryId }?.name ?: stringResource(R.string.group_unknown)
}
