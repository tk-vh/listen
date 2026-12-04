package com.listen.app.playlists

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
import com.listen.app.ui.EmptyState
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.SwipeableTrackRow
import com.listen.app.ui.formatTotal
import com.listen.app.ui.songCount
import com.listen.domain.ArtistName
import com.listen.domain.PlaylistRef
import kotlinx.coroutines.launch

/** An artist's quick playlist: every visible song credited to them, ready to play or save. */
@Composable
fun ArtistScreen(artist: ArtistName, onBack: () -> Unit, onOpenPlaylist: (PlaylistRef) -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    val playback by graph.player.state.collectAsStateWithLifecycle()
    val tracks = snapshot.tracksBy(artist)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalContentBottom.current)) {
        item(key = "header") { ScreenHeader(title = "", onBack = onBack) }
        item(key = "hero") {
            CollectionHero(
                cover = tracks.firstOrNull()?.art,
                title = artist.display,
                subtitle = "${songCount(context, tracks.size)} · ${formatTotal(context, tracks.sumOf { it.durationMs })}",
                tracks = tracks,
                player = graph.player,
            ) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            actions.attempt { playlists.createFromArtist(artist) }?.let {
                                actions.notify(context.getString(R.string.saved_as_playlist, artist.display))
                                onOpenPlaylist(PlaylistRef.Custom(it))
                            }
                        }
                    },
                    enabled = tracks.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.save_as_playlist))
                }
            }
        }
        if (tracks.isEmpty()) {
            item(key = "empty") {
                EmptyState(Icons.Rounded.PersonOff, stringResource(R.string.no_songs), stringResource(R.string.no_artist_songs_body, artist.display), Modifier.height(280.dp))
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
            )
        }
    }
}
