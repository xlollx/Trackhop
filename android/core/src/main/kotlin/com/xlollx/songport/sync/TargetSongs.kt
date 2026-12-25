package com.xlollx.songport.sync

import kotlinx.serialization.Serializable

/**
 * The songs that the playlist a sync writes to is known to hold: those its last runs found there and those
 * they put there. A service may list fewer than it holds, once or for hours, and gives no error; a sync that
 * took what is not listed for not there would add it again, and where a song goes in twice it stays twice.
 *
 * So a known song that is not listed waits. Whether it is still there is told as for the songs of a multi
 * sync ([HiddenSongs]): by how many songs the service counts and does not list. Out of the count too, it is
 * added at once, unless this sync put it there in the last few hours, as the count may come as late as the
 * listing. While the service counts it, it waits, for days if need be: added again it would be there twice. So one
 * that the user took out waits too, as long as as many others are hidden. Time alone ([ListingGap.SETTLES_MS]) ends
 * the wait only where there is nothing better: in runs without a count, and for the [guessed].
 *
 * Only of a sync from one playlist to another; the common state of a pair that follows removals says it better
 * ([com.xlollx.songport.data.PairState]). Like [ListingGap] it belongs to the device that runs the sync.
 */
@Serializable
data class TargetSongs(
    /** The playlist it is about ([com.xlollx.songport.data.FileStore.sideKey]). */
    val side: String,
    /** By their id there. */
    val ids: Set<String> = emptySet(),
    /** Those of [ids] put there in the last hours, by when. */
    val put: Map<Long, Set<String>> = emptyMap(),
    val hidden: HiddenSongs = HiddenSongs(),
    /** No listing has had all of [ids] yet: how many songs this playlist counts and never lists is not known. */
    val unsure: Boolean = false,
    /** Those that were missing while that was so: they may never have been there, or be out for good behind a gap that always was. */
    val guessed: Set<String> = emptySet(),
) {
    /** After a listing of the songs [listed], on a playlist that counts [counted] more than it lists (-1: not known) and names the entries [named] among those. */
    fun read(counted: Int, named: List<String>, listed: Set<String>, now: Long): TargetSongs {
        val missing = ids.filterNotTo(HashSet()) { it in listed }
        // Where there never is a count too, a known song that is missing waits.
        val next = hidden.copy(counts = true).next(counted, named, listed, missing, listed.count { it !in ids }, now)
        val late = put.filterKeys { now - it < ListingGap.SETTLES_MS }
        val stay = missing.filter { id -> next.why(id, now).let { it != null && it != HiddenSongs.Why.GONE } || late.values.any { id in it } }
        // Nothing known: how many it does not list says nothing yet.
        val blind = unsure && ids.isEmpty()
        return copy(
            ids = listed + stay, put = late, hidden = if (blind) next.copy(gap = 0) else next, unsure = blind || unsure && missing.isNotEmpty(),
            guessed = if (unsure) missing else guessed intersect missing,
        )
    }

    /** Not listed, and known to be there for good: its service says so. */
    fun named(id: String): Boolean = hidden.songs[id]?.why == HiddenSongs.Why.NAMED

    /** Whether the song [id], that the last listing ([read]) lacks, is not to be added now. One in doubt goes at once too when the count no longer leaves room for it ([HiddenSongs.Mark.left]). */
    fun waits(id: String, now: Long): Boolean = id in ids && (put.any { (at, some) -> now - at < ListingGap.SETTLES_MS && id in some } ||
        hidden.songs[id].let { m -> m != null && m.why != HiddenSongs.Why.GONE && m.left == 0L &&
            (m.why == HiddenSongs.Why.NAMED || m.why != HiddenSongs.Why.UNCOUNTED && id !in guessed || now - m.at < ListingGap.SETTLES_MS) })

    /** Whether reading once more may say something: [more] songs that it counts are not listed, or a known one is not, and that is not how the playlist is by now. */
    fun doubts(more: Int, listed: Set<String>): Boolean = more > hidden.gap ||
        ids.any { id -> id !in listed && hidden.songs[id]?.why.let { it != HiddenSongs.Why.NAMED && it != HiddenSongs.Why.SETTLED } }

    /** After a run that put the songs [added] there. */
    fun wrote(added: Set<String>, now: Long): TargetSongs = if (added.isEmpty()) this else copy(ids = ids + added, guessed = guessed - added, put = put + (now to put[now].orEmpty() + added))

    fun without(removed: Set<String>): TargetSongs = if (removed.isEmpty()) this else
        copy(ids = ids - removed, put = put.mapValues { it.value - removed }.filterValues { it.isNotEmpty() })
}
