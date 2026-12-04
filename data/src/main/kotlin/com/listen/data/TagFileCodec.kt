package com.listen.data

import com.listen.domain.Artwork
import com.listen.domain.AudioFormat
import com.listen.domain.Edit
import com.listen.domain.TagFailure
import com.listen.domain.TagPatch
import com.listen.domain.TextField
import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.audio.exceptions.CannotReadException
import org.jaudiotagger.audio.exceptions.InvalidAudioFrameException
import org.jaudiotagger.audio.exceptions.ReadOnlyFileException
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.id3.ID3v11Tag
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.PictureTypes
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.mp4.Mp4TagField
import org.jaudiotagger.tag.mp4.field.Mp4TagCoverField
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentFieldKey
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.vorbiscomment.util.Base64Coder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

/** Tag contents as read from a file. Absent and blank values are null. */
internal class TagValues(val text: Map<TextField, String?>, val artwork: ByteArray?) {
    val hasArtwork: Boolean get() = artwork != null

    /** Write-through of the tag edit into the index row, used when MediaStore has not rescanned yet. */
    fun applyTo(row: TrackEntity, dateModifiedSec: Long, size: Long) = row.copy(
        title = text[TextField.Title] ?: row.displayName.substringBeforeLast('.', row.displayName),
        artist = text[TextField.Artist],
        genre = text[TextField.Genre],
        year = text[TextField.Year]?.take(4)?.toIntOrNull()?.takeIf { it in 1..9999 },
        trackNumber = text[TextField.TrackNumber]?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 },
        dateModifiedSec = dateModifiedSec,
        size = size,
    )

    companion object {
        /** What the index knows, for files the codec cannot open. */
        fun fromIndex(row: TrackEntity) = TagValues(
            TextField.entries.associateWith { field ->
                when (field) {
                    TextField.Title -> row.title
                    TextField.Artist -> row.artist
                    TextField.Genre -> row.genre
                    TextField.Year -> row.year?.toString()
                    TextField.TrackNumber -> row.trackNumber?.toString()
                    TextField.Album, TextField.DiscNumber, TextField.Composer, TextField.Comment, TextField.Lyrics -> null
                }
            },
            artwork = null,
        )
    }
}

/**
 * jaudiotagger behind a File-in, values-out surface. The only place that knows tag keys; Album is
 * mapped here as a raw text field and never leaves the tag sheet.
 */
internal object TagFileCodec {
    init {
        // Avoids javax.imageio, which Android lacks.
        TagOptionSingleton.getInstance().isAndroid = true
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    /** A number field stores "3/12" across two keys. */
    private class Keys(val main: FieldKey, val total: FieldKey? = null)

    private fun keys(field: TextField): Keys = when (field) {
        TextField.Title -> Keys(FieldKey.TITLE)
        TextField.Artist -> Keys(FieldKey.ARTIST)
        TextField.Album -> Keys(FieldKey.ALBUM)
        TextField.Genre -> Keys(FieldKey.GENRE)
        TextField.Year -> Keys(FieldKey.YEAR)
        TextField.TrackNumber -> Keys(FieldKey.TRACK, FieldKey.TRACK_TOTAL)
        TextField.DiscNumber -> Keys(FieldKey.DISC_NO, FieldKey.DISC_TOTAL)
        TextField.Composer -> Keys(FieldKey.COMPOSER)
        TextField.Comment -> Keys(FieldKey.COMMENT)
        TextField.Lyrics -> Keys(FieldKey.LYRICS)
    }

    /** jaudiotagger picks its reader by extension; this lets a temp copy or an odd file name still parse. */
    fun extension(format: AudioFormat): String? = when (format) {
        AudioFormat.Mp3 -> "mp3"
        AudioFormat.Flac -> "flac"
        AudioFormat.M4a -> "m4a"
        AudioFormat.Ogg -> "ogg"
        AudioFormat.Wav -> "wav"
        AudioFormat.Aiff -> "aif"
        AudioFormat.Opus, AudioFormat.Other -> null
    }

    fun read(file: File, format: AudioFormat): TagValues {
        val tag = open(file, format).tag
        return TagValues(
            text = TextField.entries.associateWith { field -> tag?.let { readField(it, keys(field)) } },
            artwork = tag?.let { runCatching { it.firstArtwork?.binaryData?.takeIf { bytes -> bytes.isNotEmpty() } }.getOrNull() },
        )
    }

    private val LYRICS_TXXX = setOf("USLT", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")

    /**
     * Standard LYRICS first, then the TXXX frame some taggers use for the same text. ffmpeg writes
     * lyrics as TXXX with the description "USLT", which FieldKey.LYRICS does not find.
     */
    fun readLyrics(file: File, format: AudioFormat): String? {
        val tag = open(file, format).tag ?: return null
        tag.firstValue(FieldKey.LYRICS)?.let { return it }
        val frames = runCatching { tag.getFields("TXXX") }.getOrDefault(emptyList())
        for (field in frames) {
            val body = (field as? AbstractID3v2Frame)?.body as? FrameBodyTXXX ?: continue
            if (body.description?.trim()?.uppercase() in LYRICS_TXXX) {
                body.text?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return null
    }

    /** Edits [file] in place. Fields the patch keeps are not touched. */
    fun write(file: File, format: AudioFormat, patch: TagPatch) {
        val audio = open(file, format)
        val tag = writableTag(audio)
        for (field in TextField.entries) {
            val keys = keys(field)
            when (val edit = patch.edit(field)) {
                Edit.Keep -> Unit
                Edit.Clear -> clear(tag, keys)
                is Edit.Set -> set(tag, keys, edit.value)
            }
        }
        when (val art = patch.artwork) {
            Edit.Keep -> Unit
            Edit.Clear -> tag.deleteArtworkField()
            is Edit.Set -> {
                tag.deleteArtworkField()
                setArtwork(tag, art.value)
            }
        }
        if (tag is Mp4Tag) dropUnreadableMp4Fields(tag)
        if (audio is MP3File && audio.hasID3v1Tag()) audio.setID3v1Tag(ID3v11Tag(audio.iD3v2Tag))
        audio.commit()
    }

    /**
     * JAudioTagger 3.0.1 cannot serialize an MP4 field whose data type it cannot identify,
     * notably a cover atom with an unrecognized image type. Keep covers whose bytes are a known
     * image format, drop the unreadable field, so the requested tags can still be written.
     */
    private fun dropUnreadableMp4Fields(tag: Mp4Tag) {
        val broken = tag.getFields().asSequence()
            .filterIsInstance<Mp4TagField>()
            .filter { runCatching { it.fieldType == null }.getOrDefault(false) }
            .toList()
        if (broken.isEmpty()) return
        val covers = broken.mapNotNull { field ->
            val data = (field as? Mp4TagCoverField)?.data ?: return@mapNotNull null
            data.takeIf(::knownImage)
        }
        broken.forEach { runCatching { tag.deleteField(it.id) } }
        covers.forEach { data -> runCatching { tag.setField(Mp4TagCoverField(data)) } }
    }

    private fun knownImage(data: ByteArray): Boolean {
        if (data.size < 4) return false
        return (data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) ||
            (data[0] == 0x89.toByte() && data[1] == 0x50.toByte()) ||
            (data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte()) ||
            (data[0] == 'B'.code.toByte() && data[1] == 'M'.code.toByte())
    }

    /**
     * FLAC and Vorbis build their picture block through Artwork.setImageFromData, which needs
     * javax.imageio and throws on Android; so their block is built here. Width and height are 0 (unknown).
     */
    private fun setArtwork(tag: Tag, art: Artwork) {
        val picture = MetadataBlockDataPicture(art.bytes, PictureTypes.DEFAULT_ID, art.mime, "", 0, 0, 0, 0)
        when (tag) {
            is FlacTag -> tag.setField(picture)
            is VorbisCommentTag -> tag.setField(
                tag.createField(VorbisCommentFieldKey.METADATA_BLOCK_PICTURE, String(Base64Coder.encode(picture.rawContent))),
            )
            else -> tag.setField(
                ArtworkFactory.getNew().apply {
                    binaryData = art.bytes
                    mimeType = art.mime
                    pictureType = PictureTypes.DEFAULT_ID
                },
            )
        }
    }

    /** True when [values] show every Set and Clear of [patch]. Numbers compare by value, so "03" is "3". */
    fun satisfies(values: TagValues, patch: TagPatch): Boolean {
        val textOk = TextField.entries.all { field ->
            val actual = values.text[field]
            when (val edit = patch.edit(field)) {
                Edit.Keep -> true
                Edit.Clear -> actual == null
                is Edit.Set -> when (field) {
                    TextField.TrackNumber, TextField.DiscNumber, TextField.Year -> numbers(actual) == numbers(edit.value)
                    else -> actual == edit.value
                }
            }
        }
        val artOk = when (val art = patch.artwork) {
            Edit.Keep -> true
            Edit.Clear -> values.artwork == null
            is Edit.Set -> values.artwork?.contentEquals(art.value.bytes) == true
        }
        return textOk && artOk
    }

    /** The one mapping from codec and IO errors to what the user is told. */
    fun failureOf(error: Throwable, format: AudioFormat): TagFailure = when (error) {
        is FileNotFoundException -> TagFailure.FileMissing
        is ReadOnlyFileException -> TagFailure.ReadOnly
        is SecurityException -> TagFailure.ReadOnly
        is CannotReadException, is InvalidAudioFrameException -> TagFailure.UnsupportedFormat(format)
        else -> {
            val message = generateSequence(error) { it.cause }.mapNotNull { it.message }.joinToString(": ")
            if (error is IOException && ("ENOSPC" in message || "No space left" in message)) {
                TagFailure.OutOfSpace
            } else {
                TagFailure.Io(message.ifEmpty { error.javaClass.simpleName })
            }
        }
    }

    private fun open(file: File, format: AudioFormat): AudioFile {
        if (!file.exists()) throw FileNotFoundException(file.path)
        val ext = extension(format) ?: throw CannotReadException("no tag support for $format")
        return AudioFileIO.readAs(file, ext)
    }

    /** MP3: an ID3v1-only file is upgraded with its values, so untouched fields survive. */
    private fun writableTag(audio: AudioFile): Tag {
        if (audio !is MP3File) return audio.tagOrCreateAndSetDefault
        audio.iD3v2Tag?.let { return it }
        val upgraded = audio.iD3v1Tag?.let(::ID3v23Tag) ?: ID3v23Tag()
        audio.setID3v2Tag(upgraded)
        return upgraded
    }

    private fun readField(tag: Tag, keys: Keys): String? {
        val main = tag.firstValue(keys.main) ?: return null
        val total = keys.total?.let { tag.firstValue(it) }?.takeIf { it != "0" }
        return if (total != null && '/' !in main) "$main/$total" else main
    }

    private fun Tag.firstValue(key: FieldKey): String? = runCatching { getFirst(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun clear(tag: Tag, keys: Keys) {
        tag.deleteField(keys.main)
        keys.total?.let { runCatching { tag.deleteField(it) } }
    }

    private fun set(tag: Tag, keys: Keys, value: String) {
        val total = keys.total
        if (total == null) {
            tag.setField(keys.main, value)
            return
        }
        val parts = value.split('/').map { it.trim() }
        tag.setField(keys.main, parts[0])
        val count = parts.getOrNull(1)
        if (count != null) tag.setField(total, count) else runCatching { tag.deleteField(total) }
    }

    private fun numbers(text: String?): List<Int?>? = text?.split('/')?.map { it.trim().toIntOrNull() }
}
