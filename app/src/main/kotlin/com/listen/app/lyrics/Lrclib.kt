package com.listen.app.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * One-shot LRCLIB lookup. No account, no cache: the caller writes the result into the audio file
 * so the file itself is the only persistence.
 */
internal object Lrclib {
    suspend fun find(title: String, artist: String?, durationMs: Long): String? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val url = buildString {
            append("https://lrclib.net/api/search?track_name=")
            append(URLEncoder.encode(title, "UTF-8"))
            if (!artist.isNullOrBlank()) {
                append("&artist_name=")
                append(URLEncoder.encode(artist, "UTF-8"))
            }
        }
        val body = runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Listen/0.5.0 (local music player)")
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: return@withContext null
        val results = runCatching { JSONArray(body) }.getOrNull() ?: return@withContext null

        var bestScore = Double.NEGATIVE_INFINITY
        var best: String? = null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (item.optBoolean("instrumental", false)) continue
            val lyrics = item.optString("syncedLyrics").takeIf { it.isNotBlank() }
                ?: item.optString("plainLyrics").takeIf { it.isNotBlank() }
                ?: continue
            var score = 0.0
            val candidateTitle = item.optString("trackName")
            val candidateArtist = item.optString("artistName")
            if (candidateTitle.equals(title, ignoreCase = true)) {
                score += 4.0
            } else if (candidateTitle.contains(title, ignoreCase = true) || title.contains(candidateTitle, ignoreCase = true)) {
                score += 2.0
            }
            if (!artist.isNullOrBlank()) {
                if (candidateArtist.equals(artist, ignoreCase = true)) {
                    score += 3.0
                } else if (candidateArtist.contains(artist, ignoreCase = true)) {
                    score += 1.0
                }
            }
            val seconds = item.optDouble("duration", -1.0)
            if (seconds > 0 && durationMs > 0) {
                val diff = abs(seconds - durationMs / 1000.0)
                score += when {
                    diff <= 2.0 -> 3.0
                    diff <= 5.0 -> 1.5
                    diff <= 10.0 -> 0.5
                    else -> -1.0
                }
            }
            if (item.optString("syncedLyrics").isNotBlank()) score += 1.0
            if (score > bestScore) {
                bestScore = score
                best = lyrics
            }
        }
        best?.let(ChineseText::simplified)
    }
}
