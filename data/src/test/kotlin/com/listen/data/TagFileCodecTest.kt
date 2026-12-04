package com.listen.data

import com.listen.domain.Artwork
import com.listen.domain.AudioFormat
import com.listen.domain.Edit
import com.listen.domain.TagFailure
import com.listen.domain.TagPatch
import com.listen.domain.TextField
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.id3.ID3v23Frame
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import java.io.File

@RunWith(Parameterized::class)
class TagFileCodecTest(private val name: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats() = listOf("mp3", "wav", "flac")
    }

    @get:Rule
    val temp = TemporaryFolder()

    private val format = AudioFormat.of(null, "x.$name")

    private fun fixture(): File {
        val file = temp.newFile("song.$name")
        return when (name) {
            "mp3" -> AudioFixtures.mp3(file)
            "wav" -> AudioFixtures.wav(file)
            else -> AudioFixtures.flac(file)
        }
    }

    private fun patch(vararg edits: Pair<TextField, Edit<String>>, artwork: Edit<Artwork> = Edit.Keep) =
        TagPatch(edits.toMap(), artwork)

    private fun File.roundTrip(patch: TagPatch): TagValues {
        TagFileCodec.write(this, format, patch)
        return TagFileCodec.read(this, format).also { assertTrue("re-read satisfies the patch", TagFileCodec.satisfies(it, patch)) }
    }

    @Test
    fun setWritesEveryTextField() {
        val values = fixture().roundTrip(
            patch(
                TextField.Title to Edit.Set("Paranoid Android"),
                TextField.Artist to Edit.Set("Radiohead"),
                TextField.Album to Edit.Set("OK Computer"),
                TextField.Genre to Edit.Set("Rock"),
                TextField.Year to Edit.Set("1997"),
                TextField.TrackNumber to Edit.Set("2/12"),
                TextField.DiscNumber to Edit.Set("1"),
                TextField.Composer to Edit.Set("Thom Yorke"),
                TextField.Comment to Edit.Set("line one\nline two"),
                TextField.Lyrics to Edit.Set("Please could you stop the noise"),
            ),
        )
        assertEquals("Paranoid Android", values.text[TextField.Title])
        assertEquals("Radiohead", values.text[TextField.Artist])
        assertEquals("OK Computer", values.text[TextField.Album])
        assertEquals("Rock", values.text[TextField.Genre])
        assertEquals("1997", values.text[TextField.Year])
        assertEquals(listOf(2, 12), values.text[TextField.TrackNumber]?.split('/')?.map { it.toInt() })
        assertEquals("Thom Yorke", values.text[TextField.Composer])
        assertEquals("line one\nline two", values.text[TextField.Comment])
    }

    @Test
    fun txxxLyricsAreReadAsFallback() {
        if (name != "mp3") return
        val file = fixture()
        val audio = AudioFileIO.readAs(file, "mp3") as MP3File
        val tag = ID3v23Tag()
        audio.setID3v2Tag(tag)
        tag.addField(
            ID3v23Frame("TXXX").apply {
                setBody(
                    FrameBodyTXXX().apply {
                        description = "USLT"
                        text = "[00:01]txxx line"
                    },
                )
            },
        )
        audio.commit()
        assertEquals("[00:01]txxx line", TagFileCodec.readLyrics(file, AudioFormat.Mp3))
    }

    @Test
    fun multiLineSyncedLyricsSurviveTheFile() {
        val lrc = "[ar:Radiohead]\n[00:01.50]Please could you stop the noise\n[00:04.25]I'm trying to get some rest"
        val values = fixture().roundTrip(patch(TextField.Lyrics to Edit.Set(lrc)))
        assertEquals(lrc, values.text[TextField.Lyrics])
    }

    @Test
    fun keepLeavesUntouchedFieldsAndClearRemoves() {
        val file = fixture()
        file.roundTrip(
            patch(
                TextField.Title to Edit.Set("Airbag"),
                TextField.Artist to Edit.Set("Radiohead"),
                TextField.Album to Edit.Set("OK Computer"),
                TextField.TrackNumber to Edit.Set("1/12"),
            ),
        )
        val values = file.roundTrip(
            patch(TextField.Artist to Edit.Clear, TextField.Genre to Edit.Set("Alternative"), TextField.TrackNumber to Edit.Set("4")),
        )
        assertEquals("Airbag", values.text[TextField.Title])
        assertEquals("OK Computer", values.text[TextField.Album])
        assertNull(values.text[TextField.Artist])
        assertEquals("Alternative", values.text[TextField.Genre])
        assertEquals("4", values.text[TextField.TrackNumber])
    }

    @Test
    fun applyingTheSamePatchTwiceConverges() {
        val file = fixture()
        val patch = patch(TextField.Title to Edit.Set("Lucky"), TextField.Year to Edit.Set("1997"))
        file.roundTrip(patch)
        val once = file.readBytes()
        file.roundTrip(patch)
        assertArrayEquals(once, file.readBytes())
    }

    @Test
    fun artworkEmbedsAndClearsWithoutTouchingText() {
        val file = fixture()
        val embedded = file.roundTrip(
            patch(TextField.Title to Edit.Set("Exit Music"), artwork = Edit.Set(Artwork(AudioFixtures.png, "image/png"))),
        )
        assertArrayEquals(AudioFixtures.png, embedded.artwork)

        val cleared = file.roundTrip(patch(artwork = Edit.Clear))
        assertFalse(cleared.hasArtwork)
        assertEquals("Exit Music", cleared.text[TextField.Title])
    }

    @Test
    fun satisfiesRejectsAFileThatDoesNotShowThePatch() {
        val file = fixture()
        file.roundTrip(patch(TextField.Title to Edit.Set("Karma Police")))
        val values = TagFileCodec.read(file, format)
        assertFalse(TagFileCodec.satisfies(values, patch(TextField.Title to Edit.Set("No Surprises"))))
        assertFalse(TagFileCodec.satisfies(values, patch(TextField.Title to Edit.Clear)))
        assertFalse(TagFileCodec.satisfies(values, patch(artwork = Edit.Set(Artwork(AudioFixtures.png, "image/png")))))
    }

    @Test
    fun indexWriteThroughUsesReReadTags() {
        val file = fixture()
        val values = file.roundTrip(
            patch(TextField.Title to Edit.Set("Let Down"), TextField.Year to Edit.Set("1997"), TextField.TrackNumber to Edit.Set("5/12")),
        )
        val row = values.applyTo(ScanDifferTest.row(7, displayName = "song.$name", title = "old"), dateModifiedSec = 99, size = file.length())
        assertEquals("Let Down", row.title)
        assertEquals(1997, row.year)
        assertEquals(5, row.trackNumber)
        assertNull(row.artist)
        assertEquals(99, row.dateModifiedSec)
    }
}

class TagFailureMappingTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file = FileState(exists = true, format = AudioFormat.Mp3, version = 100, writable = true, size = 5_000_000)
    private val roomy = 1L shl 40

    @Test
    fun readyFileHasNoFailure() {
        assertNull(Preflight.check(file, expectedVersion = 100, stagingFreeBytes = roomy, artworkBytes = 0))
        assertNull(Preflight.check(file, expectedVersion = null, stagingFreeBytes = roomy, artworkBytes = 0))
    }

    @Test
    fun fileModifiedSinceLoadIsChangedElsewhere() {
        assertEquals(TagFailure.ChangedElsewhere, Preflight.check(file, expectedVersion = 90, stagingFreeBytes = roomy, artworkBytes = 0))
    }

    @Test
    fun failuresAreReportedInPriorityOrder() {
        assertEquals(TagFailure.FileMissing, Preflight.check(file.copy(exists = false, format = AudioFormat.Opus), 90, 0, 0))
        assertEquals(
            TagFailure.UnsupportedFormat(AudioFormat.Opus),
            Preflight.check(file.copy(format = AudioFormat.Opus), expectedVersion = 90, stagingFreeBytes = 0, artworkBytes = 0),
        )
        assertEquals(TagFailure.ReadOnly, Preflight.check(file.copy(writable = false), 100, 0, 0))
        assertEquals(TagFailure.OutOfSpace, Preflight.check(file, 100, stagingFreeBytes = 2 * file.size, artworkBytes = 0))
    }

    @Test
    fun volumeMustHoldTheGrowthOnly() {
        assertTrue(Preflight.fitsOnVolume(originalSize = 5_000_000, editedSize = 5_100_000, volumeFreeBytes = 2_000_000))
        assertFalse(Preflight.fitsOnVolume(originalSize = 5_000_000, editedSize = 7_000_000, volumeFreeBytes = 2_000_000))
        assertTrue(Preflight.fitsOnVolume(originalSize = 5_000_000, editedSize = 7_000_000, volumeFreeBytes = null))
    }

    @Test
    fun formatsWithoutTagSupportAreUnsupported() {
        val opus = temp.newFile("voice.opus").apply { writeBytes(ByteArray(64)) }
        val error = runCatching { TagFileCodec.read(opus, AudioFormat.Opus) }.exceptionOrNull()!!
        assertEquals(TagFailure.UnsupportedFormat(AudioFormat.Opus), TagFileCodec.failureOf(error, AudioFormat.Opus))
    }

    @Test
    fun garbageWithAnAudioExtensionIsUnsupported() {
        val fake = temp.newFile("fake.mp3").apply { writeBytes(ByteArray(4096) { 0x41 }) }
        val error = runCatching { TagFileCodec.read(fake, AudioFormat.Mp3) }.exceptionOrNull()!!
        assertEquals(TagFailure.UnsupportedFormat(AudioFormat.Mp3), TagFileCodec.failureOf(error, AudioFormat.Mp3))
    }

    @Test
    fun missingFileAndFullDiskMapToTheirFailures() {
        val missing = runCatching { TagFileCodec.read(File(temp.root, "gone.mp3"), AudioFormat.Mp3) }.exceptionOrNull()!!
        assertEquals(TagFailure.FileMissing, TagFileCodec.failureOf(missing, AudioFormat.Mp3))
        assertEquals(TagFailure.OutOfSpace, TagFileCodec.failureOf(java.io.IOException("write failed: ENOSPC (No space left on device)"), AudioFormat.Mp3))
        assertTrue(TagFileCodec.failureOf(IllegalStateException("boom"), AudioFormat.Mp3) is TagFailure.Io)
    }
}
