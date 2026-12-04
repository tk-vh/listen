package com.listen.playback

import android.content.ContentUris
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player as MediaPlayer
import com.listen.domain.LibrarySnapshot
import com.listen.domain.QueueEntry
import com.listen.domain.QueueView
import com.listen.domain.Track

internal fun MediaItem.queueEntry() = checkNotNull(MediaIdCodec.decode(mediaId))

internal fun MediaPlayer.queueView(): QueueView = if (mediaItemCount == 0) QueueView.Empty else {
    QueueView(List(mediaItemCount) { getMediaItemAt(it).queueEntry() }, currentMediaItemIndex)
}

internal fun mediaItem(entry: QueueEntry, track: Track): MediaItem {
    val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(track.path.folder.volume)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val uri = ContentUris.withAppendedId(collection, track.id.raw)
    return MediaItem.Builder().setMediaId(MediaIdCodec.encode(entry)).setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(track.title).setArtist(track.artist).setDurationMs(track.durationMs.takeIf { it > 0 })
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).setIsPlayable(true).setIsBrowsable(false)
            .build())
        .build()
}

internal class MediaTimeline(private val player: MediaPlayer, private val library: LibrarySnapshot) : TimelineAdapter {
    override val size get() = player.mediaItemCount
    override val currentIndex get() = player.currentMediaItemIndex
    private fun items(entries: List<QueueEntry>) = entries.map { mediaItem(it, checkNotNull(library[it.track])) }
    override fun insert(at: Int, entries: List<QueueEntry>) = player.addMediaItems(at, items(entries))
    override fun move(from: Int, to: Int) = player.moveMediaItem(from, to)
    override fun remove(from: Int, toExclusive: Int) = player.removeMediaItems(from, toExclusive)
    override fun reset(entries: List<QueueEntry>, startIndex: Int, positionMs: Long) {
        if (entries.isEmpty()) player.clearMediaItems() else player.setMediaItems(items(entries), startIndex, positionMs)
    }
}
