package com.listen.playback

import com.listen.domain.PlayMode
import com.listen.domain.Progress
import com.listen.domain.QueueEntryId
import com.listen.domain.SleepRequest
import com.listen.domain.SleepView
import com.listen.domain.SpectrumFrame
import com.listen.domain.Track
import com.listen.domain.TrackId
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration

interface Player {
    val state: StateFlow<PlaybackState>
    fun play(tracks: List<TrackId>, startAt: Int = 0, mode: PlayMode? = null)
    fun playNext(tracks: List<TrackId>)
    fun enqueue(tracks: List<TrackId>)
    fun toggle()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun skipTo(entry: QueueEntryId)
    fun setMode(mode: PlayMode)
    fun moveInQueue(entry: QueueEntryId, toIndex: Int)
    fun removeFromQueue(entry: QueueEntryId)
    fun sleep(request: SleepRequest?)
    fun extendSleep(by: Duration)

    /** Reopens the loaded files at the same position, so a file rewritten in place is read afresh. */
    fun reload()
}

data class QueueRow(val entry: QueueEntryId, val track: Track)

data class PlaybackState(
    val current: QueueRow?,
    val queue: List<QueueRow>,
    val currentIndex: Int,
    val isPlaying: Boolean,
    val progress: Progress,
    val mode: PlayMode,
    val sleep: SleepView,
) {
    companion object {
        val Idle = PlaybackState(null, emptyList(), -1, false, Progress.Zero, PlayMode.RepeatAll, SleepView.Off)
    }
}

interface SpectrumSource {
    fun activate(): AutoCloseable
    fun read(entry: QueueEntryId, itemPositionUs: Long, out: SpectrumFrame): Boolean
}
