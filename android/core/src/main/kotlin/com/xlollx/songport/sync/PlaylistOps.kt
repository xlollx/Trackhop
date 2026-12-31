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

    /**
     * [valuesOf], the most songs first (equal counts keep their order of first appearance): the
     * artists or albums a split offers to tick, the biggest on top.
     */
    fun ranked(tracks: List<Track>, by: GroupKey): List<Pair<String, Int>> = valuesOf(tracks, by).sortedByDescending { it.second }

    /** The most playlists one split by artist, album or songs makes, the rest's included. */
    const val MAX_PARTS = 5

    /** How many parts can be picked: [MAX_PARTS], less one when the songs in no part become one more playlist. */
    fun maxPicks(restAsPart: Boolean): Int = MAX_PARTS - if (restAsPart) 1 else 0

    /** Whether [picked] parts, plus the rest when [restAsPart], is a split [splitInto] takes (2 to [MAX_PARTS] in all). */
    fun canSplit(picked: Int, restAsPart: Boolean): Boolean = picked >= 1 && picked + (if (restAsPart) 1 else 0) in 2..MAX_PARTS

    /**
     * The ones ticked before the user touches anything: the biggest [ranked] values, three at most
     * (fewer when the cap of [maxPicks] is lower), so the first result is already a sensible split.
     */
    fun defaultPicks(ranked: List<Pair<String, Int>>, restAsPart: Boolean, wanted: Int = 3): List<String> =
        ranked.take(minOf(wanted, maxPicks(restAsPart))).map { it.first }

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
        require(total in 2..MAX_PARTS) { "Between 2 and $MAX_PARTS parts." }
        val out = parts.map { ArrayList<Track>() }
        val rest = ArrayList<Track>()
        placeOf(tracks, parts).forEachIndexed { i, at -> if (at >= 0) out[at] += tracks[i] else rest += tracks[i] }
        val made = parts.mapIndexed { i, p -> p.name to out[i].toList() } + listOfNotNull(restName?.let { it to rest.toList() })
        return Split(made.filter { it.second.isNotEmpty() }, rest)
    }

    /**
     * Where each song of [tracks] goes among [parts]: the part's index, or -1 for none. The rule of
     * [splitInto] (own pick, then album, then artist), with no limit on how many parts: the live
     * counts of a split being chosen, empty parts included.
     */
    fun placeOf(tracks: List<Track>, parts: List<Part>): IntArray {
        fun norm(s: Set<String>) = s.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
        val artists = parts.map { norm(it.artists) }
        val albums = parts.map { norm(it.albums) }
        return IntArray(tracks.size) { i ->
            val t = tracks[i]
            val album = keyOf(t, GroupKey.ALBUM)
            val artist = keyOf(t, GroupKey.ARTIST)
            parts.indices.firstOrNull { i in parts[it].songs }
                ?: parts.indices.firstOrNull { album.isNotEmpty() && album in albums[it] }
                ?: parts.indices.firstOrNull { artist.isNotEmpty() && artist in artists[it] }
                ?: -1
        }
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

    /** Whether [t] has what an order goes by. */
    fun has(t: Track, by: PlaylistOrder.By): Boolean = when (by) {
        PlaylistOrder.By.TITLE -> t.title.isNotBlank()
        PlaylistOrder.By.ARTIST -> !t.artists.firstOrNull().isNullOrBlank()
        PlaylistOrder.By.ALBUM -> t.album.isNotBlank()
        PlaylistOrder.By.ADDED -> t.addedAt > 0
        PlaylistOrder.By.YEAR -> t.year > 0
        PlaylistOrder.By.TEMPO -> t.bpm > 0
        PlaylistOrder.By.SHUFFLE -> true
    }

    /**
     * [tracks] in the order the person picked for the playlist itself ([PlaylistOrder]). [backwards] turns the order
     * round (Z first, the newest first), not what is inside it: an album keeps its songs as they were. The songs
     * without a year, a date... go last either way; songs alike keep their order.
     */
    fun order(tracks: List<Track>, by: PlaylistOrder.By, backwards: Boolean, locale: Locale = Locale.getDefault()): List<Track> {
        val c = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        val title = Comparator<Track> { a, b -> c.compare(a.title, b.title) }
        val artist = Comparator<Track> { a, b -> c.compare(a.artists.firstOrNull().orEmpty(), b.artists.firstOrNull().orEmpty()) }
        val album = Comparator<Track> { a, b -> c.compare(a.album, b.album) }
        val (first, inside) = when (by) {
            PlaylistOrder.By.TITLE -> title to artist
            PlaylistOrder.By.ARTIST -> artist to album.then(title)
            PlaylistOrder.By.ALBUM -> album to artist
            PlaylistOrder.By.YEAR -> compareBy<Track> { it.year } to artist.then(album)
            PlaylistOrder.By.ADDED -> compareBy<Track> { it.addedAt } to null
            PlaylistOrder.By.TEMPO -> compareBy<Track> { it.bpm } to null
            PlaylistOrder.By.SHUFFLE -> return tracks
        }
        val round = if (backwards) first.reversed() else first
        val (known, unknown) = tracks.partition { has(it, by) }
        return known.sortedWith(if (inside == null) round else round.then(inside)) + unknown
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
