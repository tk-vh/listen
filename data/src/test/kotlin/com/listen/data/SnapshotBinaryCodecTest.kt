package com.listen.data

import com.listen.domain.BootId
import com.listen.domain.Deadline
import com.listen.domain.Elapsed
import com.listen.domain.PlayMode
import com.listen.domain.PlaybackSnapshot
import com.listen.domain.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotBinaryCodecTest {
    private fun roundTrip(snapshot: PlaybackSnapshot) = SnapshotCodec.decode(SnapshotCodec.encode(snapshot))

    @Test
    fun inOrderQueueWithoutSleepRoundTrips() {
        val snapshot = PlaybackSnapshot(
            entries = listOf(TrackId(3), TrackId(Long.MAX_VALUE), TrackId(3), TrackId(-1)),
            original = null,
            currentIndex = 2,
            positionMs = 83_000,
            mode = PlayMode.RepeatOne,
        )
        assertEquals(snapshot, roundTrip(snapshot))
    }

    @Test
    fun shuffledQueueWithSleepDeadlineRoundTrips() {
        val snapshot = PlaybackSnapshot(
            entries = (1L..5_000L).map(::TrackId),
            original = (0 until 5_000).reversed().toList(),
            currentIndex = 4_999,
            positionMs = 1,
            mode = PlayMode.Shuffle,
            sleep = Deadline(Elapsed(123_456_789), BootId(42)),
        )
        assertEquals(snapshot, roundTrip(snapshot))
    }

    @Test
    fun emptyQueueAndEmptyOriginalStayDistinctFromNull() {
        val snapshot = PlaybackSnapshot(emptyList(), emptyList(), 0, 0, PlayMode.Shuffle)
        assertEquals(snapshot, roundTrip(snapshot))
    }

    @Test
    fun corruptRowsDecodeToNull() {
        val good = SnapshotCodec.encode(PlaybackSnapshot(listOf(TrackId(1)), listOf(0), 0, 0, PlayMode.Shuffle))
        fun copy(entries: ByteArray = good.entries, original: ByteArray? = good.original, mode: String = good.mode) =
            PlaybackSnapshotEntity(0, entries, original, good.currentIndex, good.positionMs, mode, null, null)
        assertNull(SnapshotCodec.decode(copy(entries = ByteArray(7))))
        assertNull(SnapshotCodec.decode(copy(original = ByteArray(3))))
        assertNull(SnapshotCodec.decode(copy(mode = "Unknown")))
    }
}
