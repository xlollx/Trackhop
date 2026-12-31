package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track

/**
 * The target's tracks that are the match of another song already, from the saved matches: the review
 * says so on a result, so that one track is not taken for two songs without a word. Asks no service.
 */
object HeldSongs {
    /**
     * Of [ids] (tracks of [job]'s target), those saved as the match of a song other than [source]: each
     * with that song, or null where the store does not know its name. The same song
     * under another id (a single, a re-release) is not another one. The saved matches are those of every
     * sync between the two services: whether this playlist has the track is for the caller to know.
     */
    fun others(d: StoreData, job: SyncJob, ids: Set<String>, source: Track): Map<String, Track?> {
        if (ids.isEmpty()) return emptyMap()
        val from = FileStore.family(job.source.provider)
        val start = "$from:"
        val end = ">" + FileStore.family(FileStore.matchTarget(job.target.provider, job.target.playlistId))
        val found = d.matchCache.entries.filter { (k, v) -> v in ids && k.length > start.length + end.length && k.startsWith(start) && k.endsWith(end) }
            .map { (k, v) -> v to k.substring(start.length, k.length - end.length) }
            // And those that are one of the several tracks of a song.
            .plus(SongParts.between(d, job.source.provider, FileStore.matchTarget(job.target.provider, job.target.playlistId)).flatMap { (w, l) -> l.map { it.id }.filter { it in ids }.map { it to w } })
            .distinct().filter { it.second != source.id }
        if (found.isEmpty()) return emptyMap()
        val names = SavedMatches.names(d)
        val own = Wanted.titleKey(source)
        val out = HashMap<String, Track?>()
        for ((track, songId) in found) {
            val song = names[SavedMatches.nameKey(from, songId)]?.takeIf { it.title.isNotBlank() }
            if (song != null && Wanted.titleKey(song) == own) continue
            if (song != null || track !in out) out[track] = song
        }
        return out
    }

    /**
     * What to say of [track], held for [other] (null: a song without a name), beside [source], which it matches
     * at [score]: nothing where it is [source]'s own better than the other's, as the engine decides who keeps it.
     * [unnamed]: whether it is worth saying of a song nobody can name.
     */
    fun note(other: Track?, track: Track, score: Double, policy: MatchPolicy, unnamed: Boolean): MatchExplain.Note? = when {
        other == null -> MatchExplain.Note(MatchExplain.Reason.HELD).takeIf { unnamed }
        Matcher.score(other, track, policy) < score -> null
        else -> MatchExplain.Note(MatchExplain.Reason.HELD, listOf(other.artistLine, other.title).filter(String::isNotBlank).joinToString(" – "))
    }
}
