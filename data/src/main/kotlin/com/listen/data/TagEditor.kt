package com.listen.data

import android.content.IntentSender
import com.listen.domain.TagFailure
import com.listen.domain.TagPatch
import com.listen.domain.TagSheet
import com.listen.domain.TrackId

/**
 * Reads and writes tags in the audio files themselves. Owns the write-permission flow, the
 * crash-safe write, the MediaStore rescan and the index write-through; callers never see files,
 * Uris or jaudiotagger types.
 */
interface TagEditor {
    suspend fun load(tracks: List<TrackId>): TagSheet

    /**
     * Writes [patch] to every track. Missing write access returns [SaveOutcome.NeedsConsent] covering
     * all tracks in one system dialog; call again with the same arguments once it is granted.
     * [expected] is [TagSheet.versions]: a file modified since then fails with [TagFailure.ChangedElsewhere].
     * Without it, the indexed version is the reference.
     */
    suspend fun save(tracks: List<TrackId>, patch: TagPatch, expected: Map<TrackId, Long> = emptyMap()): SaveOutcome

    /** The system dialog that grants write access to [tracks] for changes other than tags, or null when no grant is missing. */
    suspend fun requestWrite(tracks: List<TrackId>): ConsentRequest?

    /** The raw lyrics tag, for [com.listen.domain.Lyrics.parse]. Null when absent or the file cannot be read. */
    suspend fun lyrics(trackId: TrackId): String?
}

sealed interface SaveOutcome {
    /** Nothing was written. Launch [ConsentRequest.sender], then save again. */
    class NeedsConsent(val request: ConsentRequest) : SaveOutcome

    data class Done(val saved: List<TrackId>, val failed: Map<TrackId, TagFailure>) : SaveOutcome
}

/** The one platform type that crosses the module boundary, wrapped so it has a single purpose. */
class ConsentRequest internal constructor(val sender: IntentSender)
