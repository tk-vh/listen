package com.listen.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** SQLite's bound-parameter limit is 999 below API 31. */
private const val CHUNK = 900

@Dao
internal abstract class TrackDao {
    @Query("SELECT * FROM track WHERE present = 1")
    abstract fun observePresent(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track")
    abstract suspend fun all(): List<TrackEntity>

    @Query("SELECT * FROM track WHERE id = :id")
    abstract suspend fun get(id: Long): TrackEntity?

    /** Upsert, never REPLACE: REPLACE deletes first, which would cascade away playlist entries. */
    @Upsert
    abstract suspend fun upsert(rows: List<TrackEntity>)

    @Query("UPDATE track SET id = :to WHERE id = :from")
    protected abstract suspend fun changeId(from: Long, to: Long)

    @Query("DELETE FROM track WHERE id IN (:ids)")
    protected abstract suspend fun deleteChunk(ids: List<Long>)

    @Query("SELECT id FROM track WHERE id IN (:ids)")
    protected abstract suspend fun existingChunk(ids: List<Long>): List<Long>

    suspend fun existing(ids: Collection<Long>): Set<Long> =
        ids.distinct().chunked(CHUNK).flatMapTo(HashSet()) { existingChunk(it) }

    @Transaction
    open suspend fun apply(diff: ScanDiff) {
        for (remap in diff.remaps) {
            changeId(remap.from, remap.row.id)
            upsert(listOf(remap.row))
        }
        diff.deletes.chunked(CHUNK).forEach { deleteChunk(it) }
        upsert(diff.updates + diff.inserts)
    }
}

@Dao
internal interface RuleDao {
    @Query("SELECT * FROM blacklist_rule")
    fun observeAll(): Flow<List<BlacklistRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rules: List<BlacklistRuleEntity>)

    @Query("DELETE FROM blacklist_rule WHERE kind = :kind AND `key` = :key")
    suspend fun delete(kind: String, key: String)

    @Transaction
    suspend fun deleteAll(rules: List<BlacklistRuleEntity>) {
        for (rule in rules) delete(rule.kind, rule.key)
    }
}

@Dao
internal abstract class PlaylistDao {
    @Query("SELECT * FROM playlist ORDER BY sortIndex, id")
    abstract fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist WHERE id = :id")
    abstract fun observe(id: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlist_entry ORDER BY playlistId, position")
    abstract fun observeAllEntries(): Flow<List<PlaylistEntryEntity>>

    @Query("SELECT trackId FROM playlist_entry WHERE playlistId = :id ORDER BY position, trackId")
    abstract fun observeTrackIds(id: Long): Flow<List<Long>>

    @Query("SELECT * FROM playlist_entry WHERE playlistId = :id ORDER BY position, trackId")
    protected abstract suspend fun entries(id: Long): List<PlaylistEntryEntity>

    @Insert
    protected abstract suspend fun insert(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertEntry(entry: PlaylistEntryEntity): Long

    @Query("SELECT COALESCE(MAX(sortIndex) + 1, 0) FROM playlist")
    protected abstract suspend fun nextSortIndex(): Int

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_entry WHERE playlistId = :id")
    protected abstract suspend fun nextPosition(id: Long): Int

    @Query("UPDATE playlist SET name = :name WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlist WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM playlist_entry WHERE playlistId = :id AND trackId IN (:tracks)")
    protected abstract suspend fun deleteEntries(id: Long, tracks: List<Long>)

    @Query("UPDATE playlist_entry SET position = :position WHERE playlistId = :id AND trackId = :track")
    protected abstract suspend fun setPosition(id: Long, track: Long, position: Int)

    @Query("SELECT id FROM track WHERE id IN (:ids)")
    protected abstract suspend fun existingTracks(ids: List<Long>): List<Long>

    @Transaction
    open suspend fun create(name: String, now: Long, tracks: List<Long>): Long {
        val id = insert(PlaylistEntity(name = name, sortIndex = nextSortIndex(), createdAt = now))
        add(id, tracks)
        return id
    }

    /** Appends in order; tracks already present or unknown to the index are skipped. */
    @Transaction
    open suspend fun add(id: Long, tracks: List<Long>) {
        val known = tracks.distinct().chunked(CHUNK).flatMapTo(HashSet()) { existingTracks(it) }
        var position = nextPosition(id)
        for (track in tracks) {
            if (track in known && insertEntry(PlaylistEntryEntity(id, track, position)) != -1L) position++
        }
    }

    @Transaction
    open suspend fun remove(id: Long, tracks: Collection<Long>) {
        tracks.distinct().chunked(CHUNK).forEach { deleteEntries(id, it) }
    }

    /** Identity-based: reads the stored order, moves [track] after [anchor], rewrites changed positions. */
    @Transaction
    open suspend fun moveAfter(id: Long, track: Long, anchor: Long?) {
        if (track == anchor) return
        val stored = entries(id)
        val order = stored.mapTo(ArrayList()) { it.trackId }
        if (!order.remove(track)) return
        val target = if (anchor == null) 0 else order.indexOf(anchor).takeIf { it >= 0 }?.plus(1) ?: return
        order.add(target, track)
        val current = stored.associate { it.trackId to it.position }
        order.forEachIndexed { position, t -> if (current[t] != position) setPosition(id, t, position) }
    }
}

@Dao
internal abstract class FavoriteDao {
    /** Most recently liked first. */
    @Query("SELECT trackId FROM favorite ORDER BY likedAt DESC, trackId")
    abstract fun observeIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insert(rows: List<FavoriteEntity>)

    @Query("DELETE FROM favorite WHERE trackId IN (:ids)")
    protected abstract suspend fun deleteChunk(ids: List<Long>)

    @Query("SELECT id FROM track WHERE id IN (:ids)")
    protected abstract suspend fun existingTracks(ids: List<Long>): List<Long>

    @Transaction
    open suspend fun like(ids: Collection<Long>, now: Long) {
        val known = ids.distinct().chunked(CHUNK).flatMap { existingTracks(it) }
        insert(known.map { FavoriteEntity(it, now) })
    }

    @Transaction
    open suspend fun unlike(ids: Collection<Long>) {
        ids.distinct().chunked(CHUNK).forEach { deleteChunk(it) }
    }
}

@Dao
internal interface SnapshotDao {
    @Query("SELECT * FROM playback_snapshot WHERE id = 0")
    suspend fun get(): PlaybackSnapshotEntity?

    @Upsert
    suspend fun put(row: PlaybackSnapshotEntity)
}

@Dao
internal interface JournalDao {
    @Query("SELECT * FROM edit_journal")
    suspend fun all(): List<EditJournalEntity>

    @Upsert
    suspend fun put(row: EditJournalEntity)

    @Query("DELETE FROM edit_journal WHERE trackId = :trackId")
    suspend fun delete(trackId: Long)
}

@Database(
    entities = [
        TrackEntity::class,
        BlacklistRuleEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        FavoriteEntity::class,
        PlaybackSnapshotEntity::class,
        EditJournalEntity::class,
    ],
    version = 1,
)
internal abstract class ListenDatabase : RoomDatabase() {
    abstract fun tracks(): TrackDao
    abstract fun rules(): RuleDao
    abstract fun playlists(): PlaylistDao
    abstract fun favorites(): FavoriteDao
    abstract fun snapshot(): SnapshotDao
    abstract fun journal(): JournalDao
}
