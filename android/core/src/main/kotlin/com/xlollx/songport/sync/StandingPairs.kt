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

    /**
     * What the search brought for [s], unsure of it ([score]), is the song of an entry the person said is another
     * one, under another id: the answer holds for that id too, also once the entry has left the playlist.
     */
    fun refused(s: Track, found: Track, score: Double?): Boolean {
        if (score == null || score >= policy.reviewThreshold || index.best(found)?.let { two(s, it) } != true) return false
        store.putTwoSongs(srcId, dstId, listOf(s.id to found.id))
        return true
    }

    /** The entry that is [found], what a search brought for [s]. */
    fun alike(s: Track, found: Track): Track? = index.best(found) { two(s, it) }

    /**
     * The entry [s] was one song with before the rules, where the search now brings [found] (null: nothing)
     * that is not on the playlist: only one that scored at least as well, and only where a rule reads one of
     * the two otherwise than the names alone. [taken]: already another song's.
     */
    fun instead(s: Track, found: Track?, taken: (String) -> Boolean): Track? {
        if (s.kind.isNotEmpty() || s.title.isBlank()) return null
        val skip = { d: Track -> taken(d.id) || two(s, d) }
        val bar = maxOf(policy.acceptThreshold, found?.let { Matcher.before(s, it, policy) } ?: 0.0)
        fun ruled(t: Track) = Matcher.score(s, t, policy) < Matcher.before(s, t, policy)
        return index.before(s, bar, policy, skip)?.takeIf { ruled(it) || (found != null && lifted(s, found)) } ?: found?.takeIf { index.best(it) == null }?.let { index.before(it, policy = MatchPolicy(), skip = skip) }
    }

    /** The search took [found] by a rule that forgives (its length told by the whole album too): the names alone would not have. */
    private fun lifted(s: Track, found: Track) = Matcher.verdict(s, found, policy, listOf(found)).score > Matcher.before(s, found, policy)

    /**
     * What to ask about [s] and [d], one song by the names alone; null when the rules agree, or the pair's
     * other half asks. [instead]: [d] was held in place of another song the search brought, asked about whenever it is not sure.
     */
    fun question(s: Track, d: Track, instead: Boolean = false): MatchReview? {
        val score = Matcher.score(s, d, policy)
        if (score >= policy.reviewThreshold || !instead && score >= Matcher.before(s, d, policy)) return null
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
