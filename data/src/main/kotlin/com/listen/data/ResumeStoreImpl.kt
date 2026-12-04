package com.listen.data

import com.listen.domain.BootId
import com.listen.domain.Deadline
import com.listen.domain.Elapsed
import com.listen.domain.PlayMode
import com.listen.domain.PlaybackSnapshot
import com.listen.domain.ResumeStore
import com.listen.domain.TrackId
import java.nio.ByteBuffer

/** Packs id and index lists as big-endian arrays: a 5,000-entry queue is 40 KB, not 5,000 rows. */
internal object SnapshotCodec {
    fun encode(snapshot: PlaybackSnapshot) = PlaybackSnapshotEntity(
        entries = ByteBuffer.allocate(snapshot.entries.size * Long.SIZE_BYTES)
            .apply { snapshot.entries.forEach { putLong(it.raw) } }.array(),
        original = snapshot.original?.let { original ->
            ByteBuffer.allocate(original.size * Int.SIZE_BYTES).apply { original.forEach(::putInt) }.array()
        },
        currentIndex = snapshot.currentIndex,
        positionMs = snapshot.positionMs,
        mode = snapshot.mode.name,
        sleepDeadlineMs = snapshot.sleep?.at?.ms,
        sleepBootId = snapshot.sleep?.boot?.raw,
    )

    /** Null for a row that cannot be a valid snapshot; resume then starts empty instead of crashing. */
    fun decode(row: PlaybackSnapshotEntity): PlaybackSnapshot? {
        if (row.entries.size % Long.SIZE_BYTES != 0) return null
        val original = row.original
        if (original != null && original.size % Int.SIZE_BYTES != 0) return null
        val entries = ByteBuffer.wrap(row.entries).asLongBuffer().let { b -> List(b.remaining()) { TrackId(b.get(it)) } }
        return PlaybackSnapshot(
            entries = entries,
            original = original?.let { ByteBuffer.wrap(it).asIntBuffer().let { b -> List(b.remaining()) { i -> b.get(i) } } },
            currentIndex = row.currentIndex,
            positionMs = row.positionMs,
            mode = PlayMode.entries.firstOrNull { it.name == row.mode } ?: return null,
            sleep = if (row.sleepDeadlineMs != null && row.sleepBootId != null) {
                Deadline(Elapsed(row.sleepDeadlineMs), BootId(row.sleepBootId))
            } else {
                null
            },
        )
    }
}

internal class ResumeStoreImpl(private val dao: SnapshotDao) : ResumeStore {
    override suspend fun load(): PlaybackSnapshot? = dao.get()?.let(SnapshotCodec::decode)

    override suspend fun save(snapshot: PlaybackSnapshot) = dao.put(SnapshotCodec.encode(snapshot))
}
