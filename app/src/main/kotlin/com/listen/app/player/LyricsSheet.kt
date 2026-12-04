package com.listen.app.player

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.listen.app.R
import com.listen.app.ui.LocalAppGraph
import com.listen.domain.Lyrics
import com.listen.domain.TrackId
import com.listen.playback.PlaybackState
import kotlinx.coroutines.delay

/** Lyrics from the file's own tag. Synced lines follow the playhead and scroll into view. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    trackId: TrackId,
    title: String,
    artist: String?,
    playback: PlaybackState,
    onDismiss: () -> Unit,
) {
    val graph = LocalAppGraph.current
    var lyrics by remember(trackId) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(trackId) {
        lyrics = runCatching { graph.tagEditor.lyrics(trackId)?.let(Lyrics::parse) ?: Lyrics.EMPTY }
            .getOrDefault(Lyrics.EMPTY)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f).navigationBarsPadding().padding(horizontal = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                artist ?: stringResource(R.string.unknown_artist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(20.dp))
            when (val current = lyrics) {
                null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                else -> if (current.lines.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f).padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.no_lyrics),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else if (current.synced) {
                    SyncedLyrics(current, playback, Modifier.weight(1f))
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 32.dp),
                    ) {
                        itemsIndexed(current.lines) { _, line ->
                            Text(line.text, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, playback: PlaybackState, modifier: Modifier) {
    val latest by rememberUpdatedState(playback)
    val position by produceState(0L) {
        while (true) {
            value = latest.progress.positionAt(SystemClock.elapsedRealtime())
            delay(250)
        }
    }
    val active = lyrics.activeIndex(position)
    val listState = rememberLazyListState()
    LaunchedEffect(active) {
        if (active >= 0) listState.animateScrollToItem((active - 3).coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        itemsIndexed(lyrics.lines) { index, line ->
            val current = index == active
            Text(
                line.text,
                style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (current) FontWeight.SemiBold else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
