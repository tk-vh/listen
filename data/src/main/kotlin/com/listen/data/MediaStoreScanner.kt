package com.listen.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.listen.domain.FolderPath
import com.listen.domain.ScanReport
import java.io.File

/** A MediaStore row plus the legacy filesystem path, which only tag writes need. */
internal data class MediaRow(val entity: TrackEntity, val dataPath: String?)

internal fun trackUri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

/** Owns the MediaStore query, the diff against the index and the write of the result. */
internal class MediaStoreScanner(private val context: Context, private val tracks: TrackDao) {
    val resolver: ContentResolver = context.contentResolver

    fun canRead(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** API 29+ names; below that the primary volume plus mounted removable volumes by lowercased UUID. */
    fun volumes(): Set<String> =
        if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context) else legacyMountedVolumes()

    /**
     * Without read permission MediaStore answers with an empty list, which would read as "every file
     * was deleted"; so no permission means no scan. A volume whose query fails counts as unmounted.
     */
    suspend fun scan(): ScanReport {
        if (!canRead()) return ScanReport(0, 0, 0, 0)
        val scanned = ArrayList<TrackEntity>()
        val covered = HashSet<String>()
        if (Build.VERSION.SDK_INT >= 29) {
            for (volume in volumes()) {
                val rows = query(MediaStore.Audio.Media.getContentUri(volume), null, null) ?: continue
                covered += volume
                rows.mapTo(scanned) { it.entity }
            }
        } else {
            val rows = query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null)
            if (rows != null) {
                covered += volumes()
                rows.mapTo(scanned) { it.entity }
            }
        }
        val diff = ScanDiffer.diff(tracks.all(), scanned, covered)
        if (!diff.isEmpty) tracks.apply(diff)
        return ScanReport(diff.inserts.size, diff.updates.size, diff.remaps.size, diff.deletes.size)
    }

    fun queryOne(id: Long): MediaRow? =
        query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "${MediaStore.Audio.Media._ID} = ?", arrayOf(id.toString()))?.firstOrNull()

    /** Matches ignoring case, like the storage does. */
    fun queryAt(dataPath: String): MediaRow? =
        query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "${MediaStore.Audio.Media.DATA} = ? COLLATE NOCASE", arrayOf(dataPath))?.firstOrNull()

    private fun query(uri: Uri, selection: String?, args: Array<String>?): List<MediaRow>? {
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.SIZE)
            if (Build.VERSION.SDK_INT >= 29) {
                add(MediaStore.Audio.Media.VOLUME_NAME)
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= 30) add(MediaStore.Audio.Media.GENRE)
        }.toTypedArray()
        val cursor = resolver.query(uri, projection, selection, args, null) ?: return null
        return cursor.use { c ->
            val columns = Columns(c)
            val rows = ArrayList<MediaRow>(c.count)
            while (c.moveToNext()) columns.read(c)?.let(rows::add)
            rows
        }
    }

    private inner class Columns(c: Cursor) {
        val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val data = c.getColumnIndex(MediaStore.Audio.Media.DATA)
        val displayName = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
        val title = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
        val artist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
        val year = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
        val track = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
        val duration = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
        val dateAdded = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
        val dateModified = c.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
        val mime = c.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
        val size = c.getColumnIndex(MediaStore.Audio.Media.SIZE)
        val volume = c.getColumnIndex("volume_name")
        val relativePath = c.getColumnIndex("relative_path")
        val genre = c.getColumnIndex("genre")

        fun read(c: Cursor): MediaRow? {
            val dataPath = c.string(data)
            val location = location(c.string(volume), c.string(relativePath), c.string(displayName), dataPath) ?: return null
            val entity = MediaColumns.normalize(
                id = c.getLong(id),
                location = location,
                title = c.string(title),
                artist = c.string(artist),
                genre = c.string(genre),
                year = c.long(year),
                track = c.long(track),
                durationMs = c.long(duration),
                dateAddedSec = c.long(dateAdded),
                dateModifiedSec = c.long(dateModified),
                mime = c.string(mime),
                size = c.long(size),
            ) ?: return null
            return MediaRow(entity, dataPath)
        }
    }

    /** API 29+ reports volume and relative path; below that, both come from the legacy DATA path. */
    private fun location(volume: String?, relativePath: String?, displayName: String?, dataPath: String?): Location? {
        if (volume != null && relativePath != null && !displayName.isNullOrBlank()) return Location(volume, relativePath, displayName)
        val file = dataPath?.let(::File) ?: return null
        val name = displayName?.takeIf { it.isNotBlank() } ?: file.name
        val primary = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        val parent = (file.parent ?: return null) + "/"
        if (parent.startsWith(primary)) return Location(PRIMARY_VOLUME, parent.removePrefix(primary), name)
        val match = SECONDARY.matchEntire(parent) ?: return null
        return Location(match.groupValues[1].lowercase(), match.groupValues[2], name)
    }

    private fun legacyMountedVolumes(): Set<String> {
        val storage = context.getSystemService(StorageManager::class.java) ?: return setOf(PRIMARY_VOLUME)
        return storage.storageVolumes
            .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
            .mapNotNullTo(HashSet()) { if (it.isPrimary) PRIMARY_VOLUME else it.uuid?.lowercase() }
    }

    private companion object {
        const val PRIMARY_VOLUME = "external_primary"
        val SECONDARY = Regex("/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.*)")
    }
}

internal data class Location(val volume: String, val relativePath: String, val displayName: String)

/** Pure normalization of raw MediaStore values into a stored row. */
internal object MediaColumns {
    private const val UNKNOWN = "<unknown>"

    fun normalize(
        id: Long,
        location: Location,
        title: String?,
        artist: String?,
        genre: String?,
        year: Long?,
        track: Long?,
        durationMs: Long?,
        dateAddedSec: Long?,
        dateModifiedSec: Long?,
        mime: String?,
        size: Long?,
    ): TrackEntity? {
        val name = location.displayName.trim()
        if (name.isEmpty() || '/' in name || '\\' in name || ':' in location.volume || location.volume.isBlank()) return null
        val folder = FolderPath.of(location.volume, location.relativePath)
        return TrackEntity(
            id = id,
            volume = folder.volume,
            relativePath = folder.relativePath,
            displayName = name,
            folder = folder.raw,
            title = text(title) ?: name.substringBeforeLast('.', name).ifBlank { name },
            artist = text(artist),
            genre = text(genre),
            year = year?.toInt()?.takeIf { it in 1..9999 },
            // MediaStore encodes disc * 1000 + track.
            trackNumber = track?.let { (it % 1000).toInt() }?.takeIf { it > 0 },
            durationMs = durationMs?.coerceAtLeast(0) ?: 0,
            dateAddedSec = dateAddedSec ?: 0,
            dateModifiedSec = dateModifiedSec ?: 0,
            mime = text(mime),
            size = size?.coerceAtLeast(0) ?: 0,
            present = true,
        )
    }

    private fun text(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN }
}

private fun Cursor.string(index: Int): String? = if (index < 0 || isNull(index)) null else getString(index)
private fun Cursor.long(index: Int): Long? = if (index < 0 || isNull(index)) null else getLong(index)
