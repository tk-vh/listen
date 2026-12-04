package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFormatTest {
    @Test
    fun `extension decides when mime is ambiguous`() {
        assertEquals(AudioFormat.Opus, AudioFormat.of("audio/ogg", "track.opus"))
        assertEquals(AudioFormat.Ogg, AudioFormat.of("audio/ogg", "track.ogg"))
        assertEquals(AudioFormat.Flac, AudioFormat.of(null, "TRACK.FLAC"))
    }

    @Test
    fun `mime is the fallback when the extension is unknown`() {
        assertEquals(AudioFormat.Mp3, AudioFormat.of("audio/mpeg", "track"))
        assertEquals(AudioFormat.M4a, AudioFormat.of("audio/mp4; codecs=mp4a", "track.bin"))
        assertEquals(AudioFormat.Other, AudioFormat.of("audio/x-unknown", "track.xyz"))
        assertEquals(AudioFormat.Other, AudioFormat.of(null, "track"))
    }

    @Test
    fun `only formats the tag codec can write are tag writable`() {
        assertTrue(AudioFormat.Mp3.tagWritable)
        assertTrue(AudioFormat.Flac.tagWritable)
        assertFalse(AudioFormat.Opus.tagWritable)
        assertFalse(AudioFormat.Other.tagWritable)
    }
}
