package com.listen.domain

import java.util.Locale

/** Smart Resume record. One row, overwritten whole, so saving is idempotent. */
data class PlaybackSnapshot(
    /** Play order. */
    val entries: List<TrackId>,
    /** Shuffle only: indices into [entries] in pre-shuffle order. Null in Shuffle means play order. */
    val original: List<Int>?,
    val currentIndex: Int,
    val positionMs: Long,
    val mode: PlayMode,
    /** A running countdown survives process death; [QueuePlanner.resume] ignores it, [SleepTimerReducer.restore] reads it. */
    val sleep: Deadline? = null,
) {
    companion object {
        fun capture(q: QueueView, arr: Arrangement, positionMs: Long, sleep: Deadline?): PlaybackSnapshot {
            val indexById = HashMap<QueueEntryId, Int>().apply { q.entries.forEachIndexed { i, e -> put(e.id, i) } }
            return PlaybackSnapshot(
                entries = q.entries.map { it.track },
                original = (arr as? Arrangement.Shuffled)?.original?.mapNotNull(indexById::get),
                currentIndex = q.current.coerceAtLeast(0),
                positionMs = positionMs.coerceAtLeast(0),
                mode = arr.mode,
                sleep = sleep,
            )
        }
    }
}

/** Position at an anchor; the UI extrapolates per frame, so nothing emits every 16 ms. */
data class Progress(
    val positionMs: Long,
    /** elapsedRealtime when sampled. */
    val atElapsedMs: Long,
    /** Zero or negative when unknown. */
    val durationMs: Long,
    /** Zero while paused or buffering. */
    val speed: Float,
) {
    fun positionAt(nowElapsedMs: Long): Long {
        val position = (positionMs + ((nowElapsedMs - atElapsedMs) * speed).toLong()).coerceAtLeast(0)
        return if (durationMs > 0) position.coerceAtMost(durationMs) else position
    }

    companion object {
        val Zero = Progress(0, 0, 0, 0f)
    }
}

/** "3:07" or "1:02:09". Negative input renders as zero. */
fun formatClock(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0) / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}
