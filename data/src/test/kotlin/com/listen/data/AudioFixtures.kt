package com.listen.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Smallest files jaudiotagger accepts as real audio: silent frames with valid headers. */
internal object AudioFixtures {
    /** MPEG-1 Layer III, 128 kbps, 44.1 kHz: 417-byte frames. */
    fun mp3(file: File, frames: Int = 40): File {
        val frame = ByteArray(417).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xFB.toByte()
            it[2] = 0x90.toByte()
            it[3] = 0x00
        }
        file.outputStream().use { out -> repeat(frames) { out.write(frame) } }
        return file
    }

    /** 16-bit mono PCM, 0.1 s of silence. */
    fun wav(file: File): File {
        val samples = 4410
        val data = samples * 2
        val buffer = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(44100).putInt(44100 * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(data)
        file.writeBytes(buffer.array())
        return file
    }

    /** STREAMINFO only, followed by filler standing in for frames. */
    fun flac(file: File): File {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray())
        out.write(byteArrayOf(0x80.toByte(), 0, 0, 34))
        val info = ByteBuffer.allocate(34)
        info.putShort(4096).putShort(4096)
        info.put(ByteArray(6))
        info.putLong((44100L shl 44) or (15L shl 36) or 44100L)
        info.put(ByteArray(16))
        out.write(info.array())
        out.write(ByteArray(2048))
        file.writeBytes(out.toByteArray())
        return file
    }

    /** A valid 1x1 PNG. */
    val png: ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0D, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
        0x42, 0x60, 0x82.toByte(),
    )
}
