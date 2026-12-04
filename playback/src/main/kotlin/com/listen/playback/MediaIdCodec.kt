package com.listen.playback

import com.listen.domain.QueueEntry
import com.listen.domain.QueueEntryId
import com.listen.domain.TrackId

internal object MediaIdCodec {
    fun encode(entry: QueueEntry): String = "${entry.id.raw}:${entry.track.raw}"

    fun decode(value: String): QueueEntry? {
        val colon = value.indexOf(':')
        if (colon <= 0 || colon == value.lastIndex) return null
        val entry = value.substring(0, colon).toLongOrNull() ?: return null
        val track = value.substring(colon + 1).toLongOrNull() ?: return null
        if (entry < 0 || track < 0 || value.any { it != ':' && it !in '0'..'9' }) return null
        return QueueEntry(QueueEntryId(entry), TrackId(track))
    }
}
