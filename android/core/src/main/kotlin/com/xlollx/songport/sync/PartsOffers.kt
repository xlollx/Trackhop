package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import kotlinx.serialization.Serializable

/**
 * What the search itself recognised as one song that is several tracks on the other service ([SplitSong]): offered in the
 * review as one choice, never done by itself. Kept under the key of the [one] song, wherever that one is
 * ([FileStore.cacheKey]), as the choice will be. [numbers]: the places of [parts] on their album, where the service says them.
 * [refused]: the person said "Not this", and is not asked again.
 */
@Serializable
data class PartsOffer(val one: SongPart, val parts: List<SongPart>, val numbers: List<Int> = emptyList(), val at: Long = 0, val refused: Boolean = false)

object PartsOffers {
    /** The most kept: a refused one goes last. */
    const val MAX = 500

    /** An offer for a report's songs. [merge]: [one] is the target's, and [parts] are the songs not found; otherwise the other way round. */
    data class Shown(val key: String, val one: Track, val parts: List<Track>, val numbers: List<Int>, val merge: Boolean) {
        /** The songs of the source it settles. */
        val sources: List<Track> get() = if (merge) parts else listOf(one)
        val together: Long get() = parts.sumOf { it.durationMs }
        val album: String get() = parts.map { it.album }.distinct().singleOrNull().orEmpty()
    }

    /** The offers for the songs [report] did not find, in its order: all the songs of each are still to be settled. */
    fun of(d: StoreData, job: SyncJob?, report: SyncReport): List<Shown> {
        if (job == null || d.partsOffers.isEmpty() || !SongParts.offered(job)) return emptyList()
        val open = report.unmatchedTracks.filter { it.id !in report.rejected }.associateBy { it.id }
        val dst = FileStore.matchTarget(job.target.provider, job.target.playlistId)
        val out = ArrayList<Shown>()
        for (s in open.values) {
            val key = FileStore.cacheKey(job.source.provider, s.id, dst)
            val o = d.partsOffers[key]?.takeIf { !it.refused && it.parts.size > 1 } ?: continue
            out += Shown(key, s, o.parts.map { it.track() }, o.numbers, merge = false)
        }
        val start = FileStore.family(job.target.provider) + ":"
        val end = ">" + FileStore.family(FileStore.matchTarget(job.source.provider, job.source.playlistId))
        for ((key, o) in d.partsOffers) if (!o.refused && o.parts.size > 1 && key.startsWith(start) && key.endsWith(end) && o.parts.all { it.id in open })
            out += Shown(key, o.one.track(), o.parts.map { open.getValue(it.id) }, emptyList(), merge = true)
        val order = open.keys.withIndex().associate { (i, id) -> id to i }
        return out.sortedBy { o -> o.sources.minOf { order.getValue(it.id) } }
    }

    /** Those of every sync's last run, as [ToFix] lists its songs: one that several syncs wait for is there once. */
    fun all(d: StoreData): List<Pair<SyncJob, Shown>> =
        if (d.partsOffers.isEmpty()) emptyList() else ToFix.lastReports(d).flatMap { (j, r) -> of(d, j, r).map { j to it } }.distinctBy { it.second.key }

    /** [before] with the offers found by a run, null for a song that is none any more; a "Not this" stays. */
    fun with(before: Map<String, PartsOffer>, found: Map<String, PartsOffer?>): Map<String, PartsOffer> {
        val out = LinkedHashMap(before)
        for ((k, o) in found) if (before[k]?.refused != true) { if (o == null) out.remove(k) else out[k] = o }
        return if (out.size <= MAX) out else out.entries.sortedWith(compareBy({ !it.value.refused }, { -it.value.at })).take(MAX).associate { it.key to it.value }
    }
}
