package com.listen.app.artwork

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.listen.app.visuals.ArtPalette
import com.listen.data.TrackArtworkLoader
import com.listen.domain.ArtKey
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ArtSize(val px: Int) { Thumb(160), Large(1080) }

/**
 * Decoded per-track art and its palette, cached by [ArtKey] in memory and on disk. The key's version
 * changes on every tag edit, so an edited cover replaces the old one without explicit invalidation.
 * The disk copy keeps covers instant across cold starts instead of re-reading every file.
 */
class ArtworkRepository(
    private val loader: TrackArtworkLoader,
    private val diskDir: File,
) {
    private data class Request(val key: ArtKey, val size: ArtSize)

    private val bitmaps = object : LruCache<Request, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: Request, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val missing = LruCache<ArtKey, Unit>(1024)
    private val palettes = LruCache<ArtKey, ArtPalette>(256)

    /** One load per [Request] at a time, shared by rows, prefetch and the player. */
    private val inFlight = HashMap<Request, Deferred<Bitmap?>>()

    fun peek(key: ArtKey, size: ArtSize): Bitmap? = bitmaps.get(Request(key, size))

    suspend fun bitmap(key: ArtKey, size: ArtSize): Bitmap? = coroutineScope {
        val request = Request(key, size)
        bitmaps.get(request)?.let { return@coroutineScope it }
        if (missing.get(key) != null) return@coroutineScope null
        inFlight[request]?.let { return@coroutineScope it.await() }
        val job = async(Dispatchers.IO) { load(request) }
        inFlight[request] = job
        try {
            job.await()
        } finally {
            inFlight.remove(request, job)
        }
    }

    private suspend fun load(request: Request): Bitmap? {
        if (noneFile(request).isFile) {
            missing.put(request.key, Unit)
            return null
        }
        val cached = readDisk(request)
        if (cached != null) {
            bitmaps.put(request, cached)
            return cached
        }
        val bitmap = loader.thumbnail(request.key, request.size.px)
        if (bitmap == null) {
            missing.put(request.key, Unit)
            writeNone(request)
        } else {
            bitmaps.put(request, bitmap)
            writeDisk(request, bitmap)
        }
        return bitmap
    }

    private suspend fun readDisk(request: Request): Bitmap? = withContext(Dispatchers.IO) {
        val file = diskFile(request)
        if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    private suspend fun writeDisk(request: Request, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        runCatching {
            diskDir.mkdirs()
            val target = diskFile(request)
            val temp = File(diskDir, "${target.name}.tmp")
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun diskFile(request: Request): File =
        File(diskDir, "${request.key.track.raw}-${request.key.version}-${request.size.px}.jpg")

    /** A marker for "this file has no embedded picture", so the next start skips the retriever. */
    private fun noneFile(request: Request): File =
        File(diskDir, "${request.key.track.raw}-${request.key.version}-${request.size.px}.none")

    private suspend fun writeNone(request: Request) = withContext(Dispatchers.IO) {
        runCatching {
            diskDir.mkdirs()
            noneFile(request).createNewFile()
        }
    }

    /** Warm the first screen so its covers are already decoded when the rows compose. */
    suspend fun prefetch(keys: List<ArtKey?>, size: ArtSize, limit: Int = 18) = coroutineScope {
        keys.asSequence().mapNotNull { it }.distinct().take(limit).forEach { key ->
            launch { bitmap(key, size) }
        }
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
