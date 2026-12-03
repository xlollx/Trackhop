package com.xlollx.songport.providers

import com.xlollx.songport.model.Track
import kotlin.math.abs

/**
 * Removal by position (Subsonic, Funkwhale, Synology, Lyrion) on a playlist read again just before:
 * between the run's first read and the removal the playlist may have changed (a song taken out at
 * the top on another device), and the positions read then would take the songs next to the wanted
 * ones. Pure Kotlin.
 */
internal object EntryPositions {
    /**
     * Where each of [tracks] (its `itemId` the position it had when read) is in [ids], the playlist's
     * song ids as it is now: the same position while that song is still there, else the nearest copy of
     * it no other track took; none for a song no longer in the playlist. Each position at most once.
     */
    fun now(ids: List<String>, tracks: List<Track>): List<Int> {
        val taken = HashSet<Int>()
        val moved = ArrayList<Pair<Int, String>>()
        for (t in tracks) {
            val at = t.itemId?.toIntOrNull() ?: continue
            if (ids.getOrNull(at) == t.id && taken.add(at)) continue
            moved += at to t.id
        }
        val out = ArrayList(taken)
        for ((at, id) in moved) {
            val near = ids.indices.filter { ids[it] == id && it !in taken }.minByOrNull { abs(it - at) } ?: continue
            taken += near
            out += near
        }
        return out.sorted()
    }

    /** The song ids of a playlist by position, from its tracks as read (their `itemId`); "" where none was read. */
    fun ids(listed: List<Track>): List<String> {
        val at = listed.mapNotNull { t -> t.itemId?.toIntOrNull()?.takeIf { it >= 0 }?.let { it to t.id } }
        val out = MutableList((at.maxOfOrNull { it.first } ?: -1) + 1) { "" }
        for ((i, id) in at) out[i] = id
        return out
    }
}
