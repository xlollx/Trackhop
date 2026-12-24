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
) {
    enum class Why { NAMED, OPEN, SETTLED }

    @Serializable
    data class Mark(
        val at: Long, val why: Why,
        /** A run has said it. */
        val told: Boolean = false,
        /** Of an open one: since when the gap no longer leaves room for it. It may have been taken out, or another song may have left the count before the listing. */
        val left: Long = 0,
    )

    fun told() = copy(songs = songs.mapValues { it.value.copy(told = true) })

    /**
     * After a listing of the songs [listed], that lacks [missing] of the common state and has [fresh] songs
     * that it does not know, on a playlist that counts [counted] more than it lists (-1: not known) and
     * names the entries [named] among those.
     */
    fun next(counted: Int, named: List<String>, listed: Set<String>, missing: Set<String>, fresh: Int, now: Long): HiddenSongs {
        val names = named.toSet()
        val sure = missing.filter { it in names }.associateWith { (songs[it] ?: Mark(now, Why.NAMED)).copy(why = Why.NAMED) }
        if (counted < 0) return copy(songs = songs.filterKeys { it in missing } + sure)
        val more = unnamed(counted, named)
        val (still, over) = songs.entries.filter { it.value.why == Why.SETTLED }.partition { it.key in missing && it.key !in names }
        // One of them that is listed again, or named now, is no longer behind the gap: the same gap hides another song. So does a song listed for the first time.
        var before = (gap - over.count { it.key in listed || it.key in names }).coerceAtLeast(0)
        before -= minOf(before - more, fresh).coerceAtLeast(0)
        // Smaller with nothing more listed: a count that came before its listing, or an entry less. Taken for the second once it lasts.
        val lasts = lessAt > 0 && now - lessAt >= ListingGap.SETTLES_MS
        if (lasts) before = minOf(before, if (more < before) maxOf(more, less) else less)
        val at = if (more < before) lessAt.takeIf { it > 0 } ?: now else 0
        val held = if (more == 0 && before == 0) sure else still.associate { it.key to it.value } + sure
        val rest = missing - held.keys
        fun open(id: String) = songs[id]?.takeIf { it.why == Why.OPEN }
        if (rest.isEmpty() || more <= before) {
            // Taken out, all of them; one that was in doubt until now only once the count has stayed so for a while.
            val doubted = rest.mapNotNull { id -> open(id)?.let { id to it.copy(left = if (it.left > 0) it.left else now) } }.filter { (_, m) -> now - m.left < ListingGap.SETTLES_MS }
            return if (at > 0) HiddenSongs(before, held + doubted, more, at) else HiddenSongs(more, held + doubted)
        }
        val open = rest.associateWith { id -> open(id)?.copy(left = 0) ?: Mark(now, Why.OPEN) }
        val quiet = open.values.all { now - it.at >= COUNT_COMES_MS }
        return if (quiet) HiddenSongs(more, held + open.mapValues { it.value.copy(why = Why.SETTLED) }) else HiddenSongs(before, held + open)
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
