package com.listen.data

import com.listen.domain.AudioFormat
import com.listen.domain.TagFailure

/** What the editor learned about one file before touching it. */
internal data class FileState(
    val exists: Boolean,
    val format: AudioFormat,
    /** MediaStore dateModified now. */
    val version: Long?,
    val writable: Boolean,
    val size: Long,
)

internal object Preflight {
    /** Headroom for tag growth and filesystem overhead. */
    const val MARGIN_BYTES = 1L shl 20

    /**
     * First reason [file] cannot be edited, or null. [expectedVersion] is the dateModified the
     * user's sheet was loaded from; [stagingFreeBytes] must hold a backup and an edited copy.
     */
    fun check(file: FileState, expectedVersion: Long?, stagingFreeBytes: Long, artworkBytes: Long): TagFailure? = when {
        !file.exists -> TagFailure.FileMissing
        !file.format.tagWritable -> TagFailure.UnsupportedFormat(file.format)
        expectedVersion != null && file.version != null && expectedVersion != file.version -> TagFailure.ChangedElsewhere
        !file.writable -> TagFailure.ReadOnly
        stagingFreeBytes < 2 * file.size + artworkBytes + MARGIN_BYTES -> TagFailure.OutOfSpace
        else -> null
    }

    /** The write-back truncates and rewrites, so the volume only needs room for the growth. */
    fun fitsOnVolume(originalSize: Long, editedSize: Long, volumeFreeBytes: Long?): Boolean =
        volumeFreeBytes == null || editedSize - originalSize + MARGIN_BYTES <= volumeFreeBytes
}
