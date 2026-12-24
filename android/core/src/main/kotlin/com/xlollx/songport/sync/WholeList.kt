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

    /**
     * [playlistId] as it is now, to be written back. Whole is a listing with as many songs as the service
     * counts or, where it gives no count (or one behind the listing), one read twice alike; and never one
     * that lacks a song of [known] (ids the caller saw there, or put there), nor one that still shows a
     * song of [gone] (ids the caller took out: written back, they would be in the playlist again). [lost]:
     * entries the caller knows to be counted and to lead to no song.
     */
    suspend fun read(env: Env, provider: MusicProvider, playlistId: String, known: Set<String> = emptySet(), gone: Set<String> = emptySet(), lost: Int = 0): List<Track> =
        sure(env, provider, playlistId, lost, adding = false, gone) { tracks, _ -> known.size - tracks.mapNotNullTo(HashSet()) { t -> t.id.takeIf { it in known } }.size }

    /**
     * [playlistId] to add to only what it lacks, after an add that failed or was cut short: always read
     * twice alike, as a count may come as late as the listing. Without a count, it must show the songs it
     * [held] already. A few songs short ([answeredShort]) every time, it is taken as it is: a service may
     * count or take songs that it never lists, and here nothing leaves the playlist.
     */
    suspend fun toAddTo(env: Env, provider: MusicProvider, playlistId: String, held: List<Track> = emptyList()): List<Track> =
        sure(env, provider, playlistId, 0, adding = true) { tracks, counted -> if (counted) 0 else pair(tracks, held).songs.size }

    private suspend fun sure(env: Env, provider: MusicProvider, playlistId: String, lost: Int, adding: Boolean, gone: Set<String> = emptySet(), missing: (List<Track>, Boolean) -> Int): List<Track> = withContext(MusicProvider.FreshRead) {
        var before: List<String>? = null
        var why = ""
        repeat(READINGS) { n ->
            if (n > 0) delay(shrinkRereadMs)
            val declared = provider.playlists(env).firstOrNull { it.id == playlistId }?.trackCount ?: -1
            val tracks = provider.tracks(env, playlistId)
            val ids = tracks.map { it.id }
            val steady = ids == before
            before = ids
            val counted = declared >= 0 && ids.size in declared - lost..declared
            val lacks = missing(tracks, counted)
            val short = maxOf(lacks, declared - lost - ids.size)
            why = when {
                adding && steady && n == READINGS - 1 && short > 0 && !answeredShort(ids.size + short, ids.size) -> return@withContext tracks
                lacks > 0 -> "$lacks known to be there not among the ${ids.size} listed"
                ids.any { it in gone } -> "${gone.intersect(ids.toSet()).size} just taken out still among the ${ids.size} listed"
                ids.size < declared - lost -> "${ids.size} listed of the $declared it counts"
                // More than it counts and some twice: a page given two times, or a count that lags. Not told apart.
                !adding && !counted && declared >= 0 && ids.toSet().size < ids.size -> "${ids.size} listed, some twice, and $declared counted"
                steady || counted && !adding -> return@withContext tracks
                else -> "no two listings alike"
            }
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
        val none = left.filterNot { s -> index.best(s)?.let { used.add(it) } ?: false }
        return Unpaired(none, entries.filter { it !in used })
    }
}
