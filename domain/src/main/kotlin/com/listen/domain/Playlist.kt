package com.listen.domain

/** All Songs and Favorites are refs resolved from the snapshot, never rows in a table. */
sealed interface PlaylistRef {
    data object AllSongs : PlaylistRef
    data object Favorites : PlaylistRef
    data class Custom(val id: PlaylistId) : PlaylistRef
}

@JvmInline
value class PlaylistName private constructor(val raw: String) {
    companion object {
        const val MAX_LENGTH = 100

        /** Trims and collapses whitespace. Null when the result is empty or longer than [MAX_LENGTH]. */
        fun parse(input: String): PlaylistName? =
            collapseWhitespace(input).takeIf { it.length in 1..MAX_LENGTH }?.let(::PlaylistName)
    }
}

data class PlaylistSummary(
    val ref: PlaylistRef,
    val name: String,
    /** Visible tracks only. */
    val trackCount: Int,
    val durationMs: Long,
    /** First visible track's art; per-track art, never grouped art. */
    val cover: ArtKey?,
)

data class PlaylistContent(
    val ref: PlaylistRef,
    val name: String,
    /** Visible only, in [ordering]. */
    val tracks: List<Track>,
    val ordering: Ordering,
) {
    val canReorder: Boolean get() = ref is PlaylistRef.Custom && ordering == Ordering.Manual
}
