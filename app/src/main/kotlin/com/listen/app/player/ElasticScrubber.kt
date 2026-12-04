package com.listen.app.player

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.listen.app.theme.tabular
import com.listen.app.ui.rememberFrameClock
import com.listen.domain.Progress
import com.listen.domain.formatClock
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Seek bar drawn on a canvas. Touching it swells the track and thumb, dragging previews the target
 * time, and the seek happens once on release. Pulling past either end stretches the bar like a
 * rubber band. Position is extrapolated from [Progress] in the draw phase.
 */
@Composable
fun ElasticScrubber(
    progress: Progress,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    val haptics = LocalHapticFeedback.current
    val clock = rememberFrameClock(running = playing)
    val latest by rememberUpdatedState(progress)
    val seek by rememberUpdatedState(onSeek)
    var dragFraction by remember { mutableFloatStateOf(-1f) }
    var overshoot by remember { mutableFloatStateOf(0f) }
    var pendingMs by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(progress) { pendingMs = -1L }
    val active by animateFloatAsState(if (dragFraction >= 0f) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "scrubActive")
    val stretch by animateFloatAsState(overshoot, spring(dampingRatio = 0.4f, stiffness = 700f), label = "scrubStretch")

    fun durationMs() = latest.durationMs.coerceAtLeast(1L)
    fun positionMs(): Long = when {
        dragFraction >= 0f -> (dragFraction * durationMs()).toLong()
        pendingMs >= 0L -> pendingMs
        else -> latest.positionAt(SystemClock.elapsedRealtime())
    }

    Column(modifier) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        val target = ((at.x / size.width).coerceIn(0f, 1f) * durationMs()).toLong()
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        pendingMs = target
                        seek(target)
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { at ->
                            dragFraction = (at.x / size.width).coerceIn(0f, 1f)
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        },
                        onHorizontalDrag = { change, _ ->
                            val x = change.position.x
                            dragFraction = (x / size.width).coerceIn(0f, 1f)
                            val beyond = when {
                                x < 0f -> x
                                x > size.width -> x - size.width
                                else -> 0f
                            }
                            overshoot = sign(beyond) * sqrt(kotlin.math.abs(beyond)) * 2.5f
                            change.consume()
                        },
                        onDragEnd = {
                            val target = (dragFraction * durationMs()).toLong()
                            pendingMs = target
                            dragFraction = -1f
                            overshoot = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                            seek(target)
                        },
                        onDragCancel = {
                            dragFraction = -1f
                            overshoot = 0f
                        },
                    )
                }
                .drawBehind {
                    clock.value
                    val fraction = (positionMs().toFloat() / durationMs()).coerceIn(0f, 1f)
                    val trackHeight = lerp(4.dp.toPx(), 10.dp.toPx(), active)
                    val thumb = lerp(6.dp.toPx(), 11.dp.toPx(), active)
                    val start = minOf(0f, stretch) + trackHeight / 2
                    val end = size.width + maxOf(0f, stretch) - trackHeight / 2
                    val y = size.height / 2
                    val x = start + (end - start) * fraction
                    drawLine(color.copy(alpha = 0.22f), Offset(start, y), Offset(end, y), trackHeight, StrokeCap.Round)
                    drawLine(color, Offset(start, y), Offset(x, y), trackHeight, StrokeCap.Round)
                    drawCircle(color, thumb, Offset(x, y))
                },
        )
        val elapsedSeconds by remember { derivedStateOf { clock.value; positionMs() / 1000 } }
        Row(
            Modifier.fillMaxWidth().graphicsLayer {
                val s = 1f + 0.08f * active
                scaleX = s
                scaleY = s
            },
        ) {
            val style = MaterialTheme.typography.labelMedium.tabular()
            Text(formatClock(elapsedSeconds * 1000), style = style, color = color.copy(alpha = 0.8f))
            Spacer(Modifier.weight(1f))
            Text(formatClock(progress.durationMs), style = style, color = color.copy(alpha = 0.6f))
        }
    }
}
