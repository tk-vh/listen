package com.listen.app.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
import com.listen.app.artwork.ArtSize
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.app.ui.EmptyState
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.SwipeableTrackRow
import com.listen.app.ui.formatTotal
import com.listen.app.ui.songCount
import com.listen.app.visuals.ArtPalette
import com.listen.domain.ArtKey
import com.listen.domain.Ordering
import com.listen.domain.PlayMode
import com.listen.domain.PlaylistRef
import com.listen.domain.SortKey
import com.listen.domain.Track
import com.listen.domain.TrackSort
import com.listen.playback.Player

@Composable
fun PlaylistDetailScreen(ref: PlaylistRef, onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val ordering = if (ref == PlaylistRef.AllSongs) Ordering.Sorted(TrackSort(SortKey.Title)) else Ordering.Manual
    val content by remember(ref) { graph.playlists.observe(ref, ordering) }.collectAsStateWithLifecycle(null)
    val playback by graph.player.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val custom = ref as? PlaylistRef.Custom
    val loaded = content ?: return
    val tracks = loaded.tracks

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalContentBottom.current)) {
        item(key = "header") {
            ScreenHeader(title = "", onBack = onBack) {
                if (loaded.canReorder && tracks.size > 1) {
                    IconButton(onClick = { editing = !editing }) {
                        Icon(if (editing) Icons.Rounded.Check else Icons.Rounded.SwapVert, contentDescription = stringResource(if (editing) R.string.done else R.string.reorder))
                    }
                }
                if (custom != null) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.playlist_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rename)) },
                                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                                onClick = {
                                    menu = false
                                    renaming = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete_playlist)) },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                onClick = {
                                    menu = false
                                    deleting = true
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "hero") {
            CollectionHero(
                cover = tracks.firstOrNull()?.art,
                title = ref.displayName(loaded.name),
                subtitle = "${songCount(context, tracks.size)} · ${formatTotal(context, tracks.sumOf { it.durationMs })}",
                tracks = tracks,
                player = graph.player,
            )
        }
        if (tracks.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    Icons.Rounded.MusicOff,
                    stringResource(R.string.nothing_here_yet),
                    stringResource(if (ref == PlaylistRef.Favorites) R.string.favorites_empty_hint else R.string.playlist_empty_hint),
                    Modifier.height(280.dp),
                )
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.id.raw }, contentType = { _, _ -> "track" }) { index, track ->
            SwipeableTrackRow(
                track = track,
                isCurrent = playback.current?.track?.id == track.id,
                onPlayNext = {
                    graph.player.playNext(listOf(track.id))
                    actions.notify(context.getString(R.string.playing_next, track.title))
                },
                onClick = { graph.player.play(tracks.map { it.id }, index) },
                modifier = Modifier.animateItem(),
                trailing = {
                    if (editing && custom != null) {
                        IconButton(onClick = {
                            actions.launch {
                                playlists.moveAfter(custom.id, track.id, if (index >= 2) tracks[index - 2].id else null)
                                null
                            }
                        }, enabled = index > 0) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up)) }
                        IconButton(onClick = {
                            actions.launch {
                                playlists.moveAfter(custom.id, track.id, tracks[index + 1].id)
                                null
                            }
                        }, enabled = index < tracks.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down)) }
                        IconButton(onClick = {
                            val previous = tracks.getOrNull(index - 1)?.id
                            actions.launchUndoable(
                                message = context.getString(R.string.removed_item, track.title),
                                undo = {
                                    playlists.add(custom.id, listOf(track.id))
                                    playlists.moveAfter(custom.id, track.id, previous)
                                },
                            ) { playlists.remove(custom.id, listOf(track.id)) }
                        }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.remove_from_playlist)) }
                    }
                },
            )
        }
    }

    if (renaming && custom != null) {
        PlaylistNameDialog(
            title = stringResource(R.string.rename_playlist),
            confirmLabel = stringResource(R.string.rename),
            initial = loaded.name,
            onConfirm = { name ->
                renaming = false
                actions.launch {
                    playlists.rename(custom.id, name)
                    null
                }
            },
            onDismiss = { renaming = false },
        )
    }
    if (deleting && custom != null) {
        DeletePlaylistDialog(loaded.name, onDismiss = { deleting = false }) {
            deleting = false
            actions.launch {
                playlists.delete(custom.id)
                context.getString(R.string.deleted_item, loaded.name)
            }
            onBack()
        }
    }
}

/** Cover, title and the two primary actions, washed in the cover's palette. */
@Composable
fun CollectionHero(
    cover: ArtKey?,
    title: String,
    subtitle: String,
    tracks: List<Track>,
    player: Player,
    extra: @Composable () -> Unit = {},
) {
    val repository = LocalAppGraph.current.artwork
    val palette by produceState<ArtPalette?>(cover?.let(repository::peekPalette), cover) {
        if (cover != null) value = repository.palette(cover)
    }
    val wash = palette?.primary ?: MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(wash.copy(alpha = 0.28f), Color.Transparent)))
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtworkImage(cover, Modifier.size(128.dp), size = ArtSize.Large, shape = RoundedCornerShape(22.dp))
            Spacer(Modifier.width(18.dp))
            Column {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val ids = tracks.map { it.id }
            Button(
                onClick = { player.play(ids, 0, if (player.state.value.mode == PlayMode.Shuffle) PlayMode.RepeatAll else null) },
                enabled = ids.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play))
            }
            FilledTonalButton(
                onClick = { player.play(ids, ids.indices.random(), PlayMode.Shuffle) },
                enabled = ids.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.shuffle))
            }
        }
        extra()
    }
}
