package com.listen.domain

import java.text.Normalizer

/** No album key, by design. */
enum class SortKey { Title, Artist, DateAdded, Duration, Year, Genre, FileName }

/** Tracks with no value for the key (unknown artist, no year) sort last in both directions. */
data class TrackSort(val key: SortKey, val descending: Boolean = false)

/** Manual order exists only where an order was authored (custom playlists, Favorites by like time). */
sealed interface Ordering {
    data object Manual : Ordering
    data class Sorted(val sort: TrackSort) : Ordering
}

/** Fast-scroll sections derived from an already sorted list. */
data class SectionIndex(val labels: List<String>, val firstRows: List<Int>) {
    /** Section containing [row], or -1 when there are no sections. */
    fun sectionAt(row: Int): Int {
        val found = firstRows.binarySearch(row)
        return if (found >= 0) found else -found - 2
    }

    companion object {
        val None = SectionIndex(emptyList(), emptyList())

        /** Consecutive rows with the same label form one section. Keys without letters get none. */
        fun of(rows: List<Track>, key: SortKey): SectionIndex {
            val labelOf: (Track) -> String = when (key) {
                SortKey.Title -> { t -> initial(t.title) }
                SortKey.Artist -> { t -> initial(t.artist) }
                SortKey.Genre -> { t -> initial(t.genre) }
                SortKey.FileName -> { t -> initial(t.path.fileName) }
                SortKey.Year -> { t -> t.year?.let { "${it / 10 * 10}s" } ?: OTHER }
                SortKey.DateAdded, SortKey.Duration -> return None
            }
            val labels = ArrayList<String>()
            val firstRows = ArrayList<Int>()
            rows.forEachIndexed { row, track ->
                val label = labelOf(track)
                if (labels.lastOrNull() != label) {
                    labels += label
                    firstRows += row
                }
            }
            return SectionIndex(labels, firstRows)
        }

        private const val OTHER = "#"

        private fun initial(text: String?): String {
            val first = text?.trimStart()?.firstOrNull() ?: return OTHER
            val base = Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first().uppercaseChar()
            return if (base.isLetter() && base.isUpperCase()) base.toString() else OTHER
        }
    }
}
