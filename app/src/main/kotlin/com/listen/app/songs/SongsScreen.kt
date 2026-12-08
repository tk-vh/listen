package com.listen.app.songs

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.BuildConfig
import com.listen.app.artwork.ArtSize
import com.listen.app.R
import com.listen.app.playlists.AddToPlaylistSheet
import com.listen.app.theme.tabular
import com.listen.app.ui.EmptyState
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.SwipeableTrackRow
import com.listen.app.ui.formatTotal
import com.listen.app.ui.rescanMessage
import com.listen.app.ui.songCount
import com.listen.domain.LibrarySnapshot
import com.listen.domain.Ordering
import com.listen.domain.PlayMode
import com.listen.domain.SectionIndex
import com.listen.domain.SortKey
import com.listen.domain.Track
import com.listen.domain.TrackId
import com.listen.domain.TrackSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class SongList(val rows: List<Track>, val sections: SectionIndex)

private fun songList(snapshot: LibrarySnapshot, query: String, sort: TrackSort): SongList {
    val rows = snapshot.query(query, Ordering.Sorted(sort))
    return SongList(rows, if (query.isBlank()) SectionIndex.of(rows, sort.key) else SectionIndex.None)
}

@Composable
fun sortLabel(key: SortKey) = stringResource(
    when (key) {
        SortKey.Title -> R.string.sort_title
        SortKey.Artist -> R.string.sort_artist
        SortKey.DateAdded -> R.string.sort_date_added
        SortKey.Duration -> R.string.sort_duration
        SortKey.Year -> R.string.sort_year
        SortKey.Genre -> R.string.sort_genre
        SortKey.FileName -> R.string.sort_file_name
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongsScreen(onEditTags: (List<TrackId>) -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    val playback by graph.player.state.collectAsStateWithLifecycle()
    val favorites by graph.playlists.favorites.collectAsStateWithLifecycle()
    val ready by graph.library.ready.collectAsStateWithLifecycle()
    // Read after the root's settings gate, so the first frame already uses the saved sort.
    val initialSort = remember { graph.settings.settings.value?.sort }

    var query by rememberSaveable { mutableStateOf("") }
    var sortKey by rememberSaveable { mutableStateOf(initialSort?.key ?: SortKey.Title) }
    var descending by rememberSaveable { mutableStateOf(initialSort?.descending ?: false) }
    var selection by rememberSelection()
    var adding by remember { mutableStateOf<List<TrackId>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val sort = TrackSort(sortKey, descending)

    var list by remember { mutableStateOf(songList(snapshot, query, sort)) }
    LaunchedEffect(snapshot, query, sort) {
        list = withContext(Dispatchers.Default) { songList(snapshot, query, sort) }
    }
    val rows = list.rows
    val listState = rememberLazyListState()
    // Hold the first list until the covers for the rows that will actually be visible are decoded.
    // Waiting on an empty row list would open the gate too early: rows are computed off the main
    // thread, so at the moment `ready` flips they can still be the previous (empty) snapshot.
    var artReady by remember { mutableStateOf(false) }
    LaunchedEffect(ready, rows) {
        if (!ready) return@LaunchedEffect
        if (rows.isEmpty()) {
            // An empty library is handled above the gate; an empty search result must not wait.
            // With a blank query the rows are just still being computed, so keep waiting for them.
            if (snapshot.visible.isNotEmpty() && query.isNotBlank()) artReady = true
            return@LaunchedEffect
        }
        val anchor = listState.firstVisibleItemIndex.coerceIn(0, rows.lastIndex)
        val from = (anchor - 2).coerceAtLeast(0)
        val to = (anchor + 14).coerceAtMost(rows.lastIndex)
        graph.artwork.prefetch(rows.subList(from, to + 1).map { it.art }, ArtSize.Thumb)
        artReady = true
    }
    // Decode rows just below the fold before they scroll in, so a drag never swaps a placeholder
    // for a cover while the row is on screen.
    LaunchedEffect(listState, rows) {
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()?.index ?: -1
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            first to last
        }.collect { (first, last) ->
            if (first < 0 || rows.isEmpty()) return@collect
            val from = (first - 4).coerceAtLeast(0)
            val to = (last + 16).coerceAtMost(rows.lastIndex)
            if (to >= from) graph.artwork.prefetch(rows.subList(from, to + 1).map { it.art }, ArtSize.Thumb)
        }
    }
    // Fill the disk cache in the background, so rows the user has not reached yet still read a
    // thumbnail instead of reopening the audio file when they do.
    LaunchedEffect(ready, artReady, snapshot) {
        if (!ready || !artReady || snapshot.visible.isEmpty()) return@LaunchedEffect
        graph.appScope.launch { graph.artwork.warm(snapshot.visible.map { it.art }) }
    }
    // Sorting and searching both produce a different list, so its first row is what to show.
    // Skip the first run so a restored scroll position survives startup.
    var firstSortEffect by remember { mutableStateOf(true) }
    LaunchedEffect(sort, query) {
        if (firstSortEffect) {
            firstSortEffect = false
            return@LaunchedEffect
        }
        listState.scrollToItem(0)
    }
    val currentId = playback.current?.track?.id

    BackHandler(enabled = selection is Selection.On) { selection = Selection.Off }

    fun rescan() {
        scope.launch {
            refreshing = true
            actions.attempt { library.rescan() }?.let { actions.notify(rescanMessage(context, it)) }
            refreshing = false
        }
    }

    fun selectedInOrder(on: Selection.On): List<TrackId> = rows.mapNotNull { t -> t.id.takeIf { it in on.ids } }

    Column(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = selection,
            contentKey = { it is Selection.On },
            transitionSpec = { (fadeIn() + slideInVertically { -it / 3 }) togetherWith (fadeOut() + slideOutVertically { -it / 3 }) },
            label = "songsHeader",
        ) { state ->
            when (state) {
                Selection.Off -> SongsHeader(
                    count = snapshot.visible.size,
                    totalMs = remember(snapshot) { snapshot.visible.sumOf { it.durationMs } },
                    query = query,
                    onQuery = { query = it },
                    sortKey = sortKey,
                    descending = descending,
                    onSort = {
                        sortKey = it
                        graph.appScope.launch { graph.settings.setSort(TrackSort(it, descending)) }
                    },
                    onToggleDirection = {
                        val next = !descending
                        descending = next
                        graph.appScope.launch { graph.settings.setSort(TrackSort(sortKey, next)) }
                    },
                    onRescan = ::rescan,
                    onShuffle = {
                        if (rows.isNotEmpty()) graph.player.play(rows.map { it.id }, rows.indices.random(), PlayMode.Shuffle)
                    },
                )
                is Selection.On -> BatchActionBar(
                    count = state.ids.size,
                    allSelected = state.ids.size == rows.size,
                    allFavorite = state.ids.all { it in favorites },
                    onClear = { selection = Selection.Off },
                    onSelectAll = { selection = Selection.of(rows.map { it.id }) },
                    onPlayNext = {
                        graph.player.playNext(selectedInOrder(state))
                        actions.notify(context.getString(R.string.will_play_next, songCount(context, state.ids.size)))
                        selection = Selection.Off
                    },
                    onAddToPlaylist = { adding = selectedInOrder(state) },
                    onFavorite = {
                        val favorite = !state.ids.all { it in favorites }
                        val ids = state.ids
                        actions.launch {
                            playlists.setFavorite(ids, favorite)
                            context.getString(if (favorite) R.string.added_to_favorites else R.string.removed_from_favorites, songCount(context, ids.size))
                        }
                        selection = Selection.Off
                    },
                    onEditTags = {
                        onEditTags(selectedInOrder(state))
                        selection = Selection.Off
                    },
                    onBlacklist = {
                        val ids = state.ids
                        val rules = snapshot.rulesFor(ids)
                        actions.launchUndoable(
                            message = context.getString(R.string.hid_item, songCount(context, rules.size)),
                            undo = { library.restore(rules) },
                        ) { library.blacklistTracks(ids) }
                        selection = Selection.Off
                    },
                )
            }
        }

        if (BuildConfig.DEBUG) {
            val debugHistory = remember { mutableStateListOf<String>() }
            LaunchedEffect(rows, sort) {
                val line = "${sort.key.name}${if (sort.descending) "↓" else "↑"} n=${rows.size} " +
                    rows.take(3).joinToString(" | ") { it.title }
                debugHistory.add(0, line)
                if (debugHistory.size > 4) debugHistory.removeAt(debugHistory.lastIndex)
            }
            Text(
                debugHistory.joinToString("\n"),
                style = MaterialTheme.typography.labelSmall.copy(color = Color.Yellow, fontSize = 8.sp, lineHeight = 10.sp),
                modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        PullToRefreshBox(isRefreshing = refreshing, onRefresh = ::rescan, modifier = Modifier.weight(1f)) {
            when {
                !ready -> Box(Modifier.fillMaxSize()) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                snapshot.visible.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.LibraryMusic,
                    title = stringResource(R.string.no_music_title),
                    body = stringResource(R.string.no_music_body),
                ) { FilledTonalButton(onClick = ::rescan) { Text(stringResource(R.string.rescan)) } }
                !artReady -> Box(Modifier.fillMaxSize()) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                rows.isEmpty() -> EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_matches), stringResource(R.string.no_matches_body, query))
                else -> Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = LocalContentBottom.current), modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(rows, key = { _, track -> track.id.raw }, contentType = { _, _ -> "track" }) { index, track ->
                            val current = selection
                            SwipeableTrackRow(
                                track = track,
                                isCurrent = track.id == currentId,
                                selected = if (current is Selection.On) track.id in current else null,
                                onPlayNext = {
                                    graph.player.playNext(listOf(track.id))
                                    actions.notify(context.getString(R.string.playing_next, track.title))
                                },
                                onClick = {
                                    if (current is Selection.On) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        selection = current.toggle(track.id)
                                    } else {
                                        graph.player.play(rows.map { it.id }, index)
                                    }
                                },
                                onLongClick = { selection = selection.toggle(track.id) },
                                modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                            )
                        }
                    }
                    if (query.isBlank() && selection is Selection.Off && rows.size > 40) {
                        AlphabetFastScroller(
                            list.sections,
                            listState,
                            Modifier.align(Alignment.CenterEnd).padding(top = 8.dp, bottom = LocalContentBottom.current),
                        )
                    }
                }
            }
        }
    }

    adding?.let { ids ->
        AddToPlaylistSheet(ids, onDismiss = { adding = null }, onAdded = {
            adding = null
            selection = Selection.Off
        })
    }
}

@Composable
private fun SongsHeader(
    count: Int,
    totalMs: Long,
    query: String,
    onQuery: (String) -> Unit,
    sortKey: SortKey,
    descending: Boolean,
    onSort: (SortKey) -> Unit,
    onToggleDirection: () -> Unit,
    onRescan: () -> Unit,
    onShuffle: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    var sortMenu by remember { mutableStateOf(false) }
    Column {
        ScreenHeader(stringResource(R.string.songs), subtitle = "${songCount(context, count)} · ${formatTotal(context, totalMs)}") {
            IconButton(onClick = onRescan) { Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.rescan_library)) }
        }
        TextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text(stringResource(R.string.search_songs)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search)) }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                AssistChip(
                    onClick = { sortMenu = true },
                    label = { Text(sortLabel(sortKey)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SortKey.entries.forEach { key ->
                        DropdownMenuItem(
                            text = { Text(sortLabel(key)) },
                            onClick = {
                                onSort(key)
                                sortMenu = false
                            },
                            trailingIcon = if (key == sortKey) ({ Icon(if (descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, null) }) else null,
                        )
                    }
                }
            }
            IconButton(onClick = onToggleDirection) {
                Icon(
                    if (descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                    contentDescription = stringResource(if (descending) R.string.descending else R.string.ascending),
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onShuffle) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.shuffle))
            }
        }
    }
}

@Composable
private fun BatchActionBar(
    count: Int,
    allSelected: Boolean,
    allFavorite: Boolean,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onFavorite: () -> Unit,
    onEditTags: () -> Unit,
    onBlacklist: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_selection)) }
            AnimatedContent(count, label = "selectedCount") { n ->
                Text(stringResource(R.string.selected_count, n), style = MaterialTheme.typography.titleLarge.tabular())
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSelectAll, enabled = !allSelected) { Text(stringResource(R.string.select_all)) }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BatchAction(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(R.string.play_next), onPlayNext)
            BatchAction(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.add_to), onAddToPlaylist)
            BatchAction(if (allFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, stringResource(if (allFavorite) R.string.unfavorite else R.string.favorite), onFavorite)
            BatchAction(Icons.Rounded.Edit, stringResource(R.string.edit_tags), onEditTags)
            BatchAction(Icons.Rounded.Block, stringResource(R.string.blacklist_action), onBlacklist)
        }
    }
}

@Composable
private fun BatchAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        }, modifier = Modifier.size(52.dp)) { Icon(icon, contentDescription = label) }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
