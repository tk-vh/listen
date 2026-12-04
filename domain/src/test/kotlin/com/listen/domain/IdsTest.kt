package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsTest {
    @Test
    fun `folder paths normalize separators and empty segments`() {
        val expected = FolderPath.of("external_primary", "Music/Live/")
        assertEquals(expected, FolderPath.of("external_primary", "/Music//Live"))
        assertEquals(expected, FolderPath.of(" external_primary ", "Music\\Live"))
        assertEquals("external_primary:Music/Live/", expected.raw)
        assertEquals("external_primary", expected.volume)
        assertEquals("Music/Live/", expected.relativePath)
    }

    @Test
    fun `folder contains nested files but not siblings sharing a prefix`() {
        val music = FolderPath.of("external_primary", "Music")
        assertTrue(AudioPath.of("external_primary", "Music", "a.mp3") in music)
        assertTrue(AudioPath.of("external_primary", "Music/Live/2001", "a.mp3") in music)
        assertFalse(AudioPath.of("external_primary", "Music2", "a.mp3") in music)
        assertFalse(AudioPath.of("sdcard", "Music", "a.mp3") in music)
    }

    @Test
    fun `volume root contains everything on that volume only`() {
        val root = FolderPath.of("external_primary", "")
        assertTrue(AudioPath.of("external_primary", "Deep/Down", "a.mp3") in root)
        assertTrue(AudioPath.of("external_primary", "", "a.mp3") in root)
        assertFalse(AudioPath.of("external_primary_2", "", "a.mp3") in root)
    }

    @Test
    fun `audio path exposes folder and file name and round trips through raw`() {
        val nested = AudioPath.of("external_primary", "Music/Live", "Song: Live.flac")
        assertEquals(FolderPath.of("external_primary", "Music/Live"), nested.folder)
        assertEquals("Song: Live.flac", nested.fileName)
        assertEquals(nested, AudioPath.parse(nested.raw))

        val atRoot = AudioPath.of("external_primary", "", "a.mp3")
        assertEquals(FolderPath.of("external_primary", ""), atRoot.folder)
        assertEquals("a.mp3", atRoot.fileName)
        assertEquals(atRoot, AudioPath.parse(atRoot.raw))

        val folder = FolderPath.of("sdcard", "A/B")
        assertEquals(folder, FolderPath.parse(folder.raw))
    }

    @Test
    fun `invalid paths are rejected at the boundary`() {
        assertThrows(IllegalArgumentException::class.java) { FolderPath.of("", "Music") }
        assertThrows(IllegalArgumentException::class.java) { FolderPath.of("a:b", "Music") }
        assertThrows(IllegalArgumentException::class.java) { AudioPath.of("v", "Music", " ") }
        assertThrows(IllegalArgumentException::class.java) { AudioPath.of("v", "Music", "a/b.mp3") }
        assertThrows(IllegalArgumentException::class.java) { AudioPath.parse("no-volume.mp3") }
    }

    @Test
    fun `artist names compare by folded key and keep display spelling`() {
        val a = ArtistName.of("  Beyoncé   Knowles ")
        assertEquals("Beyoncé Knowles", a.display)
        assertEquals(a, ArtistName.of("BEYONCE KNOWLES"))
        assertEquals(a.hashCode(), ArtistName.of("beyonce knowles").hashCode())
        assertNotEquals(a, ArtistName.of("Beyoncé"))
        assertThrows(IllegalArgumentException::class.java) { ArtistName.of("  ") }
    }

    @Test
    fun `artist split handles multi-value separators and featuring credits`() {
        fun split(raw: String?) = ArtistName.split(raw).map { it.display }
        assertEquals(listOf("A", "B", "C"), split("A; B;C"))
        assertEquals(listOf("A", "B"), split("A\u0000B"))
        assertEquals(listOf("A", "B"), split("A / B"))
        assertEquals(listOf("A", "B"), split("A feat. B"))
        assertEquals(listOf("A", "B"), split("A Feat B"))
        assertEquals(listOf("A", "B"), split("A ft. B"))
        assertEquals(listOf("A", "B"), split("A featuring B"))
        assertEquals(listOf("A"), split("A; a ;A"))
        assertEquals(emptyList<String>(), split(null))
        assertEquals(emptyList<String>(), split("  "))
    }

    @Test
    fun `artist split never breaks names that contain ampersands commas or bare slashes`() {
        fun split(raw: String) = ArtistName.split(raw).map { it.display }
        assertEquals(listOf("Simon & Garfunkel"), split("Simon & Garfunkel"))
        assertEquals(listOf("Earth, Wind & Fire"), split("Earth, Wind & Fire"))
        assertEquals(listOf("AC/DC"), split("AC/DC"))
        assertEquals(listOf("Daft Punk"), split("Daft Punk"))
        assertEquals(listOf("Left Foot"), split("Left Foot"))
    }

    @Test
    fun `track artists come from the one split rule`() {
        assertEquals(listOf(ArtistName.of("X"), ArtistName.of("Y")), track(1, "t", artist = "X; Y").artists)
        assertEquals(emptyList<ArtistName>(), track(1, "t").artists)
    }
}
