package com.listen.playback

import com.listen.domain.QueueEntryId
import com.listen.domain.SpectrumFrame
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SpectrumRingTest {
    private val a = QueueEntryId(1)
    private val b = QueueEntryId(2)
    private val ring = SpectrumRing()
    private val out = SpectrumFrame()

    private fun frame(entry: QueueEntryId, generation: Int, time: Long) = SpectrumFrame().apply {
        entryId = entry
        flushGeneration = generation
        streamTimeUs = time
        rms = time.toFloat()
    }

    @Test fun prebufferedNextItemCannotDriveTheCurrentItemsVisuals() {
        val generation = ring.flush(a, 100)
        ring.expectNext(a, 1000, b)
        ring.publish(frame(a, generation, 400))
        ring.publish(frame(a, generation, 850))
        ring.publish(frame(b, generation, 920))
        assertFalse(ring.read(a, 499, out))
        assertTrue(ring.read(a, 500, out))
        assertEquals(400, out.streamTimeUs)
        assertTrue(ring.read(a, 2000, out))
        assertEquals(a, out.entryId)
        assertEquals(850, out.streamTimeUs)
        ring.onAutoTransition(a, 1000, b)
        assertFalse(ring.read(b, 19, out))
        assertTrue(ring.read(b, 20, out))
        assertEquals(b, out.entryId)
        assertEquals(920, out.streamTimeUs)
        assertFalse(ring.read(a, 1000, out))
    }

    @Test fun seekingWithinSameEntryRejectsOldGenerationEvenWhenTimestampMatches() {
        val first = ring.flush(a, 0)
        ring.publish(frame(a, first, 20))
        assertTrue(ring.read(a, 30, out))
        val second = ring.flush(a, 10)
        assertFalse(ring.read(a, 30, out))
        ring.publish(frame(a, second, 20))
        assertTrue(ring.read(a, 30, out))
        assertEquals(second, out.flushGeneration)
    }

    @Test fun repeatedEntryDoesNotReuseLastCyclesFramesAtTheStart() {
        val generation = ring.flush(a, 0)
        ring.expectNext(a, 1000, a)
        ring.publish(frame(a, generation, 990))
        ring.publish(frame(a, generation, 1030))
        assertTrue(ring.read(a, 999, out))
        assertEquals(990, out.streamTimeUs)
        ring.onAutoTransition(a, 1000, a)
        assertFalse(ring.read(a, 29, out))
        assertTrue(ring.read(a, 30, out))
        assertEquals(1030, out.streamTimeUs)
    }

    @Test fun handlesAreIndependentAndCloseIsIdempotent() {
        assertEquals(0, ring.activeCount.get())
        val first = ring.activate()
        val second = ring.activate()
        assertEquals(2, ring.activeCount.get())
        first.close()
        first.close()
        assertEquals(1, ring.activeCount.get())
        second.close()
        assertEquals(0, ring.activeCount.get())
    }

    @Test(timeout = 15_000) fun wraparoundWithConcurrentReadersNeverReturnsATornFrame() {
        val generation = ring.flush(a, 0)
        val input = frame(a, generation, 0)
        ring.publish(input)
        val gate = CountDownLatch(3)
        val pool = Executors.newFixedThreadPool(3)
        try {
            val readers = List(2) {
                pool.submit {
                    val copy = SpectrumFrame()
                    gate.countDown()
                    gate.await()
                    var read = 0
                    for (i in 0 until 40_000) {
                        if (!ring.read(a, Long.MAX_VALUE, copy)) continue
                        assertEquals(a, copy.entryId)
                        assertEquals(generation, copy.flushGeneration)
                        val stamp = copy.streamTimeUs.toFloat()
                        assertEquals(stamp, copy.rms, 0f)
                        assertEquals(-stamp, copy.onset, 0f)
                        for (band in copy.bands) assertEquals(stamp, band, 0f)
                        read++
                    }
                    assertTrue(read > 0)
                }
            }
            val writer = pool.submit {
                gate.countDown()
                gate.await()
                for (i in 1..80_000) {
                    input.streamTimeUs = i.toLong()
                    input.rms = i.toFloat()
                    input.onset = -i.toFloat()
                    input.bands.fill(i.toFloat())
                    ring.publish(input)
                }
            }
            writer.get(10, TimeUnit.SECONDS)
            readers.forEach { it.get(10, TimeUnit.SECONDS) }
            assertFalse(ring.read(a, 80_000L - 128, out))
            assertTrue(ring.read(a, 80_000L - 127, out))
            assertEquals(80_000L - 127, out.streamTimeUs)
        } finally {
            pool.shutdownNow()
        }
    }
}
