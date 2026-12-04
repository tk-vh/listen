package com.listen.app.player

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSheetStateTest {
    /** Steps 60 fps frames and records the fraction every frame sees. */
    private class RecordingClock(private val sheet: PlayerSheetState) : MonotonicFrameClock {
        private var nanos = 0L
        val seen = mutableListOf<Float>()

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            nanos += 16_666_667L
            return onFrame(nanos).also { seen += sheet.fraction }
        }
    }

    private fun settle(from: Float, velocityPx: Float): Pair<PlayerSheetState, List<Float>> {
        val sheet = PlayerSheetState(0f).apply { travelPx = 1900f }
        val clock = RecordingClock(sheet)
        runBlocking(clock) {
            sheet.draggable.dispatchRawDelta(-from * sheet.travelPx)
            sheet.settle(velocityPx)
        }
        return sheet to clock.seen
    }

    @Test
    fun flingOpenNeverPassesFullScreen() {
        val (sheet, seen) = settle(from = 0.3f, velocityPx = -8000f)
        assertTrue("fractions out of range: ${seen.filter { it !in 0f..1f }}", seen.all { it in 0f..1f })
        assertEquals(1f, sheet.fraction)
        assertTrue(sheet.isExpanded)
    }

    @Test
    fun flingClosedNeverPassesMini() {
        val (sheet, seen) = settle(from = 0.7f, velocityPx = 8000f)
        assertTrue("fractions out of range: ${seen.filter { it !in 0f..1f }}", seen.all { it in 0f..1f })
        assertEquals(0f, sheet.fraction)
    }
}
