package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsTest {
    private fun synced(vararg lines: Pair<Long, String>) = Lyrics(lines.map { (at, text) -> LyricLine(at, text) }, synced = true)
    private fun plain(vararg lines: String) = Lyrics(lines.map { LyricLine(null, it) }, synced = false)

    @Test
    fun `null and blank input are empty`() {
        assertEquals(Lyrics.EMPTY, Lyrics.parse(null))
        assertEquals(Lyrics.EMPTY, Lyrics.parse(""))
        assertEquals(Lyrics.EMPTY, Lyrics.parse("  \n\r\n\t "))
    }

    @Test
    fun `text without timestamps is plain, trimmed, without blank lines, in order`() {
        val lyrics = Lyrics.parse("  Is this the real life?\n\n   Is this just fantasy?  \n[Chorus]\n[Intro: Drake]\n")
        assertEquals(plain("Is this the real life?", "Is this just fantasy?", "[Chorus]", "[Intro: Drake]"), lyrics)
    }

    @Test
    fun `whole seconds and two or three digit fractions`() {
        val lyrics = Lyrics.parse("[00:05]five\n[00:12.34]twelve\n[01:02.345]sixty two\n[00:20.5]twenty\n[10:00:25]ten minutes")
        assertEquals(
            synced(5_000L to "five", 12_340L to "twelve", 20_500L to "twenty", 62_345L to "sixty two", 600_250L to "ten minutes"),
            lyrics,
        )
    }

    @Test
    fun `a line with several timestamps repeats at each`() {
        val lyrics = Lyrics.parse("[00:10][00:30] Chorus\n[00:20]Verse")
        assertEquals(synced(10_000L to "Chorus", 20_000L to "Verse", 30_000L to "Chorus"), lyrics)
    }

    @Test
    fun `positive offset shows lines sooner and negative later, never before zero`() {
        assertEquals(synced(0L to "a", 9_500L to "b"), Lyrics.parse("[offset:+500]\n[00:00.20]a\n[00:10]b"))
        assertEquals(synced(10_250L to "b"), Lyrics.parse("[00:10]b\n[offset:-250]"))
    }

    @Test
    fun `metadata tags are not lyrics`() {
        val raw = "[ar:Queen]\n[ti:Bohemian Rhapsody]\n[al:A Night at the Opera]\n[by:someone]\n[re:tool]\n[ve:1.0]\n[length: 05:55]\n[00:01]Mama"
        assertEquals(synced(1_000L to "Mama"), Lyrics.parse(raw))
        assertEquals(plain("Mama"), Lyrics.parse("[ar:Queen]\n[ti:Bohemian Rhapsody]\nMama"))
        assertEquals(Lyrics.EMPTY, Lyrics.parse("[ar:Queen]\n[ti:Bohemian Rhapsody]"))
    }

    @Test
    fun `untimed lines are dropped once any line is timed`() {
        assertEquals(synced(1_000L to "sung"), Lyrics.parse("A header line\n[00:01]sung\nstray"))
    }

    @Test
    fun `a timed blank line is kept so the highlight clears during a break`() {
        assertEquals(synced(1_000L to "sung", 4_000L to ""), Lyrics.parse("[00:01]sung\n[00:04]\n\n"))
    }

    @Test
    fun `windows and old mac line endings split lines`() {
        assertEquals(synced(1_000L to "one", 2_000L to "two", 3_000L to "three"), Lyrics.parse("[00:01]one\r\n[00:02]two\r[00:03]three\r\n"))
        assertEquals(plain("one", "two"), Lyrics.parse("one\r\n\r\ntwo\r\n"))
    }

    @Test
    fun `unsorted input is sorted by time`() {
        assertEquals(synced(1_000L to "a", 2_000L to "b", 3_000L to "c"), Lyrics.parse("[00:03]c\n[00:01]a\n[00:02]b"))
    }

    @Test
    fun `active line is the last one at or before the position`() {
        val lyrics = Lyrics.parse("[00:01]a\n[00:02]b\n[00:03]c")
        assertEquals(-1, lyrics.activeIndex(0))
        assertEquals(-1, lyrics.activeIndex(999))
        assertEquals(0, lyrics.activeIndex(1_000))
        assertEquals(0, lyrics.activeIndex(1_999))
        assertEquals(1, lyrics.activeIndex(2_000))
        assertEquals(2, lyrics.activeIndex(3_000))
        assertEquals(2, lyrics.activeIndex(Long.MAX_VALUE))
    }

    @Test
    fun `plain and empty lyrics have no active line`() {
        assertEquals(-1, Lyrics.parse("just words").activeIndex(5_000))
        assertEquals(-1, Lyrics.EMPTY.activeIndex(0))
    }
}
