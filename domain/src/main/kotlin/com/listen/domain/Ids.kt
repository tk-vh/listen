package com.listen.domain

/** MediaStore `_ID`. Can change if MediaStore re-indexes; the scanner remaps by path. */
@JvmInline
value class TrackId(val raw: Long)

@JvmInline
value class PlaylistId(val raw: Long)

/** Unique per queue slot, so the same track can be queued twice and list keys stay stable. */
@JvmInline
value class QueueEntryId(val raw: Long) {
    companion object {
        /** Sentinel for allocation-free audio-thread code, where a nullable value class would box. */
        val None = QueueEntryId(-1)
    }
}

/**
 * Volume-qualified folder, always ending in '/' unless it is a volume root:
 * "external_primary:Music/Live/". Folder rules match by prefix, so "Music/" also covers "Music/Live/".
 */
@JvmInline
value class FolderPath internal constructor(val raw: String) {
    val volume: String get() = raw.substringBefore(':')
    val relativePath: String get() = raw.substringAfter(':')

    operator fun contains(path: AudioPath): Boolean = path.raw.startsWith(raw)

    companion object {
        /** Normalizes separators and drops empty segments, so "Music//Live" and "/Music/Live/" are equal. */
        fun of(volume: String, relativePath: String): FolderPath {
            val v = volume.trim()
            require(v.isNotEmpty() && ':' !in v) { "invalid volume: '$volume'" }
            val segments = relativePath.replace('\\', '/').split('/').filter { it.isNotEmpty() }
            return FolderPath(v + ":" + segments.joinToString("") { "$it/" })
        }

        /** Inverse of [raw], for values read back from storage. */
        fun parse(raw: String): FolderPath {
            require(':' in raw) { "not a folder path: '$raw'" }
            return of(raw.substringBefore(':'), raw.substringAfter(':'))
        }
    }
}

/** Volume-qualified file path. Stable across MediaStore id churn, so file rules key on it. */
@JvmInline
value class AudioPath private constructor(val raw: String) {
    val folder: FolderPath get() = FolderPath(raw.substring(0, maxOf(raw.lastIndexOf('/'), raw.indexOf(':')) + 1))
    val fileName: String get() = raw.substring(maxOf(raw.lastIndexOf('/'), raw.indexOf(':')) + 1)

    /**
     * This file under [name] in the same folder, or null when MediaStore would not keep [name] as
     * typed (hidden, reserved characters, over the file system's byte limit) or the extension
     * changes, which would change the format the file is indexed as.
     */
    fun renamed(name: String): AudioPath? {
        val valid = name.substringBeforeLast('.').isNotBlank() &&
            !name.startsWith('.') &&
            name.none { it < ' ' || it == '\u007f' || it in RESERVED } &&
            name.encodeToByteArray().size <= MAX_NAME_BYTES &&
            name.substringAfterLast('.', "").equals(fileName.substringAfterLast('.', ""), ignoreCase = true)
        return if (valid) AudioPath(folder.raw + name) else null
    }

    companion object {
        private const val MAX_NAME_BYTES = 255

        /** Characters MediaStore replaces with '_' when it moves a file. */
        private const val RESERVED = "\"*/:<>?\\|"

        fun of(volume: String, relativePath: String, displayName: String): AudioPath {
            require(displayName.isNotBlank() && '/' !in displayName && '\\' !in displayName) {
                "invalid file name: '$displayName'"
            }
            return AudioPath(FolderPath.of(volume, relativePath).raw + displayName)
        }

        /** Inverse of [raw], for values read back from storage. */
        fun parse(raw: String): AudioPath {
            require(':' in raw) { "not an audio path: '$raw'" }
            val rest = raw.substringAfter(':')
            return of(raw.substringBefore(':'), rest.substringBeforeLast('/', ""), rest.substringAfterLast('/'))
        }
    }
}

/** Case-, accent- and whitespace-insensitive identity; [display] keeps the first spelling seen. */
class ArtistName private constructor(val display: String, val key: String) {
    override fun equals(other: Any?) = other is ArtistName && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = display

    companion object {
        // Never split on '&', ',' or an unspaced '/': "Simon & Garfunkel" and "AC/DC" are one artist.
        private val separators = Regex(
            "\\s*(?:;|\u0000|\\s/\\s|\\s(?:feat\\.?|ft\\.?|featuring)\\s)\\s*",
            RegexOption.IGNORE_CASE,
        )

        fun of(display: String): ArtistName {
            val clean = collapseWhitespace(display)
            require(clean.isNotEmpty()) { "blank artist name" }
            return ArtistName(clean, fold(clean))
        }

        /** The one artist-splitting rule, shared by artist lists and quick-create. */
        fun split(raw: String?): List<ArtistName> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(separators).filter { it.isNotBlank() }.map(::of).distinct()
        }
    }
}

/** Image cache key. [version] is the file's dateModified, so a cover-art edit busts the cache. */
data class ArtKey(val track: TrackId, val version: Long)
