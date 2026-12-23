package com.xlollx.songport.sync

import kotlinx.serialization.Serializable

/**
 * How many songs of a sync's source its service counts and does not list, over the runs. Many playlists
 * have such a gap for good (a deleted video, a song no longer offered), and there a removal must go on
 * being made; a gap that has just appeared may be a page the service did not send, and the songs on it
 * were removed by nobody. So a gap is only trusted once it is seen again later: until then the songs
 * missing from the listing wait. Like [com.xlollx.songport.data.LastWrites] it belongs to the device
 * that runs the sync.
 */
@Serializable
data class ListingGap(
    /** The source it is about ([com.xlollx.songport.data.FileStore.sideKey]). */
    val side: String,
    /** The gap of the last run that read it. */
    val gap: Int = 0,
    /** Since when it has been [gap]. */
    val at: Long = 0,
    /** The gap seen to last: no larger one has been seen twice since. */
    val lasting: Int = 0,
    /** Tracks of the target that the run which found the gap larger did not remove. */
    val waiting: Set<String> = emptySet(),
    /** All that this main playlist of a multi sync lists has reached the sync's own list, although its service counts a few more. */
    val given: Boolean = false,
) {
    fun lasts(gap: Int, now: Long): Boolean = gap <= lasting || (gap == this.gap && now - at >= SETTLES_MS)

    /** The tracks found missing by an earlier run, which a gap that grew again since says nothing about. */
    fun waited(now: Long): Set<String> = if (now - at >= SETTLES_MS) waiting else emptySet()

    /** After a run that found [gap] ([lasts]: one to trust) and left [waiting] on the target. */
    fun next(gap: Int, lasts: Boolean, now: Long, waiting: Set<String>): ListingGap = when {
        lasts -> copy(gap = gap, at = if (gap == this.gap) at else now, lasting = gap, waiting = emptySet())
        gap == this.gap -> this
        else -> copy(gap = gap, at = now, waiting = waiting)
    }

    companion object {
        /** Two runs one after the other may well meet the same bad moment of a service. */
        const val SETTLES_MS = 30 * 60_000L
    }
}
