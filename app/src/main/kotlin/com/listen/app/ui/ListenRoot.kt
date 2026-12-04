package com.listen.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.listen.app.R
import com.listen.app.Route
import com.listen.app.blacklist.BlacklistScreen
import com.listen.app.player.PlayerSheet
import com.listen.app.player.rememberPlayerSheetState
import com.listen.app.playlists.ArtistScreen
import com.listen.app.playlists.PlaylistDetailScreen
import com.listen.app.playlists.PlaylistsScreen
import com.listen.app.settings.SettingsScreen
import com.listen.app.songs.SongsScreen
import com.listen.app.tags.TagEditorScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private class Tab(val route: Route, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Route.Songs, R.string.songs, Icons.Rounded.MusicNote),
    Tab(Route.Playlists, R.string.playlists, Icons.AutoMirrored.Rounded.QueueMusic),
    Tab(Route.Settings, R.string.settings, Icons.Rounded.Settings),
)

private val NavBarHeight = 80.dp
private val MiniPlayerSpace = 80.dp

/** Three tabs, a NavHost, and the player layered above both. */
@Composable
fun ListenRoot() {
    val graph = LocalAppGraph.current
    val context = LocalContext.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val actions = remember(graph) { Actions(context, graph, snackbar, scope) }
    val sheet = rememberPlayerSheetState()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val onTab = tabs.any { it.route.pattern == route }
    val hasPlayer by remember(graph) { graph.player.state.map { it.current != null }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false)
    val systemNav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reserve by animateDpAsState((if (onTab) NavBarHeight else 0.dp) + systemNav, label = "bottomReserve")
    val contentBottom = reserve + (if (hasPlayer) MiniPlayerSpace else 0.dp) + 8.dp

    fun go(target: String) = nav.navigate(target) { launchSingleTop = true }
    val back: () -> Unit = { nav.popBackStack() }

    CompositionLocalProvider(LocalActions provides actions, LocalContentBottom provides contentBottom) {
        Box(Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = Route.Songs.pattern,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn() + slideInHorizontally { it / 12 } },
                exitTransition = { fadeOut() },
                popEnterTransition = { fadeIn() },
                popExitTransition = { fadeOut() + slideOutHorizontally { it / 12 } },
            ) {
                composable(Route.Songs.pattern) { SongsScreen(onEditTags = { go(Route.Tags.to(it)) }) }
                composable(Route.Playlists.pattern) { PlaylistsScreen(onOpen = { go(Route.Playlist.to(it)) }) }
                composable(Route.Settings.pattern) { SettingsScreen(onOpenBlacklist = { go(Route.Blacklist.pattern) }) }
                composable(Route.Blacklist.pattern) { BlacklistScreen(onBack = back) }
                composable(Route.Playlist.pattern) { entry ->
                    PlaylistDetailScreen(Route.Playlist.parse(entry.arguments?.getString(Route.Playlist.ARG)), onBack = back)
                }
                composable(Route.Artist.pattern) { entry ->
                    val artist = Route.Artist.parse(entry.arguments?.getString(Route.Artist.ARG))
                    if (artist != null) {
                        ArtistScreen(artist, onBack = back, onOpenPlaylist = { ref ->
                            nav.navigate(Route.Playlist.to(ref)) { popUpTo(Route.Artist.pattern) { inclusive = true } }
                        })
                    }
                }
                composable(Route.Tags.pattern) { entry ->
                    TagEditorScreen(Route.Tags.parse(entry.arguments?.getString(Route.Tags.ARG)), onBack = back)
                }
            }

            AnimatedVisibility(
                visible = onTab,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ListenNavigationBar(
                    nav = nav,
                    current = route,
                    modifier = Modifier.graphicsLayer { translationY = sheet.fraction * size.height },
                )
            }

            PlayerSheet(
                sheet = sheet,
                bottomReserve = reserve,
                onOpenArtist = { artist ->
                    scope.launch { sheet.collapse() }
                    go(Route.Artist.to(artist))
                },
                onEditTags = { id ->
                    scope.launch { sheet.collapse() }
                    go(Route.Tags.to(listOf(id)))
                },
            )

            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = contentBottom))
        }
    }
}

@Composable
private fun ListenNavigationBar(nav: NavHostController, current: String?, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    NavigationBar(modifier) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = current == tab.route.pattern,
                onClick = {
                    if (current == tab.route.pattern) return@NavigationBarItem
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    nav.navigate(tab.route.pattern) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
