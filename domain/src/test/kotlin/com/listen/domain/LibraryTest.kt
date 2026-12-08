package com.listen.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    private class RecordingLibrary(snapshot: LibrarySnapshot) : Library {
        val blacklisted = mutableListOf<Collection<BlacklistRule>>()
        override val snapshot: StateFlow<LibrarySnapshot> = MutableStateFlow(snapshot)
        override val ready: StateFlow<Boolean> = MutableStateFlow(true)
        override suspend fun rescan() = ScanReport(0, 0, 0, 0)
        override suspend fun blacklist(rules: Collection<BlacklistRule>) {
            blacklisted += rules
        }
        override suspend fun restore(rules: Collection<BlacklistRule>) = Unit
        override suspend fun rename(trackId: TrackId, fileName: String) = RenameResult.Failed
    }

    @Test
    fun `blacklisting selected tracks writes one file rule per visible track in one call`() = runTest {
        val a = track(1, "A")
        val b = track(2, "B")
        val library = RecordingLibrary(LibrarySnapshot.build(listOf(a, b), emptyList()))
        library.blacklistTracks(ids(1, 2, 99))
        assertEquals(listOf(listOf(BlacklistRule.File(a.path), BlacklistRule.File(b.path))), library.blacklisted)
    }
}
