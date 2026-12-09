package com.meridian.tv.ui.guide

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.meridian.domain.logic.EpgWindow
import com.meridian.domain.logic.TimelineScale
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.ProgramTiming
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.FocusGate
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.LoadingBox
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MChip
import com.meridian.tv.ui.components.MDialog
import com.meridian.tv.ui.components.channelGroupLabel
import com.meridian.tv.ui.components.channelGroupsOf
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.live.LiveUiState
import com.meridian.tv.ui.live.LiveViewModel
import com.meridian.tv.ui.live.NoSourceState
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.theme.liteDp
import com.meridian.tv.ui.theme.liteText
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.durationText
import com.meridian.tv.ui.util.rememberNow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val ChannelColumn = 200.dp
private val RowHeight = 62.dp
private val HeaderHeight = 46.dp

/** Simple Viewing Mode's larger guide: a wider channel column, taller rows and header. */
private val LiteChannelColumn = 250.dp
private val LiteRowHeight = 80.dp
private val LiteHeaderHeight = 58.dp
private val HourWidth = 300.dp
private const val TICK_MS = 30L * 60L * 1000L
private const val HOUR_MS = 60L * 60L * 1000L

@Composable
fun GuideScreen(
    actions: HomeActions,
    onOpenSettings: () -> Unit,
    live: LiveViewModel = hiltViewModel(),
    guide: GuideViewModel = hiltViewModel(),
) {
    val state by live.state.collectAsStateWithLifecycle()
    when {
        state.loading -> LoadingBox()
        state.source == null -> NoSourceState(onOpenSettings)
        else -> GuideContent(state, live, guide, actions)
    }
}

@Composable
private fun GuideContent(state: LiveUiState, live: LiveViewModel, guide: GuideViewModel, actions: HomeActions) {
    val now by rememberNow(15_000)
    val locale = currentLocale()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val window = guide.window
    val pxPerHour = with(density) { HourWidth.toPx() }
    // Every horizontal position in the grid (cells, axis ticks, the now marker) comes from this scale.
    val scale = remember(window, pxPerHour) { TimelineScale(window.startMs, window.endMs, pxPerHour) }
    var viewport by remember { mutableFloatStateOf(0f) }
    var sheet by remember { mutableStateOf<ProgramSelection?>(null) }
    var pickingGroup by remember { mutableStateOf(false) }
    val sourceId = state.source?.id
    LaunchedEffect(sourceId) { guide.bind(sourceId) }

    Column(Modifier.fillMaxSize().padding(start = 12.dp, top = Dimens.SafeVertical, end = Dimens.SafeHorizontal)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(stringResource(R.string.guide_title), style = Type.Headline, maxLines = 1)
                Text(
                    TimeText.date(guide.cursorMs, locale) + "  ·  " + TimeText.clock(now),
                    style = Type.Caption,
                    color = Palette.TextDim,
                    maxLines = 1,
                )
            }
            // One chip per day the stored guide covers, so the whole archive is a press away.
            val days = remember(window) { window.dayOffsets.toList() }
            val selectedDay = window.dayOffsetOf(guide.cursorMs)
            val dayListState = rememberLazyListState()
            LaunchedEffect(days, selectedDay) {
                val index = days.indexOf(selectedDay)
                if (index >= 0) dayListState.animateScrollToItem((index - 2).coerceAtLeast(0))
            }
            LazyRow(
                state = dayListState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                items(days, key = { it }) { day ->
                    MChip(
                        text = dayText(window, day, locale),
                        selected = day == selectedDay,
                        onClick = { if (viewport > 0f) guide.jumpToDay(day, scale, viewport) },
                        modifier = Modifier.focusMemory("day:$day"),
                    )
                }
            }
            MButton(
                text = channelGroupLabel(state.group, state.categories),
                icon = Icons.Rounded.Category,
                onClick = { pickingGroup = true },
                modifier = Modifier.focusMemory("group"),
            )
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewportPx = with(density) { (maxWidth - liteDp(ChannelColumn, LiteChannelColumn)).toPx() }
            SideEffect { viewport = viewportPx }
            LaunchedEffect(scale, viewportPx) { guide.ensureLaidOut(scale, viewportPx) }
            val target = guide.scrollTarget
            if (target < 0f) return@BoxWithConstraints

            val scroll = remember { Animatable(target) }
            LaunchedEffect(target) {
                if (abs(target - scroll.value) > viewportPx * 1.5f) {
                    scroll.snapTo(target)
                } else {
                    scroll.animateTo(target, tween(220, easing = FastOutSlowInEasing))
                }
            }
            // Read inside layout and draw only, so scrolling never recomposes the grid.
            val scrollProvider = remember(scroll) { { scroll.value } }
            val range = remember(scale, target, viewportPx) { GuideCursor.composeRange(scale, target, viewportPx) }
            val forwardKey = if (rtl) Key.DirectionLeft else Key.DirectionRight
            val backwardKey = if (rtl) Key.DirectionRight else Key.DirectionLeft

            Column(Modifier.fillMaxSize()) {
                TimelineHeader(scale, scrollProvider, range, window, guide.cursorMs, rtl)
                if (state.channels.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(
                                when {
                                    !state.channelsLoaded -> R.string.live_loading_channels
                                    state.group == ChannelGroup.Favorites -> R.string.live_no_favorites
                                    else -> R.string.live_no_channels
                                },
                            ),
                            color = Palette.TextDim,
                        )
                    }
                } else {
                    val listState = key(state.group) { rememberLazyListState() }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(state.channels, key = { it.id }, contentType = { "row" }) { channel ->
                            LaunchedEffect(channel.id, guide.generation) { guide.load(channel) }
                            GuideRow(
                                channel = channel,
                                programs = guide.schedules[channel.id],
                                scale = scale,
                                scroll = scrollProvider,
                                range = range,
                                cursorMs = guide.cursorMs,
                                nowMs = now,
                                forwardKey = forwardKey,
                                backwardKey = backwardKey,
                                onStep = { forward -> guide.step(channel, forward, scale, viewportPx) },
                                onFocused = { guide.onRowFocused(channel) },
                                onSelect = { program ->
                                    if (program != null) {
                                        sheet = ProgramSelection(channel, program)
                                    } else {
                                        actions.play(PlaybackRequest.Live(channel.id, state.group))
                                    }
                                },
                            )
                        }
                    }
                }
            }

            NowMarker(scale, scrollProvider, now, viewportPx, rtl)
        }

        ProgramSummary(state.channels, guide, now)
    }

    sheet?.let { selection ->
        ProgramSheet(selection, state.group, onDismiss = { sheet = null }, onPlay = actions.play)
    }
    if (pickingGroup) {
        GroupPicker(
            categories = state.categories,
            selected = state.group,
            onPick = {
                live.selectGroup(it)
                pickingGroup = false
            },
            onDismiss = { pickingGroup = false },
        )
    }
}

/** Yesterday, today and tomorrow by name; any other day as its weekday and date. */
@Composable
private fun dayText(window: EpgWindow, dayOffset: Int, locale: Locale): String = when (dayOffset) {
    -1 -> stringResource(R.string.day_yesterday)
    0 -> stringResource(R.string.day_today)
    1 -> stringResource(R.string.day_tomorrow)
    else -> TimeText.shortDay(window.startOfDay(dayOffset), locale)
}

/** The time axis: a tick every half hour, labelled, positioned by the same scale as the cells. */
@Composable
private fun TimelineHeader(
    scale: TimelineScale,
    scroll: () -> Float,
    range: LongRange,
    window: EpgWindow,
    cursorMs: Long,
    rtl: Boolean,
) {
    val locale = currentLocale()
    val ticks = remember(scale, range) { scale.ticks(TICK_MS).filter { it in range } }
    val density = LocalDensity.current
    val labelGap = with(density) { 7.dp.roundToPx() }
    Row(Modifier.fillMaxWidth().height(liteDp(HeaderHeight, LiteHeaderHeight))) {
        Box(Modifier.width(liteDp(ChannelColumn, LiteChannelColumn)).fillMaxHeight().padding(start = 10.dp, bottom = 6.dp), Alignment.BottomStart) {
            Text(
                dayText(window, window.dayOffsetOf(cursorMs), locale).uppercase(),
                style = Type.Overline,
                color = Palette.Accent,
                maxLines = 1,
            )
        }
        Layout(
            content = {
                for (tick in ticks) {
                    key(tick) {
                        val onTheHour = (tick - window.startMs) % HOUR_MS == 0L
                        Text(
                            TimeText.clock(tick),
                            style = Type.Caption,
                            fontWeight = if (onTheHour) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (onTheHour) Palette.TextDim else Palette.TextFaint,
                            maxLines = 1,
                        )
                    }
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds()
                .drawBehind {
                    val current = scroll()
                    val stroke = 2.dp.toPx()
                    for (tick in ticks) {
                        val x = scale.screenX(tick, current)
                        if (x < 0 || x > size.width) continue
                        val onTheHour = (tick - window.startMs) % HOUR_MS == 0L
                        val height = (if (onTheHour) 16.dp else 9.dp).toPx()
                        val px = if (rtl) size.width - x else x.toFloat()
                        drawRect(
                            color = if (onTheHour) Palette.TextFaint else Palette.Outline,
                            topLeft = Offset(px - stroke / 2f, size.height - height),
                            size = Size(stroke, height),
                        )
                    }
                },
        ) { measurables, constraints ->
            val current = scroll()
            val placeables = measurables.map { it.measure(Constraints()) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEachIndexed { index, placeable ->
                    val x = scale.screenX(ticks[index], current)
                    placeable.placeRelative(x + labelGap, constraints.maxHeight - placeable.height - labelGap / 2)
                }
            }
        }
    }
}

/** The current-time line and its label, drawn over the grid at the scale's position for "now". */
@Composable
private fun NowMarker(scale: TimelineScale, scroll: () -> Float, nowMs: Long, viewportPx: Float, rtl: Boolean) {
    val measurer = rememberTextMeasurer()
    val label = remember(nowMs / 60_000L) {
        measurer.measure(TimeText.clock(nowMs), Type.Overline.copy(color = Palette.OnAccent))
    }
    val channelColumn = liteDp(ChannelColumn, LiteChannelColumn)
    Canvas(Modifier.fillMaxSize()) {
        val x = scale.screenX(nowMs, scroll())
        if (x < 0 || x > viewportPx.roundToInt()) return@Canvas
        // Whole pixels, exactly as the rows lay out their channel column.
        val columnPx = channelColumn.roundToPx()
        val px = if (rtl) size.width - columnPx - x else (columnPx + x).toFloat()
        val stroke = 2.dp.toPx()
        val pillHeight = label.size.height + 4.dp.toPx()
        val pillWidth = label.size.width + 14.dp.toPx()
        drawRect(
            color = Palette.Accent,
            topLeft = Offset(px - stroke / 2f, pillHeight),
            size = Size(stroke, size.height - pillHeight),
        )
        val pillLeft = (px - pillWidth / 2f).coerceIn(0f, size.width - pillWidth)
        drawRoundRect(
            color = Palette.Accent,
            topLeft = Offset(pillLeft, 0f),
            size = Size(pillWidth, pillHeight),
            cornerRadius = CornerRadius(pillHeight / 2f),
        )
        drawText(label, topLeft = Offset(pillLeft + 7.dp.toPx(), 2.dp.toPx()))
    }
}

/**
 * One channel's row. The whole row is a single focus stop; which programme is highlighted
 * follows the shared cursor, so there is always exactly one highlighted cell and focus can never
 * land on something that is scrolled out of view.
 */
@Composable
private fun GuideRow(
    channel: Channel,
    programs: List<EpgProgram>?,
    scale: TimelineScale,
    scroll: () -> Float,
    range: LongRange,
    cursorMs: Long,
    nowMs: Long,
    forwardKey: Key,
    backwardKey: Key,
    onStep: (forward: Boolean) -> Boolean,
    onFocused: () -> Unit,
    onSelect: (EpgProgram?) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var selectPressed by remember { mutableStateOf(false) }
    val highlighted = if (focused && programs != null) GuideCursor.focusProgram(programs, cursorMs) else null
    val visible = remember(programs, range) { programs?.let { GuideCursor.visibleIn(it, range) }.orEmpty() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(liteDp(RowHeight, LiteRowHeight))
            .focusMemory("guide:${channel.id}")
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused() else selectPressed = false
            }
            .onKeyEvent { event ->
                val down = event.type == KeyEventType.KeyDown
                val isSelect = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                when {
                    down && event.key == forwardKey -> {
                        onStep(true)
                        true
                    }
                    // At the start of the row the key is released, so focus can travel to the menu.
                    down && event.key == backwardKey -> onStep(false)
                    isSelect && down -> {
                        selectPressed = true
                        true
                    }
                    isSelect && event.type == KeyEventType.KeyUp -> {
                        if (selectPressed) {
                            selectPressed = false
                            onSelect(highlighted)
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        Row(
            modifier = Modifier
                .width(liteDp(ChannelColumn, LiteChannelColumn))
                .fillMaxHeight()
                .padding(end = 3.dp, top = 2.dp, bottom = 2.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (focused) Palette.Accent else Palette.Surface)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val content = if (focused) Palette.OnAccent else Palette.Text
            Text(
                channel.number.toString(),
                style = liteText(Type.Caption),
                color = if (focused) Palette.OnAccent else Palette.TextFaint,
                maxLines = 1,
                modifier = Modifier.width(30.dp),
            )
            ChannelLogo(channel.logoUrl, channel.name, width = 46.dp, height = 32.dp)
            Text(
                channel.name,
                style = liteText(Type.Caption),
                fontWeight = FontWeight.SemiBold,
                color = content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            when {
                programs == null -> Unit
                programs.isEmpty() -> EmptyRowCell(highlighted = focused)
                else -> Layout(
                    content = {
                        for (program in visible) {
                            key(program.id, program.startMs) {
                                ProgramCell(program, program.timingAt(nowMs), program == highlighted)
                            }
                        }
                    },
                ) { measurables, constraints ->
                    val current = scroll()
                    val width = constraints.maxWidth
                    val placed = measurables.mapIndexed { index, measurable ->
                        val program = visible[index]
                        scale.cell(program.startMs, program.endMs, current, width.toFloat())?.let { bounds ->
                            bounds.left to measurable.measure(Constraints.fixed(bounds.width, constraints.maxHeight))
                        }
                    }
                    layout(width, constraints.maxHeight) {
                        for (entry in placed) {
                            if (entry != null) entry.second.placeRelative(entry.first, 0)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramCell(program: EpgProgram, timing: ProgramTiming, highlighted: Boolean) {
    val background = when {
        highlighted -> Palette.Focus
        timing == ProgramTiming.AIRING -> Palette.SurfaceBright
        timing == ProgramTiming.PAST -> Palette.Surface.copy(alpha = 0.55f)
        else -> Palette.SurfaceHigh
    }
    val title = when {
        highlighted -> Palette.OnFocus
        timing == ProgramTiming.PAST -> Palette.TextDim
        else -> Palette.Text
    }
    val detail = when {
        highlighted -> Palette.OnFocus.copy(alpha = 0.7f)
        timing == ProgramTiming.AIRING -> Palette.Accent
        else -> Palette.TextFaint
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(end = 3.dp, top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(background),
    ) {
        Column(
            Modifier.padding(horizontal = liteDp(10.dp, 14.dp), vertical = liteDp(8.dp, 12.dp)),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                program.title,
                style = liteText(Type.Label),
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                color = title,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                TimeText.range(program.startMs, program.endMs),
                style = liteText(Type.Caption),
                color = detail,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
private fun EmptyRowCell(highlighted: Boolean) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(end = 3.dp, top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (highlighted) Palette.Focus else Palette.Surface.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            stringResource(if (highlighted) R.string.guide_no_data_watch_live else R.string.epg_no_information),
            style = Type.Caption,
            color = if (highlighted) Palette.OnFocus else Palette.TextFaint,
            maxLines = 1,
        )
    }
}

/** Details of the highlighted programme, so the grid cells can stay compact. */
@Composable
private fun ProgramSummary(channels: List<Channel>, guide: GuideViewModel, nowMs: Long) {
    val context = LocalContext.current
    val channelId = guide.focusedChannelId
    val channel = remember(channels, channelId) { channels.firstOrNull { it.id == channelId } }
    val program = channel?.let { guide.schedules[it.id] }?.let { GuideCursor.focusProgram(it, guide.cursorMs) }
    Column(
        modifier = Modifier.fillMaxWidth().height(108.dp).padding(top = 10.dp, bottom = 10.dp, start = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (channel == null) {
            Text(stringResource(R.string.guide_hint), style = Type.Caption, color = Palette.TextFaint)
            return@Column
        }
        if (program == null) {
            Text(channel.name, style = Type.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.epg_no_information), style = Type.Caption, color = Palette.TextDim)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (program.timingAt(nowMs)) {
                ProgramTiming.PAST -> Badge(stringResource(R.string.badge_past), Palette.SurfaceBright)
                ProgramTiming.AIRING -> Badge(stringResource(R.string.badge_live), Palette.Live)
                ProgramTiming.FUTURE -> Badge(stringResource(R.string.badge_upcoming), Palette.SurfaceBright)
            }
            Text(
                channel.name + "  ·  " + TimeText.range(program.startMs, program.endMs) + "  ·  " +
                    context.durationText(program.durationMs),
                style = Type.Caption,
                color = Palette.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(program.title, style = Type.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            program.description?.takeIf { it.isNotBlank() } ?: stringResource(R.string.guide_hint),
            style = Type.Caption,
            color = Palette.TextDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GroupPicker(
    categories: List<ChannelCategory>,
    selected: ChannelGroup,
    onPick: (ChannelGroup) -> Unit,
    onDismiss: () -> Unit,
) {
    val groups = remember(categories) { channelGroupsOf(categories) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (groups.indexOf(selected) - 2).coerceAtLeast(0),
    )
    val focusGate = remember { FocusGate() }
    MDialog(onDismiss, maxWidth = 480.dp) {
        Text(stringResource(R.string.live_categories), style = Type.Headline)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
            contentPadding = PaddingValues(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(groups, key = { it.encode() }) { group ->
                ListRow(
                    onClick = { onPick(group) },
                    selected = group == selected,
                    modifier = Modifier.initialFocus(enabled = group == selected, gate = focusGate),
                ) {
                    Text(channelGroupLabel(group, categories), style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
