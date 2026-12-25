package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track

/**
 * The songs a playlist holds already, for one run of a sync from [srcId] to [dstId].
 *
 * [MatchRules] says when a song may be *taken*; what is on the playlist is told by the weighed score
 * alone ([Matcher.TrackIndex.before]), which is kinder. A song there in another version than the
 * source's is therefore never taken off, nor given the source's version beside it, for a rule: the two
 * go on as one song, and the review asks about them ([question]) until the person says it is right, or
 * that they are two songs ([com.xlollx.songport.data.StoreData.twoSongs]). In a two-way pair one half asks.
 */
internal class StandingPairs(
    private val store: FileStore, private val job: SyncJob, private val srcId: String, private val dstId: String,
    private val index: Matcher.TrackIndex, private val policy: MatchPolicy,
    /** Told each pair asked about, for the log. */
    private val asked: (Track, Track) -> Unit = { _, _ -> },
) {
    private val dstKey = FileStore.matchTarget(dstId, job.target.playlistId)
    /** The matches held so in this run, by cache key: saved as open questions ([FileStore.markOpen]). */
    private val open = HashMap<String, String>()

    fun two(s: Track, d: Track): Boolean = store.areTwoSongs(srcId, s.id, dstId, d.id)

    /** The entry of the playlist that is [s]. */
    fun present(s: Track): Track? = index.best(s, policy = policy) { two(s, it) } ?: index.before(s, policy = policy) { two(s, it) }

    /** The entry that is [found], what a search brought for [s]. */
    fun alike(s: Track, found: Track): Track? = index.best(found) { two(s, it) }

    /**
     * The entry [s] was one song with before the rules, where the search now brings [found] (null: nothing)
     * that is not on the playlist: only one that scored at least as well. [taken]: already another song's.
     */
    fun instead(s: Track, found: Track?, taken: (String) -> Boolean): Track? {
        if (s.kind.isNotEmpty() || s.title.isBlank()) return null
        val skip = { d: Track -> taken(d.id) || two(s, d) }
        val bar = maxOf(policy.acceptThreshold, found?.let { Matcher.before(s, it, policy) } ?: 0.0)
        return index.before(s, bar, policy, skip) ?: found?.takeIf { index.best(it) == null }?.let { index.before(it, policy = MatchPolicy(), skip = skip) }
    }

    /** What to ask about [s] and [d], one song by the names alone; null when the rules agree, or the pair's other half asks. */
    fun question(s: Track, d: Track): MatchReview? {
        val score = Matcher.score(s, d, policy)
        if (score >= policy.reviewThreshold || score >= Matcher.before(s, d, policy)) return null
        if (store.cachedMatch(dstId, d.id, FileStore.matchTarget(srcId, job.source.playlistId)) == s.id) return null
        open[FileStore.cacheKey(srcId, s.id, dstKey)] = d.id
        asked(s, d)
        return MatchReview(s, d, score)
    }

    /** [matches] remembered, those asked about as open questions: another playlist does not take one as settled. */
    fun save(matches: Map<String, String>) {
        store.putMatches(matches, auto = true)
        store.markOpen(open.filter { (k, id) -> matches[k] == id })
    }

    companion object {
        /** Whether the other half of [job]'s pair is the one that asks about a match both halves saved, or the person answered there. */
        fun otherHalf(store: FileStore, job: SyncJob, srcId: String, dstId: String, s: Track, d: Track): Half {
            val linked = job.linkedJobId ?: return Half.NONE
            val there = FileStore.matchTarget(srcId, job.source.playlistId)
            if (store.cachedMatch(dstId, d.id, there) != s.id) return Half.NONE
            if (store.hasDecision(dstId, d.id, there)) return Half.ANSWERED
            val revision = store.autoRevision(FileStore.cacheKey(dstId, d.id, there))
            return if (revision != null && revision < Matcher.REVISION && linked < job.id) Half.ASKS else Half.NONE
        }
    }

    enum class Half { NONE, ASKS, ANSWERED }
}
