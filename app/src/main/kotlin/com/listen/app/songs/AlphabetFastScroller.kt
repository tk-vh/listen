package com.listen.app.songs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.listen.domain.SectionIndex
import kotlinx.coroutines.launch

/** Right-edge index. Touch or drag jumps the list to a section, ticking once per section crossed. */
@Composable
fun AlphabetFastScroller(sections: SectionIndex, listState: LazyListState, modifier: Modifier = Modifier) {
    if (sections.labels.size < 2) return
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(sections)
    var touched by remember { mutableIntStateOf(-1) }
    var dragging by remember { mutableStateOf(false) }
    val visible by remember { derivedStateOf { latest.sectionAt(listState.firstVisibleItemIndex) } }
    val highlighted = if (dragging) touched else visible

    fun jump(y: Float, height: Int) {
        val labels = latest.labels
        val index = (y / height * labels.size).toInt().coerceIn(0, labels.lastIndex)
        if (index == touched) return
        touched = index
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch { listState.scrollToItem(latest.firstRows[index]) }
    }

    Box(modifier.fillMaxHeight().width(28.dp)) {
        Column(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        dragging = true
                        touched = -1
                        jump(down.position.y, size.height)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            jump(change.position.y, size.height)
                            change.consume()
                        }
                        dragging = false
                    }
                }
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            sections.labels.forEachIndexed { i, label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        label.take(2),
                        fontSize = 11.sp,
                        fontWeight = if (i == highlighted) FontWeight.Bold else FontWeight.Medium,
                        color = if (i == highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = dragging && touched >= 0,
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.Center).wrapContentSize(unbounded = true).offset(x = (-60).dp),
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomStartPercent = 50, bottomEndPercent = 8)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    sections.labels.getOrElse(touched) { "" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
