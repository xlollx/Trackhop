package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * The songs of a list, to ask whether another list's song is among them: by the service's own id, by a
 * recording code both can trust, or by the same first artist, title and version (a live take is not the
 * studio one). So a song keeps being itself when a server gives it a new id, and across services.
 * [ids]: false for lists of two services, whose ids say nothing to each other.
 */
class SongSet(tracks: Collection<Track>, private val ids: Boolean = true) {
    private val byId = if (ids) tracks.mapTo(HashSet()) { it.kind + "|" + it.id } else emptySet<String>()
    private val byIsrc = tracks.filter { it.isrcNorm != null }.groupBy { it.isrcNorm!! }
    private val byName = tracks.filter { it.title.isNotBlank() }.mapTo(HashSet()) { it.kind + "|" + Wanted.titleKey(it) }

    operator fun contains(t: Track): Boolean =
        (ids && (t.kind + "|" + t.id) in byId) ||
            t.isrcNorm?.let { byIsrc[it] }?.any { it.kind == t.kind && Matcher.idTrusted(it, t) } == true ||
            (t.title.isNotBlank() && (t.kind + "|" + Wanted.titleKey(t)) in byName)

    /** What [came] into a list and what [went] from it, each in its list's order. */
    data class Difference(val came: List<Track>, val went: List<Track>) {
        val none: Boolean get() = came.isEmpty() && went.isEmpty()
    }

    companion object {
        fun difference(older: List<Track>, newer: List<Track>): Difference {
            val a = SongSet(older)
            val b = SongSet(newer)
            return Difference(newer.filter { it !in a }, older.filter { it !in b })
        }
    }
}
