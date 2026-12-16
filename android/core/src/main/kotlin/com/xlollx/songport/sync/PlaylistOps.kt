package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import java.text.Collator
import java.util.Locale
import kotlin.random.Random

/**
 * Trasformazioni di una lista di brani per gli strumenti "nuova playlist da…": copia, unione,
 * divisione, ordinamento, mescolamento. Il risultato va sempre in una playlist NUOVA sullo stesso
 * servizio, quindi gli id restano validi e l'originale non si tocca. Kotlin puro, coperto dai test.
 */
object PlaylistOps {

    enum class SortKey { ARTIST, TITLE, ALBUM, YEAR, ADDED, DURATION, REVERSE }

    /** Unisce piu' liste nell'ordine dato; con [dropDuplicates] tiene solo la prima copia di ogni brano. */
    fun merge(lists: List<List<Track>>, dropDuplicates: Boolean): List<Track> {
        val all = lists.flatten()
        if (!dropDuplicates) return all
        // Per identita': due copie identiche dello stesso brano sono comunque due elementi distinti.
        val extras = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>())
        Duplicates.groups(all).forEach { extras.addAll(it.drop(1)) }
        return all.filter { it !in extras }
    }

    /** Parti consecutive di al massimo [size] brani (l'ultima puo' essere piu' corta). */
    fun split(tracks: List<Track>, size: Int): List<List<Track>> = tracks.chunked(size.coerceAtLeast(1))

    /** How [group] and [splitInto] bring songs together: by their first artist or by their album. */
    enum class GroupKey { ARTIST, ALBUM }

    /** The value a song is grouped and picked by: trimmed and lowercase, so "Beatles" and "beatles " are one. Empty = none. */
    fun keyOf(t: Track, by: GroupKey): String =
        (if (by == GroupKey.ARTIST) t.artists.firstOrNull().orEmpty() else t.album).trim().lowercase(Locale.ROOT)

    /**
     * Stable grouping: the songs of one artist (or album) scattered in the list are brought together
     * where the first of them is, keeping their order inside the group and the groups' order of first
     * appearance. A song with no artist (or album) is never moved into a group: it keeps its own place
     * among the groups.
     */
    fun group(tracks: List<Track>, by: GroupKey): List<Track> {
        val groups = LinkedHashMap<Any, MutableList<Track>>()
        tracks.forEachIndexed { i, t ->
            val v = keyOf(t, by)
            val k: Any = if (v.isEmpty()) i else v // each song without a value is a group of its own
            groups.getOrPut(k) { ArrayList() } += t
        }
        return groups.values.flatten()
    }

    /**
     * The values a list holds, in order of first appearance, with how many songs have each: the
     * shown name is the first spelling met. Songs with no value are left out.
     */
    fun valuesOf(tracks: List<Track>, by: GroupKey): List<Pair<String, Int>> {
        val seen = LinkedHashMap<String, Pair<String, Int>>()
        for (t in tracks) {
            val k = keyOf(t, by)
            if (k.isEmpty()) continue
            val shown = (if (by == GroupKey.ARTIST) t.artists.first() else t.album).trim()
            seen[k] = seen[k]?.let { it.first to it.second + 1 } ?: (shown to 1)
        }
        return seen.values.toList()
    }

    /** One part of [splitInto]: its name and what goes in it (artists and albums by name, songs by position in the list). */
    data class Part(val name: String, val artists: Set<String> = emptySet(), val albums: Set<String> = emptySet(), val songs: Set<Int> = emptySet())

    /** What [splitInto] makes: the named parts, in the order given, and the songs no part took. */
    data class Split(val parts: List<Pair<String, List<Track>>>, val rest: List<Track>)

    /**
     * Splits into named parts by chosen artists, albums or songs. Each song goes to ONE part only: the
     * first that picked the song itself, else the first that picked its album, else the first that
     * picked its (first) artist. With [restName] the songs no part took become a last part with that
     * name; without, they stay only in the original. Between 2 and 5 parts in all, the rest's
     * included. A part that ends up empty is left out (no empty playlist is made).
     */
    fun splitInto(tracks: List<Track>, parts: List<Part>, restName: String? = null): Split {
        val total = parts.size + if (restName != null) 1 else 0
        require(total in 2..5) { "Between 2 and 5 parts." }
        fun norm(s: Set<String>) = s.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
        val artists = parts.map { norm(it.artists) }
        val albums = parts.map { norm(it.albums) }
        val out = parts.map { ArrayList<Track>() }
        val rest = ArrayList<Track>()
        tracks.forEachIndexed { i, t ->
            val album = keyOf(t, GroupKey.ALBUM)
            val artist = keyOf(t, GroupKey.ARTIST)
            val at = parts.indices.firstOrNull { i in parts[it].songs }
                ?: parts.indices.firstOrNull { album.isNotEmpty() && album in albums[it] }
                ?: parts.indices.firstOrNull { artist.isNotEmpty() && artist in artists[it] }
            if (at != null) out[at] += t else rest += t
        }
        val made = parts.mapIndexed { i, p -> p.name to out[i].toList() } + listOfNotNull(restName?.let { it to rest.toList() })
        return Split(made.filter { it.second.isNotEmpty() }, rest)
    }

    /**
     * Two-level sort: by [key], then, among songs equal on it, by [then]; songs equal on both keep
     * their order in the list (so "album, then playlist order" keeps an album's songs as they were
     * added). Unknown years, dates and lengths go last on each level. [SortKey.REVERSE] is not a level.
     */
    fun sort(tracks: List<Track>, key: SortKey, then: SortKey?, locale: Locale = Locale.getDefault()): List<Track> {
        require(key != SortKey.REVERSE && then != SortKey.REVERSE) { "Reverse order is not a sort level." }
        val c = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        fun level(k: SortKey): Comparator<Track> = when (k) {
            SortKey.ARTIST -> Comparator { a, b -> c.compare(a.artists.firstOrNull().orEmpty(), b.artists.firstOrNull().orEmpty()) }
            SortKey.TITLE -> Comparator { a, b -> c.compare(a.title, b.title) }
            SortKey.ALBUM -> Comparator { a, b -> c.compare(a.album, b.album) }
            SortKey.YEAR -> compareBy<Track> { it.year == 0 }.thenBy { it.year }
            SortKey.ADDED -> compareBy<Track> { it.addedAt == 0L }.thenBy { it.addedAt }
            SortKey.DURATION -> compareBy<Track> { it.durationMs == 0L }.thenBy { it.durationMs }
            SortKey.REVERSE -> error("not a level")
        }
        val cmp = if (then == null || then == key) level(key) else level(key).then(level(then))
        return tracks.sortedWith(cmp)
    }

    fun sort(tracks: List<Track>, key: SortKey, locale: Locale = Locale.getDefault()): List<Track> {
        val c = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        fun cmp(a: String, b: String) = c.compare(a, b)
        val byArtist = Comparator<Track> { a, b -> cmp(a.artists.firstOrNull().orEmpty(), b.artists.firstOrNull().orEmpty()) }
        val byAlbum = Comparator<Track> { a, b -> cmp(a.album, b.album) }
        val byTitle = Comparator<Track> { a, b -> cmp(a.title, b.title) }
        return when (key) {
            SortKey.ARTIST -> tracks.sortedWith(byArtist.then(byAlbum).then(byTitle))
            SortKey.TITLE -> tracks.sortedWith(byTitle.then(byArtist))
            SortKey.ALBUM -> tracks.sortedWith(byAlbum.then(byArtist))
            // Unknown values (0) sink to the end rather than pretending to be the oldest or shortest.
            SortKey.YEAR -> tracks.sortedWith(compareBy<Track> { it.year == 0 }.thenBy { it.year }.then(byArtist).then(byAlbum))
            SortKey.ADDED -> tracks.sortedWith(compareBy<Track> { it.addedAt == 0L }.thenBy { it.addedAt })
            SortKey.DURATION -> tracks.sortedWith(compareBy<Track> { it.durationMs == 0L }.thenBy { it.durationMs })
            SortKey.REVERSE -> tracks.asReversed().toList()
        }
    }

    /**
     * Mescola evitando, dove possibile, due brani dello stesso artista uno dopo l'altro: un
     * mescolamento "puro" li avvicina spesso, e a orecchio sembra poco casuale.
     */
    fun shuffle(tracks: List<Track>, random: Random = Random.Default): List<Track> {
        val pool = tracks.shuffled(random).toMutableList()
        val out = ArrayList<Track>(pool.size)
        while (pool.isNotEmpty()) {
            val last = out.lastOrNull()?.artists?.firstOrNull()?.lowercase()
            val i = pool.indexOfFirst { it.artists.firstOrNull()?.lowercase() != last }.takeIf { it >= 0 } ?: 0
            out += pool.removeAt(i)
        }
        return out
    }
}
