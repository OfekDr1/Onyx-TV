package com.meridian.tv.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.PlaybackRequest
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.ChannelRowContent
import com.meridian.tv.ui.components.EmptyState
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.channelGroupLabel
import com.meridian.tv.ui.components.channelGroupsOf
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.focusEnterTarget
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.theme.liteDp
import com.meridian.tv.ui.theme.liteText
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.rememberNow

@Composable
fun LiveScreen(actions: HomeActions, onOpenSettings: () -> Unit, viewModel: LiveViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when {
        state.loading -> LoadingBox()
        state.source == null -> NoSourceState(onOpenSettings)
        else -> {
            val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
            val detail by viewModel.detail.collectAsStateWithLifecycle()
            val syncing by viewModel.syncingChannels.collectAsStateWithLifecycle()
            val now by rememberNow()
            Row(
                modifier = Modifier.fillMaxSize().padding(top = Dimens.SafeVertical, end = Dimens.SafeHorizontal),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GroupList(
                    categories = state.categories,
                    selected = state.group,
                    onSelect = viewModel::selectGroup,
                    modifier = Modifier.width(200.dp).fillMaxHeight(),
                )
                ChannelList(
                    state = state,
                    nowPlaying = nowPlaying,
                    nowMs = now,
                    syncing = syncing,
                    onFocus = viewModel::focusChannel,
                    onPlay = { actions.play(PlaybackRequest.Live(it.id, state.group)) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ChannelDetailPane(detail, now, Modifier.width(320.dp).fillMaxHeight())
            }
        }
    }
}

@Composable
fun NoSourceState(onOpenSettings: () -> Unit) {
    EmptyState(
        icon = Icons.Rounded.LiveTv,
        title = stringResource(R.string.no_source_title),
        message = stringResource(R.string.no_source_message),
        actionLabel = stringResource(R.string.open_settings),
        onAction = onOpenSettings,
    )
}

@Composable
private fun GroupList(
    categories: List<ChannelCategory>,
    selected: ChannelGroup,
    onSelect: (ChannelGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = remember(categories) { channelGroupsOf(categories) }
    val counts = remember(categories) { categories.associate { it.id to it.channelCount } }
    val selectedRequester = remember { FocusRequester() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (groups.indexOf(selected) - 3).coerceAtLeast(0),
    )
    // The group can also be changed from the guide; keep it on screen so entering the list finds it.
    LaunchedEffect(selected, groups) {
        val index = groups.indexOf(selected)
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem((index - 3).coerceAtLeast(0))
        }
    }
    val focusManager = LocalFocusManager.current
    val towardsChannels =
        if (LocalLayoutDirection.current == LayoutDirection.Rtl) FocusDirection.Left else FocusDirection.Right

    Column(modifier) {
        SectionLabel(stringResource(R.string.live_categories), Modifier.padding(start = 16.dp, bottom = 10.dp, top = 8.dp))
        LazyColumn(
            state = listState,
            // Coming back from the channel list lands on the group being shown.
            modifier = Modifier.fillMaxSize().focusEnterTarget(selectedRequester),
            contentPadding = PaddingValues(bottom = Dimens.SafeVertical, top = 2.dp, start = 4.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(groups, key = { it.encode() }) { group ->
                val isSelected = group == selected
                ListRow(
                    onClick = { focusManager.moveFocus(towardsChannels) },
                    selected = isSelected,
                    modifier = Modifier
                        .then(if (isSelected) Modifier.focusRequester(selectedRequester) else Modifier)
                        // Browsing the groups previews each one, so there is nothing to confirm.
                        .onFocusChanged { if (it.isFocused) onSelect(group) }
                        .focusMemory("group:${group.encode()}"),
                    contentPadding = PaddingValues(horizontal = liteDp(14.dp, 20.dp), vertical = liteDp(11.dp, 18.dp)),
                ) {
                    when (group) {
                        ChannelGroup.Favorites -> Icon(Icons.Rounded.Star, null, Modifier.size(20.dp))
                        ChannelGroup.All -> Icon(Icons.Rounded.Apps, null, Modifier.size(20.dp))
                        is ChannelGroup.Category -> Unit
                    }
                    Text(
                        channelGroupLabel(group, categories),
                        style = liteText(Type.Label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (group is ChannelGroup.Category) {
                        Text((counts[group.categoryId] ?: 0).toString(), style = liteText(Type.Caption), color = dimContent())
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelList(
    state: LiveUiState,
    nowPlaying: Map<String, EpgProgram>,
    nowMs: Long,
    syncing: Boolean,
    onFocus: (Channel) -> Unit,
    onPlay: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    channelGroupLabel(state.group, state.categories),
                    style = liteText(Type.Headline),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.count_channels, state.channels.size, state.channels.size) + "  ·  " +
                        stringResource(R.string.live_hint),
                    style = Type.Caption,
                    color = Palette.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            state.channels.isNotEmpty() -> {
                // Keyed by group so each group starts at its top.
                val listState = androidx.compose.runtime.key(state.group) { rememberLazyListState() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 4.dp, bottom = Dimens.SafeVertical),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(state.channels, key = { it.id }, contentType = { "channel" }) { channel ->
                        ListRow(
                            onClick = { onPlay(channel) },
                            onLongClick = { onToggleFavorite(channel) },
                            color = Palette.Surface.copy(alpha = 0.6f),
                            contentPadding = PaddingValues(horizontal = liteDp(16.dp, 22.dp), vertical = liteDp(10.dp, 16.dp)),
                            modifier = Modifier
                                .onFocusChanged { if (it.isFocused) onFocus(channel) }
                                .focusMemory("channel:${channel.id}"),
                        ) {
                            ChannelRowContent(channel, nowPlaying[channel.id], nowMs, nameMaxLines = 2)
                        }
                    }
                }
            }

            !state.channelsLoaded || syncing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Spinner()
                    if (syncing) Text(stringResource(R.string.live_loading_channels), color = Palette.TextDim)
                }
            }

            else -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(
                        if (state.group == ChannelGroup.Favorites) R.string.live_no_favorites else R.string.live_no_channels,
                    ),
                    style = Type.Body,
                    color = Palette.TextDim,
                )
            }
        }
    }
}

@Composable
private fun ChannelDetailPane(detail: ChannelDetail?, nowMs: Long, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(bottom = Dimens.SafeVertical)
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface.copy(alpha = 0.7f))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (detail == null) {
            Text(stringResource(R.string.live_pick_channel), style = Type.Body, color = Palette.TextFaint)
            return@Column
        }
        val channel = detail.channel
        ChannelLogo(channel.logoUrl, channel.name, width = 132.dp, height = 88.dp)
        Text(channel.name, style = liteText(Type.Title), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.channel_number, channel.number), style = Type.Caption, color = Palette.TextDim)
        Spacer(Modifier.height(6.dp))

        val now = detail.nowNext?.now
        val next = detail.nowNext?.next
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(stringResource(R.string.badge_now), Palette.Live)
            if (now != null) Text(TimeText.range(now.startMs, now.endMs), style = Type.Caption, color = Palette.TextDim)
        }
        if (now != null) {
            Text(now.title, style = liteText(Type.Title), maxLines = 2, overflow = TextOverflow.Ellipsis)
            ProgressLine(now.progressAt(nowMs), Modifier.fillMaxWidth())
            if (!now.description.isNullOrBlank()) {
                Text(now.description.orEmpty(), style = liteText(Type.Caption), color = Palette.TextDim, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text(stringResource(R.string.epg_no_information), style = Type.Body, color = Palette.TextFaint)
        }
        if (next != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(stringResource(R.string.badge_next), Palette.SurfaceBright)
                Text(TimeText.range(next.startMs, next.endMs), style = Type.Caption, color = Palette.TextDim)
            }
            Text(next.title, style = liteText(Type.Body), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
