package com.listen.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** SystemClock.elapsedRealtime: monotonic, includes deep sleep, restarts at boot. */
@JvmInline
value class Elapsed(val ms: Long) : Comparable<Elapsed> {
    operator fun plus(d: Duration) = Elapsed(ms + d.inWholeMilliseconds)
    operator fun minus(other: Elapsed): Duration = (ms - other.ms).milliseconds
    override fun compareTo(other: Elapsed) = ms.compareTo(other.ms)
}

/** Identifies one boot (Settings.Global.BOOT_COUNT). An [Elapsed] from another boot is meaningless. */
@JvmInline
value class BootId(val raw: Long)

data class Deadline(val at: Elapsed, val boot: BootId)

/** The player's current item as the sleep driver samples it. */
data class Playhead(val entry: QueueEntryId, val positionMs: Long, val durationMs: Long, val playing: Boolean) {
    /** Null while the duration is unknown. */
    val remaining: Duration? get() = if (durationMs > 0) (durationMs - positionMs).coerceAtLeast(0).milliseconds else null
}

/** What the driver observes when it sends an event. */
data class SleepContext(val now: Elapsed, val boot: BootId, val playhead: Playhead?)

sealed interface SleepRequest {
    /** Presets and custom minutes. */
    data class After(val duration: Duration) : SleepRequest {
        init {
            require(duration.isPositive()) { "sleep duration must be positive: $duration" }
        }
    }

    data object EndOfTrack : SleepRequest
}

sealed interface SleepTimer {
    data object Off : SleepTimer

    sealed interface Armed : SleepTimer

    data class Counting(val deadline: Deadline) : Armed

    /** Stops when [target] ends naturally. Targeting an entry means gapless pre-buffering cannot fire it early. */
    data class EndOfTrack(val target: QueueEntryId) : Armed

    /** Volume is ramping to zero; [toward] is what happens when it gets there. */
    data class Fading(val toward: Armed) : SleepTimer
}

sealed interface SleepEvent {
    /** Null request cancels. */
    data class Set(val request: SleepRequest?, val ctx: SleepContext) : SleepEvent
    data class Extend(val by: Duration, val ctx: SleepContext) : SleepEvent

    /** Sent about once a second while a timer is armed. */
    data class Tick(val ctx: SleepContext) : SleepEvent

    /** The player reached the natural end of [entry] (pause-at-end fired, or an auto or repeat transition). */
    data class ItemEnded(val entry: QueueEntryId) : SleepEvent

    /** The user moved playback to [to] (skip, queue tap, or removal of the current entry). */
    data class Skipped(val to: QueueEntryId) : SleepEvent
}

sealed interface SleepEffect {
    /** Ramp player gain (not the user's device volume) to [level] over [ramp]; zero means instantly. */
    data class Volume(val level: Float, val ramp: Duration) : SleepEffect
    data object Pause : SleepEffect

    /** Maps to ExoPlayer.setPauseAtEndOfMediaItems, so an end-of-track stop beats gapless advance. */
    data class PauseAtEndOfItem(val enabled: Boolean) : SleepEffect
}

data class SleepStep(val state: SleepTimer, val effects: List<SleepEffect>)

/**
 * Pure sleep timer. Effects are derived from the state change alone, so every path agrees:
 * entering a fade ramps gain to 0, leaving one restores gain to 1 (smoothly unless playback was
 * just paused), every transition to Off restores gain to 1, and pause-at-end is on exactly while
 * an end-of-track stop is armed.
 */
object SleepTimerReducer {
    val FADE: Duration = 8.seconds
    val RESTORE: Duration = 600.milliseconds

    /** Hysteresis so a seek back during an end-of-track fade un-fades, but jitter does not. */
    private val UNFADE: Duration = FADE + 2.seconds

    fun reduce(state: SleepTimer, event: SleepEvent): SleepStep = when (event) {
        is SleepEvent.Set -> when (val request = event.request) {
            null -> transition(state, SleepTimer.Off)
            is SleepRequest.After -> transition(state, SleepTimer.Counting(Deadline(event.ctx.now + request.duration, event.ctx.boot)))
            SleepRequest.EndOfTrack -> event.ctx.playhead
                ?.let { transition(state, SleepTimer.EndOfTrack(it.entry)) }
                ?: SleepStep(state, emptyList())
        }
        is SleepEvent.Extend -> when {
            !event.by.isPositive() -> SleepStep(state, emptyList())
            state is SleepTimer.Armed -> transition(state, extended(state, event.by, event.ctx))
            state is SleepTimer.Fading -> transition(state, extended(state.toward, event.by, event.ctx))
            else -> SleepStep(state, emptyList())
        }
        is SleepEvent.Tick -> tick(state, event.ctx)
        is SleepEvent.ItemEnded ->
            if (state.target == event.entry) transition(state, SleepTimer.Off, pause = true) else SleepStep(state, emptyList())
        is SleepEvent.Skipped ->
            if (state.target != null) transition(state, SleepTimer.EndOfTrack(event.to)) else SleepStep(state, emptyList())
    }

    /** Rebuilds a persisted countdown, dropping it if it belongs to another boot or already passed. */
    fun restore(saved: Deadline?, ctx: SleepContext): SleepTimer =
        saved?.takeIf { it.boot == ctx.boot && it.at > ctx.now }?.let(SleepTimer::Counting) ?: SleepTimer.Off

    private fun tick(state: SleepTimer, ctx: SleepContext): SleepStep {
        val stay = SleepStep(state, emptyList())
        return when (state) {
            SleepTimer.Off -> stay
            is SleepTimer.Counting -> {
                val left = state.deadline.at - ctx.now
                when {
                    !left.isPositive() -> transition(state, SleepTimer.Off, pause = true)
                    left <= FADE -> transition(state, SleepTimer.Fading(state), fadeOver = left)
                    else -> stay
                }
            }
            is SleepTimer.EndOfTrack -> {
                val left = ctx.playhead?.takeIf { it.entry == state.target && it.playing }?.remaining
                if (left != null && left.isPositive() && left <= FADE) {
                    transition(state, SleepTimer.Fading(state), fadeOver = left)
                } else {
                    stay
                }
            }
            is SleepTimer.Fading -> when (val toward = state.toward) {
                is SleepTimer.Counting ->
                    if (ctx.now >= toward.deadline.at) transition(state, SleepTimer.Off, pause = true) else stay
                is SleepTimer.EndOfTrack -> {
                    val left = ctx.playhead?.takeIf { it.entry == toward.target }?.remaining
                    if (left != null && left > UNFADE) transition(state, toward) else stay
                }
            }
        }
    }

    /** Extending an end-of-track stop turns it into a countdown from the track's end. */
    private fun extended(armed: SleepTimer.Armed, by: Duration, ctx: SleepContext): SleepTimer.Counting = when (armed) {
        is SleepTimer.Counting -> SleepTimer.Counting(armed.deadline.copy(at = maxOf(armed.deadline.at, ctx.now) + by))
        is SleepTimer.EndOfTrack -> {
            val left = ctx.playhead?.takeIf { it.entry == armed.target }?.remaining ?: Duration.ZERO
            SleepTimer.Counting(Deadline(ctx.now + left + by, ctx.boot))
        }
    }

    private fun transition(from: SleepTimer, to: SleepTimer, pause: Boolean = false, fadeOver: Duration = Duration.ZERO): SleepStep {
        if (from == to && !pause) return SleepStep(to, emptyList())
        val effects = ArrayList<SleepEffect>(3)
        if (pause) effects += SleepEffect.Pause
        val endOfTrackArmed = to.target != null
        if ((from.target != null) != endOfTrackArmed) effects += SleepEffect.PauseAtEndOfItem(endOfTrackArmed)
        val wasFading = from is SleepTimer.Fading
        when {
            to is SleepTimer.Fading && !wasFading -> effects += SleepEffect.Volume(0f, fadeOver)
            wasFading && to !is SleepTimer.Fading ->
                effects += SleepEffect.Volume(1f, if (pause) Duration.ZERO else RESTORE)
            to == SleepTimer.Off && from != SleepTimer.Off -> effects += SleepEffect.Volume(1f, Duration.ZERO)
        }
        return SleepStep(to, effects)
    }

    private val SleepTimer.target: QueueEntryId?
        get() = when (this) {
            is SleepTimer.EndOfTrack -> target
            is SleepTimer.Fading -> (toward as? SleepTimer.EndOfTrack)?.target
            else -> null
        }
}

/** The countdown worth persisting for Smart Resume. End-of-track stops target entries, which do not survive restarts. */
val SleepTimer.persisted: Deadline?
    get() = when (this) {
        is SleepTimer.Counting -> deadline
        is SleepTimer.Fading -> (toward as? SleepTimer.Counting)?.deadline
        else -> null
    }

/** What the UI shows. The countdown is derived from [Until.deadline] and the clock, never stored. */
sealed interface SleepView {
    data object Off : SleepView
    data class Until(val deadline: Elapsed, val fading: Boolean) : SleepView {
        fun remaining(now: Elapsed): Duration = (deadline - now).coerceAtLeast(Duration.ZERO)
    }
    data object EndOfTrack : SleepView
}

val SleepTimer.view: SleepView
    get() = when (this) {
        SleepTimer.Off -> SleepView.Off
        is SleepTimer.Counting -> SleepView.Until(deadline.at, fading = false)
        is SleepTimer.EndOfTrack -> SleepView.EndOfTrack
        is SleepTimer.Fading -> when (val toward = toward) {
            is SleepTimer.Counting -> SleepView.Until(toward.deadline.at, fading = true)
            is SleepTimer.EndOfTrack -> SleepView.EndOfTrack
        }
    }
