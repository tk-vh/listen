package com.listen.playback

import com.listen.domain.MediaEdit
import com.listen.domain.QueueEntry

internal interface TimelineAdapter {
    val size: Int
    val currentIndex: Int
    fun insert(at: Int, entries: List<QueueEntry>)
    fun move(from: Int, to: Int)
    fun remove(from: Int, toExclusive: Int)
    fun reset(entries: List<QueueEntry>, startIndex: Int, positionMs: Long)
}

internal object QueueApplier {
    fun apply(timeline: TimelineAdapter, edits: List<MediaEdit>) {
        for (edit in edits) when (edit) {
            is MediaEdit.Insert -> timeline.insert(edit.at, edit.entries)
            is MediaEdit.Move -> timeline.move(edit.from, edit.to)
            is MediaEdit.Remove -> timeline.remove(edit.from, edit.toExclusive)
            is MediaEdit.Reset -> timeline.reset(edit.entries, edit.startIndex, edit.startPositionMs)
            is MediaEdit.ReplaceAround -> {
                val at = timeline.currentIndex
                if (at + 1 < timeline.size) timeline.remove(at + 1, timeline.size)
                if (at > 0) timeline.remove(0, at)
                if (edit.after.isNotEmpty()) timeline.insert(1, edit.after)
                if (edit.before.isNotEmpty()) timeline.insert(0, edit.before)
            }
        }
    }
}
