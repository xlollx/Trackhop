package com.xlollx.songport.sync

import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track

/**
 * Where the matching of revision 5 ([MatchRules]) says something else than the one before it: a line in
 * the app's own log for each such song of a run, at most [MAX_LINES], then how many more. The log stays
 * on the device until a person sends it.
 *
 * The rule before is [before] and nothing else: the weighed score alone, names read as they were. To
 * take the comparison away, delete this file and what names it in the SyncEngine (`ruleChanges` and
 * `Asked`); [Matcher.weigh] stays, the new matching starts from it.
 */
internal class RuleChanges(private val log: (String) -> Unit) {
    private var lines = 0
    private var more = 0

    /** What one song's searches brought, as the rule before would have read them: it stopped at the first good one. */
    class Asked(private val s: Track, private val policy: MatchPolicy) {
        private var taken: Matcher.Scored? = null
        fun read(found: List<Track>) { if (taken == null) taken = before(s, found, policy) }
        val before: Matcher.Scored? get() = taken
    }

    /** [old] and [new] are the matches taken for [s], null for not found. */
    fun compare(where: String, s: Track, old: Matcher.Scored?, new: Matcher.Scored?, policy: MatchPolicy, among: List<Track>) {
        if (verdict(old, policy) == verdict(new, policy) && old?.track?.id == new?.track?.id) return
        // The reason is told by the song the new rule took, or by the one it no longer takes.
        val about = (new ?: old)?.track ?: return
        write(where, s, "${verdict(old, policy)}${of(old, about)}", "${verdict(new, policy)}${of(new, about)}", MatchExplain.explain(s, about, policy, among))
    }

    /** A saved match that was sure and is now asked about ([Matcher.asksAgain]). */
    fun saved(where: String, s: Track, found: Track, policy: MatchPolicy) {
        val old = before(s, listOf(found), policy) ?: return
        if (old.score >= policy.reviewThreshold) write(where, s, "$SURE (saved)", "$ASKED, kept", MatchExplain.explain(s, found, policy))
    }

    @Synchronized private fun write(where: String, s: Track, old: String, new: String, e: MatchExplain.Explained) {
        if (lines >= MAX_LINES) { more++; return }
        lines++
        log("$where: matching changed: \"$s\" → \"${e.track}\": before $old, now $new (${MatchExplain.reasonsLine(e).ifEmpty { "nothing differs" }})")
    }

    /** The end of a run's searches: how many lines were left out; the next run counts from the start. */
    @Synchronized fun close(where: String) {
        if (more > 0) log("$where: matching changed for $more more ${if (more == 1) "song" else "songs"}, not listed")
        lines = 0; more = 0
    }

    private fun of(m: Matcher.Scored?, about: Track) = if (m == null || m.track.id == about.id) "" else " \"${m.track}\""

    companion object {
        const val MAX_LINES = 20
        private const val SURE = "taken as sure"
        private const val ASKED = "taken and asked about"

        private fun verdict(m: Matcher.Scored?, policy: MatchPolicy) = when {
            m == null -> "not found"
            m.score >= policy.reviewThreshold -> SURE
            else -> ASKED
        }

        /** The matching before revision 5 on the same candidates: what it took, null for nothing. */
        fun before(src: Track, candidates: List<Track>, policy: MatchPolicy): Matcher.Scored? {
            if (candidates.isEmpty()) return null
            val s = Matcher.norm(src)
            return Matcher.bestOf(s, candidates.map(Matcher::norm)) { c -> Matcher.Scored(c.track, Matcher.weigh(s, c, policy)) }.takeIf { it.score >= policy.acceptThreshold }
        }
    }
}
