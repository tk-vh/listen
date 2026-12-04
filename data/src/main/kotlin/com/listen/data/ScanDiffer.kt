package com.listen.data

/** A MediaStore id that changed while the file stayed put. [row] carries the new id and contents. */
internal data class Remap(val from: Long, val row: TrackEntity)

internal data class ScanDiff(
    val inserts: List<TrackEntity>,
    /** Changed contents, including rows flipped to present = false because their volume is unmounted. */
    val updates: List<TrackEntity>,
    val remaps: List<Remap>,
    val deletes: List<Long>,
) {
    val isEmpty: Boolean get() = inserts.isEmpty() && updates.isEmpty() && remaps.isEmpty() && deletes.isEmpty()
}

internal object ScanDiffer {
    /**
     * Pure. [indexed] is every stored row, [scanned] what MediaStore reports now (present = true),
     * [mounted] the volumes the scan actually covered.
     *
     * A row that vanished from a mounted volume is remapped when a new id has the same path (the
     * id update cascades to playlist entries and favorites), otherwise deleted. A row on a volume
     * that was not scanned is only marked absent, so pulling an SD card never deletes playlist entries.
     */
    fun diff(indexed: List<TrackEntity>, scanned: List<TrackEntity>, mounted: Set<String>): ScanDiff {
        val indexedById = indexed.associateBy { it.id }
        val scannedIds = HashSet<Long>(scanned.size * 2)
        val updates = ArrayList<TrackEntity>()
        val fresh = LinkedHashMap<Long, TrackEntity>()

        for (row in scanned) {
            if (!scannedIds.add(row.id)) continue
            val old = indexedById[row.id]
            when {
                old == null -> fresh[row.id] = row
                old != row -> updates += row
            }
        }

        val freshByPath = HashMap<PathKey, TrackEntity>()
        for (row in fresh.values) freshByPath.putIfAbsent(PathKey.of(row), row)

        val remaps = ArrayList<Remap>()
        val deletes = ArrayList<Long>()
        for (old in indexed) {
            if (old.id in scannedIds) continue
            if (old.volume !in mounted) {
                if (old.present) updates += old.copy(present = false)
                continue
            }
            val match = freshByPath.remove(PathKey.of(old))
            if (match != null) {
                fresh.remove(match.id)
                remaps += Remap(old.id, match)
            } else {
                deletes += old.id
            }
        }
        return ScanDiff(fresh.values.toList(), updates, remaps, deletes)
    }

    private data class PathKey(val volume: String, val relativePath: String, val displayName: String) {
        companion object {
            fun of(row: TrackEntity) = PathKey(row.volume, row.relativePath, row.displayName)
        }
    }
}
