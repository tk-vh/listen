package com.listen.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin

class SpectrumAnalyzerTest {
    private val rate = 44_100
    private val fftSize = 1024
    private val hop = 512

    private fun tones(vararg hz: Double, amplitude: Float = 0.5f, offset: Int = 0) = FloatArray(fftSize) { i ->
        hz.sumOf { amplitude * sin(2 * PI * it * (i + offset) / rate) }.toFloat()
    }

    /** The documented layout: 32 bands log-spaced from 40 Hz to 16 kHz. */
    private fun bandOf(hz: Double) = floor(32 * ln(hz / 40.0) / ln(16_000.0 / 40.0)).toInt()

    private fun analyze(samples: FloatArray, analyzer: SpectrumAnalyzer = SpectrumAnalyzer(rate)) =
        SpectrumFrame().also { analyzer.analyze(samples, 0, it) }

    private fun FloatArray.argmax() = indices.maxBy { this[it] }

    @Test
    fun `a pure tone lights its own log band and leaves distant bands dark`() {
        for (hz in listOf(250.0, 1_000.0, 4_000.0, 10_000.0)) {
            val frame = analyze(tones(hz))
            val expected = bandOf(hz)
            assertTrue("$hz Hz peaked in band ${frame.bands.argmax()}, expected ~$expected", abs(frame.bands.argmax() - expected) <= 1)
            assertTrue("$hz Hz peak level ${frame.bands.max()}", frame.bands.max() > 0.95f)
            for (b in frame.bands.indices) {
                if (abs(b - expected) > 3) assertTrue("$hz Hz leaked into band $b: ${frame.bands[b]}", frame.bands[b] < 0.2f)
            }
        }
    }

    @Test
    fun `higher tones land in higher bands`() {
        val peaks = listOf(100.0, 400.0, 1_600.0, 6_400.0).map { analyze(tones(it)).bands.argmax() }
        assertEquals(peaks.sorted(), peaks)
        assertEquals(peaks.distinct(), peaks)
    }

    @Test
    fun `quiet and loud masters both fill the visuals`() {
        val quiet = analyze(tones(1_000.0, amplitude = 0.05f))
        val loud = analyze(tones(1_000.0, amplitude = 0.8f))
        assertTrue(quiet.bands.max() > 0.95f)
        assertTrue(loud.bands.max() > 0.95f)
    }

    @Test
    fun `near silence is not amplified to full scale`() {
        val frame = analyze(tones(1_000.0, amplitude = 0.0005f))
        assertTrue("near-silence level ${frame.bands.max()}", frame.bands.max() < 0.5f)
    }

    @Test
    fun `digital silence produces a dark frame`() {
        val frame = analyze(FloatArray(fftSize))
        assertTrue(frame.bands.all { it == 0f })
        assertEquals(0f, frame.rms)
        assertEquals(0f, frame.onset)
    }

    @Test
    fun `onset spikes when sound starts and settles on a steady sound`() {
        val analyzer = SpectrumAnalyzer(rate, fftSize, hop)
        val frame = SpectrumFrame()
        repeat(20) { analyzer.analyze(FloatArray(fftSize), 0, frame) }
        analyzer.analyze(tones(200.0, 1_000.0, 5_000.0, amplitude = 0.3f), 0, frame)
        assertTrue("attack onset ${frame.onset}", frame.onset > 0.5f)
        for (i in 1..40) analyzer.analyze(tones(200.0, 1_000.0, 5_000.0, amplitude = 0.3f, offset = i * hop), 0, frame)
        assertTrue("steady onset ${frame.onset}", frame.onset < 0.1f)
    }

    @Test
    fun `rms is relative to the recent peak`() {
        val analyzer = SpectrumAnalyzer(rate, fftSize, hop)
        val frame = SpectrumFrame()
        repeat(10) { analyzer.analyze(tones(440.0, amplitude = 0.8f, offset = it * hop), 0, frame) }
        assertTrue("loud rms ${frame.rms}", frame.rms > 0.95f)
        analyzer.analyze(tones(440.0, amplitude = 0.2f, offset = 10 * hop), 0, frame)
        assertTrue("quieter rms ${frame.rms}", frame.rms in 0.2f..0.35f)
    }

    @Test
    fun `a wrapped ring buffer analyzes the same as a linear copy`() {
        val linear = tones(700.0, 3_000.0)
        val ring = FloatArray(1_500)
        val start = 1_000
        for (i in linear.indices) ring[(start + i) % ring.size] = linear[i]
        val fromRing = SpectrumFrame().also { SpectrumAnalyzer(rate).analyze(ring, start, it) }
        val fromLinear = analyze(linear)
        assertArrayEquals(fromLinear.bands, fromRing.bands, 0f)
        assertEquals(fromLinear.rms, fromRing.rms, 0f)
    }

    @Test
    fun `analysis leaves the frame's stream labels alone`() {
        val frame = SpectrumFrame().apply {
            entryId = QueueEntryId(5)
            flushGeneration = 3
            streamTimeUs = 77
        }
        SpectrumAnalyzer(rate).analyze(tones(1_000.0), 0, frame)
        assertEquals(QueueEntryId(5), frame.entryId)
        assertEquals(3, frame.flushGeneration)
        assertEquals(77, frame.streamTimeUs)
    }

    @Test
    fun `analyze does not allocate`() {
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val analyzer = SpectrumAnalyzer(rate, fftSize, hop)
        val samples = tones(300.0, 2_000.0)
        val frame = SpectrumFrame()
        repeat(5_000) { analyzer.analyze(samples, it, frame) }
        val before = threads.currentThreadAllocatedBytes
        repeat(5_000) { analyzer.analyze(samples, it, frame) }
        val allocated = threads.currentThreadAllocatedBytes - before
        assertTrue("allocated $allocated bytes over 5000 analyses", allocated < 4_096)
    }

    @Test
    fun `invalid configurations are rejected`() {
        assertTrue(runCatching { SpectrumAnalyzer(rate, fftSize = 1000) }.isFailure)
        assertTrue(runCatching { SpectrumAnalyzer(0) }.isFailure)
        assertTrue(runCatching { SpectrumAnalyzer(rate).analyze(FloatArray(10), 0, SpectrumFrame()) }.isFailure)
        assertTrue(runCatching { SpectrumAnalyzer(rate).analyze(FloatArray(fftSize), 0, SpectrumFrame(bandCount = 16)) }.isFailure)
    }
}

class SpectrumSmootherTest {
    private fun frame(level: Float) = SpectrumFrame().apply {
        bands.fill(level)
        rms = level
        onset = level
    }

    @Test
    fun `rises quickly and falls slowly`() {
        val smoother = SpectrumSmoother()
        val out = frame(0f)
        smoother.step(frame(1f), 16f, out)
        assertTrue("attack ${out.bands[0]}", out.bands[0] > 0.4f)

        val falling = frame(1f)
        smoother.step(frame(0f), 16f, falling)
        assertTrue("release ${falling.bands[0]}", falling.bands[0] > 0.9f)
        assertTrue(falling.rms > 0.9f)
    }

    @Test
    fun `no target settles to rest`() {
        val smoother = SpectrumSmoother()
        val out = frame(1f)
        repeat(120) { smoother.step(null, 16f, out) }
        assertTrue(out.bands.all { it < 0.01f })
        assertTrue(out.rms < 0.01f && out.onset < 0.01f)
    }

    @Test
    fun `carries the target's stream labels`() {
        val target = frame(0.5f).apply {
            entryId = QueueEntryId(9)
            flushGeneration = 2
            streamTimeUs = 1_234
        }
        val out = frame(0f)
        SpectrumSmoother().step(target, 16f, out)
        assertEquals(QueueEntryId(9), out.entryId)
        assertEquals(2, out.flushGeneration)
        assertEquals(1_234, out.streamTimeUs)
    }

    @Test
    fun `copyFrom duplicates every field`() {
        val source = frame(0.3f).apply {
            entryId = QueueEntryId(4)
            flushGeneration = 8
            streamTimeUs = 99
        }
        val copy = SpectrumFrame().apply { copyFrom(source) }
        assertArrayEquals(source.bands, copy.bands, 0f)
        assertEquals(source.rms, copy.rms, 0f)
        assertEquals(source.onset, copy.onset, 0f)
        assertEquals(source.entryId, copy.entryId)
        assertEquals(source.flushGeneration, copy.flushGeneration)
        assertEquals(source.streamTimeUs, copy.streamTimeUs)
        assertFalse(source.bands === copy.bands)
    }
}

class StreamClockTest {
    private val a = QueueEntryId(1)
    private val b = QueueEntryId(2)
    private val c = QueueEntryId(3)

    private fun SpectrumFrame.labeled(clock: StreamClock, streamTimeUs: Long) = apply {
        this.streamTimeUs = streamTimeUs
        entryId = clock.entryAt(streamTimeUs)
        flushGeneration = clock.generation
    }

    @Test
    fun `knows nothing before the first flush`() {
        val clock = StreamClock()
        assertEquals(QueueEntryId.None, clock.entryAt(0))
        assertEquals(StreamClock.UNKNOWN, clock.streamTimeFor(a, 0))
        assertFalse(clock.isAudible(SpectrumFrame().labeled(clock, 0), a, 0))
    }

    @Test
    fun `a flush anchors stream zero at the resumed item position`() {
        val clock = StreamClock()
        assertEquals(1, clock.onFlush(a, itemPositionUs = 30_000_000))
        assertEquals(0, clock.streamTimeFor(a, 30_000_000))
        assertEquals(1_000_000, clock.streamTimeFor(a, 31_000_000))
        assertEquals(StreamClock.UNKNOWN, clock.streamTimeFor(b, 0))
        assertEquals(a, clock.entryAt(500_000))
    }

    @Test
    fun `pre-buffered PCM ahead of the playhead is never audible`() {
        val clock = StreamClock()
        clock.onFlush(a, 30_000_000)
        assertTrue(clock.isAudible(SpectrumFrame().labeled(clock, 500_000), a, 31_000_000))
        assertFalse(clock.isAudible(SpectrumFrame().labeled(clock, 2_000_000), a, 31_000_000))
    }

    @Test
    fun `frames from before a seek or from another entry are rejected`() {
        val clock = StreamClock()
        clock.onFlush(a, 0)
        val stale = SpectrumFrame().labeled(clock, 100)
        clock.onFlush(a, 0)
        assertFalse(clock.isAudible(stale, a, 1_000))
        assertFalse(clock.isAudible(SpectrumFrame().labeled(clock, 100).apply { entryId = b }, a, 1_000))
    }

    @Test
    fun `a predicted next entry labels its gapless PCM before the playhead gets there`() {
        val clock = StreamClock()
        clock.onFlush(a, 30_000_000)
        clock.expectNext(a, afterDurationUs = 60_000_000, next = b)
        val nextTrackPcm = SpectrumFrame().labeled(clock, 30_200_000)
        assertEquals(b, nextTrackPcm.entryId)
        assertFalse(clock.isAudible(nextTrackPcm, a, 59_900_000))

        clock.onAutoTransition(a, 60_000_000, b)
        assertEquals(30_500_000, clock.streamTimeFor(b, 500_000))
        assertEquals(StreamClock.UNKNOWN, clock.streamTimeFor(a, 0))
        assertTrue(clock.isAudible(nextTrackPcm, b, 500_000))
    }

    @Test
    fun `an unpredicted gapless transition still maps the new entry`() {
        val clock = StreamClock()
        clock.onFlush(a, 0)
        clock.onAutoTransition(a, 10_000_000, b)
        assertEquals(11_000_000, clock.streamTimeFor(b, 1_000_000))
    }

    @Test
    fun `a new prediction replaces the old one`() {
        val clock = StreamClock()
        clock.onFlush(a, 0)
        clock.expectNext(a, 10_000_000, b)
        clock.expectNext(a, 10_000_000, c)
        assertEquals(c, clock.entryAt(11_000_000))
        assertEquals(a, clock.entryAt(9_000_000))
    }

    @Test
    fun `repeat one maps the playhead to the current pass until the repeat happens`() {
        val clock = StreamClock()
        clock.onFlush(a, 0)
        clock.expectNext(a, 10_000_000, a)
        assertEquals(5_000_000, clock.streamTimeFor(a, 5_000_000))
        assertEquals(a, clock.entryAt(12_000_000))
        clock.onAutoTransition(a, 10_000_000, a)
        assertEquals(12_000_000, clock.streamTimeFor(a, 2_000_000))
    }

    @Test
    fun `announcements that race a flush to another entry are ignored`() {
        val clock = StreamClock()
        clock.onFlush(a, 0)
        clock.onFlush(c, 0)
        clock.expectNext(a, 10_000_000, b)
        clock.onAutoTransition(a, 10_000_000, b)
        assertEquals(c, clock.entryAt(100_000_000))
        assertEquals(0, clock.streamTimeFor(c, 0))
        assertEquals(2, clock.generation)
    }
}
