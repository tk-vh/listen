package com.listen.app.artwork

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.util.LruCache
import com.listen.app.visuals.ArtPalette
import com.listen.data.TrackArtworkLoader
import com.listen.domain.ArtKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ArtSize(val px: Int) { Thumb(160), Large(1080) }

/**
 * Decoded per-track art and its palette, cached by [ArtKey]. The key's version changes on every tag
 * edit, so an edited cover replaces the old one without explicit invalidation.
 */
class ArtworkRepository(private val loader: TrackArtworkLoader) {
    private data class Request(val key: ArtKey, val size: ArtSize)

    private val bitmaps = object : LruCache<Request, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: Request, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val missing = LruCache<ArtKey, Unit>(1024)
    private val palettes = LruCache<ArtKey, ArtPalette>(256)

    fun peek(key: ArtKey, size: ArtSize): Bitmap? = bitmaps.get(Request(key, size))

    suspend fun bitmap(key: ArtKey, size: ArtSize): Bitmap? {
        val request = Request(key, size)
        bitmaps.get(request)?.let { return it }
        if (missing.get(key) != null) return null
        val bitmap = loader.thumbnail(key, size.px)
        if (bitmap == null) missing.put(key, Unit) else bitmaps.put(request, bitmap)
        return bitmap
    }

    fun peekPalette(key: ArtKey): ArtPalette? = palettes.get(key)

    suspend fun palette(key: ArtKey): ArtPalette {
        palettes.get(key)?.let { return it }
        val bitmap = bitmap(key, ArtSize.Thumb)
        val palette = if (bitmap == null) {
            ArtPalette.fallback(key.track)
        } else {
            withContext(Dispatchers.Default) { ArtPalette.from(bitmap, key.track) }
        }
        palettes.put(key, palette)
        return palette
    }

    fun trim(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) bitmaps.evictAll() else bitmaps.trimToSize(bitmaps.maxSize() / 2)
    }
}
