package com.meridian.tv.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.meridian.domain.model.CastMember
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.usecase.LastChannelStartUseCase
import com.meridian.domain.usecase.SimpleModeStartUseCase
import com.meridian.tv.player.PlayerScreen
import com.meridian.tv.ui.home.HomeActions
import com.meridian.tv.ui.home.HomeShell
import com.meridian.tv.ui.discover.PersonDetailScreen
import com.meridian.tv.ui.discover.SeerrDetailScreen
import com.meridian.tv.ui.discover.SeerrDetailViewModel
import com.meridian.tv.ui.home.Section
import com.meridian.tv.ui.settings.JellyfinConnectScreen
import com.meridian.tv.ui.settings.SourceEditorScreen
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.vod.MovieDetailScreen
import com.meridian.tv.ui.vod.SeriesDetailScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class StartupViewModel @Inject constructor(
    private val lastChannel: LastChannelStartUseCase,
    private val simpleModeStart: SimpleModeStartUseCase,
) : ViewModel() {
    /** The channel a fresh launch plays: in Simple Viewing Mode the last watched or first one, otherwise the Settings option. */
    suspend fun startRequest(): PlaybackRequest.Live? = simpleModeStart() ?: lastChannel()
}

@Composable
fun AppNavigation(navController: NavHostController = rememberNavController()) {
    val startup: StartupViewModel = hiltViewModel()
    var startupHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!startupHandled) {
            startupHandled = true
            // Opened over Home, which starts on Live TV, so Back returns to Live TV instead of leaving the app.
            startup.startRequest()?.let { navController.navigate(Routes.player(it)) }
        }
    }
    val actions = remember(navController) {
        HomeActions(
            play = { request ->
                // Every player route shares one destination, so launchSingleTop alone would reuse
                // the open player and drop the new request. Only the same request is treated as a repeat.
                val open = navController.currentBackStackEntry?.arguments?.getString(Routes.ARG_REQUEST)
                navController.navigate(Routes.player(request)) {
                    launchSingleTop = open == PlaybackRoute.encode(request)
                }
            },
            openMovie = { navController.navigate(Routes.movie(it)) { launchSingleTop = true } },
            openSeries = { navController.navigate(Routes.series(it)) { launchSingleTop = true } },
            editSource = { navController.navigate(Routes.sourceEditor(it)) { launchSingleTop = true } },
            connectJellyfin = { navController.navigate(Routes.JELLYFIN) { launchSingleTop = true } },
            openDiscover = { type, id -> navController.navigate(Routes.seerrDetail(type, id)) { launchSingleTop = true } },
        )
    }
    // Only the screen in front may pop itself, so a repeated request cannot unwind two levels.
    val back: () -> Unit = {
        val entry = navController.currentBackStackEntry
        if (entry != null && entry.destination.route != Routes.HOME &&
            entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) {
            navController.popBackStack()
        }
    }

    var requestedSection by rememberSaveable { mutableStateOf<Section?>(null) }

    // Similar titles open as a new page each time, so the back stack keeps the path the viewer took.
    val openSimilar: (SimilarItem) -> Unit = { item ->
        when {
            item.fromSeerr -> item.id.toIntOrNull()?.let { tmdbId ->
                val type = if (item.isMovie) DiscoverMediaType.MOVIE else DiscoverMediaType.TV
                navController.navigate(Routes.seerrDetail(type, tmdbId))
            }
            item.isMovie -> navController.navigate(Routes.movie(item.id))
            else -> navController.navigate(Routes.series(item.id))
        }
    }
    val openPerson: (CastMember) -> Unit = { navController.navigate(Routes.person(it)) }

    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            enterTransition = { fadeIn(tween(180)) },
            exitTransition = { fadeOut(tween(180)) },
            popEnterTransition = { fadeIn(tween(180)) },
            popExitTransition = { fadeOut(tween(180)) },
        ) {
            composable(Routes.HOME) { HomeShell(actions, requestedSection, onSectionShown = { requestedSection = null }) }
            composable(Routes.MOVIE) {
                MovieDetailScreen(onPlay = actions.play, onBack = back, onOpenSimilar = openSimilar, onOpenPerson = openPerson)
            }
            composable(Routes.SERIES) {
                SeriesDetailScreen(onPlay = actions.play, onBack = back, onOpenSimilar = openSimilar, onOpenPerson = openPerson)
            }
            composable(
                route = Routes.SOURCE_EDITOR,
                arguments = listOf(
                    navArgument(Routes.ARG_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) { SourceEditorScreen(onDone = back) }
            composable(Routes.JELLYFIN) { JellyfinConnectScreen(onDone = back) }
            composable(
                route = Routes.SEERR_DETAIL,
                arguments = listOf(
                    navArgument(SeerrDetailViewModel.ARG_MEDIA_TYPE) { type = NavType.StringType },
                    navArgument(SeerrDetailViewModel.ARG_TMDB_ID) { type = NavType.StringType },
                ),
            ) {
                SeerrDetailScreen(
                    onBack = back,
                    onWatch = { isMovie, itemId -> if (isMovie) actions.openMovie(itemId) else actions.openSeries(itemId) },
                    onSearchLibrary = {
                        requestedSection = Section.SEARCH
                        back()
                    },
                    onOpenTitle = { type, tmdbId -> navController.navigate(Routes.seerrDetail(type, tmdbId)) },
                    onOpenPerson = openPerson,
                )
            }
            composable(
                route = Routes.PERSON,
                arguments = listOf(
                    navArgument(Routes.ARG_ID) { type = NavType.StringType },
                    navArgument(Routes.ARG_NAME) { type = NavType.StringType },
                ),
            ) {
                PersonDetailScreen(
                    onBack = back,
                    onOpenTitle = { type, tmdbId -> navController.navigate(Routes.seerrDetail(type, tmdbId)) },
                )
            }
            composable(Routes.PLAYER) {
                PlayerScreen(
                    onExit = back,
                    onOpenGuide = {
                        requestedSection = Section.GUIDE
                        back()
                    },
                    onPlay = actions.play,
                )
            }
        }
    }
}
