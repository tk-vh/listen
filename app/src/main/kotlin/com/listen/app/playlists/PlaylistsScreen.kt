package com.listen.app.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.formatTotal
import com.listen.app.ui.songCount
import com.listen.domain.ArtistSummary
import com.listen.domain.PlaylistRef
import com.listen.domain.PlaylistSummary
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(onOpen: (PlaylistRef) -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val summaries by graph.playlists.summaries.collectAsStateWithLifecycle(emptyList())
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    val pinned = summaries.filter { it.ref !is PlaylistRef.Custom }
    val custom = summaries.filter { it.ref is PlaylistRef.Custom }
    var creating by rememberSaveable { mutableStateOf(false) }
    var pickingArtist by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSummary?>(null) }
    val scheme = MaterialTheme.colorScheme

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalContentBottom.current)) {
        item(key = "header") {
            ScreenHeader(stringResource(R.string.playlists), subtitle = pluralStringResource(R.plurals.playlist_count, custom.size, custom.size))
        }
        item(key = "pinned") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pinned.forEach { summary ->
                    val favorites = summary.ref == PlaylistRef.Favorites
                    PinnedCard(
                        summary = summary,
                        icon = if (favorites) Icons.Rounded.Favorite else Icons.Rounded.LibraryMusic,
                        brush = if (favorites) {
                            Brush.linearGradient(listOf(Color(0xFFFF4D7A), scheme.primary))
                        } else {
                            Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))
                        },
                        onClick = { onOpen(summary.ref) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item(key = "create") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { creating = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.new_playlist))
                }
                FilledTonalButton(onClick = { pickingArtist = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.by_artist))
                }
            }
        }
        item(key = "yours") {
            Text(
                stringResource(R.string.your_playlists),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp),
            )
        }
        if (custom.isEmpty()) {
            item(key = "none") {
                Text(
                    stringResource(R.string.playlists_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        items(custom, key = { (it.ref as PlaylistRef.Custom).id.raw }, contentType = { "playlist" }) { summary ->
            PlaylistRow(
                summary = summary,
                onClick = { onOpen(summary.ref) },
                onRename = { renaming = summary },
                onDelete = { deleting = summary },
                modifier = Modifier.animateItem(),
            )
        }
    }

    if (creating) {
        PlaylistNameDialog(
            title = stringResource(R.string.new_playlist),
            confirmLabel = stringResource(R.string.create),
            onConfirm = { name ->
                creating = false
                scope.launch {
                    actions.attempt { playlists.create(name) }?.let { onOpen(PlaylistRef.Custom(it)) }
                }
            },
            onDismiss = { creating = false },
        )
    }
    if (pickingArtist) {
        ArtistPickerSheet(snapshot.artists, onDismiss = { pickingArtist = false }) { artist ->
            pickingArtist = false
            scope.launch {
                actions.attempt { playlists.createFromArtist(artist.name) }?.let {
                    actions.notify(context.getString(R.string.created_artist_playlist, artist.name.display, songCount(context, artist.trackCount)))
                    onOpen(PlaylistRef.Custom(it))
                }
            }
        }
    }
    renaming?.let { summary ->
        val ref = summary.ref as PlaylistRef.Custom
        PlaylistNameDialog(
            title = stringResource(R.string.rename_playlist),
            confirmLabel = stringResource(R.string.rename),
            initial = summary.name,
            onConfirm = { name ->
                renaming = null
                actions.launch {
                    playlists.rename(ref.id, name)
                    null
                }
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { summary ->
        DeletePlaylistDialog(summary.name, onDismiss = { deleting = null }) {
            deleting = null
            actions.launch {
                playlists.delete((summary.ref as PlaylistRef.Custom).id)
                context.getString(R.string.deleted_item, summary.name)
            }
        }
    }
}

/** :data names the pinned playlists in English; show them in the UI language instead. */
@Composable
fun PlaylistRef.displayName(stored: String): String = when (this) {
    PlaylistRef.AllSongs -> stringResource(R.string.all_songs)
    PlaylistRef.Favorites -> stringResource(R.string.favorites)
    is PlaylistRef.Custom -> stored
}

@Composable
fun DeletePlaylistDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
        title = { Text(stringResource(R.string.delete_playlist_title, name)) },
        text = { Text(stringResource(R.string.delete_playlist_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete_playlist)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PinnedCard(summary: PlaylistSummary, icon: ImageVector, brush: Brush, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Card(onClick = onClick, shape = RoundedCornerShape(24.dp), modifier = modifier) {
        Box(Modifier.fillMaxWidth().height(128.dp).background(brush).padding(16.dp)) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            Column(Modifier.align(Alignment.BottomStart)) {
                Text(summary.ref.displayName(summary.name), style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1)
                Text(
                    "${songCount(context, summary.trackCount)} · ${formatTotal(context, summary.durationMs)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PlaylistRow(summary: PlaylistSummary, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(summary.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text("${songCount(context, summary.trackCount)} · ${formatTotal(context, summary.durationMs)}", style = MaterialTheme.typography.bodyMedium.tabular())
        },
        leadingContent = {
            if (summary.cover != null) {
                ArtworkImage(summary.cover, Modifier.size(56.dp), shape = RoundedCornerShape(14.dp))
            } else {
                Box(
                    Modifier.size(56.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.playlist_options)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                        onClick = {
                            menu = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete_playlist)) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistPickerSheet(artists: List<ArtistSummary>, onDismiss: () -> Unit, onPick: (ArtistSummary) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val shown = remember(artists, filter) {
        if (filter.isBlank()) artists else artists.filter { it.name.display.contains(filter.trim(), ignoreCase = true) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.create_by_artist), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.create_by_artist_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.find_artist)) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            items(shown, key = { it.name.key }) { artist ->
                ListItem(
                    headlineContent = { Text(artist.name.display, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(songCount(context, artist.trackCount), style = MaterialTheme.typography.bodyMedium.tabular()) },
                    leadingContent = { ArtworkImage(artist.cover, Modifier.size(48.dp), shape = CircleShape) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = stringResource(R.string.create_playlist)) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onPick(artist) },
                )
            }
        }
    }
}
