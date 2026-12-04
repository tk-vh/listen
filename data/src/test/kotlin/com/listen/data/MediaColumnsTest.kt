package com.listen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaColumnsTest {
    private fun normalize(
        location: Location = Location("external_primary", "/Music//Live", "take.flac"),
        title: String? = null,
        artist: String? = null,
        year: Long? = null,
        track: Long? = null,
    ) = MediaColumns.normalize(1, location, title, artist, null, year, track, 1000, 1, 2, "audio/flac", 10)

    @Test
    fun foldersAreNormalizedSoPathsCompareEqual() {
        val row = normalize()!!
        assertEquals("Music/Live/", row.relativePath)
        assertEquals("external_primary:Music/Live/", row.folder)
        assertEquals("external_primary:Music/Live/take.flac", row.path.raw)
    }

    @Test
    fun missingTitleFallsBackToFileNameAndUnknownArtistIsNull() {
        val row = normalize(title = "  ", artist = "<unknown>")!!
        assertEquals("take", row.title)
        assertNull(row.artist)
    }

    @Test
    fun trackColumnDropsTheDiscPrefixAndZeroMeansUnknown() {
        assertEquals(7, normalize(track = 2007)!!.trackNumber)
        assertNull(normalize(track = 0)!!.trackNumber)
        assertNull(normalize(year = 0)!!.year)
        assertEquals(1997, normalize(year = 1997)!!.year)
    }

    @Test
    fun unusableLocationsAreSkipped() {
        assertNull(normalize(location = Location("external_primary", "Music/", " ")))
        assertNull(normalize(location = Location("bad:volume", "Music/", "a.mp3")))
    }
}
