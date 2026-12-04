package com.listen.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.listen.domain.ArtKey
import com.listen.domain.AudioFormat
import com.listen.domain.AudioPath
import com.listen.domain.BlacklistRule
import com.listen.domain.FolderPath
import com.listen.domain.Track
import com.listen.domain.TrackId

/** One MediaStore audio row. Identity is per file; there is deliberately no grouping column. */
@Entity(tableName = "track", indices = [Index("folder")])
internal data class TrackEntity(
    @PrimaryKey val id: Long,
    val volume: String,
    val relativePath: String,
    val displayName: String,
    /** [FolderPath.raw], so folder rules can be answered by prefix. */
    val folder: String,
    val title: String,
    val artist: String?,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val mime: String?,
    val size: Long,
    /** False while the row's volume is unmounted; the row and its playlist entries are kept. */
    val present: Boolean,
) {
    val path: AudioPath get() = AudioPath.of(volume, relativePath, displayName)
    val format: AudioFormat get() = AudioFormat.of(mime, displayName)

    fun toTrack(): Track = Track(
        id = TrackId(id),
        path = path,
        title = title,
        artist = artist,
        genre = genre,
        year = year,
        trackNumber = trackNumber,
        durationMs = durationMs,
        dateAddedSec = dateAddedSec,
        art = ArtKey(TrackId(id), dateModifiedSec),
        format = format,
    )
}

@Entity(tableName = "blacklist_rule", primaryKeys = ["kind", "key"])
internal data class BlacklistRuleEntity(val kind: String, val key: String) {
    /** Null for a row this version cannot parse; it is ignored rather than crashing the snapshot. */
    fun toRule(): BlacklistRule? = runCatching {
        when (kind) {
            FILE -> BlacklistRule.File(AudioPath.parse(key))
            FOLDER -> BlacklistRule.Folder(FolderPath.parse(key))
            else -> null
        }
    }.getOrNull()

    companion object {
        const val FILE = "file"
        const val FOLDER = "folder"

        fun of(rule: BlacklistRule) = when (rule) {
            is BlacklistRule.File -> BlacklistRuleEntity(FILE, rule.path.raw)
            is BlacklistRule.Folder -> BlacklistRuleEntity(FOLDER, rule.folder.raw)
        }
    }
}

@Entity(tableName = "playlist")
internal data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortIndex: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "playlist_entry",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId", "position"), Index("trackId")],
)
internal data class PlaylistEntryEntity(val playlistId: Long, val trackId: Long, val position: Int)

@Entity(
    tableName = "favorite",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
)
internal data class FavoriteEntity(@PrimaryKey val trackId: Long, val likedAt: Long)

/** Single row (id 0), overwritten whole. Arrays are packed by [SnapshotCodec]. */
@Entity(tableName = "playback_snapshot")
internal class PlaybackSnapshotEntity(
    @PrimaryKey val id: Int = 0,
    val entries: ByteArray,
    val original: ByteArray?,
    val currentIndex: Int,
    val positionMs: Long,
    val mode: String,
    val sleepDeadlineMs: Long?,
    val sleepBootId: Long?,
)

internal enum class JournalStage {
    /** Temp files exist; the original is untouched. */
    Edited,

    /** The original may be truncated; the edited copy (or backup) must be written back. */
    Writing,
}

@Entity(tableName = "edit_journal")
internal data class EditJournalEntity(
    @PrimaryKey val trackId: Long,
    val uri: String,
    val backupPath: String,
    val editedPath: String,
    val stage: JournalStage,
    /** Filesystem path for MediaScannerConnection, when MediaStore reported one. */
    val dataPath: String?,
)
