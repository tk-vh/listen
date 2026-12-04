package com.listen.playback

import com.listen.domain.QueueEntryId
import com.listen.domain.SpectrumFrame
import com.listen.domain.StreamClock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray

internal class SpectrumRing : SpectrumSource {
    val activeCount = AtomicInteger()
    private val clock = StreamClock()
    private val slots = Array(128) { SpectrumFrame() }
    private val versions = AtomicLongArray(slots.size)
    @Volatile private var newest = 0L

    override fun activate(): AutoCloseable {
        val closed = AtomicBoolean(false)
        activeCount.incrementAndGet()
        return AutoCloseable { if (closed.compareAndSet(false, true)) activeCount.decrementAndGet() }
    }

    fun flush(entry: QueueEntryId, positionUs: Long): Int = synchronized(clock) {
        clock.onFlush(entry, positionUs)
    }

    fun expectNext(entry: QueueEntryId, durationUs: Long, next: QueueEntryId) = synchronized(clock) {
        clock.expectNext(entry, durationUs, next)
    }

    fun onAutoTransition(from: QueueEntryId, durationUs: Long, to: QueueEntryId) = synchronized(clock) {
        clock.onAutoTransition(from, durationUs, to)
    }

    // One PCM writer. Odd means copying, even identifies one complete publication.
    fun publish(frame: SpectrumFrame) {
        val sequence = newest + 1
        val index = sequence.toInt() and (slots.size - 1)
        versions.getAndSet(index, 2 * sequence - 1)
        slots[index].copyFrom(frame)
        versions.set(index, 2 * sequence)
        newest = sequence
    }

    override fun read(entry: QueueEntryId, itemPositionUs: Long, out: SpectrumFrame): Boolean = synchronized(clock) {
        val floor = clock.streamTimeFor(entry, 0)
        if (floor == StreamClock.UNKNOWN) return false
        val last = newest
        for (sequence in last downTo maxOf(1L, last - slots.size + 1)) {
            val index = sequence.toInt() and (slots.size - 1)
            val version = sequence * 2
            val slot = slots[index]
            if (versions.get(index) != version || slot.streamTimeUs < floor || !clock.isAudible(slot, entry, itemPositionUs)) continue
            out.copyFrom(slot)
            // The read-modify-write fences the copy before the final version check on API 26+.
            if (versions.compareAndSet(index, version, version)) return true
        }
        false
    }
}
