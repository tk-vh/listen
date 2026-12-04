package com.listen.app.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.listen.app.R
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.app.ui.formatTotal
import com.listen.app.ui.songCount
import com.listen.domain.formatClock
import com.listen.playback.PlaybackState
import com.listen.playback.Player
import com.listen.playback.QueueRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(state: PlaybackState, player: Player, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.currentIndex - 1).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.queue), style = MaterialTheme.typography.titleLarge)
            val upcoming = state.queue.drop(state.currentIndex + 1)
            Text(
                stringResource(R.string.queue_up_next, songCount(context, upcoming.size), formatTotal(context, upcoming.sumOf { it.track.durationMs })),
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            itemsIndexed(state.queue, key = { _, row -> row.entry.raw }, contentType = { _, _ -> "queue" }) { index, row ->
                QueueItem(
                    row = row,
                    isCurrent = index == state.currentIndex,
                    played = index < state.currentIndex,
                    canMoveUp = index > 0,
                    canMoveDown = index < state.queue.lastIndex,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        player.skipTo(row.entry)
                    },
                    onMoveUp = { player.moveInQueue(row.entry, index - 1) },
                    onMoveDown = { player.moveInQueue(row.entry, index + 1) },
                    onRemove = {
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        player.removeFromQueue(row.entry)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun QueueItem(
    row: QueueRow,
    isCurrent: Boolean,
    played: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by animateColorAsState(
        if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0f),
        label = "queueCurrent",
    )
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp)
            .alpha(if (played) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(row.track.art, Modifier.size(44.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = stringResource(R.string.now_playing), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(row.track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${row.track.artist ?: stringResource(R.string.unknown_artist)} · ${formatClock(row.track.durationMs)}",
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMoveUp, enabled = canMoveUp) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up)) }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down)) }
        IconButton(onClick = onRemove, enabled = !isCurrent || canMoveUp || canMoveDown) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.remove_from_queue))
        }
    }
}
