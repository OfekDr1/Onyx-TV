package com.meridian.tv.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.ProgramHit
import com.meridian.domain.model.ProgramTiming
import com.meridian.domain.model.SearchResults
import com.meridian.domain.usecase.SearchEverythingUseCase
import com.meridian.tv.R
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.FocusCard
import com.meridian.tv.ui.components.ScreenHeader
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.TvTextField
import com.meridian.tv.ui.components.focusMemory
import com.meridian.tv.ui.guide.ProgramSelection
import com.meridian.tv.ui.guide.ProgramSheet
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.theme.Dimens
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.rememberNow
import com.meridian.tv.ui.vod.PosterCard
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val searching: Boolean = false,
    /** Null until a search has run for the current query. */
    val results: SearchResults? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(private val searchEverything: SearchEverythingUseCase) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.map { it.query.trim() }
                .distinctUntilChanged()
                .debounce(DEBOUNCE_MS)
                .collectLatest { query ->
                    if (query.length < SearchEverythingUseCase.MIN_QUERY_LENGTH) {
                        _state.update { it.copy(searching = false, results = null) }
                        return@collectLatest
                    }
                    _state.update { it.copy(searching = true) }
                    val results = searchEverything(query)
                    _state.update { it.copy(searching = false, results = results) }
                }
        }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
    }

    private companion object {
        const val DEBOUNCE_MS = 350L
    }
}

@Composable
fun SearchScreen(actions: HomeActions, viewModel: SearchViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<ProgramSelection?>(null) }
    val results = state.results

    Column(Modifier.fillMaxSize().padding(top = Dimens.SafeVertical)) {
        Column(Modifier.padding(start = 20.dp, end = Dimens.SafeHorizontal)) {
            ScreenHeader(stringResource(R.string.search_title)) {
                if (state.searching) Spinner(size = 26.dp)
            }
            TvTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                label = stringResource(R.string.search_label),
                placeholder = stringResource(R.string.search_placeholder),
                leadingIcon = Icons.Rounded.Search,
                modifier = Modifier.fillMaxWidth(0.7f).focusMemory("query"),
            )
        }
        when {
            results == null -> SearchMessage(stringResource(R.string.search_hint))
            results.isEmpty -> SearchMessage(stringResource(R.string.search_no_results, results.query))
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 14.dp, bottom = Dimens.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (results.channels.isNotEmpty()) {
                    item(key = "channels") {
                        ResultShelf(stringResource(R.string.search_channels), results.channels, { it.id }) { channel ->
                            ChannelCard(
                                channel,
                                onClick = { actions.play(PlaybackRequest.Live(channel.id, ChannelGroup.All)) },
                                modifier = Modifier.focusMemory("channel:${channel.id}"),
                            )
                        }
                    }
                }
                if (results.programs.isNotEmpty()) {
                    item(key = "programs") {
                        ResultShelf(
                            stringResource(R.string.search_programs),
                            results.programs,
                            { "${it.program.id}:${it.channel.id}" },
                        ) { hit ->
                            ProgramCard(
                                hit,
                                onClick = { sheet = ProgramSelection(hit.channel, hit.program) },
                                modifier = Modifier.focusMemory("program:${hit.program.id}"),
                            )
                        }
                    }
                }
                if (results.movies.isNotEmpty()) {
                    item(key = "movies") {
                        ResultShelf(stringResource(R.string.search_movies), results.movies, { it.id }) { item ->
                            PosterCard(item, { actions.openMedia(item) }, Modifier.focusMemory("movie:${item.id}"))
                        }
                    }
                }
                if (results.series.isNotEmpty()) {
                    item(key = "series") {
                        ResultShelf(stringResource(R.string.search_series), results.series, { it.id }) { item: MediaItem ->
                            PosterCard(item, { actions.openMedia(item) }, Modifier.focusMemory("series:${item.id}"))
                        }
                    }
                }
            }
        }
    }

    sheet?.let { selection ->
        ProgramSheet(selection, ChannelGroup.All, onDismiss = { sheet = null }, onPlay = actions.play)
    }
}

@Composable
private fun SearchMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
        Text(text, style = Type.Body, color = Palette.TextDim)
    }
}

@Composable
private fun <T> ResultShelf(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    Column {
        Text(
            "$title  ·  ${items.size}",
            style = Type.Title,
            maxLines = 1,
            modifier = Modifier.padding(start = 20.dp),
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusRestorer(),
            contentPadding = PaddingValues(start = 20.dp, end = Dimens.SafeHorizontal, top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(items, key = key) { card(it) }
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(onClick, modifier.size(196.dp, 112.dp), color = Palette.SurfaceHigh) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ChannelLogo(channel.logoUrl, channel.name, width = 84.dp, height = 50.dp)
            Text(
                "${channel.number}  ${channel.name}",
                style = Type.Label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProgramCard(hit: ProgramHit, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val now by rememberNow()
    val locale = currentLocale()
    FocusCard(onClick, modifier.size(280.dp, 112.dp), color = Palette.SurfaceHigh) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (hit.program.timingAt(now)) {
                    ProgramTiming.PAST -> Badge(stringResource(R.string.badge_past), Palette.SurfaceBright)
                    ProgramTiming.AIRING -> Badge(stringResource(R.string.badge_live), Palette.Live)
                    ProgramTiming.FUTURE -> Badge(stringResource(R.string.badge_upcoming), Palette.SurfaceBright)
                }
                Text(hit.channel.name, style = Type.Caption, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(170.dp))
            }
            Text(hit.program.title, style = Type.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                TimeText.date(hit.program.startMs, locale) + "  ·  " + TimeText.range(hit.program.startMs, hit.program.endMs),
                style = Type.Caption,
                color = Palette.TextFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
