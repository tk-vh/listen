package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionIndexTest {
    @Test
    fun `title sections fold accents and send non-letters to hash`() {
        val rows = listOf(track(1, "2Pac Song"), track(2, "(Intro)"), track(3, "apple"), track(4, "Ápice"), track(5, "Banana"))
        val index = SectionIndex.of(rows, SortKey.Title)
        assertEquals(listOf("#", "A", "B"), index.labels)
        assertEquals(listOf(0, 2, 4), index.firstRows)
    }

    @Test
    fun `sectionAt finds the section containing a row`() {
        val index = SectionIndex.of(listOf(track(1, "A1"), track(2, "A2"), track(3, "B1"), track(4, "C1")), SortKey.Title)
        assertEquals(listOf(0, 0, 1, 2), (0..3).map(index::sectionAt))
        assertEquals(-1, SectionIndex.None.sectionAt(0))
    }

    @Test
    fun `artist sections put unknown artists under hash`() {
        val index = SectionIndex.of(listOf(track(1, "x", artist = "Mia"), track(2, "y", artist = null)), SortKey.Artist)
        assertEquals(listOf("M", "#"), index.labels)
    }

    @Test
    fun `year sections are decades and numeric keys without letters get none`() {
        val rows = listOf(track(1, "a", year = 1994), track(2, "b", year = 1999), track(3, "c", year = 2003))
        assertEquals(listOf("1990s", "2000s"), SectionIndex.of(rows, SortKey.Year).labels)
        assertEquals(SectionIndex.None, SectionIndex.of(rows, SortKey.Duration))
        assertEquals(SectionIndex.None, SectionIndex.of(rows, SortKey.DateAdded))
    }

    @Test
    fun `file name sections follow the file name`() {
        val index = SectionIndex.of(listOf(track(1, "Zed", file = "a.mp3")), SortKey.FileName)
        assertEquals(listOf("A"), index.labels)
    }
}

class PlaylistTest {
    @Test
    fun `playlist names are trimmed, collapsed and bounded`() {
        assertEquals("Road Trip", PlaylistName.parse("  Road   Trip ")?.raw)
        assertNull(PlaylistName.parse("   "))
        assertEquals(100, PlaylistName.parse("x".repeat(100))?.raw?.length)
        assertNull(PlaylistName.parse("x".repeat(101)))
    }

    @Test
    fun `only custom playlists in manual order can be reordered`() {
        fun content(ref: PlaylistRef, ordering: Ordering) = PlaylistContent(ref, "n", emptyList(), ordering)
        assertTrue(content(PlaylistRef.Custom(PlaylistId(1)), Ordering.Manual).canReorder)
        assertFalse(content(PlaylistRef.Custom(PlaylistId(1)), Ordering.Sorted(TrackSort(SortKey.Title))).canReorder)
        assertFalse(content(PlaylistRef.AllSongs, Ordering.Manual).canReorder)
        assertFalse(content(PlaylistRef.Favorites, Ordering.Manual).canReorder)
    }
}

class ThemeTest {
    @Test
    fun `dynamic is offered and honored only on API 31 and later`() {
        assertFalse(SchemeId.Dynamic in ThemeChoice.available(30))
        assertTrue(SchemeId.Dynamic in ThemeChoice.available(31))
        assertEquals(SchemeId.Classic, ThemeChoice(SchemeId.Dynamic).resolve(30, systemDark = false).scheme)
        assertEquals(SchemeId.Dynamic, ThemeChoice(SchemeId.Dynamic).resolve(31, systemDark = false).scheme)
    }

    @Test
    fun `brightness resolves against the system setting`() {
        assertEquals(ResolvedTheme(SchemeId.Forest, dark = true, trueBlack = false), ThemeChoice(SchemeId.Forest).resolve(26, systemDark = true))
        assertEquals(ResolvedTheme(SchemeId.Forest, dark = false, trueBlack = false), ThemeChoice(SchemeId.Forest).resolve(26, systemDark = false))
        assertEquals(ResolvedTheme(SchemeId.Paper, dark = false, trueBlack = false), ThemeChoice(SchemeId.Paper, Brightness.Light).resolve(26, systemDark = true))
        assertEquals(ResolvedTheme(SchemeId.Midnight, dark = true, trueBlack = true), ThemeChoice(SchemeId.Midnight, Brightness.Obsidian).resolve(26, systemDark = false))
    }
}

class ProgressTest {
    @Test
    fun `position extrapolates from the anchor at playback speed and clamps to duration`() {
        val p = Progress(positionMs = 10_000, atElapsedMs = 1_000, durationMs = 12_000, speed = 1f)
        assertEquals(10_500, p.positionAt(1_500))
        assertEquals(12_000, p.positionAt(9_000))
        assertEquals(11_000, p.copy(speed = 2f).positionAt(1_500))
        assertEquals(10_000, p.copy(speed = 0f).positionAt(50_000))
    }

    @Test
    fun `unknown duration does not clamp and position never goes negative`() {
        val p = Progress(positionMs = 100, atElapsedMs = 1_000, durationMs = -1, speed = 1f)
        assertEquals(5_100, p.positionAt(6_000))
        assertEquals(0, p.positionAt(0))
    }

    @Test
    fun `clock format switches to hours past an hour`() {
        assertEquals("0:00", formatClock(0))
        assertEquals("3:07", formatClock(187_999))
        assertEquals("59:59", formatClock(3_599_000))
        assertEquals("1:02:09", formatClock(3_729_000))
        assertEquals("0:00", formatClock(-5))
    }

    @Test
    fun `play mode cycles through all three states`() {
        assertEquals(PlayMode.RepeatOne, PlayMode.RepeatAll.next())
        assertEquals(PlayMode.Shuffle, PlayMode.RepeatOne.next())
        assertEquals(PlayMode.RepeatAll, PlayMode.Shuffle.next())
    }
}
