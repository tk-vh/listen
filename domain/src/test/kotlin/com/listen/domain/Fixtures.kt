package com.listen.domain

fun track(
    id: Long,
    title: String,
    artist: String? = null,
    genre: String? = null,
    year: Int? = null,
    folder: String = "Music",
    file: String = "$title.mp3",
    durationMs: Long = 180_000,
    dateAddedSec: Long = id,
) = Track(
    id = TrackId(id),
    path = AudioPath.of("external_primary", folder, file),
    title = title,
    artist = artist,
    genre = genre,
    year = year,
    trackNumber = null,
    durationMs = durationMs,
    dateAddedSec = dateAddedSec,
    art = ArtKey(TrackId(id), 0),
    format = AudioFormat.Mp3,
)

fun ids(vararg raw: Long) = raw.map(::TrackId)

/**
 * Reference model of the Media3 playlist: applies edits literally and keeps the current entry by
 * identity, as the player does. When the current entry is removed, the entry now at its index plays.
 */
fun QueueView.applying(edits: List<MediaEdit>): QueueView {
    var list = entries.toMutableList()
    var current = currentEntry
    for (edit in edits) {
        var fallbackIndex = -1
        when (edit) {
            is MediaEdit.Insert -> list.addAll(edit.at, edit.entries)
            is MediaEdit.Move -> list.add(edit.to, list.removeAt(edit.from))
            is MediaEdit.Remove -> {
                if (current != null && list.indexOf(current) in edit.from until edit.toExclusive) fallbackIndex = edit.from
                list.subList(edit.from, edit.toExclusive).clear()
            }
            is MediaEdit.ReplaceAround -> list = (edit.before + listOfNotNull(current) + edit.after).toMutableList()
            is MediaEdit.Reset -> {
                list = edit.entries.toMutableList()
                current = list.getOrNull(edit.startIndex)
            }
        }
        if (fallbackIndex >= 0) current = list.getOrNull(fallbackIndex.coerceAtMost(list.size - 1))
        if (current == null && list.isNotEmpty()) current = list[0]
    }
    check(list.distinctBy { it.id }.size == list.size) { "duplicate entry ids after edits: $list" }
    return QueueView(list, if (current == null) -1 else list.indexOf(current))
}

val QueueView.tracks: List<TrackId> get() = entries.map { it.track }
