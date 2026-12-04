package com.listen.data

import com.listen.domain.FolderPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDifferTest {
    companion object {
        internal fun row(
            id: Long,
            volume: String = "external_primary",
            relativePath: String = "Music/",
            displayName: String = "song$id.mp3",
            title: String = "Song $id",
            dateModifiedSec: Long = 1_000,
            present: Boolean = true,
        ) = TrackEntity(
            id = id,
            volume = volume,
            relativePath = relativePath,
            displayName = displayName,
            folder = FolderPath.of(volume, relativePath).raw,
            title = title,
            artist = "Artist",
            genre = null,
            year = null,
            trackNumber = null,
            durationMs = 180_000,
            dateAddedSec = 500,
            dateModifiedSec = dateModifiedSec,
            mime = "audio/mpeg",
            size = 3_000_000,
            present = present,
        )

        private const val SD = "1234-abcd"
        private val bothMounted = setOf("external_primary", SD)
    }

    @Test
    fun newFilesAreInsertedAndUnchangedRowsLeftAlone() {
        val diff = ScanDiffer.diff(indexed = listOf(row(1)), scanned = listOf(row(1), row(2)), mounted = bothMounted)
        assertEquals(listOf(row(2)), diff.inserts)
        assertTrue(diff.updates.isEmpty() && diff.remaps.isEmpty() && diff.deletes.isEmpty())
    }

    @Test
    fun identicalScanIsEmpty() {
        val rows = listOf(row(1), row(2, volume = SD))
        assertTrue(ScanDiffer.diff(rows, rows, bothMounted).isEmpty)
    }

    @Test
    fun changedTagsOrFileUpdateTheRow() {
        val edited = row(1, title = "Renamed", dateModifiedSec = 2_000)
        val diff = ScanDiffer.diff(listOf(row(1), row(2)), listOf(edited, row(2)), bothMounted)
        assertEquals(listOf(edited), diff.updates)
        assertTrue(diff.inserts.isEmpty() && diff.deletes.isEmpty())
    }

    @Test
    fun vanishedIdWithSamePathIsRemappedNotDeleted() {
        val reindexed = row(42, displayName = "song1.mp3", title = "Song 1")
        val diff = ScanDiffer.diff(listOf(row(1), row(2)), listOf(reindexed, row(2)), bothMounted)
        assertEquals(listOf(Remap(from = 1, row = reindexed)), diff.remaps)
        assertTrue("remapped row is not also inserted", diff.inserts.isEmpty())
        assertTrue("remapped row is not deleted", diff.deletes.isEmpty())
    }

    @Test
    fun sameNameInAnotherFolderIsNotARemap() {
        val moved = row(42, relativePath = "Music/Other/", displayName = "song1.mp3")
        val diff = ScanDiffer.diff(listOf(row(1)), listOf(moved), bothMounted)
        assertEquals(listOf(1L), diff.deletes)
        assertEquals(listOf(moved), diff.inserts)
        assertTrue(diff.remaps.isEmpty())
    }

    @Test
    fun unmountedVolumeRowsAreMarkedAbsentNeverDeleted() {
        val card = row(7, volume = SD)
        val diff = ScanDiffer.diff(listOf(row(1), card), listOf(row(1)), mounted = setOf("external_primary"))
        assertTrue(diff.deletes.isEmpty())
        assertEquals(listOf(card.copy(present = false)), diff.updates)
    }

    @Test
    fun absentRowsStayAbsentWithoutRewrites() {
        val diff = ScanDiffer.diff(listOf(row(1), row(7, volume = SD, present = false)), listOf(row(1)), setOf("external_primary"))
        assertTrue(diff.isEmpty)
    }

    @Test
    fun remountedVolumeBringsRowsBack() {
        val absent = row(7, volume = SD, present = false)
        val diff = ScanDiffer.diff(listOf(absent), listOf(absent.copy(present = true)), bothMounted)
        assertEquals(listOf(absent.copy(present = true)), diff.updates)
    }

    @Test
    fun remountWithNewIdsRemapsByPath() {
        val absent = row(7, volume = SD, present = false)
        val back = row(70, volume = SD, displayName = "song7.mp3", title = "Song 7")
        val diff = ScanDiffer.diff(listOf(absent), listOf(back), bothMounted)
        assertEquals(listOf(Remap(7, back)), diff.remaps)
    }

    @Test
    fun deletedFileOnMountedVolumeIsDeleted() {
        val diff = ScanDiffer.diff(listOf(row(1), row(7, volume = SD)), listOf(row(1)), bothMounted)
        assertEquals(listOf(7L), diff.deletes)
        assertTrue(diff.updates.isEmpty())
    }

    @Test
    fun emptyScanOfUnmountedEverythingDeletesNothing() {
        val diff = ScanDiffer.diff(listOf(row(1), row(2)), emptyList(), mounted = emptySet())
        assertTrue(diff.deletes.isEmpty())
        assertEquals(2, diff.updates.count { !it.present })
    }
}
