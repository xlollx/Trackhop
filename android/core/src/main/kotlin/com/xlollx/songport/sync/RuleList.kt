package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/** One of the lists a [RuleList] is made from: a playlist, the liked songs, a File playlist, or another playlist by rules. */
@Serializable
data class RuleInput(val provider: String, val playlistId: String, val name: String = "")

/**
 * A playlist by rules: lists the user already has put together ([from]) less others ([minus]), and of
 * those songs the ones that pass every rule that is set. The source of an ordinary sync
 * ([com.xlollx.songport.providers.RulesProvider]), worked out again at every run.
 *
 * A rule that asks what a service does not say about a song (no year, no genre, no date) is never
 * taken for a no nor for a yes: the song is left out and named ([Result.unjudged]), or kept and named
 * where the user chose so ([keepUnjudged]). One rule that fails for sure settles it: a song of 1974 is
 * out of "the nineties, not explicit" whatever is known of its words.
 */
@Serializable
data class RuleList(
    val id: String,
    val name: String,
    val from: List<RuleInput> = emptyList(),
    /** Only the songs that are in every list of [from], not in any of them. */
    val inAll: Boolean = false,
    val minus: List<RuleInput> = emptyList(),
    /** Any of these artists; none of those. */
    val artists: List<String> = emptyList(),
    val notArtists: List<String> = emptyList(),
    /** Any of these genres: "rock" is also "Alternative Rock", never "Rocksteady". */
    val genres: List<String> = emptyList(),
    /** From and to, both included; 0 for open. */
    val yearFrom: Int = 0,
    val yearTo: Int = 0,
    /** Added in the last N days (0: any time). */
    val addedDays: Int = 0,
    /** Only explicit (true) or only not explicit (false); null: either. */
    val explicit: Boolean? = null,
    /** Only the songs that say they are Christmas ones (true), or only the others (false); null: either. See [Christmas]. */
    val christmas: Boolean? = null,
    val keepUnjudged: Boolean = false,
    /** At most this many songs, after [order] (0: all). */
    val limit: Int = 0,
    val order: Order = Order.LISTED,
) {
    enum class Order {
        /** As the lists have them, one list after the other. */
        LISTED, ADDED_NEW, ADDED_OLD, YEAR_NEW, YEAR_OLD, ARTIST, TITLE,
        /** By [Track.bpm], which only the user's own files and servers say. */
        TEMPO_SLOW, TEMPO_FAST;

        companion object {
            val TEMPOS = setOf(TEMPO_SLOW, TEMPO_FAST)
        }
    }

    /** What a service may not say about a song. */
    enum class Missing { ARTIST, GENRE, YEAR, ADDED, EXPLICIT, TEMPO }

    data class Unjudged(val track: Track, val missing: Set<Missing>)

    /** The songs, in order, and those the rules could not judge (among [tracks] too with [keepUnjudged]). */
    data class Result(val tracks: List<Track>, val unjudged: List<Unjudged>)

    val lists: List<RuleInput> get() = from + minus

    /** As it is kept: names trimmed, nothing twice. */
    fun clean(): RuleList {
        fun List<String>.tidy() = map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        return copy(
            name = name.trim().take(MAX_NAME), from = from.distinctBy { it.provider to it.playlistId }, minus = minus.distinctBy { it.provider to it.playlistId },
            artists = artists.tidy(), notArtists = notArtists.tidy(), genres = genres.tidy(),
        )
    }

    /** What is wrong with it as it is written, as a text's name; null when it can be used. */
    fun problem(): String? = when {
        name.isBlank() -> "rules_error_name"
        from.isEmpty() -> "rules_error_no_list"
        lists.size > MAX_LISTS -> "rules_error_too_many"
        lists.any { it.playlistId in NOT_SONGS } -> "rules_error_not_songs"
        minus.any { m -> from.any { it.provider == m.provider && it.playlistId == m.playlistId } } -> "rules_error_both"
        yearFrom < 0 || yearTo < 0 || (yearFrom > 0 && yearTo > 0 && yearFrom > yearTo) -> "rules_error_years"
        addedDays < 0 || limit < 0 -> "rules_error_number"
        // Opened from a file ([RulesFile]), and not found here.
        lists.any { RulesFile.toChoose(it) != null } -> "rules_error_choose"
        else -> null
    }

    /**
     * The songs of [added] (the lists of [from], read whole) that are in none of [taken] and pass the
     * rules. The same song in two lists is one: the first copy, with what the others know and it lacks.
     * [byThen]: by id, a time a song without a date is known to have been there already.
     */
    fun of(added: List<List<Track>>, taken: List<List<Track>> = emptyList(), now: Long = System.currentTimeMillis(), byThen: Map<String, Long> = emptyMap()): Result {
        val lists = if (!inAll || added.size < 2) added else {
            val others = added.drop(1).map { SongSet(it) }
            listOf(added.first().filter { t -> others.all { t in it } })
        }
        val out = SongSet(taken.flatten())
        val once = once(lists.flatten(), if (inAll) added.drop(1).flatten() else emptyList()).filter { it !in out }
        val unjudged = ArrayList<Unjudged>()
        val passed = once.filter { t ->
            val missing = judge(t, now, byThen[t.id]) ?: return@filter false
            if (missing.isNotEmpty()) unjudged += Unjudged(t, missing)
            missing.isEmpty() || keepUnjudged
        }
        val sorted = sorted(passed)
        if (limit == 0 || sorted.size <= limit) return Result(sorted, unjudged)
        // Cut off by a limit because the service does not say its place in the order: not judged either.
        val asked = when (order) { Order.ADDED_NEW, Order.ADDED_OLD -> Missing.ADDED; Order.YEAR_NEW, Order.YEAR_OLD -> Missing.YEAR; Order.TEMPO_SLOW, Order.TEMPO_FAST -> Missing.TEMPO; else -> null }
        val known = unjudged.mapTo(HashSet()) { it.track.id }
        if (asked != null) sorted.drop(limit).filter { it.id !in known && when (asked) { Missing.YEAR -> it.year == 0; Missing.TEMPO -> it.bpm == 0; else -> it.addedAt == 0L } }
            .forEach { unjudged += Unjudged(it, setOf(asked)) }
        return Result(sorted.take(limit), unjudged)
    }

    /** Null: a rule says no. Else what the rules asked and nobody knows: empty when the song passes. */
    private fun judge(t: Track, now: Long, byThen: Long?): Set<Missing>? {
        // Never missing: a song that does not say it is one is not one.
        if (christmas != null && Christmas.about(t) != christmas) return null
        val missing = LinkedHashSet<Missing>()
        val names = t.artists.filter { it.isNotBlank() }.flatMapTo(HashSet()) { a -> listOfNotNull(Matcher.normalizeArtist(a), Matcher.primaryArtist(a)?.let { Matcher.normalizeArtist(it) }) }
        if (artists.isNotEmpty() || notArtists.isNotEmpty()) {
            if (names.isEmpty()) missing += Missing.ARTIST
            else {
                if (notArtists.any { Matcher.normalizeArtist(it) in names }) return null
                if (artists.isNotEmpty() && artists.none { Matcher.normalizeArtist(it) in names }) return null
            }
        }
        if (genres.isNotEmpty()) {
            if (t.genre.isBlank()) missing += Missing.GENRE
            else { val mine = " " + words(t.genre) + " "; if (genres.none { (" " + words(it) + " ") in mine }) return null }
        }
        if (yearFrom > 0 || yearTo > 0) {
            if (t.year <= 0) missing += Missing.YEAR
            else if ((yearFrom > 0 && t.year < yearFrom) || (yearTo > 0 && t.year > yearTo)) return null
        }
        if (addedDays > 0) {
            // No date, but there before this rule's days began: a plain no.
            val at = if (t.addedAt > 0) t.addedAt else byThen?.takeIf { it < since(now) }
            if (at == null) missing += Missing.ADDED else if (at < since(now)) return null
        }
        if (explicit != null) {
            if (t.explicit == null) missing += Missing.EXPLICIT
            else if (t.explicit != explicit) return null
        }
        return missing
    }

    /** The first moment that counts as "in the last [addedDays] days": the same all day long, so that two runs of one day agree. */
    fun since(now: Long): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(addedDays.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Songs whose place in the order is not known go last, as the lists had them. */
    private fun sorted(tracks: List<Track>): List<Track> = when (order) {
        Order.LISTED -> tracks
        Order.ADDED_NEW -> tracks.sortedWith(compareBy<Track> { it.addedAt == 0L }.thenByDescending { it.addedAt })
        Order.ADDED_OLD -> tracks.sortedWith(compareBy<Track> { it.addedAt == 0L }.thenBy { it.addedAt })
        Order.YEAR_NEW -> tracks.sortedWith(compareBy<Track> { it.year == 0 }.thenByDescending { it.year })
        Order.YEAR_OLD -> tracks.sortedWith(compareBy<Track> { it.year == 0 }.thenBy { it.year })
        Order.ARTIST -> PlaylistOps.sort(tracks, PlaylistOps.SortKey.ARTIST)
        Order.TITLE -> PlaylistOps.sort(tracks, PlaylistOps.SortKey.TITLE)
        Order.TEMPO_SLOW -> tracks.sortedWith(compareBy<Track> { it.bpm == 0 }.thenBy { it.bpm })
        Order.TEMPO_FAST -> tracks.sortedWith(compareBy<Track> { it.bpm == 0 }.thenByDescending { it.bpm })
    }

    companion object {
        const val MAX_LISTS = 20
        const val MAX_NAME = 100
        private val NOT_SONGS = setOf(com.xlollx.songport.providers.MusicProvider.ALBUMS_ID, com.xlollx.songport.providers.MusicProvider.ARTISTS_ID, com.xlollx.songport.providers.MusicProvider.PODCASTS_ID)

        private fun words(s: String): String = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

        /** [tracks] with each song once, knowing what any copy of it (there, or in [others]) knows. */
        private fun once(tracks: List<Track>, others: List<Track>): List<Track> {
            val extra = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>())
            val better = java.util.IdentityHashMap<Track, Track>()
            val listed = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>()).apply { addAll(tracks) }
            for (g in Duplicates.groups(tracks + others)) {
                val first = g.first()
                extra.addAll(g.drop(1).filter { it in listed })
                better[first] = first.copy(
                    year = first.year.takeIf { it > 0 } ?: g.firstOrNull { it.year > 0 }?.year ?: 0,
                    genre = first.genre.ifBlank { g.firstOrNull { it.genre.isNotBlank() }?.genre.orEmpty() },
                    bpm = first.bpm.takeIf { it > 0 } ?: g.firstOrNull { it.bpm > 0 }?.bpm ?: 0,
                    // The last time any of the lists got it.
                    addedAt = g.maxOf { it.addedAt },
                    isrc = first.isrc ?: g.firstOrNull { it.isrc != null && !it.isrcDerived }?.isrc,
                )
            }
            return tracks.filter { it !in extra }.map { better[it] ?: it }
        }
    }
}
