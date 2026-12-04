package com.listen.domain

import kotlin.random.Random

/** The three-state mode button. Shuffle implies list loop; repeat-one while shuffled is not representable. */
enum class PlayMode {
    RepeatAll, RepeatOne, Shuffle;

    fun next(): PlayMode = entries[(ordinal + 1) % entries.size]
}

data class QueueEntry(val id: QueueEntryId, val track: TrackId)

/**
 * The only queue state Media3 cannot hold. The entry list and current index live in the Media3
 * timeline; [Shuffled.original] remembers the pre-shuffle order so turning shuffle off restores it
 * around the current entry. Invariant: `original` is a permutation of the timeline's entry ids.
 */
sealed interface Arrangement {
    val mode: PlayMode

    data class InOrder(val repeatOne: Boolean) : Arrangement {
        override val mode get() = if (repeatOne) PlayMode.RepeatOne else PlayMode.RepeatAll
    }

    data class Shuffled(val original: List<QueueEntryId>) : Arrangement {
        override val mode get() = PlayMode.Shuffle
    }

    companion object {
        /** [original] is ignored unless [mode] is Shuffle. */
        fun of(mode: PlayMode, original: List<QueueEntryId>): Arrangement =
            if (mode == PlayMode.Shuffle) Shuffled(original) else InOrder(mode == PlayMode.RepeatOne)
    }
}

/** What the service reads from the player before planning. [current] is -1 exactly when empty. */
data class QueueView(val entries: List<QueueEntry>, val current: Int) {
    init {
        require(if (entries.isEmpty()) current == -1 else current in entries.indices) {
            "current $current out of range for ${entries.size} entries"
        }
    }

    val currentEntry: QueueEntry? get() = entries.getOrNull(current)

    companion object {
        val Empty = QueueView(emptyList(), -1)
    }
}

/** Literal edits for the Media3 playlist, applied in order. The applier is a dumb loop over these. */
sealed interface MediaEdit {
    data class Insert(val at: Int, val entries: List<QueueEntry>) : MediaEdit

    /** Media3 semantics: [to] is the entry's index after the move. */
    data class Move(val from: Int, val to: Int) : MediaEdit

    data class Remove(val from: Int, val toExclusive: Int) : MediaEdit

    /** Replace everything except the current entry, which keeps playing uninterrupted. */
    data class ReplaceAround(val before: List<QueueEntry>, val after: List<QueueEntry>) : MediaEdit

    /** A new queue, as when playing from a list. */
    data class Reset(val entries: List<QueueEntry>, val startIndex: Int, val startPositionMs: Long) : MediaEdit
}

data class QueuePlan(val edits: List<MediaEdit>, val arrangement: Arrangement)

/** Fresh unique entry ids. The service owns one counter per process. */
fun interface EntryIds {
    fun next(): QueueEntryId

    companion object {
        fun sequential(start: Long = 1): EntryIds {
            var next = start
            return EntryIds { QueueEntryId(next++) }
        }
    }
}

/**
 * Pure queue policy. Every mutation, from our UI or an external controller, goes through here so
 * shuffle bookkeeping lives in one place. Shuffle is materialized: the timeline order is the play
 * order, so Previous walks back through what actually played.
 */
object QueuePlanner {
    /** Shuffle puts the chosen track first and shuffles the rest after it. */
    fun play(tracks: List<TrackId>, startAt: Int, mode: PlayMode, ids: EntryIds, rng: Random): QueuePlan {
        val entries = tracks.map { QueueEntry(ids.next(), it) }
        if (entries.isEmpty()) return QueuePlan(listOf(MediaEdit.Reset(emptyList(), 0, 0)), Arrangement.of(mode, emptyList()))
        val start = startAt.coerceIn(entries.indices)
        if (mode != PlayMode.Shuffle) {
            return QueuePlan(listOf(MediaEdit.Reset(entries, start, 0)), Arrangement.of(mode, emptyList()))
        }
        val rest = entries.filterIndexed { i, _ -> i != start }.shuffled(rng)
        return QueuePlan(listOf(MediaEdit.Reset(listOf(entries[start]) + rest, 0, 0)), Arrangement.Shuffled(entries.map { it.id }))
    }

    /**
     * Into Shuffle: entries before the current one stay as history, upcoming ones are shuffled.
     * Out of Shuffle: the original order is restored around the current entry.
     */
    fun setMode(q: QueueView, arr: Arrangement, mode: PlayMode, rng: Random): QueuePlan {
        if (arr.mode == mode) return QueuePlan(emptyList(), arr)
        val current = q.currentEntry
        if (mode == PlayMode.Shuffle) {
            val shuffled = Arrangement.Shuffled(q.entries.map { it.id })
            if (current == null) return QueuePlan(emptyList(), shuffled)
            val upcoming = q.entries.subList(q.current + 1, q.entries.size).shuffled(rng)
            return QueuePlan(replaceAround(q, q.entries.subList(0, q.current), upcoming), shuffled)
        }
        val inOrder = Arrangement.of(mode, emptyList())
        if (arr !is Arrangement.Shuffled || current == null) return QueuePlan(emptyList(), inOrder)
        val original = originalOrder(q, arr)
        val at = original.indexOf(current)
        return QueuePlan(replaceAround(q, original.subList(0, at), original.subList(at + 1, original.size)), inOrder)
    }

    /** Inserts right after the current entry; in Shuffle also right after it in the original order. */
    fun playNext(q: QueueView, arr: Arrangement, tracks: List<TrackId>, ids: EntryIds): QueuePlan {
        if (tracks.isEmpty()) return QueuePlan(emptyList(), arr)
        val added = tracks.map { QueueEntry(ids.next(), it) }
        val arrangement = when (arr) {
            is Arrangement.InOrder -> arr
            is Arrangement.Shuffled -> {
                val anchor = q.currentEntry?.let { arr.original.indexOf(it.id) } ?: -1
                val split = if (anchor < 0) arr.original.size else anchor + 1
                Arrangement.Shuffled(arr.original.take(split) + added.map { it.id } + arr.original.drop(split))
            }
        }
        return QueuePlan(listOf(MediaEdit.Insert(q.current + 1, added)), arrangement)
    }

    /** Appends to the play order, and in Shuffle to the original order, without reshuffling. */
    fun enqueue(q: QueueView, arr: Arrangement, tracks: List<TrackId>, ids: EntryIds): QueuePlan {
        if (tracks.isEmpty()) return QueuePlan(emptyList(), arr)
        val added = tracks.map { QueueEntry(ids.next(), it) }
        val arrangement = when (arr) {
            is Arrangement.InOrder -> arr
            is Arrangement.Shuffled -> Arrangement.Shuffled(arr.original + added.map { it.id })
        }
        return QueuePlan(listOf(MediaEdit.Insert(q.entries.size, added)), arrangement)
    }

    /** Moves within the play order. Unknown entries are a no-op, so a stale drag cannot corrupt the queue. */
    fun move(q: QueueView, arr: Arrangement, entry: QueueEntryId, to: Int): QueuePlan {
        val from = q.entries.indexOfFirst { it.id == entry }
        if (from < 0) return QueuePlan(emptyList(), arr)
        val target = to.coerceIn(q.entries.indices)
        if (target == from) return QueuePlan(emptyList(), arr)
        return QueuePlan(listOf(MediaEdit.Move(from, target)), arr)
    }

    /** Removes contiguous runs from the back, so earlier indices stay valid while applying. */
    fun remove(q: QueueView, arr: Arrangement, entries: Set<QueueEntryId>): QueuePlan {
        val doomed = q.entries.indices.filter { q.entries[it].id in entries }
        if (doomed.isEmpty()) return QueuePlan(emptyList(), arr)
        val edits = ArrayList<MediaEdit>()
        var end = doomed.size - 1
        while (end >= 0) {
            var start = end
            while (start > 0 && doomed[start - 1] == doomed[start] - 1) start--
            edits += MediaEdit.Remove(doomed[start], doomed[end] + 1)
            end = start - 1
        }
        val arrangement = when (arr) {
            is Arrangement.InOrder -> arr
            is Arrangement.Shuffled -> Arrangement.Shuffled(arr.original.filter { it !in entries })
        }
        return QueuePlan(edits, arrangement)
    }

    /** Reconciles blacklisting or file deletion. Idempotent: no matching entries, no edits. */
    fun dropTracks(q: QueueView, arr: Arrangement, gone: Set<TrackId>): QueuePlan =
        remove(q, arr, q.entries.filter { it.track in gone }.mapTo(HashSet()) { it.id })

    /**
     * Shuffle wrapped from the last entry to the first: reshuffle the next cycle with the current
     * entry first, never starting it with the entry that just played when another choice exists.
     */
    fun onWrapped(q: QueueView, arr: Arrangement, rng: Random): QueuePlan {
        val current = q.currentEntry
        if (arr !is Arrangement.Shuffled || current == null || q.entries.size < 2) return QueuePlan(emptyList(), arr)
        val justPlayed = q.entries[(q.current - 1 + q.entries.size) % q.entries.size]
        val rest = q.entries.filter { it != current }.shuffled(rng).toMutableList()
        if (rest.size > 1 && rest[0] == justPlayed) {
            val swap = 1 + rng.nextInt(rest.size - 1)
            rest[0] = rest[swap].also { rest[swap] = rest[0] }
        }
        return QueuePlan(replaceAround(q, emptyList(), rest), arr)
    }

    /**
     * Smart Resume. Drops tracks that are no longer playable and mints fresh entry ids. If the saved
     * current track is gone, resumes at the next surviving one from its start.
     */
    fun resume(saved: PlaybackSnapshot, playable: (TrackId) -> Boolean, ids: EntryIds): QueuePlan {
        val kept = saved.entries.indices.filter { playable(saved.entries[it]) }
        val newIndex = IntArray(saved.entries.size) { -1 }
        kept.forEachIndexed { new, old -> newIndex[old] = new }
        val entries = kept.map { QueueEntry(ids.next(), saved.entries[it]) }
        if (entries.isEmpty()) return QueuePlan(listOf(MediaEdit.Reset(emptyList(), 0, 0)), Arrangement.of(saved.mode, emptyList()))

        val currentKept = saved.currentIndex in saved.entries.indices && newIndex[saved.currentIndex] >= 0
        val start = when {
            currentKept -> newIndex[saved.currentIndex]
            else -> kept.indexOfFirst { it > saved.currentIndex }.takeIf { it >= 0 } ?: 0
        }
        val position = if (currentKept) saved.positionMs.coerceAtLeast(0) else 0
        val original = saved.original.orEmpty()
            .filter { it in saved.entries.indices && newIndex[it] >= 0 }
            .distinct()
            .map { newIndex[it] }
        val originalSet = original.toSet()
        val originalOrder = original + entries.indices.filter { it !in originalSet }
        return QueuePlan(
            listOf(MediaEdit.Reset(entries, start, position)),
            Arrangement.of(saved.mode, originalOrder.map { entries[it].id }),
        )
    }

    private fun originalOrder(q: QueueView, arr: Arrangement.Shuffled): List<QueueEntry> {
        val byId = q.entries.associateBy { it.id }
        val known = arr.original.mapNotNull(byId::get).distinct()
        val knownIds = known.mapTo(HashSet()) { it.id }
        return known + q.entries.filter { it.id !in knownIds }
    }

    private fun replaceAround(q: QueueView, before: List<QueueEntry>, after: List<QueueEntry>): List<MediaEdit> {
        val unchanged = before == q.entries.subList(0, q.current) && after == q.entries.subList(q.current + 1, q.entries.size)
        return if (unchanged) emptyList() else listOf(MediaEdit.ReplaceAround(before.toList(), after.toList()))
    }
}
