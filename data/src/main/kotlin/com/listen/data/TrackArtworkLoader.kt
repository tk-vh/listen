package com.listen.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.listen.domain.ArtKey
import com.listen.domain.TrackId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Per-track cover art, read from the file's own embedded picture and never from a shared lookup: two
 * tracks never share art unless their files do. Cache by [ArtKey], whose version changes on every
 * tag edit, so an edited cover shows at once.
 */
class TrackArtworkLoader internal constructor(private val context: Context) {
    /** Encoded image bytes (JPEG or PNG), or null when the file has no picture. */
    suspend fun bytes(track: TrackId): ByteArray? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, trackUri(track.raw))
            retriever.embeddedPicture
        } catch (e: RuntimeException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Decoded and downsampled so its shorter side is at least [sizePx], for list rows and notifications. */
    suspend fun thumbnail(key: ArtKey, sizePx: Int): Bitmap? {
        val data = bytes(key.track) ?: return null
        return withContext(Dispatchers.Default) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
            BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
