package com.listen.app.player

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.listen.app.R
import com.listen.app.ui.LocalAppGraph
import com.listen.domain.Lyrics
import com.listen.domain.TrackId
import com.listen.playback.PlaybackState
import kotlinx.coroutines.delay

private val LyricShadow = Shadow(color = Color.Black.copy(alpha = 0.7f), blurRadius = 8f)

/**
 * Lyrics painted over the Now Playing aurora. The dark scrim and text shadow keep white text
 * readable when the artwork palette is bright; the current line is solid white and bold.
 */
@Composable
fun LyricsOverlay(
    trackId: TrackId,
    playback: PlaybackState,
    modifier: Modifier = Modifier,
) {
    val graph = LocalAppGraph.current
    var lyrics by remember(trackId) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(trackId) {
        lyrics = runCatching { graph.tagEditor.lyrics(trackId)?.let(Lyrics::parse) ?: Lyrics.EMPTY }
            .getOrDefault(Lyrics.EMPTY)
    }
    Box(
        modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.64f)),
                ),
            ),
    ) {
        when (val current = lyrics) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            else -> if (current.lines.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.no_lyrics),
                        style = MaterialTheme.typography.bodyLarge.copy(shadow = LyricShadow),
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (current.synced) {
                SyncedLyrics(current, playback, Modifier.fillMaxSize())
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    itemsIndexed(current.lines) { _, line ->
                        Text(
                            line.text,
                            style = MaterialTheme.typography.bodyLarge.copy(shadow = LyricShadow),
                            color = Color.White.copy(alpha = 0.84f),
                        )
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
        if (active >= 0) listState.animateScrollToItem((active - 2).coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    ) {
        itemsIndexed(lyrics.lines) { index, line ->
            val current = index == active
            Text(
                line.text,
                style = if (current) {
                    MaterialTheme.typography.titleMedium.copy(shadow = LyricShadow)
                } else {
                    MaterialTheme.typography.bodyLarge.copy(shadow = LyricShadow)
                },
                color = if (current) Color.White else Color.White.copy(alpha = 0.62f),
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
