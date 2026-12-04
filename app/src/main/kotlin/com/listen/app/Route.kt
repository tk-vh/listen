package com.listen.app

import android.net.Uri
import com.listen.domain.ArtistName
import com.listen.domain.PlaylistId
import com.listen.domain.PlaylistRef
import com.listen.domain.TrackId

/** Every destination. There is deliberately no grouped-by-record route: tracks, playlists and artists only. */
sealed class Route(val pattern: String) {
    data object Songs : Route("songs")
    data object Playlists : Route("playlists")
    data object Settings : Route("settings")
    data object Blacklist : Route("blacklist")

    data object Playlist : Route("playlist/{ref}") {
        const val ARG = "ref"

        fun to(ref: PlaylistRef) = "playlist/" + when (ref) {
            PlaylistRef.AllSongs -> "all"
            PlaylistRef.Favorites -> "favorites"
            is PlaylistRef.Custom -> ref.id.raw.toString()
        }

        fun parse(raw: String?): PlaylistRef = when (raw) {
            "all", null -> PlaylistRef.AllSongs
            "favorites" -> PlaylistRef.Favorites
            else -> raw.toLongOrNull()?.let { PlaylistRef.Custom(PlaylistId(it)) } ?: PlaylistRef.AllSongs
        }
    }

    data object Artist : Route("artist/{name}") {
        const val ARG = "name"

        fun to(artist: ArtistName) = "artist/" + Uri.encode(artist.display)

        fun parse(raw: String?): ArtistName? = raw?.takeIf { it.isNotBlank() }?.let(ArtistName::of)
    }

    data object Tags : Route("tags/{ids}") {
        const val ARG = "ids"

        fun to(ids: Collection<TrackId>) = "tags/" + ids.joinToString(",") { it.raw.toString() }

        fun parse(raw: String?): List<TrackId> = raw.orEmpty().split(',').mapNotNull { it.toLongOrNull()?.let(::TrackId) }
    }

    companion object {
        val tabs: List<Route> = listOf(Songs, Playlists, Settings)
    }
}
