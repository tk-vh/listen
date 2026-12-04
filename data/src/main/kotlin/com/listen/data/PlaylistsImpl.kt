package com.listen.data

import com.listen.domain.ArtistName
import com.listen.domain.Library
import com.listen.domain.LibrarySnapshot
import com.listen.domain.Ordering
import com.listen.domain.PlaylistContent
import com.listen.domain.PlaylistId
import com.listen.domain.PlaylistName
import com.listen.domain.PlaylistRef
import com.listen.domain.PlaylistSummary
import com.listen.domain.Playlists
import com.listen.domain.Track
import com.listen.domain.TrackId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn

internal class PlaylistsImpl(
    private val db: ListenDatabase,
    private val library: Library,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : Playlists {
    private val dao = db.playlists()
    private val favoriteIds: Flow<List<TrackId>> = db.favorites().observeIds().map { ids -> ids.map(::TrackId) }

    override val favorites: StateFlow<Set<TrackId>> =
        favoriteIds.map { it.toSet() }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    override val summaries: Flow<List<PlaylistSummary>> =
        combine(library.snapshot, dao.observeAll(), dao.observeAllEntries(), favoriteIds) { snapshot, playlists, entries, liked ->
            val byPlaylist = entries.groupBy({ it.playlistId }, { TrackId(it.trackId) })
            buildList {
                add(summary(PlaylistRef.AllSongs, ALL_SONGS, snapshot.visible))
                add(summary(PlaylistRef.Favorites, FAVORITES, snapshot.resolve(liked)))
                for (p in playlists) {
                    add(summary(PlaylistRef.Custom(PlaylistId(p.id)), p.name, snapshot.resolve(byPlaylist[p.id].orEmpty())))
                }
            }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    override fun observe(ref: PlaylistRef, ordering: Ordering): Flow<PlaylistContent> = when (ref) {
        PlaylistRef.AllSongs -> library.snapshot.map { content(ref, ALL_SONGS, it, it.visible, ordering) }
        PlaylistRef.Favorites -> combine(library.snapshot, favoriteIds) { snapshot, ids ->
            content(ref, FAVORITES, snapshot, snapshot.resolve(ids), ordering)
        }
        is PlaylistRef.Custom -> combine(
            library.snapshot,
            dao.observe(ref.id.raw),
            dao.observeTrackIds(ref.id.raw),
        ) { snapshot, playlist, ids ->
            playlist?.let { content(ref, it.name, snapshot, snapshot.resolve(ids.map(::TrackId)), ordering) }
        }.mapNotNull { it }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    override suspend fun create(name: PlaylistName, tracks: List<TrackId>): PlaylistId =
        PlaylistId(dao.create(name.raw, clock(), tracks.map { it.raw }))

    override suspend fun createFromArtist(artist: ArtistName): PlaylistId {
        val name = PlaylistName.parse(artist.display.take(PlaylistName.MAX_LENGTH))
            ?: error("artist name '${artist.display}' is not a valid playlist name")
        return create(name, library.snapshot.value.tracksBy(artist).map { it.id })
    }

    override suspend fun rename(id: PlaylistId, name: PlaylistName) = dao.rename(id.raw, name.raw)

    override suspend fun delete(id: PlaylistId) = dao.delete(id.raw)

    override suspend fun add(id: PlaylistId, tracks: List<TrackId>) = dao.add(id.raw, tracks.map { it.raw })

    override suspend fun remove(id: PlaylistId, tracks: Collection<TrackId>) = dao.remove(id.raw, tracks.map { it.raw })

    override suspend fun moveAfter(id: PlaylistId, track: TrackId, anchor: TrackId?) =
        dao.moveAfter(id.raw, track.raw, anchor?.raw)

    override suspend fun setFavorite(tracks: Collection<TrackId>, favorite: Boolean) {
        val ids = tracks.map { it.raw }
        if (favorite) db.favorites().like(ids, clock()) else db.favorites().unlike(ids)
    }

    private fun summary(ref: PlaylistRef, name: String, tracks: List<Track>) =
        PlaylistSummary(ref, name, tracks.size, tracks.sumOf { it.durationMs }, tracks.firstOrNull()?.art)

    private fun content(ref: PlaylistRef, name: String, snapshot: LibrarySnapshot, tracks: List<Track>, ordering: Ordering) =
        PlaylistContent(ref, name, snapshot.ordered(tracks, ordering), ordering)

    private companion object {
        const val ALL_SONGS = "All Songs"
        const val FAVORITES = "Favorites"
    }
}
