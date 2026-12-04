package com.listen.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import com.listen.domain.QueueEntryId
import com.listen.domain.SpectrumFrame
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SpectrumTapTest {
    @Test fun passesPcm16AndFloatUnchangedAcrossPartialBuffersAndAnalyzesOnlyWhileActive() {
        for (encoding in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
            val ring = SpectrumRing()
            val tap = SpectrumTap(ring)
            val format = AudioFormat(48_000, 2, encoding)
            assertEquals(format, tap.configure(format))
            tap.flush(StreamMetadata.DEFAULT)
            val entry = QueueEntryId(7)
            val start = 2_000_000L
            tap.resetPosition(entry, start, 0)
            val out = SpectrumFrame()
            val size = 24_000 * format.bytesPerFrame
            val samples = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            for (i in 0 until 24_000) {
                val value = sin(2 * PI * i / 48).toFloat()
                if (encoding == C.ENCODING_PCM_FLOAT) samples.putFloat(value).putFloat(value / 2)
                else samples.putShort((value * 30_000).toInt().toShort()).putShort((value * 15_000).toInt().toShort())
            }
            samples.flip()
            fun pass(at: Long) {
                samples.rewind()
                tap.bufferAt(at)
                while (samples.hasRemaining()) {
                    val begin = samples.position()
                    tap.queueInput(samples)
                    val output = tap.output
                    assertEquals(samples.position() - begin, output.remaining())
                    assertTrue(output.hasRemaining())
                    for (i in begin until samples.position()) assertEquals(samples.get(i), output.get())
                }
            }
            pass(start)
            assertFalse(ring.read(entry, start + 500_000, out))
            ring.activate().use {
                pass(start + 500_000)
                assertFalse(ring.read(entry, start + 500_000, out))
                assertTrue(ring.read(entry, start + 1_000_000, out))
                assertEquals(entry, out.entryId)
                assertTrue(out.rms > 0.5f)
                assertTrue(out.bands.any { it > 0.5f })
            }
            val lastActiveFrame = out.streamTimeUs
            pass(start + 1_000_000)
            assertTrue(ring.read(entry, start + 1_500_000, out))
            assertEquals(lastActiveFrame, out.streamTimeUs)
        }
    }
}
