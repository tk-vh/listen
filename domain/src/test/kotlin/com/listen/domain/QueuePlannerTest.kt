package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueuePlannerTest {
    private val rng = Random(42)

    /** A queue whose entry ids equal track ids times ten, with the given current index. */
    private fun queue(vararg tracks: Long, current: Int = 0) =
        QueueView(tracks.map { QueueEntry(QueueEntryId(it * 10), TrackId(it)) }, if (tracks.isEmpty()) -1 else current)

    private fun freshIds() = EntryIds.sequential(1_000)

    private fun QueueView.after(plan: QueuePlan) = applying(plan.edits)

    private fun ids(q: QueueView) = q.entries.map { it.id }

    @Test
    fun `play in order starts at the chosen track`() {
        val plan = QueuePlanner.play(ids(1, 2, 3), startAt = 1, mode = PlayMode.RepeatAll, ids = freshIds(), rng = rng)
        val q = QueueView.Empty.after(plan)
        assertEquals(ids(1, 2, 3), q.tracks)
        assertEquals(1, q.current)
        assertEquals(Arrangement.InOrder(repeatOne = false), plan.arrangement)
    }

    @Test
    fun `play in repeat one keeps list order and repeats the track`() {
        val plan = QueuePlanner.play(ids(1, 2), startAt = 0, mode = PlayMode.RepeatOne, ids = freshIds(), rng = rng)
        assertEquals(PlayMode.RepeatOne, plan.arrangement.mode)
    }

    @Test
    fun `play in shuffle puts the chosen track first and remembers list order`() {
        val plan = QueuePlanner.play(ids(1, 2, 3, 4, 5, 6), startAt = 3, mode = PlayMode.Shuffle, ids = freshIds(), rng = rng)
        val q = QueueView.Empty.after(plan)
        assertEquals(0, q.current)
        assertEquals(TrackId(4), q.currentEntry!!.track)
        assertEquals(ids(1, 2, 3, 4, 5, 6).toSet(), q.tracks.toSet())
        val original = (plan.arrangement as Arrangement.Shuffled).original
        assertEquals(ids(1, 2, 3, 4, 5, 6), original.map { id -> q.entries.single { it.id == id }.track })
    }

    @Test
    fun `the same track queued twice gets distinct entries`() {
        val q = QueueView.Empty.after(QueuePlanner.play(ids(7, 7), 0, PlayMode.RepeatAll, freshIds(), rng))
        assertEquals(2, q.entries.map { it.id }.distinct().size)
    }

    @Test
    fun `playing an empty list empties the queue`() {
        val q = queue(1, 2).after(QueuePlanner.play(emptyList(), 0, PlayMode.RepeatAll, freshIds(), rng))
        assertEquals(QueueView.Empty, q)
    }

    @Test
    fun `out of range start index is clamped`() {
        val q = QueueView.Empty.after(QueuePlanner.play(ids(1, 2), startAt = 9, mode = PlayMode.RepeatAll, ids = freshIds(), rng = rng))
        assertEquals(1, q.current)
    }

    @Test
    fun `entering shuffle keeps history and current and shuffles only upcoming`() {
        val before = queue(1, 2, 3, 4, 5, 6, 7, 8, current = 2)
        val plan = QueuePlanner.setMode(before, Arrangement.InOrder(false), PlayMode.Shuffle, rng)
        val after = before.after(plan)
        assertEquals(before.entries.take(3), after.entries.take(3))
        assertEquals(2, after.current)
        assertEquals(before.entries.drop(3).toSet(), after.entries.drop(3).toSet())
        assertEquals(Arrangement.Shuffled(ids(before)), plan.arrangement)
    }

    @Test
    fun `leaving shuffle restores the original order around the current entry`() {
        val start = queue(1, 2, 3, 4, 5, 6, 7, 8, current = 2)
        val shufflePlan = QueuePlanner.setMode(start, Arrangement.InOrder(false), PlayMode.Shuffle, rng)
        var q = start.after(shufflePlan)
        q = q.copy(current = 5)
        val playing = q.currentEntry
        val plan = QueuePlanner.setMode(q, shufflePlan.arrangement, PlayMode.RepeatAll, rng)
        val restored = q.after(plan)
        assertEquals(start.entries, restored.entries)
        assertEquals(playing, restored.currentEntry)
        assertEquals(Arrangement.InOrder(false), plan.arrangement)
    }

    @Test
    fun `switching between repeat all and repeat one never touches the timeline`() {
        val q = queue(1, 2, 3)
        val plan = QueuePlanner.setMode(q, Arrangement.InOrder(false), PlayMode.RepeatOne, rng)
        assertTrue(plan.edits.isEmpty())
        assertEquals(Arrangement.InOrder(true), plan.arrangement)
        assertTrue(QueuePlanner.setMode(q, Arrangement.InOrder(true), PlayMode.RepeatOne, rng).edits.isEmpty())
    }

    @Test
    fun `mode changes on an empty queue only change the arrangement`() {
        val plan = QueuePlanner.setMode(QueueView.Empty, Arrangement.InOrder(false), PlayMode.Shuffle, rng)
        assertTrue(plan.edits.isEmpty())
        assertEquals(PlayMode.Shuffle, plan.arrangement.mode)
    }

    @Test
    fun `play next inserts right after current`() {
        val q = queue(1, 2, 3, current = 1)
        val plan = QueuePlanner.playNext(q, Arrangement.InOrder(false), ids(8, 9), freshIds())
        val after = q.after(plan)
        assertEquals(ids(1, 2, 8, 9, 3), after.tracks)
        assertEquals(TrackId(2), after.currentEntry!!.track)
    }

    @Test
    fun `play next in shuffle survives turning shuffle off in the right place`() {
        val start = queue(1, 2, 3, 4, 5, current = 0)
        val shuffle = QueuePlanner.setMode(start, Arrangement.InOrder(false), PlayMode.Shuffle, rng)
        var q = start.after(shuffle)
        val next = QueuePlanner.playNext(q, shuffle.arrangement, ids(9), freshIds())
        q = q.after(next)
        assertEquals(TrackId(9), q.entries[q.current + 1].track)
        val off = QueuePlanner.setMode(q, next.arrangement, PlayMode.RepeatAll, rng)
        assertEquals(ids(1, 9, 2, 3, 4, 5), q.after(off).tracks)
    }

    @Test
    fun `play next and enqueue on an empty queue start a queue`() {
        val viaNext = QueueView.Empty.after(QueuePlanner.playNext(QueueView.Empty, Arrangement.InOrder(false), ids(1, 2), freshIds()))
        assertEquals(ids(1, 2), viaNext.tracks)
        assertEquals(0, viaNext.current)
        val viaEnqueue = QueueView.Empty.after(QueuePlanner.enqueue(QueueView.Empty, Arrangement.InOrder(false), ids(3), freshIds()))
        assertEquals(ids(3), viaEnqueue.tracks)
    }

    @Test
    fun `enqueue appends without reshuffling and joins the original order`() {
        val start = queue(1, 2, 3)
        val shuffled = Arrangement.Shuffled(ids(start))
        val plan = QueuePlanner.enqueue(start, shuffled, ids(4, 5), freshIds())
        val after = start.after(plan)
        assertEquals(ids(1, 2, 3, 4, 5), after.tracks)
        assertEquals(ids(after), (plan.arrangement as Arrangement.Shuffled).original)
    }

    @Test
    fun `adding nothing is a no-op`() {
        val q = queue(1)
        assertTrue(QueuePlanner.playNext(q, Arrangement.InOrder(false), emptyList(), freshIds()).edits.isEmpty())
        assertTrue(QueuePlanner.enqueue(q, Arrangement.InOrder(false), emptyList(), freshIds()).edits.isEmpty())
    }

    @Test
    fun `move reorders by entry identity and ignores stale entries`() {
        val q = queue(1, 2, 3, 4, current = 0)
        val after = q.after(QueuePlanner.move(q, Arrangement.InOrder(false), QueueEntryId(40), to = 1))
        assertEquals(ids(1, 4, 2, 3), after.tracks)
        assertEquals(0, after.current)
        assertTrue(QueuePlanner.move(q, Arrangement.InOrder(false), QueueEntryId(999), 1).edits.isEmpty())
        assertTrue(QueuePlanner.move(q, Arrangement.InOrder(false), QueueEntryId(20), 1).edits.isEmpty())
        assertEquals(ids(2, 3, 4, 1), q.after(QueuePlanner.move(q, Arrangement.InOrder(false), QueueEntryId(10), 99)).tracks)
    }

    @Test
    fun `remove deletes scattered entries with valid indices and keeps original consistent`() {
        val q = queue(1, 2, 3, 4, 5, 6, current = 4)
        val gone = setOf(QueueEntryId(10), QueueEntryId(30), QueueEntryId(40), QueueEntryId(60))
        val plan = QueuePlanner.remove(q, Arrangement.Shuffled(ids(q)), gone)
        val after = q.after(plan)
        assertEquals(ids(2, 5), after.tracks)
        assertEquals(TrackId(5), after.currentEntry!!.track)
        assertEquals(ids(after), (plan.arrangement as Arrangement.Shuffled).original)
    }

    @Test
    fun `dropping blacklisted tracks is idempotent`() {
        val q = queue(1, 2, 3, 2, current = 0)
        val plan = QueuePlanner.dropTracks(q, Arrangement.InOrder(false), setOf(TrackId(2)))
        val after = q.after(plan)
        assertEquals(ids(1, 3), after.tracks)
        val again = QueuePlanner.dropTracks(after, plan.arrangement, setOf(TrackId(2)))
        assertTrue(again.edits.isEmpty())
    }

    @Test
    fun `wrapping in shuffle reshuffles with current first and avoids an immediate repeat`() {
        repeat(200) { seed ->
            val q = queue(1, 2, 3, 4, current = 0)
            val arr = Arrangement.Shuffled(ids(q))
            val plan = QueuePlanner.onWrapped(q, arr, Random(seed))
            val after = q.after(plan)
            assertEquals(0, after.current)
            assertEquals(q.currentEntry, after.currentEntry)
            assertEquals(q.entries.toSet(), after.entries.toSet())
            assertNotEquals("seed $seed", QueueEntryId(40), after.entries[1].id)
            assertEquals(arr, plan.arrangement)
        }
    }

    @Test
    fun `wrapping outside shuffle or with one entry changes nothing`() {
        assertTrue(QueuePlanner.onWrapped(queue(1, 2), Arrangement.InOrder(false), rng).edits.isEmpty())
        assertTrue(QueuePlanner.onWrapped(queue(1), Arrangement.Shuffled(listOf(QueueEntryId(10))), rng).edits.isEmpty())
    }

    @Test
    fun `resume restores order, current and position for playable tracks`() {
        val saved = PlaybackSnapshot(ids(1, 2, 3), original = null, currentIndex = 1, positionMs = 42_000, mode = PlayMode.RepeatOne)
        val plan = QueuePlanner.resume(saved, { true }, freshIds())
        val reset = plan.edits.single() as MediaEdit.Reset
        assertEquals(ids(1, 2, 3), reset.entries.map { it.track })
        assertEquals(1, reset.startIndex)
        assertEquals(42_000, reset.startPositionMs)
        assertEquals(Arrangement.InOrder(true), plan.arrangement)
    }

    @Test
    fun `resume skips hidden tracks and restarts at the next survivor when current is gone`() {
        val saved = PlaybackSnapshot(ids(1, 2, 3, 4), original = null, currentIndex = 1, positionMs = 42_000, mode = PlayMode.RepeatAll)
        val reset = QueuePlanner.resume(saved, { it != TrackId(2) && it != TrackId(3) }, freshIds()).edits.single() as MediaEdit.Reset
        assertEquals(ids(1, 4), reset.entries.map { it.track })
        assertEquals(1, reset.startIndex)
        assertEquals(0, reset.startPositionMs)
    }

    @Test
    fun `resume wraps to the first survivor when nothing after current remains`() {
        val saved = PlaybackSnapshot(ids(1, 2, 3), original = null, currentIndex = 2, positionMs = 5, mode = PlayMode.RepeatAll)
        val reset = QueuePlanner.resume(saved, { it == TrackId(1) }, freshIds()).edits.single() as MediaEdit.Reset
        assertEquals(0, reset.startIndex)
    }

    @Test
    fun `resume with nothing playable yields an empty queue`() {
        val saved = PlaybackSnapshot(ids(1), original = null, currentIndex = 0, positionMs = 5, mode = PlayMode.Shuffle)
        val plan = QueuePlanner.resume(saved, { false }, freshIds())
        assertEquals(QueueView.Empty, QueueView.Empty.after(plan))
        assertEquals(PlayMode.Shuffle, plan.arrangement.mode)
    }

    @Test
    fun `capture then resume round trips shuffle so turning it off restores list order`() {
        val start = queue(1, 2, 3, 4, 5, 6, current = 0)
        val shuffle = QueuePlanner.setMode(start, Arrangement.InOrder(false), PlayMode.Shuffle, rng)
        val playing = start.after(shuffle).copy(current = 3)
        val saved = PlaybackSnapshot.capture(playing, shuffle.arrangement, positionMs = 9_000, sleep = null)

        val resumed = QueuePlanner.resume(saved, { true }, freshIds())
        val q = QueueView.Empty.after(resumed)
        assertEquals(playing.tracks, q.tracks)
        assertEquals(3, q.current)
        val off = QueuePlanner.setMode(q, resumed.arrangement, PlayMode.RepeatAll, rng)
        assertEquals(ids(1, 2, 3, 4, 5, 6), q.after(off).tracks)
        assertEquals(playing.currentEntry!!.track, q.after(off).currentEntry!!.track)
    }

    @Test
    fun `resume repairs a corrupt original order instead of failing`() {
        val saved = PlaybackSnapshot(ids(1, 2, 3), original = listOf(2, 2, 7, -1), currentIndex = 0, positionMs = 0, mode = PlayMode.Shuffle)
        val plan = QueuePlanner.resume(saved, { true }, freshIds())
        val q = QueueView.Empty.after(plan)
        val original = (plan.arrangement as Arrangement.Shuffled).original
        assertEquals(listOf(TrackId(3), TrackId(1), TrackId(2)), original.map { id -> q.entries.single { it.id == id }.track })
    }

    @Test
    fun `queue view rejects a current index that does not match its entries`() {
        assertTrue(runCatching { QueueView(emptyList(), 0) }.isFailure)
        assertTrue(runCatching { QueueView(listOf(QueueEntry(QueueEntryId(1), TrackId(1))), -1) }.isFailure)
    }
}
