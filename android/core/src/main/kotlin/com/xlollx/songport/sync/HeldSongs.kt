package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track

/**
 * The target's tracks that are the match of another song already, from the saved matches: the review
 * says so on a result, so that one track is not taken for two songs without a word. Asks no service.
 */
object HeldSongs {
    /**
     * Of [ids] (tracks of [job]'s target), those saved as the match of a song other than [source]: each
     * with that song as "Artist – Title", or "" where the store does not know its name. The same song
     * under another id (a single, a re-release) is not another one. The saved matches are those of every
     * sync between the two services: whether this playlist has the track is for the caller to know.
     */
    fun others(d: StoreData, job: SyncJob, ids: Set<String>, source: Track): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()
        val from = FileStore.family(job.source.provider)
        val start = "$from:"
        val end = ">" + FileStore.family(FileStore.matchTarget(job.target.provider, job.target.playlistId))
        val found = d.matchCache.entries.filter { (k, v) -> v in ids && k.length > start.length + end.length && k.startsWith(start) && k.endsWith(end) }
            .map { (k, v) -> v to k.substring(start.length, k.length - end.length) }.filter { it.second != source.id }
        if (found.isEmpty()) return emptyMap()
        val names = SavedMatches.names(d)
        val own = Wanted.titleKey(source)
        val out = HashMap<String, String>()
        for ((track, songId) in found) {
            val song = names[SavedMatches.nameKey(from, songId)]?.takeIf { it.title.isNotBlank() }
            if (song != null && Wanted.titleKey(song) == own) continue
            if (song != null || track !in out) out[track] = song?.let { listOf(it.artistLine, it.title).filter(String::isNotBlank).joinToString(" – ") }.orEmpty()
        }
        return out
    }
}
