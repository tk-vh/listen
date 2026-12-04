package com.listen.app.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.songCount
import com.listen.domain.PlaylistName
import com.listen.domain.PlaylistRef
import com.listen.domain.TrackId

/** Name entry shared by create and rename. Confirm stays disabled until the name parses. */
@Composable
fun PlaylistNameDialog(title: String, confirmLabel: String, initial: String = "", onConfirm: (PlaylistName) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val parsed = PlaylistName.parse(text.text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) },
                isError = text.text.isNotEmpty() && parsed == null,
                supportingText = { Text("${text.text.trim().length}/${PlaylistName.MAX_LENGTH}", style = MaterialTheme.typography.labelSmall.tabular()) },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(tracks: List<TrackId>, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val summaries by graph.playlists.summaries.collectAsStateWithLifecycle(emptyList())
    val custom = summaries.filter { it.ref is PlaylistRef.Custom }
    var naming by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.add_songs_to, songCount(context, tracks.size)), style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 8.dp)) {
            item(key = "new") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.new_playlist)) },
                    leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(48.dp).padding(12.dp)) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { naming = true },
                )
            }
            items(custom, key = { (it.ref as PlaylistRef.Custom).id.raw }) { summary ->
                val ref = summary.ref as PlaylistRef.Custom
                ListItem(
                    headlineContent = { Text(summary.name) },
                    supportingContent = { Text(songCount(context, summary.trackCount), style = MaterialTheme.typography.bodyMedium.tabular()) },
                    leadingContent = { ArtworkImage(summary.cover, Modifier.size(48.dp), shape = RoundedCornerShape(10.dp)) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        actions.launch {
                            playlists.add(ref.id, tracks)
                            context.getString(R.string.added_to, summary.name)
                        }
                        onAdded()
                    },
                )
            }
        }
    }
    if (naming) {
        PlaylistNameDialog(
            title = stringResource(R.string.new_playlist),
            confirmLabel = stringResource(R.string.create),
            onConfirm = { name ->
                naming = false
                actions.launch {
                    playlists.create(name, tracks)
                    context.getString(R.string.created_item, name.raw)
                }
                onAdded()
            },
            onDismiss = { naming = false },
        )
    }
}
