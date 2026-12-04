package com.listen.app.player

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.listen.app.theme.tabular
import com.listen.domain.Elapsed
import com.listen.domain.SleepRequest
import com.listen.domain.SleepView
import com.listen.domain.formatClock
import com.listen.playback.Player
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

private val presets = listOf(15, 30, 45, 60)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(view: SleepView, player: Player, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    fun set(request: SleepRequest?) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        player.sleep(request)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Sleep timer", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(20.dp))
            when (view) {
                SleepView.Off -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        presets.forEach { minutes ->
                            SuggestionChip(onClick = { set(SleepRequest.After(minutes.minutes)) }, label = { Text("$minutes min") })
                        }
                        SuggestionChip(onClick = { set(SleepRequest.EndOfTrack) }, label = { Text("End of track") })
                    }
                    Spacer(Modifier.height(24.dp))
                    var custom by remember { mutableFloatStateOf(20f) }
                    val minutes = custom.roundToInt()
                    Text("Custom: $minutes min", style = MaterialTheme.typography.titleMedium.tabular())
                    Slider(
                        value = custom,
                        onValueChange = {
                            if (it.roundToInt() != custom.roundToInt()) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            custom = it
                        },
                        valueRange = 1f..180f,
                    )
                    Button(onClick = { set(SleepRequest.After(minutes.minutes)) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Start $minutes min timer")
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SleepCountdownText(view, MaterialTheme.typography.displayMedium, endOfTrackLabel = "End of track")
                        Text(
                            when {
                                view is SleepView.Until && view.fading -> "Fading out…"
                                view is SleepView.Until -> "Playback pauses when the timer ends"
                                else -> "Playback pauses after the current track"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            player.extendSleep(5.minutes)
                        }, modifier = Modifier.weight(1f)) { Text("+5 min") }
                        OutlinedButton(onClick = { set(null) }, modifier = Modifier.weight(1f)) { Text("Cancel timer") }
                    }
                }
            }
        }
    }
}

/** Live countdown. Recomposes once per second, only while a deadline is set. [compact] reads "20m" or "45s". */
@Composable
fun SleepCountdownText(view: SleepView, style: TextStyle, endOfTrackLabel: String = "End", compact: Boolean = false) {
    when (view) {
        SleepView.Off -> Unit
        SleepView.EndOfTrack -> Text(endOfTrackLabel, style = style)
        is SleepView.Until -> {
            val remainingMs by produceState(view.remaining(Elapsed(SystemClock.elapsedRealtime())).inWholeMilliseconds, view) {
                while (true) {
                    val left = view.remaining(Elapsed(SystemClock.elapsedRealtime())).inWholeMilliseconds
                    value = left
                    if (left <= 0) break
                    delay(left % 1000 + 1)
                }
            }
            val seconds = (remainingMs + 999) / 1000
            val text = when {
                !compact -> formatClock(seconds * 1000)
                seconds >= 60 -> "${(seconds + 59) / 60}m"
                else -> "${seconds}s"
            }
            Text(text, style = style.tabular())
        }
    }
}
