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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class ArtSize(val px: Int) { Thumb(160), Large(1080) }

/**
 * Decoded per-track art and its palette, cached by [ArtKey] in memory and on disk.
 *
 * The key rule: a list row must never be the thing that starts a decode. A decode that begins when
 * the row composes finishes after the row is already on screen, so the user sees a placeholder
 * replaced by a cover. Instead the screen asks for the rows it is about to show ([prefetch]), and
 * [warm] fills the disk cache in the background, so a row's first frame already carries its cover.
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

    /** One load per [Request] at a time, shared by rows, prefetch, warm and the player. */
    private val inFlight = HashMap<Request, Deferred<Bitmap?>>()

    /** Covers already sent through [warm], so a rescan only warms what is new. */
    private val warmed = HashSet<ArtKey>()
    private val warmGate = Mutex()

    fun peek(key: ArtKey, size: ArtSize): Bitmap? = bitmaps.get(Request(key, size))

    suspend fun bitmap(key: ArtKey, size: ArtSize): Bitmap? = coroutineScope {
        val request = Request(key, size)
        bitmaps.get(request)?.let { return@coroutineScope it }
        if (missing.get(key) != null) return@coroutineScope null
        val job = synchronized(inFlight) {
            inFlight[request] ?: async(Dispatchers.IO) { load(request) }.also { inFlight[request] = it }
        }
        try {
            job.await()
        } finally {
            synchronized(inFlight) { if (inFlight[request] === job) inFlight.remove(request) }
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
            // A unique temp name: a row prefetch and the warm pass may store the same cover at once.
            val temp = File.createTempFile("${target.name}.", ".tmp", diskDir)
            try {
                temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                if (!temp.renameTo(target)) temp.copyTo(target, overwrite = true)
            } finally {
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

    /** Decode these covers now, so the rows that are about to show them find them in memory. */
    suspend fun prefetch(keys: List<ArtKey?>, size: ArtSize) = coroutineScope {
        keys.mapNotNull { it }.distinct().forEach { key -> launch { bitmap(key, size) } }
    }

    /**
     * Walk the library once, four covers at a time, writing thumbnails to disk but not holding them
     * in memory. Afterwards every scroll is a tiny disk read instead of reopening the audio file.
     */
    suspend fun warm(keys: List<ArtKey>, size: ArtSize = ArtSize.Thumb) {
        val fresh = synchronized(warmed) { keys.filter { warmed.add(it) } }
        if (fresh.isEmpty()) return
        warmGate.withLock {
            fresh.chunked(4).forEach { batch ->
                coroutineScope { batch.forEach { key -> launch { ensureCached(Request(key, size)) } } }
            }
        }
    }

    private suspend fun ensureCached(request: Request) {
        if (diskFile(request).isFile || noneFile(request).isFile) return
        val bitmap = loader.thumbnail(request.key, request.size.px)
        if (bitmap == null) {
            missing.put(request.key, Unit)
            writeNone(request)
        } else {
            writeDisk(request, bitmap)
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
