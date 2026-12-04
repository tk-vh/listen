package com.listen.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.MediaStore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.coroutines.resume

/** Byte-level access to MediaStore files. Every write ends in fsync. */
internal class MediaFiles(private val context: Context) {
    private val resolver = context.contentResolver

    fun hasWriteGrant(uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    fun copyToFile(uri: Uri, target: File) {
        open(uri).use { input ->
            FileOutputStream(target).use { out ->
                input.copyTo(out, BUFFER)
                out.flush()
                out.fd.sync()
            }
        }
    }

    /** jaudiotagger writes through its own handles; this makes the result durable before the original is truncated. */
    fun syncFile(file: File) {
        FileOutputStream(file, true).use { it.fd.sync() }
    }

    /**
     * Truncates the original and copies [source] over it. MediaStore has no rename-into-place, so the
     * caller journals first; [onOpened] marks the point after which the original may be damaged.
     */
    fun writeBack(uri: Uri, source: File, onOpened: () -> Unit) {
        val pfd = resolver.openFileDescriptor(uri, "rwt") ?: throw FileNotFoundException(uri.toString())
        onOpened()
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            source.inputStream().use { it.copyTo(out, BUFFER) }
            out.flush()
            out.fd.sync()
        }
    }

    fun sameContent(uri: Uri, file: File): Boolean {
        if (!file.exists()) return false
        val left = ByteArray(BUFFER)
        val right = ByteArray(BUFFER)
        open(uri).use { a ->
            file.inputStream().use { b ->
                while (true) {
                    val n = a.fill(left)
                    if (n != b.fill(right)) return false
                    if (n == 0) return true
                    for (i in 0 until n) if (left[i] != right[i]) return false
                }
            }
        }
    }

    /** Reads until [buffer] is full or the stream ends; returns the byte count. */
    private fun InputStream.fill(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    /** Asks MediaStore to re-read the file; gives up after a few seconds since the index is written through anyway. */
    suspend fun scan(path: String?, mime: String?) {
        if (path == null) return
        withTimeoutOrNull(SCAN_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mime)) { _, _ -> if (cont.isActive) cont.resume(Unit) }
            }
        }
    }

    /**
     * Renames within the folder and keeps the _ID. API 29+ has MediaStore move the file. Below that
     * the file is moved directly and the row's path rewritten, because a scan alone would index the
     * new path as a new row and drop the old id's playlist entries.
     */
    @Suppress("DEPRECATION")
    suspend fun rename(uri: Uri, dataPath: String?, mime: String?, name: String): Boolean {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
        if (Build.VERSION.SDK_INT >= 29) return resolver.update(uri, values, null, null) > 0
        val from = File(dataPath ?: return false)
        val to = File(from.parentFile, name)
        // File.renameTo replaces an existing target.
        if (to.exists() || !from.renameTo(to)) return false
        values.put(MediaStore.MediaColumns.DATA, to.path)
        if (runCatching { resolver.update(uri, values, null, null) > 0 }.getOrDefault(false)) {
            scan(to.path, mime)
            return true
        }
        to.renameTo(from)
        return false
    }

    private fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    private companion object {
        const val BUFFER = 64 * 1024
        const val SCAN_TIMEOUT_MS = 5_000L
    }
}
