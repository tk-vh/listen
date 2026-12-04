package com.listen.domain

/**
 * A rule, not a flag on a track. Rules are value-identified (adding twice is a no-op) and keyed
 * by path, so they survive rescans and MediaStore id changes.
 */
sealed interface BlacklistRule {
    data class File(val path: AudioPath) : BlacklistRule
    data class Folder(val folder: FolderPath) : BlacklistRule
}

fun BlacklistRule.matches(track: Track): Boolean = when (this) {
    is BlacklistRule.File -> track.path == path
    is BlacklistRule.Folder -> track.path in folder
}

data class HiddenTrack(val track: Track, val by: BlacklistRule)
