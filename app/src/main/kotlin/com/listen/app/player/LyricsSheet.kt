package com.listen.app.player

import android.app.Activity
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.listen.app.R
import com.listen.app.lyrics.Lrclib
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.data.ConsentRequest
import com.listen.data.SaveOutcome
import com.listen.domain.Edit
import com.listen.domain.Lyrics
import com.listen.domain.TagPatch
import com.listen.domain.TextField
import com.listen.domain.TrackId
import com.listen.playback.PlaybackState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LyricShadow = Shadow(color = Color.Black.copy(alpha = 0.75f), blurRadius = 9f)

/**
 * Full-screen lyrics over the Now Playing aurora. Embedded lyrics come first; when a file has none,
 * the user can search LRCLIB and the result is written into the audio file, not stored in the app.
 */
@Composable
fun LyricsOverlay(
    trackId: TrackId,
    playback: PlaybackState,
    modifier: Modifier = Modifier,
) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val track = graph.library.snapshot.value[trackId]
    var lyrics by remember(trackId) { mutableStateOf<Lyrics?>(null) }
    var searching by remember(trackId) { mutableStateOf(false) }
    var message by remember(trackId) { mutableStateOf<String?>(null) }
    var pendingText by remember(trackId) { mutableStateOf<String?>(null) }
    var pendingConsent by remember(trackId) { mutableStateOf<ConsentRequest?>(null) }
    var grants by remember { mutableIntStateOf(0) }

    suspend fun write(text: String) {
        pendingText = text
        val outcome = runCatching {
            graph.tagEditor.save(listOf(trackId), TagPatch(mapOf(TextField.Lyrics to Edit.Set(text))))
        }.getOrNull()
        when (outcome) {
            is SaveOutcome.NeedsConsent -> pendingConsent = outcome.request
            is SaveOutcome.Done -> {
                pendingText = null
                lyrics = Lyrics.parse(text)
                if (outcome.failed.isEmpty()) {
                    graph.player.reload()
                    actions.notify(context.getString(R.string.lyrics_saved))
                } else {
                    actions.notify(context.getString(R.string.lyrics_save_failed))
                }
            }
            null -> {
                pendingText = null
                lyrics = Lyrics.parse(text)
                actions.notify(context.getString(R.string.lyrics_save_failed))
            }
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            grants++
        } else {
            pendingText = null
            actions.notify(context.getString(R.string.lyrics_save_failed))
        }
    }
    LaunchedEffect(pendingConsent) {
        val request = pendingConsent ?: return@LaunchedEffect
        pendingConsent = null
        consent.launch(IntentSenderRequest.Builder(request.sender).build())
    }
    LaunchedEffect(grants) {
        if (grants == 0) return@LaunchedEffect
        pendingText?.let { write(it) }
    }
    LaunchedEffect(trackId) {
        lyrics = runCatching { graph.tagEditor.lyrics(trackId)?.let(Lyrics::parse) ?: Lyrics.EMPTY }
            .getOrDefault(Lyrics.EMPTY)
        message = null
    }

    suspend fun search() {
        val current = track ?: return
        searching = true
        message = null
        val found = Lrclib.find(current.title, current.artist, current.durationMs)
        searching = false
        if (found == null) {
            message = context.getString(R.string.lyrics_not_found)
        } else {
            write(found)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.36f), Color.Black.copy(alpha = 0.64f)),
                ),
            ),
    ) {
        when {
            searching -> Centered {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.searching_lyrics),
                    style = MaterialTheme.typography.bodyLarge.copy(shadow = LyricShadow),
                    color = Color.White,
                )
            }
            lyrics == null -> Centered { CircularProgressIndicator(color = Color.White) }
            lyrics!!.lines.isEmpty() -> Centered {
                Text(
                    stringResource(R.string.no_lyrics),
                    style = MaterialTheme.typography.titleMedium.copy(shadow = LyricShadow),
                    color = Color.White.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                )
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall.copy(shadow = LyricShadow),
                        color = Color.White.copy(alpha = 0.68f),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { scope.launch { search() } },
                    enabled = track != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Text(stringResource(R.string.search_lyrics))
                }
            }
            lyrics!!.synced -> SyncedLyrics(lyrics!!, playback, Modifier.fillMaxSize())
            else -> PlainLyrics(lyrics!!, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            content()
        }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, modifier: Modifier) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    ) {
        itemsIndexed(lyrics.lines) { _, line ->
            Text(
                line.text,
                style = MaterialTheme.typography.bodyLarge.copy(shadow = LyricShadow),
                color = Color.White.copy(alpha = 0.86f),
            )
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
                color = if (current) Color.White else Color.White.copy(alpha = 0.64f),
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
