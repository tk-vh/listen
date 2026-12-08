package com.listen.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Owns the track index and blacklist rules and publishes the visible library.
 * Scans on start and on MediaStore change; every reader sees one [LibrarySnapshot].
 */
interface Library {
    /** Hot. Starts Empty, then the cached index, then post-scan state. */
    val snapshot: StateFlow<LibrarySnapshot>

    /** False until the first scan has been applied, so the UI can skip the cached index. */
    val ready: StateFlow<Boolean>

    /** Pull to refresh. Concurrent calls join the running scan. */
    suspend fun rescan(): ScanReport

    /** Adding an existing rule is a no-op. Effective in the next snapshot; the queue drops matches. */
    suspend fun blacklist(rules: Collection<BlacklistRule>)

    /** Batch blacklist of selected tracks, one file rule each, so callers never derive rules themselves. */
    suspend fun blacklistTracks(ids: Collection<TrackId>) = blacklist(snapshot.value.rulesFor(ids))

    suspend fun restore(rules: Collection<BlacklistRule>)

    /** Renames the file within its folder. The id stays, so playlists, favorites and the queue keep it. */
    suspend fun rename(trackId: TrackId, fileName: String): RenameResult
}

data class ScanReport(val added: Int, val updated: Int, val remapped: Int, val removed: Int) {
    val isEmpty: Boolean get() = added == 0 && updated == 0 && remapped == 0 && removed == 0
}

enum class RenameResult {
    Done,

    /** Rejected by [AudioPath.renamed]. */
    InvalidName,

    /** Another file in the folder has this name, ignoring case like the storage does. */
    NameTaken,

    /** Nothing changed: no write access, the file is gone, or MediaStore would not keep the name. */
    Failed,
}

/**
 * Custom playlists and favorites. All Songs and Favorites resolve through the snapshot.
 * A playlist holds a track at most once, so adding is idempotent. Entries of blacklisted tracks
 * stay stored and reappear when the rule is restored.
 */
interface Playlists {
    /** All Songs, Favorites, then custom playlists in user order. Counts are visible tracks only. */
    val summaries: Flow<List<PlaylistSummary>>
    val favorites: StateFlow<Set<TrackId>>

    fun observe(ref: PlaylistRef, ordering: Ordering): Flow<PlaylistContent>

    suspend fun create(name: PlaylistName, tracks: List<TrackId> = emptyList()): PlaylistId

    /** Named after the artist, holding [LibrarySnapshot.tracksBy] in title order. */
    suspend fun createFromArtist(artist: ArtistName): PlaylistId
    suspend fun rename(id: PlaylistId, name: PlaylistName)

    /** Removes the playlist and its entries; never touches audio files. */
    suspend fun delete(id: PlaylistId)

    /** Appends tracks not already present, in the given order. */
    suspend fun add(id: PlaylistId, tracks: List<TrackId>)
    suspend fun remove(id: PlaylistId, tracks: Collection<TrackId>)

    /** Identity-based reorder, so hidden rows cannot shift the target. A null anchor moves to the top. */
    suspend fun moveAfter(id: PlaylistId, track: TrackId, anchor: TrackId?)

    suspend fun setFavorite(tracks: Collection<TrackId>, favorite: Boolean)
}

/** Smart Resume persistence, written only by the playback service. */
interface ResumeStore {
    suspend fun load(): PlaybackSnapshot?
    suspend fun save(snapshot: PlaybackSnapshot)
}
