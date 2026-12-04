package com.listen.playback

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import com.listen.domain.QueueEntryId
import java.nio.ByteBuffer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class ListenRenderers(context: Context, private val ring: SpectrumRing) : DefaultRenderersFactory(context) {
    private val tap = SpectrumTap(ring)

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enablePlaybackParams: Boolean): AudioSink {
        val pcm = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setAudioProcessors(arrayOf(tap))
            .build()
        return object : ForwardingAudioSink(pcm) {
            // Encoded passthrough (including HDMI) and offload both bypass PCM processors.
            override fun getFormatOffloadSupport(format: Format) = AudioOffloadSupport.DEFAULT_UNSUPPORTED
            override fun supportsFormat(format: Format) = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED
            override fun getFormatSupport(format: Format) = if (format.sampleMimeType == MimeTypes.AUDIO_RAW) {
                super.getFormatSupport(format)
            } else AudioSink.SINK_FORMAT_UNSUPPORTED

            override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                tap.bufferAt(presentationTimeUs)
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }
        }
    }

    override fun buildAudioRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: Handler,
        eventListener: AudioRendererEventListener, out: ArrayList<Renderer>,
    ) {
        out += object : MediaCodecAudioRenderer(
            context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink,
        ) {
            private val period = Timeline.Period()
            private val window = Timeline.Window()
            private val pending = HashMap<Long, QueueEntryId>()
            private var inputEntry = QueueEntryId.None
            private var inputOffset = 0L

            override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaPeriodId) {
                val index = timeline.getIndexOfPeriod(mediaPeriodId.periodUid)
                val entry = if (index < 0) QueueEntryId.None else {
                    val windowIndex = timeline.getPeriod(index, period).windowIndex
                    MediaIdCodec.decode(timeline.getWindow(windowIndex, window).mediaItem.mediaId)?.id ?: QueueEntryId.None
                }
                ring.expectNext(inputEntry, offsetUs - inputOffset, entry)
                pending[offsetUs] = entry
                inputEntry = entry
                inputOffset = offsetUs
                super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            }

            override fun onOutputStreamOffsetUsChanged(outputStreamOffsetUs: Long) {
                super.onOutputStreamOffsetUsChanged(outputStreamOffsetUs)
                // Input can be a song ahead of output while the codec drains the previous song.
                tap.changeOutput(pending.remove(outputStreamOffsetUs) ?: QueueEntryId.None)
            }

            override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
                super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
                pending.clear()
                tap.resetPosition(inputEntry, positionUs, inputOffset)
            }

            override fun onDisabled() {
                super.onDisabled()
                inputEntry = QueueEntryId.None
                pending.clear()
            }
        }
    }
}
