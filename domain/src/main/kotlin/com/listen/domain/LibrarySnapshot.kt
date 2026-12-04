package com.listen.domain

import java.text.CollationKey
import java.text.Collator
import java.util.Locale

/**
 * Immutable view of the visible library, rebuilt off-main whenever indexed tracks or rules change.
 * Invariant: [visible] holds exactly the tracks that match no rule. Everything that maps a
 * [TrackId] to a [Track] goes through [get] or [resolve], so blacklisted ids drop out of playlists,
 * favorites, search, queue restore and artist lists with no extra code.
 */
class LibrarySnapshot private constructor(
    /** Title order. */
    val visible: List<Track>,
    val hidden: List<HiddenTrack>,
    val rules: List<BlacklistRule>,
    private val locale: Locale,
) {
    private val indexOf: Map<TrackId, Int> = HashMap<TrackId, Int>(visible.size * 2).apply {
        visible.forEachIndexed { i, track -> put(track.id, i) }
    }

    private val sortings: Map<TrackSort, Lazy<Sorting>> = SortKey.entries
        .flatMap { listOf(TrackSort(it, false), TrackSort(it, true)) }
        .associateWith { lazy { Sorting(order(it)) } }

    private val search by lazy { SearchIndex(visible) }

    private val byArtist: Map<ArtistName, List<Track>> by lazy {
        val groups = LinkedHashMap<ArtistName, MutableList<Track>>()
        for (track in visible) for (artist in track.artists) groups.getOrPut(artist) { ArrayList() } += track
        groups
    }

    operator fun get(id: TrackId): Track? = indexOf[id]?.let(visible::get)

    /** Keeps order and silently drops ids that are hidden or gone. */
    fun resolve(ids: List<TrackId>): List<Track> = ids.mapNotNull(::get)

    /**
     * AND of whitespace tokens over title, artist, genre and file name, folded for case and accents.
     * Results come in three tiers: title starts with the query, title contains every token, then
     * the rest. Each tier keeps [ordering]. A blank query returns every visible track.
     */
    fun query(text: String, ordering: Ordering.Sorted): List<Track> {
        val sorting = sorting(ordering.sort)
        val tokens = fold(text).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return sorting.tracks
        val phrase = tokens.joinToString(" ")
        val index = search
        val tiers = List(3) { ArrayList<Track>() }
        for (i in sorting.order) {
            val haystack = index.all[i]
            if (!tokens.all { it in haystack }) continue
            val title = index.titles[i]
            val tier = when {
                title.startsWith(phrase) -> 0
                tokens.all { it in title } -> 1
                else -> 2
            }
            tiers[tier] += visible[i]
        }
        return tiers.flatten()
    }

    /** Manual returns [tracks] as given; Sorted returns their visible subset in sort order. */
    fun ordered(tracks: List<Track>, ordering: Ordering): List<Track> = when (ordering) {
        Ordering.Manual -> tracks
        is Ordering.Sorted -> {
            val position = sorting(ordering.sort).position
            tracks.mapNotNull { indexOf[it.id] }.sortedBy { position[it] }.map(visible::get)
        }
    }

    /** Every credited artist (after [ArtistName.split]) with its visible track count, in name order. */
    val artists: List<ArtistSummary> by lazy {
        val collator = collator(locale)
        byArtist.map { (name, tracks) -> ArtistSummary(name, tracks.size, tracks.first().art) }
            .sortedWith(compareBy(collator) { it.name.display })
    }

    /** Title order. */
    fun tracksBy(artist: ArtistName): List<Track> = byArtist[artist].orEmpty()

    /** One file rule per visible selected track; hidden or unknown ids are ignored. */
    fun rulesFor(ids: Collection<TrackId>): List<BlacklistRule> =
        ids.mapNotNull(::get).map { BlacklistRule.File(it.path) }.distinct()

    private fun sorting(sort: TrackSort): Sorting = sortings.getValue(sort).value

    private fun order(sort: TrackSort): IntArray {
        val collator = collator(locale)
        fun <T : Comparable<T>> by(value: (Track) -> T?): Comparator<Int> {
            val values = visible.map(value)
            val direction = if (sort.descending) reverseOrder<T>() else naturalOrder()
            return compareBy(nullsLast(direction)) { values[it] }
        }
        fun text(value: (Track) -> String?): Comparator<Int> = by<CollationKey> { t -> value(t)?.let(collator::getCollationKey) }

        val primary: Comparator<Int> = when (sort.key) {
            SortKey.Title -> if (sort.descending) reverseOrder() else naturalOrder()
            SortKey.Artist -> text { it.artist }
            SortKey.Genre -> text { it.genre }
            SortKey.FileName -> text { it.path.fileName }
            SortKey.Year -> by { it.year }
            SortKey.DateAdded -> by { it.dateAddedSec }
            SortKey.Duration -> by { it.durationMs }
        }
        // Visible indices are title ranks, so the index tie-break means "then by title".
        return visible.indices.sortedWith(primary.thenBy { it }).toIntArray()
    }

    private inner class Sorting(val order: IntArray) {
        val tracks: List<Track> = order.map(visible::get)
        val position = IntArray(order.size).also { position -> order.forEachIndexed { rank, i -> position[i] = rank } }
    }

    private class SearchIndex(tracks: List<Track>) {
        val titles = Array(tracks.size) { fold(tracks[it].title) }
        val all = Array(tracks.size) { i ->
            val t = tracks[i]
            // NUL never appears in a token, so no match can span two fields.
            listOfNotNull(titles[i], t.artist?.let(::fold), t.genre?.let(::fold), fold(t.path.fileName)).joinToString("\u0000")
        }
    }

    companion object {
        val Empty: LibrarySnapshot = build(emptyList(), emptyList())

        /** Pure. O(tracks x rules); rules are few. Duplicate tracks keep their first occurrence. */
        fun build(all: List<Track>, rules: List<BlacklistRule>, locale: Locale = Locale.getDefault()): LibrarySnapshot {
            val distinctRules = rules.distinct()
            val visible = ArrayList<Track>()
            val hidden = ArrayList<HiddenTrack>()
            for (track in all.distinctBy { it.id }) {
                val rule = distinctRules.firstOrNull { it.matches(track) }
                if (rule == null) visible += track else hidden += HiddenTrack(track, rule)
            }
            val collator = collator(locale)
            fun <T> byTitle(items: List<T>, track: (T) -> Track): List<T> =
                items.map { collator.getCollationKey(track(it).title) to it }
                    .sortedWith(compareBy<Pair<CollationKey, T>> { it.first }.thenBy { track(it.second).id.raw })
                    .map { it.second }
            return LibrarySnapshot(byTitle(visible) { it }, byTitle(hidden) { it.track }, distinctRules, locale)
        }
    }
}

data class ArtistSummary(val name: ArtistName, val trackCount: Int, val cover: ArtKey)

/** Secondary strength: accents order, case does not, so "abba" and "ABBA" tie and fall back to id. */
private fun collator(locale: Locale): Collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
