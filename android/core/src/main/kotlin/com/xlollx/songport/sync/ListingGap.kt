package com.xlollx.songport.sync

import kotlinx.serialization.Serializable

/**
 * How many songs of a sync's source its service counts and does not list, over the runs. Many playlists
 * have such a gap for good (a deleted video, a song no longer offered), and there a removal must go on
 * being made; a gap that has just appeared may be a page the service did not send, and the songs on it
 * were removed by nobody. A number does not tell the two apart (every page has the same size), the songs
 * do: one missing from the listing goes once it has been missing for [SETTLES_MS], and only when none
 * waits any more is the gap taken for how this playlist is. Like [com.xlollx.songport.data.LastWrites]
 * it belongs to the device that runs the sync.
 */
@Serializable
data class ListingGap(
    /** The source it is about ([com.xlollx.songport.data.FileStore.sideKey]). */
    val side: String,
    /** The gap of the last run that read it. */
    val gap: Int = 0,
    /** Since when it has been larger than [lasting]; 0 when it is not. */
    val at: Long = 0,
    /** The gap that is how this playlist is; a smaller one seen since takes its place. */
    val lasting: Int = 0,
    /** Tracks of the target that the runs since [at] found missing from the listing, and when the first of them did: each until it is listed again. */
    val missing: Map<String, Long> = emptyMap(),
    /** When this main playlist of a multi sync first gave the sync's own list all it lists, although its service counts more. */
    val gaveAt: Long = 0,
    /** It did so again [SETTLES_MS] later: what neither of the two listings had is not there to be given. */
    val given: Boolean = false,
) {
    fun lasts(gap: Int): Boolean = gap <= lasting

    /** The gap is no larger than what is known to last, but [came] songs came with it: a page that is back, and another one lost in its place. */
    fun swapped(gap: Int, came: Int): Boolean = gap in PAGE..lasting && came * 2 >= gap

    /**
     * The missing tracks that have been so for long enough. With a [large] gap that has grown again since the
     * last run, half the playlist may be missing: a day more, so that a third daily run is the one that believes it.
     */
    fun waited(gap: Int, large: Boolean, now: Long): Set<String> {
        val enough = if (large && gap > this.gap) SETTLES_LARGE_MS else SETTLES_MS
        return missing.filterValues { now - it >= enough }.keys
    }

    /**
     * After a run that found [gap] and, where that is not one to trust ([lasts] false), [missing] tracks of
     * the target not listed, of which [waiting] were left there.
     */
    fun next(gap: Int, lasts: Boolean, now: Long, missing: Set<String> = emptySet(), waiting: Set<String> = emptySet()): ListingGap {
        if (lasts) return copy(gap = gap, at = 0, lasting = gap, missing = emptyMap())
        val since = if (at == 0L) now else at
        // Seen by the last run too, and no smaller than it is now: nothing it hides is still in doubt.
        if (waiting.isEmpty() && now - since >= SETTLES_MS && gap <= this.gap) return next(gap, true, now)
        return copy(gap = gap, at = since, lasting = lasting.takeIf { it < gap } ?: 0, missing = missing.associateWith { this.missing[it] ?: now })
    }

    /**
     * After a run that gave the multi sync's list all this playlist lists, [but] for so many songs that it
     * counts: the [first] one, or one after it. Whole once, it has given everything and needs no mark for that.
     */
    fun gave(but: Int, first: Boolean, now: Long): ListingGap = when {
        given -> this
        gaveAt == 0L -> if (first && but > 0) copy(gaveAt = now) else this
        else -> copy(given = but == 0 || now - gaveAt >= SETTLES_MS)
    }

    /** The list that [given] and [missing] speak of is gone. */
    fun anew(): ListingGap = copy(at = 0, missing = emptyMap(), gaveAt = 0, given = false)

    companion object {
        /** A service has bad hours: runs closer than this may well meet the same ones. */
        const val SETTLES_MS = 6 * 3_600_000L
        const val SETTLES_LARGE_MS = 36 * 3_600_000L
        /** No service sends its lists in pages smaller than this. */
        const val PAGE = 10
    }
}
