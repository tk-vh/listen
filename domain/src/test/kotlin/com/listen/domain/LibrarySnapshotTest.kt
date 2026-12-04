package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LibrarySnapshotTest {
    private fun build(tracks: List<Track>, rules: List<BlacklistRule> = emptyList()) =
        LibrarySnapshot.build(tracks, rules, Locale.US)

    private fun List<Track>.titles() = map { it.title }

    private val byTitle = Ordering.Sorted(TrackSort(SortKey.Title))

    @Test
    fun `file rule hides exactly that file`() {
        val a = track(1, "A")
        val b = track(2, "B")
        val snap = build(listOf(a, b), listOf(BlacklistRule.File(a.path)))
        assertEquals(listOf(b), snap.visible)
        assertEquals(listOf(HiddenTrack(a, BlacklistRule.File(a.path))), snap.hidden)
        assertNull(snap[a.id])
        assertEquals(b, snap[b.id])
    }

    @Test
    fun `folder rule hides nested folders but not siblings with the same prefix`() {
        val top = track(1, "Top", folder = "Recordings")
        val nested = track(2, "Nested", folder = "Recordings/2024")
        val sibling = track(3, "Sibling", folder = "Recordings2")
        val rule = BlacklistRule.Folder(FolderPath.of("external_primary", "Recordings"))
        val snap = build(listOf(top, nested, sibling), listOf(rule))
        assertEquals(listOf("Sibling"), snap.visible.titles())
        assertEquals(setOf(top, nested), snap.hidden.map { it.track }.toSet())
        assertTrue(snap.hidden.all { it.by == rule })
    }

    @Test
    fun `rules are a set and survive with no matching tracks`() {
        val rule = BlacklistRule.Folder(FolderPath.of("external_primary", "Empty"))
        val snap = build(listOf(track(1, "A")), listOf(rule, rule))
        assertEquals(listOf(rule), snap.rules)
        assertEquals(1, snap.visible.size)
    }

    @Test
    fun `rebuilding without the rule restores the track everywhere`() {
        val a = track(1, "A", artist = "X")
        val rule = BlacklistRule.File(a.path)
        assertTrue(build(listOf(a), listOf(rule)).artists.isEmpty())
        val restored = build(listOf(a))
        assertEquals(listOf(a), restored.resolve(listOf(a.id)))
        assertEquals(1, restored.artists.single().trackCount)
    }

    @Test
    fun `resolve keeps order and drops hidden and unknown ids`() {
        val a = track(1, "A")
        val b = track(2, "B")
        val c = track(3, "C")
        val snap = build(listOf(a, b, c), listOf(BlacklistRule.File(b.path)))
        assertEquals(listOf(c, a), snap.resolve(ids(3, 2, 99, 1)))
    }

    @Test
    fun `visible tracks are in case-insensitive title order with id tie-break`() {
        val snap = build(listOf(track(3, "beta"), track(1, "Alpha"), track(4, "alpha"), track(2, "Gamma")))
        assertEquals(listOf("Alpha", "alpha", "beta", "Gamma"), snap.visible.titles())
    }

    @Test
    fun `duplicate track ids keep the first occurrence`() {
        val snap = build(listOf(track(1, "First"), track(1, "Second")))
        assertEquals(listOf("First"), snap.visible.titles())
    }

    @Test
    fun `blank query returns every visible track in the requested order`() {
        val snap = build(listOf(track(1, "B"), track(2, "A")))
        assertEquals(listOf("A", "B"), snap.query("   ", byTitle).titles())
        assertEquals(listOf("B", "A"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Title, descending = true))).titles())
    }

    @Test
    fun `query ands tokens across fields ignoring case and accents`() {
        val snap = build(
            listOf(
                track(1, "Café del Mar", artist = "Energy 52", genre = "Trance"),
                track(2, "Cafe Society", artist = "Someone"),
                track(3, "Other", artist = "Energy Flash"),
            ),
        )
        assertEquals(listOf("Café del Mar", "Cafe Society"), snap.query("CAFE", byTitle).titles())
        assertEquals(listOf("Café del Mar"), snap.query("cafe energy", byTitle).titles())
        assertEquals(listOf("Café del Mar"), snap.query("trance", byTitle).titles())
        assertEquals(emptyList<String>(), snap.query("cafe flash", byTitle).titles())
    }

    @Test
    fun `query matches file names`() {
        val snap = build(listOf(track(1, "Untitled", file = "demo_take3.wav")))
        assertEquals(listOf("Untitled"), snap.query("take3", byTitle).titles())
    }

    @Test
    fun `query ranks title prefix then title contains then other fields, each tier sorted`() {
        val snap = build(
            listOf(
                track(1, "Zed Love", artist = "Nobody"),
                track(2, "Loved Ones"),
                track(3, "Another Love"),
                track(4, "Plain", artist = "Love Inc"),
                track(5, "Lovely Day"),
            ),
        )
        assertEquals(
            listOf("Loved Ones", "Lovely Day", "Another Love", "Zed Love", "Plain"),
            snap.query("love", byTitle).titles(),
        )
    }

    @Test
    fun `unknown artist sorts last in both directions`() {
        val snap = build(listOf(track(1, "A", artist = null), track(2, "B", artist = "Zed"), track(3, "C", artist = "Abe")))
        assertEquals(listOf("C", "B", "A"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Artist))).titles())
        assertEquals(listOf("B", "C", "A"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Artist, true))).titles())
    }

    @Test
    fun `year and genre sorts put missing values last`() {
        val tracks = listOf(
            track(1, "Old", year = 1970, genre = "Rock"),
            track(2, "New", year = 2020, genre = "ambient"),
            track(3, "Undated"),
        )
        val snap = build(tracks)
        assertEquals(listOf("New", "Old", "Undated"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Year, true))).titles())
        assertEquals(listOf("Old", "New", "Undated"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Year))).titles())
        assertEquals(listOf("New", "Old", "Undated"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Genre))).titles())
    }

    @Test
    fun `ties on the sort key fall back to ascending title even when descending`() {
        val snap = build(listOf(track(1, "B", dateAddedSec = 5), track(2, "A", dateAddedSec = 5), track(3, "C", dateAddedSec = 9)))
        assertEquals(listOf("C", "A", "B"), snap.query("", Ordering.Sorted(TrackSort(SortKey.DateAdded, true))).titles())
    }

    @Test
    fun `duration and file name sorts`() {
        val snap = build(
            listOf(
                track(1, "Long", durationMs = 300_000, file = "b.mp3"),
                track(2, "Short", durationMs = 60_000, file = "c.mp3"),
                track(3, "Mid", durationMs = 120_000, file = "a.mp3"),
            ),
        )
        assertEquals(listOf("Short", "Mid", "Long"), snap.query("", Ordering.Sorted(TrackSort(SortKey.Duration))).titles())
        assertEquals(listOf("Mid", "Long", "Short"), snap.query("", Ordering.Sorted(TrackSort(SortKey.FileName))).titles())
    }

    @Test
    fun `ordered keeps manual order and sorts only visible tracks`() {
        val a = track(1, "A", durationMs = 3)
        val b = track(2, "B", durationMs = 1)
        val c = track(3, "C", durationMs = 2)
        val snap = build(listOf(a, b, c), listOf(BlacklistRule.File(c.path)))
        val playlist = listOf(b, a)
        assertSame(playlist, snap.ordered(playlist, Ordering.Manual))
        assertEquals(listOf(b, a), snap.ordered(listOf(a, c, b), Ordering.Sorted(TrackSort(SortKey.Duration))))
    }

    @Test
    fun `artists split credits, count visible tracks and sort by name`() {
        val hidden = track(4, "Hidden", artist = "Zara", folder = "Junk")
        val snap = build(
            listOf(
                track(1, "One", artist = "beta; Alpha"),
                track(2, "Two", artist = "Alpha feat. Gamma"),
                track(3, "Three"),
                hidden,
            ),
            listOf(BlacklistRule.Folder(FolderPath.of("external_primary", "Junk"))),
        )
        assertEquals(listOf("Alpha" to 2, "beta" to 1, "Gamma" to 1), snap.artists.map { it.name.display to it.trackCount })
        assertEquals(listOf("One", "Two"), snap.tracksBy(ArtistName.of("ALPHA")).titles())
        assertEquals(emptyList<Track>(), snap.tracksBy(ArtistName.of("Zara")))
        assertEquals(ArtKey(TrackId(1), 0), snap.artists.first().cover)
    }

    @Test
    fun `rulesFor makes one file rule per visible selected track`() {
        val a = track(1, "A")
        val b = track(2, "B")
        val snap = build(listOf(a, b), listOf(BlacklistRule.File(b.path)))
        assertEquals(listOf(BlacklistRule.File(a.path)), snap.rulesFor(ids(1, 1, 2, 99)))
    }

    @Test
    fun `empty snapshot answers every question with nothing`() {
        val empty = LibrarySnapshot.Empty
        assertTrue(empty.visible.isEmpty())
        assertTrue(empty.query("x", byTitle).isEmpty())
        assertTrue(empty.artists.isEmpty())
        assertNull(empty[TrackId(1)])
    }
}
