package com.listen.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import com.listen.domain.QueueEntryId
import com.listen.domain.SpectrumAnalyzer
import com.listen.domain.SpectrumFrame
import java.nio.ByteBuffer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SpectrumTap(private val ring: SpectrumRing) : BaseAudioProcessor() {
    private val samples = FloatArray(1024)
    private val frame = SpectrumFrame()
    private lateinit var analyzer: SpectrumAnalyzer
    private var sampleRate = 0
    private var writeAt = 0
    private var untilAnalysis = samples.size
    private var samplesSinceAnchor = 0L
    private var anchorUs = 0L
    private var rendererOriginUs = 0L
    private var bufferTimeUs = 0L
    private var needsAnchor = true

    fun resetPosition(entry: QueueEntryId, rendererPositionUs: Long, offsetUs: Long) {
        rendererOriginUs = rendererPositionUs
        frame.flushGeneration = ring.flush(entry, rendererPositionUs - offsetUs)
        changeOutput(entry)
    }

    fun changeOutput(entry: QueueEntryId) {
        frame.entryId = entry
        needsAnchor = true
        untilAnalysis = samples.size
    }

    fun bufferAt(rendererTimeUs: Long) {
        bufferTimeUs = rendererTimeUs - rendererOriginUs
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat = when (inputAudioFormat.encoding) {
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
        else -> AudioFormat.NOT_SET
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        val rate = inputAudioFormat.sampleRate
        if (rate > 0 && rate != sampleRate) {
            sampleRate = rate
            analyzer = SpectrumAnalyzer(rate)
        }
        replaceOutputBuffer(COPY_BYTES).limit(0)
        untilAnalysis = samples.size
        needsAnchor = true
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val stride = inputAudioFormat.bytesPerFrame
        val byteCount = minOf(inputBuffer.remaining(), COPY_BYTES / stride * stride)
        val count = byteCount / stride
        val start = inputBuffer.position()
        if (needsAnchor) {
            anchorUs = bufferTimeUs
            samplesSinceAnchor = 0
            needsAnchor = false
        }
        if (ring.activeCount.get() > 0 && frame.entryId != QueueEntryId.None) {
            val channels = inputAudioFormat.channelCount
            val floating = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            var offset = start
            for (i in 0 until count) {
                var sum = 0f
                for (channel in 0 until channels) {
                    if (floating) {
                        sum += inputBuffer.getFloat(offset)
                        offset += 4
                    } else {
                        sum += inputBuffer.getShort(offset) / 32768f
                        offset += 2
                    }
                }
                samples[writeAt] = sum / channels
                writeAt = (writeAt + 1) and (samples.size - 1)
                if (--untilAnalysis == 0) {
                    analyzer.analyze(samples, writeAt, frame)
                    frame.streamTimeUs = anchorUs + (samplesSinceAnchor + i + 1) * 1_000_000L / sampleRate
                    ring.publish(frame)
                    untilAnalysis = samples.size / 2
                }
            }
        } else {
            untilAnalysis = samples.size
        }
        samplesSinceAnchor += count
        val oldLimit = inputBuffer.limit()
        inputBuffer.limit(start + byteCount)
        replaceOutputBuffer(byteCount).put(inputBuffer).flip()
        inputBuffer.limit(oldLimit)
    }

    private companion object {
        const val COPY_BYTES = 64 * 1024
    }
}
