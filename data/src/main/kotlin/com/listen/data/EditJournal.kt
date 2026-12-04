package com.listen.data

import android.net.Uri
import android.util.Log
import com.listen.domain.AudioFormat
import java.io.File

/**
 * Keeps one invariant: a file being rewritten is never left half-written. Every temp file belongs
 * to a journal row, so [recover] can always tell what a crash left behind.
 */
internal class EditJournal(
    private val dao: JournalDao,
    private val files: MediaFiles,
    private val scanner: MediaStoreScanner,
    private val tracks: TrackDao,
) {
    /** Idempotent. Rows that cannot be repaired yet (for example, a lost write grant) stay for the next start. */
    suspend fun recover() {
        for (row in dao.all()) {
            try {
                when (row.stage) {
                    JournalStage.Edited -> discard(row)
                    JournalStage.Writing -> repair(row)?.let { finish(row, it) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "could not recover edit of track ${row.trackId}", e)
            }
        }
    }

    suspend fun record(row: EditJournalEntity) = dao.put(row)

    /** Drops the temp files and the row; only valid while the original is known to be intact. */
    suspend fun discard(row: EditJournalEntity) {
        File(row.backupPath).delete()
        File(row.editedPath).delete()
        dao.delete(row.trackId)
    }

    /**
     * Makes the file whole again: the verified edited copy if it survived, otherwise the backup.
     * Returns the copy now in place, or null when neither could be written back; the row then stays.
     */
    fun repair(row: EditJournalEntity): File? {
        val uri = Uri.parse(row.uri)
        return listOf(File(row.editedPath), File(row.backupPath)).firstOrNull { source ->
            source.exists() && runCatching {
                files.writeBack(uri, source) {}
                files.sameContent(uri, source)
            }.getOrDefault(false)
        }
    }

    /** The file now holds [written]: rescan, write the index row through, drop the journal. */
    suspend fun finish(row: EditJournalEntity, written: File) {
        val old = tracks.get(row.trackId)
        if (old != null) {
            files.scan(row.dataPath, old.mime)
            val fresh = scanner.queryOne(row.trackId)?.entity
            val updated = if (fresh != null && fresh.dateModifiedSec > old.dateModifiedSec) {
                fresh
            } else {
                val format = AudioFormat.of(null, written.name)
                val mtime = row.dataPath?.let { File(it).lastModified() / 1000 } ?: 0
                val version = maxOf(old.dateModifiedSec + 1, mtime)
                runCatching { TagFileCodec.read(written, format) }.getOrNull()?.applyTo(old, version, written.length())
                    ?: old.copy(dateModifiedSec = version, size = written.length())
            }
            tracks.upsert(listOf(updated))
        }
        discard(row)
    }

    private companion object {
        const val TAG = "ListenEditJournal"
    }
}
