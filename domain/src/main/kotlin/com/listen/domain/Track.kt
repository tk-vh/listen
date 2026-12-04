package com.listen.domain

/** Format registry: the single place that says what can be tag-edited. */
enum class AudioFormat(val tagWritable: Boolean, private val extensions: Set<String>, private val mimes: Set<String>) {
    Mp3(true, setOf("mp3"), setOf("audio/mpeg", "audio/mp3", "audio/mpeg3")),
    Flac(true, setOf("flac"), setOf("audio/flac", "audio/x-flac")),
    M4a(true, setOf("m4a", "mp4", "m4b"), setOf("audio/mp4", "audio/x-m4a", "audio/m4a")),
    Ogg(true, setOf("ogg", "oga"), setOf("audio/ogg", "application/ogg", "audio/vorbis")),
    Opus(false, setOf("opus"), setOf("audio/opus")),
    Wav(true, setOf("wav"), setOf("audio/wav", "audio/x-wav", "audio/wave")),
    Aiff(true, setOf("aif", "aiff"), setOf("audio/aiff", "audio/x-aiff")),
    Other(false, emptySet(), emptySet());

    companion object {
        /** Extension wins over MIME because MediaStore reports Ogg Opus as "audio/ogg". */
        fun of(mime: String?, displayName: String): AudioFormat {
            val extension = displayName.substringAfterLast('.', "").lowercase()
            val normalizedMime = mime?.lowercase()?.substringBefore(';')?.trim()
            return entries.firstOrNull { extension in it.extensions }
                ?: entries.firstOrNull { normalizedMime in it.mimes }
                ?: Other
        }
    }
}

/**
 * A playable audio file as the UI sees it.
 * Deliberately has no album field: no sort, group, tab or route can be built on one.
 */
data class Track(
    val id: TrackId,
    val path: AudioPath,
    /** Never blank; the scanner falls back to the file name without extension. */
    val title: String,
    /** Raw tag value; null means unknown. */
    val artist: String?,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val dateAddedSec: Long,
    val art: ArtKey,
    val format: AudioFormat,
) {
    val artists: List<ArtistName> = ArtistName.split(artist)
}
