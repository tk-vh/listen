package com.listen.playback

import com.listen.domain.MediaEdit
import com.listen.domain.QueueEntry
import com.listen.domain.QueueEntryId
import com.listen.domain.TrackId
import org.junit.Assert.*
import org.junit.Test

class QueueApplierTest {
    private fun entry(id: Int) = QueueEntry(QueueEntryId(id.toLong()), TrackId((id % 3).toLong()))
    private fun entries(vararg ids: Int) = ids.map(::entry)

    private class FakeTimeline : TimelineAdapter {
        val entries = mutableListOf<QueueEntry>()
        var current: QueueEntry? = null
        var positionMs = 0L
        var interrupted = false
        override val size get() = entries.size
        override val currentIndex get() = entries.indexOf(current)

        override fun insert(at: Int, entries: List<QueueEntry>) {
            this.entries.addAll(at, entries)
            if (current == null) current = this.entries.firstOrNull()
        }
        override fun move(from: Int, to: Int) { entries.add(to, entries.removeAt(from)) }
        override fun remove(from: Int, toExclusive: Int) {
            entries.subList(from, toExclusive).clear()
            if (current !in entries) {
                interrupted = true
                positionMs = 0
                current = entries.getOrNull(from) ?: entries.lastOrNull()
            }
        }
        override fun reset(entries: List<QueueEntry>, startIndex: Int, positionMs: Long) {
            if (current != null) interrupted = true
            this.entries.clear()
            this.entries.addAll(entries)
            current = entries.getOrNull(startIndex)
            this.positionMs = positionMs
        }
    }

    @Test fun appliesResetInsertMoveAndHalfOpenRemoveInPlanOrder() {
        val timeline = FakeTimeline()
        QueueApplier.apply(timeline, listOf(
            MediaEdit.Reset(entries(0, 1, 2, 3), 2, 54_321),
            MediaEdit.Insert(1, entries(4, 5)), // 0, 4, 5, 1, 2, 3
            MediaEdit.Move(1, 4),                // 0, 5, 1, 2, 4, 3
            MediaEdit.Move(5, 0),                // 3, 0, 5, 1, 2, 4
            MediaEdit.Remove(2, 4),
        ))
        assertEquals(entries(3, 0, 2, 4), timeline.entries)
        assertEquals(entry(2), timeline.current)
        assertEquals(54_321L, timeline.positionMs)
        assertFalse(timeline.interrupted)
        QueueApplier.apply(timeline, listOf(MediaEdit.Reset(emptyList(), 0, 0)))
        assertTrue(timeline.entries.isEmpty())
        assertNull(timeline.current)
    }

    @Test fun replaceAroundPreservesPlayingOccurrenceAndPositionAtEveryBoundary() {
        for (start in 0..2) for (before in listOf(emptyList(), entries(4, 5))) for (after in listOf(emptyList(), entries(7, 8))) {
            val timeline = FakeTimeline()
            val original = entries(0, 1, 2)
            QueueApplier.apply(timeline, listOf(MediaEdit.Reset(original, start, 55_555), MediaEdit.ReplaceAround(before, after)))
            assertEquals(before + original[start] + after, timeline.entries)
            assertEquals(before.size, timeline.currentIndex)
            assertSame(original[start], timeline.current)
            assertEquals(55_555L, timeline.positionMs)
            assertFalse(timeline.interrupted)
        }
    }
}
