package com.xlollx.songport.sync

import kotlinx.serialization.Serializable

/**
 * The songs of a multi sync's playlist that left its listing while its service goes on counting them: a
 * video that was deleted or made private, a song no longer offered, a page that did not arrive. Nobody
 * took them out, so they stay on the other playlists. A song that the user takes out leaves the count too.
 *
 * So the two are told apart by how many songs the playlist counts and does not list, against how many it
 * did the last time that nothing was in doubt ([gap]). Not against the last run: a count may come hours
 * after the listing, or before it. Until that is settled, every run judges all the missing songs again.
 * Where the service names the entries it hides ([com.xlollx.songport.providers.MusicProvider.stillCounted]) there is nothing to guess:
 * those are left out of the gap.
 *
 * An entry known to be hidden may leave the playlist later: tidied away by the user, or by the service. The song
 * could not be played there any more, and still can elsewhere: it stays on the others until the user lets it go.
 * Part of the pair's common state ([com.xlollx.songport.data.PairState]), as it speaks of its links.
 */
@Serializable
data class HiddenSongs(
    val gap: Int = 0,
    /** By their id on that playlist. */
    val songs: Map<String, Mark> = emptyMap(),
    /** A smaller gap than [gap], since [lessAt]: not taken for how the playlist is yet. */
    val less: Int = 0,
    val lessAt: Long = 0,
    /** The service has said how many songs the playlist has: a run where it does not is an answer that is missing, and not how it always is. */
    val counts: Boolean = false,
) {
    enum class Why {
        NAMED, OPEN, SETTLED,
        /** It was [NAMED] or [SETTLED], and its entry is no longer in the playlist. */
        GONE,
        /** Missing in a run without a count. */
        UNCOUNTED,
    }

    @Serializable
    data class Mark(
        val at: Long, val why: Why,
        /** A run has said it. */
        val told: Boolean = false,
        /** Of an open one: since when the gap no longer leaves room for it. It may have been taken out, or another song may have left the count before the listing. */
        val left: Long = 0,
    )

    /** Why the song [id] of the playlist, missing from its listing, is not taken for removed; null when it is. */
    fun why(id: String, now: Long): Why? = songs[id]?.takeIf { it.why != Why.UNCOUNTED || now - it.at < ListingGap.SETTLES_MS }?.why

    /** How many wait for the user, or for time, and a run has said so: the preview is where they can be let go. Never those that are how the playlist is by now. */
    fun waiting(now: Long): Set<String> = songs.filter { (id, m) -> m.told && why(id, now).let { it == Why.OPEN || it == Why.UNCOUNTED } }.keys

    fun told() = copy(songs = songs.mapValues { it.value.copy(told = true) })

    /**
     * After a listing of the songs [listed], that lacks [missing] of the common state and has [fresh] songs
     * that it does not know, on a playlist that counts [counted] more than it lists (-1: not known) and
     * names the entries [named] among those.
     */
    fun next(counted: Int, named: List<String>, listed: Set<String>, missing: Set<String>, fresh: Int, now: Long): HiddenSongs {
        val names = named.toSet()
        val sure = missing.filter { it in names }.associateWith { (songs[it] ?: Mark(now, Why.NAMED)).copy(why = Why.NAMED) }
        val (still, over) = songs.entries.filter { it.value.why == Why.SETTLED }.partition { it.key in missing && it.key !in names }
        // One of them that is listed again, or named now, is no longer behind the gap: the same gap hides another song. So does a song listed for the first time.
        val back = over.count { it.key in listed || it.key in names }
        var before = (gap - back).coerceAtLeast(0)
        val smaller = (less - back).coerceAtLeast(0)
        if (counted < 0) {
            val waiting = if (counts) missing.filter { it !in songs }.associateWith { Mark(now, Why.UNCOUNTED) } else emptyMap()
            return copy(gap = before, less = smaller, songs = songs.filterKeys { it in missing } + waiting + sure)
        }
        val more = unnamed(counted, named)
        before -= minOf(before - more, fresh).coerceAtLeast(0)
        // Smaller with nothing more listed: a count that came before its listing, or an entry less. Taken for the second once it lasts.
        val lasts = lessAt > 0 && now - lessAt >= ListingGap.SETTLES_MS
        if (lasts) before = minOf(before, if (more < before) maxOf(more, smaller) else smaller)
        val at = if (more < before) lessAt.takeIf { it > 0 } ?: now else 0
        // No room left in the gap for those that were behind it, or no longer named with nothing more counted: their entries have left the playlist.
        val left = songs.filter { (id, m) -> id in missing && id !in names && (m.why == Why.SETTLED && before == 0 || m.why == Why.NAMED && more <= before) }
        val held = songs.filter { (id, m) -> id in missing && (m.why == Why.NAMED || m.why == Why.GONE) } + still.associate { it.key to it.value } +
            left.mapValues { Mark(now, Why.GONE) } + sure
        val rest = missing - held.keys
        fun open(id: String) = songs[id]?.takeIf { it.why == Why.OPEN }
        if (rest.isEmpty() || more <= before) {
            // Taken out, all of them; one that was in doubt until now only once the count has stayed so for a while.
            val doubted = rest.mapNotNull { id -> open(id)?.let { id to it.copy(left = if (it.left > 0) it.left else now) } }.filter { (_, m) -> now - m.left < ListingGap.SETTLES_MS }
            return if (at > 0) HiddenSongs(before, held + doubted, more, at, counts = true) else HiddenSongs(more, held + doubted, counts = true)
        }
        val open = rest.associateWith { id -> open(id)?.copy(left = 0) ?: Mark(now, Why.OPEN) }
        val quiet = open.values.all { now - it.at >= COUNT_COMES_MS }
        return if (quiet) HiddenSongs(more, held + open.mapValues { it.value.copy(why = Why.SETTLED) }, counts = true) else HiddenSongs(before, held + open, counts = true)
    }

    /** More songs are in doubt than the gap grew by: some of them were taken out, and which ones cannot be told. */
    fun mixed(counted: Int, named: List<String>): Boolean = songs.values.count { it.why == Why.OPEN }.let { it > 0 && it > unnamed(counted, named) - gap }

    companion object {
        /** By then a service has counted again. */
        private const val COUNT_COMES_MS = 18 * 3_600_000L

        /** Of [counted] songs that a playlist counts and does not list, how many are none of the entries it [named]. A gap smaller than those does not count them. */
        fun unnamed(counted: Int, named: List<String>): Int = if (counted < named.size) counted.coerceAtLeast(0) else counted - named.size
    }
}
