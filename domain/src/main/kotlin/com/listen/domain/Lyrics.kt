package com.listen.domain

/** [atMs] is null for plain lyrics and the start time for synced ones. */
data class LyricLine(val atMs: Long?, val text: String)

/** Lyrics from a file's lyrics tag. Synced lines are sorted by time and every one has an [LyricLine.atMs]. */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** The line playing at [positionMs]; -1 before the first line and for plain lyrics. */
    fun activeIndex(positionMs: Long): Int =
        if (synced) lines.indexOfLast { (it.atMs ?: Long.MAX_VALUE) <= positionMs } else -1

    companion object {
        val EMPTY = Lyrics(emptyList(), synced = false)

        private val TIMED = Regex("""^((?:\[\d+:\d{1,2}(?:[.:]\d{1,3})?]\s*)+)(.*)$""")
        private val STAMP = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val TAG = Regex("""^\[([A-Za-z#]+):([^\]]*)]$""")

        /** Keys are matched exactly so a plain annotation such as "[Intro: Drake]" stays a lyric. */
        private val METADATA = setOf("ar", "ti", "al", "au", "by", "re", "ve", "length", "tool", "offset", "#")

        fun parse(raw: String?): Lyrics {
            if (raw.isNullOrBlank()) return EMPTY
            var offsetMs = 0L
            val timed = ArrayList<Pair<Long, String>>()
            val plain = ArrayList<String>()
            for (line in raw.lines()) {
                val text = line.trim()
                val tag = TAG.matchEntire(text)
                if (tag != null && tag.groupValues[1].lowercase() in METADATA) {
                    if (tag.groupValues[1].equals("offset", ignoreCase = true)) {
                        tag.groupValues[2].trim().removePrefix("+").toLongOrNull()?.let { offsetMs = it }
                    }
                    continue
                }
                val stamped = TIMED.matchEntire(text)
                if (stamped == null) {
                    if (text.isNotEmpty()) plain += text
                    continue
                }
                val lyric = stamped.groupValues[2].trim()
                STAMP.findAll(stamped.groupValues[1]).forEach { timed += millis(it) to lyric }
            }
            return when {
                // A positive offset makes lyrics appear sooner.
                timed.isNotEmpty() -> Lyrics(
                    timed.map { (at, text) -> LyricLine((at - offsetMs).coerceAtLeast(0), text) }.sortedBy { it.atMs },
                    synced = true,
                )
                plain.isNotEmpty() -> Lyrics(plain.map { LyricLine(null, it) }, synced = false)
                else -> EMPTY
            }
        }

        private fun millis(stamp: MatchResult): Long {
            val (minutes, seconds, fraction) = stamp.destructured
            return minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fraction.padEnd(3, '0').toLong()
        }
    }
}
