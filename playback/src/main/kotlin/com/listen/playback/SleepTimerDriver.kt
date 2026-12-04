package com.listen.playback

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.media3.exoplayer.ExoPlayer
import com.listen.domain.BootId
import com.listen.domain.Deadline
import com.listen.domain.Elapsed
import com.listen.domain.Playhead
import com.listen.domain.QueueEntryId
import com.listen.domain.SleepContext
import com.listen.domain.SleepEffect
import com.listen.domain.SleepEvent
import com.listen.domain.SleepRequest
import com.listen.domain.SleepStep
import com.listen.domain.SleepTimer
import com.listen.domain.SleepTimerReducer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SleepTimerDriver(
    context: Context,
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val changed: () -> Unit,
) {
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        .let { if (it >= 0) BootId(it.toLong()) else processBootFallback }
    var timer: SleepTimer = SleepTimer.Off
        private set
    private var ticking: Job? = null
    private var ramp: Job? = null

    private fun context() = SleepContext(Elapsed(SystemClock.elapsedRealtime()), boot, player.currentMediaItem?.let {
        Playhead(it.queueEntry().id, player.currentPosition, player.duration, player.isPlaying)
    })

    fun restore(deadline: Deadline?) = apply(SleepStep(SleepTimerReducer.restore(deadline, context()), emptyList()))
    fun set(request: SleepRequest?) = step(SleepEvent.Set(request, context()))
    fun extend(by: Duration) = step(SleepEvent.Extend(by, context()))
    fun ended(entry: QueueEntryId) = step(SleepEvent.ItemEnded(entry))
    fun skipped(entry: QueueEntryId) = step(SleepEvent.Skipped(entry))
    private fun step(event: SleepEvent) = apply(SleepTimerReducer.reduce(timer, event))

    private fun apply(result: SleepStep) {
        if (result.state == timer && result.effects.isEmpty()) return
        timer = result.state
        for (effect in result.effects) when (effect) {
            SleepEffect.Pause -> player.pause()
            is SleepEffect.PauseAtEndOfItem -> player.pauseAtEndOfMediaItems = effect.enabled
            is SleepEffect.Volume -> fade(effect)
        }
        if (timer == SleepTimer.Off) {
            ticking?.cancel()
            ticking = null
        } else if (ticking == null) {
            ticking = scope.launch {
                while (true) {
                    delay(1_000)
                    step(SleepEvent.Tick(context()))
                }
            }
        }
        changed()
    }

    private fun fade(effect: SleepEffect.Volume) {
        ramp?.cancel()
        val length = effect.ramp.inWholeMilliseconds
        if (length <= 0) {
            player.volume = effect.level
            return
        }
        val from = player.volume
        ramp = scope.launch {
            val start = SystemClock.elapsedRealtime()
            do {
                val fraction = ((SystemClock.elapsedRealtime() - start).toFloat() / length).coerceIn(0f, 1f)
                player.volume = from + (effect.level - from) * fraction
                if (fraction == 1f) break
                delay(32)
            } while (true)
        }
    }

    private companion object {
        // If a device omits BOOT_COUNT, only trust deadlines from this process.
        val processBootFallback = BootId(kotlin.random.Random.nextLong(Long.MIN_VALUE, 0))
    }
}
