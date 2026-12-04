package com.listen.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One analysis frame. Mutable on purpose: frames are preallocated and reused, so the audio thread
 * never allocates. [entryId], [flushGeneration] and [streamTimeUs] say which audible moment the
 * frame describes, so pre-buffered PCM can never drive the wrong track's visuals.
 */
class SpectrumFrame(val bandCount: Int = SpectrumAnalyzer.BANDS) {
    /** Log-spaced 40 Hz to 16 kHz, 0..1 after gain control. */
    val bands = FloatArray(bandCount)

    /** Loudness, 0..1 relative to the recent peak. */
    var rms = 0f

    /** Spectral flux above its recent average, 0..1; peaks on beats. */
    var onset = 0f
    var entryId: QueueEntryId = QueueEntryId.None
    var flushGeneration = 0

    /** PCM clock since the last flush, at the end of the analyzed window. */
    var streamTimeUs = 0L

    fun copyFrom(other: SpectrumFrame) {
        require(other.bandCount == bandCount) { "band count mismatch" }
        other.bands.copyInto(bands)
        rms = other.rms
        onset = other.onset
        entryId = other.entryId
        flushGeneration = other.flushGeneration
        streamTimeUs = other.streamTimeUs
    }
}

/**
 * Hann window, radix-2 FFT, log-spaced band energies, RMS and onset flux, each normalized by a slow
 * automatic gain control so quiet and loud masters both fill the visuals.
 * Allocation-free after construction; one instance per audio thread.
 */
class SpectrumAnalyzer(
    sampleRate: Int,
    val fftSize: Int = 1024,
    /** Samples between successive [analyze] calls; sets the gain-control time constants. */
    hopSize: Int = fftSize / 2,
    val bandCount: Int = BANDS,
) {
    init {
        require(sampleRate > 0) { "sample rate must be positive" }
        require(fftSize >= 64 && fftSize and (fftSize - 1) == 0) { "fft size must be a power of two >= 64" }
        require(hopSize in 1..fftSize) { "hop size must be in 1..fftSize" }
        require(bandCount in 1..fftSize / 4) { "band count must be in 1..fftSize/4" }
    }

    private val window = FloatArray(fftSize) { (0.5 - 0.5 * cos(2 * PI * it / fftSize)).toFloat() }
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private val bitReversed = IntArray(fftSize).also { table ->
        val bits = Integer.numberOfTrailingZeros(fftSize)
        for (i in table.indices) table[i] = Integer.reverse(i) ushr (32 - bits)
    }
    private val cosTable = FloatArray(fftSize / 2) { cos(2 * PI * it / fftSize).toFloat() }
    private val sinTable = FloatArray(fftSize / 2) { sin(2 * PI * it / fftSize).toFloat() }

    private val bandStart = IntArray(bandCount)
    private val bandEnd = IntArray(bandCount)

    init {
        val binHz = sampleRate.toDouble() / fftSize
        val low = LOW_HZ
        val high = minOf(HIGH_HZ, sampleRate * 0.45)
        val lastBin = fftSize / 2
        fun binOf(hz: Double) = floor(hz / binHz + 0.5).toInt().coerceIn(1, lastBin)
        for (b in 0 until bandCount) {
            val start = binOf(low * (high / low).pow(b.toDouble() / bandCount))
            val end = binOf(low * (high / low).pow((b + 1).toDouble() / bandCount))
            // Low bands are narrower than one bin; they share it rather than go dark.
            bandStart[b] = start.coerceAtMost(lastBin - 1)
            bandEnd[b] = maxOf(end, bandStart[b] + 1)
        }
    }

    private val previousLevels = FloatArray(bandCount)
    private val hopSeconds = hopSize.toFloat() / sampleRate
    private val ceilingReleaseDb = CEILING_RELEASE_DB_PER_SECOND * hopSeconds
    private val rmsPeakDecay = exp(-hopSeconds / RMS_RELEASE_SECONDS)
    private val fluxAverageRate = 1f - exp(-hopSeconds / FLUX_AVERAGE_SECONDS)
    private var ceilingDb = MIN_CEILING_DB
    private var rmsPeak = MIN_RMS_PEAK
    private var fluxAverage = 0f

    /**
     * Analyzes [fftSize] mono samples in -1..1 starting at [start], wrapping around [samples], so a
     * ring buffer can be passed without copying. Writes bands, rms and onset; leaves stream fields alone.
     */
    fun analyze(samples: FloatArray, start: Int, out: SpectrumFrame) {
        require(samples.size >= fftSize) { "need at least fftSize samples" }
        require(out.bandCount == bandCount) { "band count mismatch" }
        val n = fftSize
        var sumSquares = 0f
        for (i in 0 until n) {
            val s = samples[(start + i) % samples.size]
            sumSquares += s * s
            val j = bitReversed[i]
            re[j] = s * window[i]
            im[j] = 0f
        }
        fft()

        // A full-scale sine at a bin centre peaks at N/4 through a Hann window, so 4/N maps it to ~1.
        val scale = 4f / n
        var loudestDb = Float.NEGATIVE_INFINITY
        val levels = out.bands
        for (b in 0 until bandCount) {
            var power = 0f
            for (k in bandStart[b] until bandEnd[b]) {
                val r = re[k] * scale
                val m = im[k] * scale
                power += r * r + m * m
            }
            val db = 10f * log10(power + 1e-12f)
            levels[b] = db
            if (db > loudestDb) loudestDb = db
        }
        ceilingDb = maxOf(loudestDb, ceilingDb - ceilingReleaseDb, MIN_CEILING_DB)

        val floorDb = ceilingDb - RANGE_DB
        var flux = 0f
        for (b in 0 until bandCount) {
            val level = ((levels[b] - floorDb) / RANGE_DB).coerceIn(0f, 1f)
            val rise = level - previousLevels[b]
            if (rise > 0f) flux += rise
            previousLevels[b] = level
            levels[b] = level
        }
        flux /= bandCount
        out.onset = ((flux - fluxAverage * ONSET_THRESHOLD) * ONSET_GAIN).coerceIn(0f, 1f)
        fluxAverage += (flux - fluxAverage) * fluxAverageRate

        val rms = sqrt(sumSquares / n)
        rmsPeak = maxOf(rms, rmsPeak * rmsPeakDecay, MIN_RMS_PEAK)
        out.rms = (rms / rmsPeak).coerceIn(0f, 1f)
    }

    /** In-place iterative Cooley-Tukey over bit-reversed input. */
    private fun fft() {
        val n = fftSize
        var size = 2
        while (size <= n) {
            val half = size / 2
            val stride = n / size
            var blockStart = 0
            while (blockStart < n) {
                for (k in 0 until half) {
                    val c = cosTable[k * stride]
                    val s = sinTable[k * stride]
                    val a = blockStart + k
                    val b = a + half
                    // (c - i s) * (re + i im), the forward twiddle e^(-2 pi i k / size).
                    val tr = c * re[b] + s * im[b]
                    val ti = c * im[b] - s * re[b]
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
                blockStart += size
            }
            size *= 2
        }
    }

    companion object {
        const val BANDS = 32
        const val LOW_HZ = 40.0
        const val HIGH_HZ = 16_000.0
        private const val RANGE_DB = 40f
        private const val MIN_CEILING_DB = -40f
        private const val CEILING_RELEASE_DB_PER_SECOND = 3f
        private const val MIN_RMS_PEAK = 0.01f
        private const val RMS_RELEASE_SECONDS = 4f
        private const val FLUX_AVERAGE_SECONDS = 0.5f
        private const val ONSET_THRESHOLD = 1.5f
        private const val ONSET_GAIN = 8f
    }
}

/** Per-band attack and release envelopes, so visuals breathe instead of flicker. Allocation-free. */
class SpectrumSmoother(private val attackMs: Float = 25f, private val releaseMs: Float = 220f) {
    /**
     * Moves [out] toward [target] over [dtMs]. A null target is silence, so visuals settle to rest
     * while paused or when no audible frame exists.
     */
    fun step(target: SpectrumFrame?, dtMs: Float, out: SpectrumFrame) {
        val attack = 1f - exp(-dtMs / attackMs)
        val release = 1f - exp(-dtMs / releaseMs)
        val goals = target?.bands
        for (b in out.bands.indices) {
            out.bands[b] = approach(out.bands[b], if (goals == null) 0f else goals[b], attack, release)
        }
        out.rms = approach(out.rms, if (target == null) 0f else target.rms, attack, release)
        out.onset = approach(out.onset, if (target == null) 0f else target.onset, attack, release)
        if (target != null) {
            out.entryId = target.entryId
            out.flushGeneration = target.flushGeneration
            out.streamTimeUs = target.streamTimeUs
        }
    }

    private fun approach(current: Float, goal: Float, attack: Float, release: Float): Float =
        current + (goal - current) * if (goal > current) attack else release
}

/**
 * Maps the playhead (entry, item position) to the tap's stream time. Stream time is the PCM clock
 * the tap counts from zero at each flush; it keeps running across gapless transitions, so the head
 * entry and the predicted next entry are consecutive segments of it.
 * Not thread-safe: :playback guards it with one lock shared by the audio and main threads.
 */
class StreamClock {
    var generation = 0
        private set

    private var head = QueueEntryId.None
    private var headBase = 0L
    private var next = QueueEntryId.None
    private var nextBase = 0L

    /** Buffered PCM was discarded; input resumes with [entry] at [itemPositionUs]. Returns the new generation. */
    fun onFlush(entry: QueueEntryId, itemPositionUs: Long): Int {
        generation++
        head = entry
        headBase = -itemPositionUs
        next = QueueEntryId.None
        return generation
    }

    /**
     * [next] will follow [after] gaplessly. Announce it as soon as it is known so pre-buffered PCM is
     * labeled correctly; announcing again replaces the prediction. Ignored unless [after] is the head,
     * so a call that races a flush cannot corrupt the new generation.
     */
    fun expectNext(after: QueueEntryId, afterDurationUs: Long, next: QueueEntryId) {
        if (after != head || head == QueueEntryId.None) return
        this.next = next
        nextBase = headBase + afterDurationUs
    }

    /** The playhead crossed from [from] into [to] without a flush (gapless or repeat-one). */
    fun onAutoTransition(from: QueueEntryId, fromDurationUs: Long, to: QueueEntryId) {
        if (from != head || head == QueueEntryId.None) return
        if (next != to) expectNext(from, fromDurationUs, to)
        head = next
        headBase = nextBase
        next = QueueEntryId.None
    }

    /** Stream time at which [entry] is at [itemPositionUs], or [UNKNOWN]. */
    fun streamTimeFor(entry: QueueEntryId, itemPositionUs: Long): Long = when {
        entry == QueueEntryId.None -> UNKNOWN
        entry == head -> headBase + itemPositionUs
        entry == next -> nextBase + itemPositionUs
        else -> UNKNOWN
    }

    /** Entry whose PCM sits at [streamTimeUs], for labeling frames on the audio thread. */
    fun entryAt(streamTimeUs: Long): QueueEntryId = when {
        next != QueueEntryId.None && streamTimeUs >= nextBase -> next
        else -> head
    }

    /** The reader's test: current generation, the playhead's entry, and not ahead of the playhead. */
    fun isAudible(frame: SpectrumFrame, entry: QueueEntryId, itemPositionUs: Long): Boolean {
        if (frame.flushGeneration != generation || frame.entryId != entry) return false
        val now = streamTimeFor(entry, itemPositionUs)
        return now != UNKNOWN && frame.streamTimeUs <= now
    }

    companion object {
        const val UNKNOWN = Long.MIN_VALUE
    }
}
