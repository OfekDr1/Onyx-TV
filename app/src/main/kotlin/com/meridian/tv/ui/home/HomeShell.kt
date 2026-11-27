package com.meridian.tv.ui.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.StartScreen
import com.meridian.domain.usecase.ObserveActiveSourceUseCase
import com.meridian.domain.usecase.ObserveSeerrSettingsUseCase
import com.meridian.domain.usecase.ObserveJellyfinSessionUseCase
import com.meridian.domain.usecase.ObserveSettingsUseCase
import com.meridian.tv.R
import com.meridian.tv.ui.components.FocusMemoryScope
import com.meridian.tv.ui.components.SelectableItem
import com.meridian.tv.ui.components.focusEnterTarget
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.components.requestFocusSafely
import com.meridian.tv.ui.discover.DiscoverScreen
import com.meridian.tv.ui.guide.GuideScreen
import com.meridian.tv.ui.live.LiveScreen
import com.meridian.tv.ui.recordings.RecordingsScreen
import com.meridian.tv.ui.search.SearchScreen
import com.meridian.tv.ui.settings.SettingsScreen
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.vod.FeaturedScreen
import com.meridian.tv.ui.vod.LibraryScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val ENTER_CONTENT_FRAMES = 12

enum class Section(val icon: ImageVector, @param:StringRes val label: Int) {
    HOME(Icons.Rounded.Home, R.string.nav_home),
    LIVE(Icons.Rounded.LiveTv, R.string.nav_live),
    GUIDE(Icons.Rounded.CalendarMonth, R.string.nav_guide),
    MOVIES(Icons.Rounded.Movie, R.string.nav_movies),
    SERIES(Icons.Rounded.Tv, R.string.nav_series),
    DISCOVER(Icons.Rounded.Explore, R.string.nav_discover),
    RECORDINGS(Icons.Rounded.FiberManualRecord, R.string.nav_recordings),
    SEARCH(Icons.Rounded.Search, R.string.nav_search),
    SETTINGS(Icons.Rounded.Settings, R.string.nav_settings),
    ;

    companion object {
        /**
         * Where a fresh launch should land: on the screen chosen in Settings when what it shows
         * has been set up, otherwise on whatever content exists, otherwise on setup. The last watched
         * channel option lands on Live TV; the app opens that channel on top of it when it can.
         */
        fun startFor(preferred: StartScreen, hasSource: Boolean, hasLibrary: Boolean): Section = when {
            (preferred == StartScreen.LIVE_TV || preferred == StartScreen.LAST_CHANNEL) && hasSource -> LIVE
            preferred == StartScreen.GUIDE && hasSource -> GUIDE
            preferred == StartScreen.VOD && hasLibrary -> HOME
            hasLibrary -> HOME
            hasSource -> LIVE
            else -> SETTINGS
        }
    }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    observeActiveSource: ObserveActiveSourceUseCase,
    observeSession: ObserveJellyfinSessionUseCase,
    observeSettings: ObserveSettingsUseCase,
    observeSeerr: ObserveSeerrSettingsUseCase,
) : ViewModel() {
    /** Discover appears in the rail only once a Seerr server is configured. */
    val discoverVisible: StateFlow<Boolean> =
        observeSeerr.configured().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val startSection: StateFlow<Section?> = combine(
        observeActiveSource(),
        observeSession(),
        observeSettings().map { it.startScreen }.distinctUntilChanged(),
    ) { source, session, preferred ->
        Section.startFor(preferred, hasSource = source != null, hasLibrary = session != null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

class HomeActions(
    val play: (PlaybackRequest) -> Unit,
    val openMovie: (String) -> Unit,
    val openSeries: (String) -> Unit,
    val editSource: (Long?) -> Unit,
    val connectJellyfin: () -> Unit,
    val openDiscover: (DiscoverMediaType, Int) -> Unit,
) {
    /** Movies and series open their detail page; an episode resumes straight away. */
    fun openMedia(item: MediaItem) = when (item.type) {
        MediaType.MOVIE -> openMovie(item.id)
        MediaType.SERIES -> openSeries(item.id)
        MediaType.EPISODE -> play(PlaybackRequest.Vod(item.id, fromStart = false))
    }
}

@Composable
fun HomeShell(
    actions: HomeActions,
    requestedSection: Section? = null,
    onSectionShown: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val startSection by viewModel.startSection.collectAsStateWithLifecycle()
    val discoverVisible by viewModel.discoverVisible.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf<Section?>(null) }
    LaunchedEffect(startSection) {
        if (section == null && startSection != null) section = startSection
    }
    // Another screen (the player's "open guide" key) asked for a particular section.
    LaunchedEffect(requestedSection) {
        if (requestedSection != null) {
            section = requestedSection
            onSectionShown()
        }
    }
    val current = section ?: return

    FocusMemoryScope {
        var railFocused by remember { mutableStateOf(false) }
        var focusRailPending by remember { mutableStateOf(false) }
        val railRequesters = remember { Section.entries.associateWith { FocusRequester() } }
        val discoverSearchFocus = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        val stateHolder = rememberSaveableStateHolder()
        val focusManager = LocalFocusManager.current
        val towardsContent =
            if (LocalLayoutDirection.current == LayoutDirection.Rtl) FocusDirection.Left else FocusDirection.Right

        LaunchedEffect(current, focusRailPending) {
            if (focusRailPending) {
                railRequesters.getValue(current).requestFocusSafely()
                focusRailPending = false
            }
        }

        // Back steps out of the content to the rail first; from the rail it leaves the app.
        BackHandler(enabled = !railFocused) {
            runCatching { railRequesters.getValue(current).requestFocus() }
        }

        Box(Modifier.fillMaxSize().background(Palette.ScreenGradient)) {
            Box(Modifier.fillMaxSize().padding(start = Dimens.RailCollapsed)) {
                stateHolder.SaveableStateProvider(current.name) {
                    // The button that asked for this disappears with its screen, so focus is
                    // handed to the rail entry of the section being opened.
                    val toSettings: () -> Unit = {
                        section = Section.SETTINGS
                        focusRailPending = true
                    }
                    when (current) {
                        Section.HOME -> FeaturedScreen(actions, onOpenSettings = toSettings)
                        Section.LIVE -> LiveScreen(actions, onOpenSettings = toSettings)
                        Section.GUIDE -> GuideScreen(actions, onOpenSettings = toSettings)
                        Section.MOVIES -> LibraryScreen(MediaType.MOVIE, actions, onOpenSettings = toSettings)
                        Section.SERIES -> LibraryScreen(MediaType.SERIES, actions, onOpenSettings = toSettings)
                        Section.RECORDINGS -> RecordingsScreen(actions)
                        Section.SEARCH -> SearchScreen(actions)
                        Section.DISCOVER -> DiscoverScreen(actions, onOpenSettings = toSettings, searchFocus = discoverSearchFocus)
                        Section.SETTINGS -> SettingsScreen(actions)
                    }
                }
            }
            NavigationRail(
                sections = Section.entries.filter { it != Section.DISCOVER || discoverVisible },
                selected = current,
                expanded = railFocused,
                requesters = railRequesters,
                onFocusChanged = { railFocused = it },
                onSelect = { section = it },
                onActivate = {
                    // Content may still be composing when OK is pressed, so retry for a few frames.
                    // Discover targets its search field, since its nearest focusable can be "Open settings".
                    scope.launch {
                        repeat(ENTER_CONTENT_FRAMES) {
                            val entered = if (current == Section.DISCOVER) {
                                discoverSearchFocus.requestFocusSafely(attempts = 1)
                            } else {
                                focusManager.moveFocus(towardsContent)
                            }
                            if (entered) return@launch
                            withFrameNanos { }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun NavigationRail(
    sections: List<Section>,
    selected: Section,
    expanded: Boolean,
    requesters: Map<Section, FocusRequester>,
    onFocusChanged: (Boolean) -> Unit,
    onSelect: (Section) -> Unit,
    onActivate: () -> Unit,
) {
    val width by animateDpAsState(
        targetValue = if (expanded) Dimens.RailExpanded else Dimens.RailCollapsed,
        animationSpec = tween(180),
        label = "rail",
    )
    val background = if (expanded) {
        Brush.horizontalGradient(listOf(Color(0xFF080B13), Color(0xF2080B13)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF080B13), Color(0x99080B13)))
    }
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(width)
            .background(background)
            .onFocusChanged { onFocusChanged(it.hasFocus) }
            // Entering the rail always lands on the current section, never on a neighbour.
            .focusEnterTarget(requesters.getValue(selected))
            .focusGroup()
            .padding(horizontal = 10.dp, vertical = Dimens.SafeVertical),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.height(44.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Palette.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("M", style = Type.Title, color = Palette.OnAccent, fontWeight = FontWeight.Black)
            }
            if (expanded) {
                Text(stringResource(R.string.app_name), style = Type.Title, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(RailItemSpacing),
        ) {
            for (item in sections) {
                if (item == Section.SEARCH) Spacer(Modifier.height(RailItemSpacing * 2))
                SelectableItem(
                    selected = item == selected,
                    onClick = onActivate,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(RailItemHeight)
                        .focusRequester(requesters.getValue(item))
                        .onFocusChanged { if (it.isFocused) onSelect(item) }
                        .focusMemory("rail:${item.name}", default = item == selected),
                    focusedScale = 1f,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(item.icon, contentDescription = stringResource(item.label), modifier = Modifier.size(24.dp))
                        if (expanded) {
                            Text(stringResource(item.label), style = Type.Label, maxLines = 1, overflow = TextOverflow.Clip)
                        }
                    }
                }
            }
        }
    }
}

private val RailItemHeight = 44.dp
private val RailItemSpacing = 4.dp
