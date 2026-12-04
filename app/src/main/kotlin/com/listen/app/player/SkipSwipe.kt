package com.listen.app.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.sign

/**
 * Horizontal swipe to change track. The content follows the finger, ticks when the skip threshold
 * is crossed, then flies out and the next track slides in from the opposite side.
 */
@Stable
class SkipSwipe internal constructor(
    private val haptics: HapticFeedback,
    private val onSkip: (forward: Boolean) -> Unit,
) {
    var offset by mutableFloatStateOf(0f)
        private set
    internal var width = 1f

    private val threshold get() = width * 0.25f

    internal val draggable = DraggableState { delta ->
        val before = offset
        offset += delta
        if ((abs(before) < threshold) != (abs(offset) < threshold)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    /** 0 at rest, 1 at the threshold. */
    val progress: Float get() = (abs(offset) / threshold).coerceAtMost(1f)

    internal suspend fun release(velocity: Float) {
        val direction = when {
            abs(offset) >= threshold -> sign(offset)
            abs(velocity) > 1800f && sign(velocity) == sign(offset) -> sign(velocity)
            else -> 0f
        }
        draggable.drag {
            if (direction == 0f) {
                animate(offset, 0f, animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f)) { v, _ -> offset = v }
                return@drag
            }
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            animate(offset, direction * width, animationSpec = tween(140)) { v, _ -> offset = v }
            onSkip(direction < 0f)
            offset = -direction * width * 0.4f
            animate(offset, 0f, animationSpec = spring(dampingRatio = 0.75f, stiffness = 380f)) { v, _ -> offset = v }
        }
    }
}

@Composable
fun rememberSkipSwipe(onNext: () -> Unit, onPrevious: () -> Unit): SkipSwipe {
    val haptics = LocalHapticFeedback.current
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    return remember(haptics) { SkipSwipe(haptics) { forward -> if (forward) next() else previous() } }
}

fun Modifier.skipSwipe(swipe: SkipSwipe, enabled: Boolean = true): Modifier = this
    .onSizeChanged { swipe.width = it.width.toFloat().coerceAtLeast(1f) }
    .draggable(
        state = swipe.draggable,
        orientation = Orientation.Horizontal,
        enabled = enabled,
        onDragStopped = { velocity -> swipe.release(velocity) },
    )
