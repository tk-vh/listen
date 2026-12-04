package com.listen.data

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.listen.domain.AudioFormat
import com.listen.domain.Edit
import com.listen.domain.FieldValue
import com.listen.domain.TagFailure
import com.listen.domain.TagPatch
import com.listen.domain.TagSheet
import com.listen.domain.TextField
import com.listen.domain.TrackId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal class TagEditorImpl(
    private val context: Context,
    private val tracks: TrackDao,
    private val scanner: MediaStoreScanner,
    private val files: MediaFiles,
    private val journal: EditJournal,
    /** Survives cache trimming, unlike cacheDir: a backup must outlive low-storage cleanup. */
    private val staging: File,
) : TagEditor {
    /** One save at a time, so temp files and journal rows of two saves never interleave. */
    private val writing = Mutex()

    private class Target(val id: TrackId, val media: MediaRow) {
        val uri get() = trackUri(id.raw)
    }

    /** Repairs edits a crash interrupted. Shares the save lock, so a save cannot race the repair. */
    suspend fun recover() = writing.withLock {
        withContext(Dispatchers.IO) {
            staging.listFiles { file -> file.name.contains(READ_COPY) }?.forEach { it.delete() }
            journal.recover()
        }
    }

    override suspend fun load(tracks: List<TrackId>): TagSheet = withContext(Dispatchers.IO) {
        val ids = tracks.distinct()
        val values = ArrayList<TagValues>(ids.size)
        val readOnly = LinkedHashMap<TrackId, TagFailure>()
        val versions = LinkedHashMap<TrackId, Long>()
        for (id in ids) {
            val media = scanner.queryOne(id.raw)
            val indexed = this@TagEditorImpl.tracks.get(id.raw)
            val row = media?.entity ?: indexed
            if (media == null) readOnly[id] = TagFailure.FileMissing else versions[id] = media.entity.dateModifiedSec
            val read = if (media == null) {
                null
            } else if (!media.entity.format.tagWritable) {
                readOnly[id] = TagFailure.UnsupportedFormat(media.entity.format)
                null
            } else {
                try {
                    readTags(media)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    readOnly[id] = TagFileCodec.failureOf(e, media.entity.format)
                    null
                }
            }
            (read ?: row?.let(TagValues::fromIndex))?.let(values::add)
        }
        TagSheet(
            tracks = ids,
            fields = TextField.entries.associateWith { field -> FieldValue.merge(values.map { it.text[field] }) },
            artwork = FieldValue.merge(values.map { if (it.hasArtwork) PRESENT else null }),
            readOnly = readOnly,
            versions = versions,
        )
    }

    override suspend fun lyrics(trackId: TrackId): String? = withContext(Dispatchers.IO) {
        try {
            scanner.queryOne(trackId.raw)?.let { media ->
                withTagFile(media) { file, format -> TagFileCodec.readLyrics(file, format) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun save(tracks: List<TrackId>, patch: TagPatch, expected: Map<TrackId, Long>): SaveOutcome =
        writing.withLock {
            withContext(Dispatchers.IO) { saveLocked(tracks.distinct(), patch, expected) }
        }

    private suspend fun saveLocked(ids: List<TrackId>, patch: TagPatch, expected: Map<TrackId, Long>): SaveOutcome {
        patch.problems().firstOrNull()?.let { problem -> return SaveOutcome.Done(emptyList(), ids.associateWith { problem }) }
        if (patch.isEmpty) return SaveOutcome.Done(ids, emptyMap())

        staging.mkdirs()
        val artworkBytes = (patch.artwork as? Edit.Set)?.value?.bytes?.size?.toLong() ?: 0
        val failed = LinkedHashMap<TrackId, TagFailure>()
        val targets = ArrayList<Target>()
        for (id in ids) {
            val media = scanner.queryOne(id.raw)
            val state = FileState(
                exists = media != null,
                format = media?.entity?.format ?: AudioFormat.Other,
                version = media?.entity?.dateModifiedSec,
                writable = media != null && writable(media),
                size = media?.entity?.size ?: 0,
            )
            val reference = expected[id] ?: this.tracks.get(id.raw)?.dateModifiedSec
            val failure = Preflight.check(state, reference, staging.usableSpace, artworkBytes)
            if (failure != null) failed[id] = failure else targets += Target(id, media!!)
        }

        consent(targets.map { it.uri })?.let { return SaveOutcome.NeedsConsent(it) }

        val saved = ArrayList<TrackId>()
        for (target in targets) {
            val failure = try {
                write(target, patch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TagFileCodec.failureOf(e, target.media.entity.format)
            }
            if (failure == null) saved += target.id else failed[target.id] = failure
        }
        return SaveOutcome.Done(saved, failed)
    }

    override suspend fun requestWrite(tracks: List<TrackId>): ConsentRequest? =
        withContext(Dispatchers.IO) { consent(tracks.distinct().map { trackUri(it.raw) }) }

    /**
     * API 30+: one createWriteRequest for every file without a grant. API 29: the platform only
     * offers a per-file RecoverableSecurityException, so the first one is surfaced. Below 29 the
     * WRITE_EXTERNAL_STORAGE permission is checked in [writable] instead.
     */
    private fun consent(uris: List<Uri>): ConsentRequest? = when {
        Build.VERSION.SDK_INT >= 30 -> uris.filterNot(files::hasWriteGrant).takeIf { it.isNotEmpty() }
            ?.let { ConsentRequest(MediaStore.createWriteRequest(context.contentResolver, it).intentSender) }
        Build.VERSION.SDK_INT == 29 -> uris.firstNotNullOfOrNull { uri ->
            try {
                context.contentResolver.openFileDescriptor(uri, "rw")?.close()
                null
            } catch (e: RecoverableSecurityException) {
                ConsentRequest(e.userAction.actionIntent.intentSender)
            } catch (e: Exception) {
                // Not a consent problem; the write reports the real failure for this file.
                null
            }
        }
        else -> null
    }

    private fun writable(media: MediaRow): Boolean {
        val file = media.dataPath?.let(::File)
        if (file != null && Environment.getExternalStorageState(file) == Environment.MEDIA_MOUNTED_READ_ONLY) return false
        if (Build.VERSION.SDK_INT >= 29) return true
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return granted && (file == null || !file.exists() || file.canWrite())
    }

    /** Copy, edit the copy, verify, journal, write back, verify, rescan, write the index through. */
    private suspend fun write(target: Target, patch: TagPatch): TagFailure? {
        val format = target.media.entity.format
        val ext = TagFileCodec.extension(format) ?: return TagFailure.UnsupportedFormat(format)
        val id = target.id.raw
        val row = EditJournalEntity(
            trackId = id,
            uri = target.uri.toString(),
            backupPath = File(staging, "$id.orig.$ext").path,
            editedPath = File(staging, "$id.edit.$ext").path,
            stage = JournalStage.Edited,
            dataPath = target.media.dataPath,
        )
        val backup = File(row.backupPath)
        val edited = File(row.editedPath)
        journal.record(row)

        val prepared = try {
            files.copyToFile(target.uri, backup)
            backup.copyTo(edited, overwrite = true)
            TagFileCodec.write(edited, format, patch)
            files.syncFile(edited)
            when {
                !TagFileCodec.satisfies(TagFileCodec.read(edited, format), patch) -> TagFailure.Io("edited copy did not verify")
                !Preflight.fitsOnVolume(backup.length(), edited.length(), volumeFreeBytes(target.media)) -> TagFailure.OutOfSpace
                else -> null
            }
        } catch (e: Exception) {
            TagFileCodec.failureOf(e, format)
        }
        if (prepared != null) {
            journal.discard(row)
            return prepared
        }

        val writingRow = row.copy(stage = JournalStage.Writing)
        journal.record(writingRow)
        var opened = false
        val failure = try {
            files.writeBack(target.uri, edited) { opened = true }
            if (files.sameContent(target.uri, edited)) null else TagFailure.Io("written file did not verify")
        } catch (e: Exception) {
            TagFileCodec.failureOf(e, format)
        }
        if (failure == null) {
            journal.finish(writingRow, edited)
            return null
        }
        if (!opened) {
            journal.discard(writingRow)
            return failure
        }
        // The original may be truncated: put a whole file back now; if even that fails the row stays for recovery.
        val restored = journal.repair(writingRow) ?: return failure
        journal.finish(writingRow, restored)
        return if (restored == edited) null else failure
    }

    private fun <T> withTagFile(media: MediaRow, block: (File, AudioFormat) -> T): T {
        val format = media.entity.format
        val direct = media.dataPath?.let(::File)?.takeIf { it.canRead() }
        if (direct != null) return block(direct, format)
        staging.mkdirs()
        val copy = File.createTempFile("${media.entity.id}$READ_COPY", ".${TagFileCodec.extension(format)}", staging)
        return try {
            files.copyToFile(trackUri(media.entity.id), copy)
            block(copy, format)
        } finally {
            copy.delete()
        }
    }

    private fun readTags(media: MediaRow): TagValues = withTagFile(media) { file, format -> TagFileCodec.read(file, format) }

    private fun volumeFreeBytes(media: MediaRow): Long? =
        media.dataPath?.let { File(it).parentFile }?.takeIf { it.exists() }?.usableSpace

    private companion object {
        const val PRESENT = "present"

        /** Marks load-time copies, which no journal row owns. */
        const val READ_COPY = ".read."
    }
}
