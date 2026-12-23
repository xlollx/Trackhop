package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * The songs of a list, to ask whether another list's song is among them: by the service's own id, by a
 * recording code both can trust, or by the same first artist, title and version (a live take is not the
 * studio one). So a song keeps being itself when a server gives it a new id, and across services.
 * [ids]: false for lists of two services, whose ids say nothing to each other. The names are cleaned up
 * only once a song is asked about that no id settles, and each once for all the sets that share [names]:
 * it is nearly all the work there is here.
 */
class SongSet(tracks: Collection<Track>, private val ids: Boolean = true, private val names: Names = Names()) {
    /** The cleaned up names of songs, each worked out once. */
    class Names {
        private val known = HashMap<String, String>()
        fun of(t: Track): String = known.getOrPut(t.kind + "|" + t.artists.firstOrNull().orEmpty() + "\n" + t.title) { worked.incrementAndGet(); t.kind + "|" + Wanted.titleKey(t) }
    }

    private val byId = if (ids) tracks.mapTo(HashSet()) { it.kind + "|" + it.id } else emptySet<String>()
    private val byIsrc by lazy { tracks.filter { it.isrcNorm != null }.groupBy { it.isrcNorm!! } }
    private val byName by lazy { tracks.filter { it.title.isNotBlank() }.mapTo(HashSet()) { names.of(it) } }

    operator fun contains(t: Track): Boolean =
        (ids && (t.kind + "|" + t.id) in byId) ||
            t.isrcNorm?.let { byIsrc[it] }?.any { it.kind == t.kind && Matcher.idTrusted(it, t) } == true ||
            (t.title.isNotBlank() && names.of(t) in byName)

    /** What [came] into a list and what [went] from it, each in its list's order. */
    data class Difference(val came: List<Track>, val went: List<Track>) {
        val none: Boolean get() = came.isEmpty() && went.isEmpty()
    }

    companion object {
        /** How many names were cleaned up in this process: what a test counts, instead of seconds. */
        internal val worked = java.util.concurrent.atomic.AtomicLong()

        fun difference(older: List<Track>, newer: List<Track>, names: Names = Names()): Difference {
            val a = SongSet(older, names = names)
            val b = SongSet(newer, names = names)
            return Difference(newer.filter { it !in a }, older.filter { it !in b })
        }
    }
}
