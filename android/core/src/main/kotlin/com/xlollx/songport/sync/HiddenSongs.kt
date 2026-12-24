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
 * Where the service names the entries it hides (MusicProvider.stillCounted) there is nothing to guess:
 * those are left out of the gap.
 * Part of the pair's common state ([com.xlollx.songport.data.PairState]), as it speaks of its links.
 */
@Serializable
data class HiddenSongs(
    val gap: Int = 0,
    /** By their id on that playlist. */
    val songs: Map<String, Mark> = emptyMap(),
) {
    enum class Why { NAMED, OPEN, SETTLED }

    @Serializable
    data class Mark(val at: Long, val why: Why)

    /**
     * After a listing of the songs [listed], that lacks [missing] of the common state, on a playlist that
     * counts [counted] more than it lists (-1: not known) and names the entries [named] among those.
     */
    fun next(counted: Int, named: List<String>, listed: Set<String>, missing: Set<String>, now: Long): HiddenSongs {
        val names = named.toSet()
        val sure = missing.filter { it in names }.associateWith { Mark(songs[it]?.at ?: now, Why.NAMED) }
        if (counted < 0) return HiddenSongs(gap, songs.filterKeys { it in missing } + sure)
        val more = unnamed(counted, named)
        if (more == 0) return HiddenSongs(0, sure)
        val (still, over) = songs.entries.filter { it.value.why == Why.SETTLED }.partition { it.key in missing && it.key !in names }
        // One of them that is listed again, or named now, is no longer behind the gap: the same gap hides another song.
        val before = (gap - over.count { it.key in listed || it.key in names }).coerceAtLeast(0)
        val held = still.associate { it.key to it.value } + sure
        val rest = missing - held.keys
        if (rest.isEmpty() || more <= before) return HiddenSongs(more, held)
        val open = rest.associateWith { id -> songs[id]?.takeIf { it.why == Why.OPEN } ?: Mark(now, Why.OPEN) }
        val quiet = open.values.all { now - it.at >= ListingGap.SETTLES_LARGE_MS }
        return if (quiet) HiddenSongs(more, held + open.mapValues { it.value.copy(why = Why.SETTLED) }) else HiddenSongs(before, held + open)
    }

    /** More songs are in doubt than the gap grew by: some of them were taken out, and which ones cannot be told. */
    fun mixed(counted: Int, named: List<String>): Boolean = songs.values.count { it.why == Why.OPEN }.let { it > 0 && it > unnamed(counted, named) - gap }

    private fun unnamed(counted: Int, named: List<String>) = (counted - named.size).coerceAtLeast(0)
}
