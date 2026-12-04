package com.listen.domain

import com.listen.domain.SleepEffect.Pause
import com.listen.domain.SleepEffect.PauseAtEndOfItem
import com.listen.domain.SleepEffect.Volume
import com.listen.domain.SleepTimerReducer.FADE
import com.listen.domain.SleepTimerReducer.RESTORE
import com.listen.domain.SleepTimerReducer.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SleepTimerTest {
    private val boot = BootId(7)
    private val track = QueueEntryId(1)
    private val other = QueueEntryId(2)

    private fun at(ms: Long, playhead: Playhead? = null) = SleepContext(Elapsed(ms), boot, playhead)
    private fun playing(entry: QueueEntryId, positionMs: Long, durationMs: Long = 200_000) = Playhead(entry, positionMs, durationMs, playing = true)
    private fun deadline(ms: Long) = Deadline(Elapsed(ms), boot)
    private fun counting(ms: Long) = SleepTimer.Counting(deadline(ms))
    private fun step(state: SleepTimer, vararg effects: SleepEffect) = SleepStep(state, effects.toList())
    private val instant = Duration.ZERO

    @Test
    fun `a timed request counts down from now without touching playback`() {
        val result = reduce(SleepTimer.Off, SleepEvent.Set(SleepRequest.After(30.minutes), at(1_000)))
        assertEquals(step(counting(1_000 + 30 * 60_000)), result)
    }

    @Test
    fun `nothing happens before the fade window`() {
        val state = counting(100_000)
        assertEquals(step(state), reduce(state, SleepEvent.Tick(at(100_000 - FADE.inWholeMilliseconds - 1))))
    }

    @Test
    fun `entering the fade window ramps gain to zero over the time left`() {
        val state = counting(100_000)
        assertEquals(
            step(SleepTimer.Fading(state), Volume(0f, 5.seconds)),
            reduce(state, SleepEvent.Tick(at(95_000))),
        )
    }

    @Test
    fun `reaching the deadline pauses, then restores gain for the next play`() {
        val fading = SleepTimer.Fading(counting(100_000))
        assertEquals(step(fading), reduce(fading, SleepEvent.Tick(at(99_999))))
        assertEquals(step(SleepTimer.Off, Pause, Volume(1f, instant)), reduce(fading, SleepEvent.Tick(at(100_000))))
    }

    @Test
    fun `a tick that arrives after the deadline still pauses`() {
        assertEquals(step(SleepTimer.Off, Pause, Volume(1f, instant)), reduce(counting(100_000), SleepEvent.Tick(at(500_000))))
    }

    @Test
    fun `cancelling during the fade restores gain smoothly without pausing`() {
        val fading = SleepTimer.Fading(counting(100_000))
        assertEquals(step(SleepTimer.Off, Volume(1f, RESTORE)), reduce(fading, SleepEvent.Set(null, at(96_000))))
    }

    @Test
    fun `extending during the fade restores gain smoothly and pushes the deadline`() {
        val fading = SleepTimer.Fading(counting(100_000))
        assertEquals(
            step(counting(100_000 + 600_000), Volume(1f, RESTORE)),
            reduce(fading, SleepEvent.Extend(10.minutes, at(96_000))),
        )
    }

    @Test
    fun `extending a countdown adds to the deadline`() {
        assertEquals(step(counting(160_000)), reduce(counting(100_000), SleepEvent.Extend(1.minutes, at(0))))
    }

    @Test
    fun `extending by nothing or with no timer is a no-op`() {
        assertEquals(step(counting(100_000)), reduce(counting(100_000), SleepEvent.Extend(Duration.ZERO, at(0))))
        assertEquals(step(SleepTimer.Off), reduce(SleepTimer.Off, SleepEvent.Extend(5.minutes, at(0))))
    }

    @Test
    fun `cancelling a countdown that never faded still lands on full gain`() {
        assertEquals(step(SleepTimer.Off, Volume(1f, instant)), reduce(counting(100_000), SleepEvent.Set(null, at(0))))
        assertEquals(step(SleepTimer.Off), reduce(SleepTimer.Off, SleepEvent.Set(null, at(0))))
    }

    @Test
    fun `end of track targets the current entry and arms pause at end`() {
        assertEquals(
            step(SleepTimer.EndOfTrack(track), PauseAtEndOfItem(true)),
            reduce(SleepTimer.Off, SleepEvent.Set(SleepRequest.EndOfTrack, at(0, playing(track, 10_000)))),
        )
    }

    @Test
    fun `end of track with nothing loaded is ignored`() {
        assertEquals(step(counting(5)), reduce(counting(5), SleepEvent.Set(SleepRequest.EndOfTrack, at(0))))
    }

    @Test
    fun `end of track fades only near the target's end while playing`() {
        val armed = SleepTimer.EndOfTrack(track)
        assertEquals(step(armed), reduce(armed, SleepEvent.Tick(at(0, playing(track, 100_000)))))
        assertEquals(step(armed), reduce(armed, SleepEvent.Tick(at(0, playing(other, 198_000)))))
        assertEquals(step(armed), reduce(armed, SleepEvent.Tick(at(0, playing(track, 198_000).copy(playing = false)))))
        assertEquals(step(armed), reduce(armed, SleepEvent.Tick(at(0, playing(track, 198_000, durationMs = -1)))))
        assertEquals(
            step(SleepTimer.Fading(armed), Volume(0f, 2.seconds)),
            reduce(armed, SleepEvent.Tick(at(0, playing(track, 198_000)))),
        )
    }

    @Test
    fun `only the target's natural end stops playback`() {
        val armed = SleepTimer.EndOfTrack(track)
        assertEquals(step(armed), reduce(armed, SleepEvent.ItemEnded(other)))
        assertEquals(
            step(SleepTimer.Off, Pause, PauseAtEndOfItem(false), Volume(1f, instant)),
            reduce(SleepTimer.Fading(armed), SleepEvent.ItemEnded(track)),
        )
        assertEquals(step(counting(9)), reduce(counting(9), SleepEvent.ItemEnded(track)))
    }

    @Test
    fun `a manual skip retargets end of track and undoes a fade`() {
        val armed = SleepTimer.EndOfTrack(track)
        assertEquals(step(SleepTimer.EndOfTrack(other)), reduce(armed, SleepEvent.Skipped(other)))
        assertEquals(
            step(SleepTimer.EndOfTrack(other), Volume(1f, RESTORE)),
            reduce(SleepTimer.Fading(armed), SleepEvent.Skipped(other)),
        )
        assertEquals(step(counting(9)), reduce(counting(9), SleepEvent.Skipped(other)))
    }

    @Test
    fun `extending end of track becomes a countdown from the track's end`() {
        val armed = SleepTimer.EndOfTrack(track)
        assertEquals(
            step(counting(1_000 + 50_000 + 600_000), PauseAtEndOfItem(false)),
            reduce(armed, SleepEvent.Extend(10.minutes, at(1_000, playing(track, 150_000)))),
        )
        assertEquals(
            step(counting(1_000 + 600_000), PauseAtEndOfItem(false)),
            reduce(armed, SleepEvent.Extend(10.minutes, at(1_000, playing(track, 0, durationMs = 0)))),
        )
        assertEquals(
            step(counting(1_000 + 3_000 + 60_000), PauseAtEndOfItem(false), Volume(1f, RESTORE)),
            reduce(SleepTimer.Fading(armed), SleepEvent.Extend(1.minutes, at(1_000, playing(track, 197_000)))),
        )
    }

    @Test
    fun `seeking back out of an end of track fade restores gain, jitter does not`() {
        val fading = SleepTimer.Fading(SleepTimer.EndOfTrack(track))
        assertEquals(step(fading), reduce(fading, SleepEvent.Tick(at(0, playing(track, 191_000)))))
        assertEquals(
            step(SleepTimer.EndOfTrack(track), Volume(1f, RESTORE)),
            reduce(fading, SleepEvent.Tick(at(0, playing(track, 120_000)))),
        )
    }

    @Test
    fun `switching between countdown and end of track toggles pause at end`() {
        val eot = reduce(counting(9), SleepEvent.Set(SleepRequest.EndOfTrack, at(0, playing(track, 0))))
        assertEquals(step(SleepTimer.EndOfTrack(track), PauseAtEndOfItem(true)), eot)
        assertEquals(
            step(counting(60_000), PauseAtEndOfItem(false)),
            reduce(eot.state, SleepEvent.Set(SleepRequest.After(1.minutes), at(0))),
        )
    }

    @Test
    fun `repeating the same request emits nothing`() {
        val request = SleepEvent.Set(SleepRequest.EndOfTrack, at(0, playing(track, 0)))
        val first = reduce(SleepTimer.Off, request)
        assertEquals(step(first.state), reduce(first.state, request))
    }

    @Test
    fun `every way to Off ends at full gain with pause at end disarmed`() {
        val states = listOf(
            counting(100_000),
            SleepTimer.Fading(counting(100_000)),
            SleepTimer.EndOfTrack(track),
            SleepTimer.Fading(SleepTimer.EndOfTrack(track)),
        )
        val events = listOf(
            SleepEvent.Set(null, at(0)),
            SleepEvent.Tick(at(1_000_000)),
            SleepEvent.ItemEnded(track),
        )
        for (state in states) for (event in events) {
            val result = reduce(state, event)
            if (result.state != SleepTimer.Off) continue
            assertEquals("$state + $event", Volume(1f, if (state is SleepTimer.Fading && event is SleepEvent.Set) RESTORE else instant), result.effects.last())
            val armedEndOfTrack = state is SleepTimer.EndOfTrack || (state is SleepTimer.Fading && state.toward is SleepTimer.EndOfTrack)
            assertEquals("$state + $event", armedEndOfTrack, PauseAtEndOfItem(false) in result.effects)
        }
    }

    @Test
    fun `restore keeps a future deadline from this boot only`() {
        assertEquals(counting(50_000), SleepTimerReducer.restore(deadline(50_000), at(10_000)))
        assertEquals(SleepTimer.Off, SleepTimerReducer.restore(Deadline(Elapsed(50_000), BootId(6)), at(10_000)))
        assertEquals(SleepTimer.Off, SleepTimerReducer.restore(deadline(5_000), at(10_000)))
        assertEquals(SleepTimer.Off, SleepTimerReducer.restore(null, at(10_000)))
    }

    @Test
    fun `only countdowns are persisted`() {
        assertEquals(deadline(5), counting(5).persisted)
        assertEquals(deadline(5), SleepTimer.Fading(counting(5)).persisted)
        assertNull(SleepTimer.EndOfTrack(track).persisted)
        assertNull(SleepTimer.Off.persisted)
    }

    @Test
    fun `view derives the countdown from the deadline`() {
        val view = counting(90_000).view as SleepView.Until
        assertEquals(30.seconds, view.remaining(Elapsed(60_000)))
        assertEquals(Duration.ZERO, view.remaining(Elapsed(99_000)))
        assertEquals(SleepView.Until(Elapsed(90_000), fading = true), SleepTimer.Fading(counting(90_000)).view)
        assertEquals(SleepView.EndOfTrack, SleepTimer.Fading(SleepTimer.EndOfTrack(track)).view)
        assertEquals(SleepView.Off, SleepTimer.Off.view)
    }

    @Test
    fun `non-positive durations are rejected at construction`() {
        assertThrows(IllegalArgumentException::class.java) { SleepRequest.After(Duration.ZERO) }
        assertThrows(IllegalArgumentException::class.java) { SleepRequest.After((-1).milliseconds) }
    }
}
