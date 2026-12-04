package com.listen.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.listen.app.R
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.domain.Track
import com.listen.domain.formatClock
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    selected: Boolean? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val highlight by animateColorAsState(
        when {
            selected == true -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.background.copy(alpha = 0f)
        },
        label = "rowHighlight",
    )
    Row(
        modifier
            .fillMaxWidth()
            .background(highlight)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ArtworkImage(track.art, Modifier.size(48.dp))
            androidx.compose.animation.AnimatedVisibility(selected == true, enter = scaleIn(), exit = scaleOut(), modifier = Modifier.align(Alignment.BottomEnd)) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.offset(4.dp, 4.dp).size(22.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = stringResource(R.string.playing), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "${track.artist ?: stringResource(R.string.unknown_artist)} · ${formatClock(track.durationMs)}",
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

/** Swipe right to queue the track next. Crossing the threshold ticks; releasing past it confirms. */
@Composable
fun SwipeableTrackRow(
    track: Track,
    onPlayNext: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val onCommit by rememberUpdatedState(onPlayNext)
    var width by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableFloatStateOf(0f) }
    val threshold = width * 0.22f
    val drag = remember {
        DraggableState { delta ->
            val before = offset
            val resistance = if (offset > width * 0.22f) 0.35f else 1f
            offset = (offset + delta * resistance).coerceIn(0f, width * 0.5f)
            if ((before < width * 0.22f) != (offset < width * 0.22f)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }
    Box(modifier.onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        Row(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = (offset / threshold).coerceIn(0f, 1f) }
                .background(MaterialTheme.colorScheme.primary)
                .padding(start = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.play_next), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
        }
        TrackRow(
            track = track,
            isCurrent = isCurrent,
            selected = selected,
            onClick = onClick,
            onLongClick = onLongClick,
            trailing = trailing,
            modifier = Modifier
                .offset { IntOffset(offset.roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.background)
                .draggable(
                    state = drag,
                    orientation = Orientation.Horizontal,
                    enabled = selected == null,
                    onDragStopped = {
                        if (offset >= threshold) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            onCommit()
                        }
                        drag.drag {
                            animate(offset, 0f, animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f)) { value, _ -> offset = value }
                        }
                    },
                ),
        )
    }
}

/** List footer that lets the last row scroll clear of the nav bar and the floating player. */
@Composable
fun BottomSpacer() {
    Spacer(Modifier.height(LocalContentBottom.current))
}
