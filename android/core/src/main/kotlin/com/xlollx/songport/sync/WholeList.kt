package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A playlist's listing to write from. On some services an order, or a song added or taken out, is sent as
 * the playlist's whole list, and a song missing from it leaves the playlist for good. A service may list
 * late (not yet the songs just added) or in part (a page left out), without an error. So every such write
 * starts from here: a listing known to be whole, or an error, and nothing is written.
 */
object WholeList {
    private const val READINGS = 3

    /** Songs in a playlist that a listing to add from may leave out and nobody knew of ([toAddTo]). */
    private const val UNSEEN = 2

    /**
     * [playlistId] as it is now, to be written back. Whole is a listing with as many songs as the service
     * counts or, where it gives no count (or one behind the listing), one read twice alike; and never one
     * that lacks a song of [known] (ids the caller saw there, or put there), nor one that still shows a
     * song of [gone] (ids the caller took out: written back, they would be in the playlist again). [lost]:
     * entries the caller knows to be counted and to lead to no song.
     */
    suspend fun read(env: Env, provider: MusicProvider, playlistId: String, known: Set<String> = emptySet(), gone: Set<String> = emptySet(), lost: Int = 0): List<Track> = sure(env, provider, playlistId) { r ->
        val size = r.tracks.size
        val listed = r.tracks.mapTo(HashSet()) { it.id }
        val counted = r.count >= 0 && size in r.count - lost..r.count
        val lacks = known.count { it !in listed }
        val shown = gone.count { it in listed }
        when {
            lacks > 0 -> "$lacks known to be there not among the $size listed"
            shown > 0 -> "$shown just taken out still among the $size listed"
            size < r.count - lost -> "$size listed of the ${r.count} it counts"
            // More than it counts and some twice: a page given two times, or a count that lags. Not told apart.
            !counted && r.count >= 0 && listed.size < size -> "$size listed, some twice, and ${r.count} counted"
            counted || r.alike > 1 -> null
            else -> "no two listings alike"
        }
    }

    /** A [listing] to add from, and how many songs that are in the playlist it does not show ([hidden]). */
    class ToAdd(val listing: List<Track>, val hidden: Int)

    /**
     * [playlistId] to add to only what it lacks, after an add that failed or was cut short: always read
     * twice alike, as a count may come as late as the listing. It must show the songs it [held] already and
     * as many as the service counts, but for those [hidden] when it was last read: a service may count or
     * take songs that it never lists. [UNSEEN] more pass when every reading is alike, as nothing leaves the
     * playlist here; not a share of it, which on a long one is a whole block that would go in again.
     */
    suspend fun toAddTo(env: Env, provider: MusicProvider, playlistId: String, held: List<Track> = emptyList(), hidden: Int = 0): ToAdd {
        // Once each: a service may keep one copy of a song and say nothing (iBroadcast).
        val once = held.distinctBy { it.id }
        var unseen = 0
        val listing = sure(env, provider, playlistId) { r ->
            val gap = maxOf(0, r.count - r.tracks.size)
            val lacks = pair(r.tracks, once).songs.size
            unseen = maxOf(gap, lacks)
            // What says that the listing is behind, and what is in and neither shown nor held: added again.
            val unknown = maxOf(lacks - hidden, gap - maxOf(hidden, lacks))
            when {
                unknown <= 0 && r.alike > 1 || unknown <= UNSEEN && r.alike == READINGS -> null
                unknown > 0 -> "$unknown more than the $hidden hidden before not among the ${r.tracks.size} listed"
                else -> "no two listings alike"
            }
        }
        return ToAdd(listing, unseen)
    }

    /** One reading of a playlist: its [tracks], the [count] its service gives (-1: none), and how many readings running were [alike], this one included. */
    private class Reading(val tracks: List<Track>, val count: Int, val alike: Int)

    /** The first of a few fresh readings that [wrong] has nothing to say of. */
    private suspend fun sure(env: Env, provider: MusicProvider, playlistId: String, wrong: (Reading) -> String?): List<Track> = withContext(MusicProvider.FreshRead) {
        var before: List<String>? = null
        var alike = 0
        var why = ""
        repeat(READINGS) { n ->
            if (n > 0) delay(shrinkRereadMs)
            val count = provider.playlists(env).firstOrNull { it.id == playlistId }?.trackCount ?: -1
            val tracks = provider.tracks(env, playlistId)
            val ids = tracks.map { it.id }
            alike = if (ids == before) alike + 1 else 1
            before = ids
            why = wrong(Reading(tracks, count, alike)) ?: return@withContext tracks
        }
        env.log("engine", "${provider.displayName}: the playlist is not written, its listing is not whole ($why)")
        throw notWhole(env, provider)
    }

    /** For a connector whose write is the whole list and whose service gives no count: what [read] gives two times running. */
    suspend fun <T> twice(env: Env, provider: MusicProvider, read: suspend () -> List<T>): List<T> {
        var last = read()
        repeat(READINGS) { n ->
            if (n > 0) delay(shrinkRereadMs)
            val now = read()
            if (now == last) return now
            last = now
        }
        throw notWhole(env, provider)
    }

    private fun notWhole(env: Env, provider: MusicProvider) = ProviderException(env.text("error_list_not_whole", provider.displayName))

    /** Of a listing and some songs: the [songs] it has no entry for, and the [entries] left once each song took its own. */
    internal class Unpaired(val songs: List<Track>, val entries: List<Track>)

    /** One entry of [listing] for each of [songs], copies included: by its id, else the same song under another id, as a service may list it. */
    internal fun pair(listing: List<Track>, songs: List<Track>): Unpaired {
        val byId = HashMap<String, Int>()
        songs.forEach { byId.merge(it.id, 1, Int::plus) }
        val taken = HashMap<String, Int>()
        val entries = listing.filter { e -> ((taken[e.id] ?: 0) >= (byId[e.id] ?: 0)).also { if (!it) taken.merge(e.id, 1, Int::plus) } }
        val left = songs.filter { s -> (taken[s.id] ?: 0).let { n -> if (n > 0) taken[s.id] = n - 1; n == 0 } }
        if (left.isEmpty() || entries.isEmpty()) return Unpaired(left, entries)
        val index = Matcher.TrackIndex(entries)
        val used = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>())
        val none = left.filterNot { s -> index.either(s)?.let { used.add(it) } ?: false }
        return Unpaired(none, entries.filter { it !in used })
    }
}
