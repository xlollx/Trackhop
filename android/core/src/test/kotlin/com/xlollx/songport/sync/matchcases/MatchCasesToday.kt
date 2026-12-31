package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.ArtistAliases
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.Matcher
import java.util.Locale

/**
 * Today's [Matcher] on [MatchCases], with the parts of each score and the part that cost the most
 * points. It only measures. [MatchCasesTodayTest] writes it to build/matchcases/today.md.
 */
object MatchCasesToday {
    enum class Band { SURE, CHECK, NONE }

    class Outcome(val chosen: Int?, val score: Double, val band: Band, val rule: String = "")

    private fun band(score: Double, policy: MatchPolicy) = when {
        score >= policy.reviewThreshold -> Band.SURE
        score >= policy.acceptThreshold -> Band.CHECK
        else -> Band.NONE
    }

    /** As the app ships: the 2.x features on. */
    fun <T> shipped(body: () -> T): T {
        val was = Features.build
        Features.build = true
        ArtistAliases.reset()
        try { return body() } finally { ArtistAliases.reset(); Features.build = was }
    }

    /** What today's matcher does with [candidates]: the best one, whatever its score. */
    fun today(src: Track, candidates: List<Track>, policy: MatchPolicy): Outcome {
        val best = Matcher.bestScored(src, candidates, 0.0, policy) ?: return Outcome(null, 0.0, Band.NONE)
        return Outcome(candidates.indexOfFirst { it === best.track }, best.score, band(best.score, policy))
    }

    /** Whether [o] is what a person expects of [c]: the right candidate sure, or nothing sure, or nothing taken. */
    fun asWanted(c: MatchCases.Case, o: Outcome): Boolean = when (c.want) {
        MatchCases.Want.SURE -> o.band == Band.SURE && o.chosen == c.right
        MatchCases.Want.NOT_SURE -> o.band != Band.SURE
        MatchCases.Want.NOT_TAKEN -> o.band == Band.NONE
    }

    private fun f(x: Double) = String.format(Locale.ROOT, "%.3f", x)
    private fun pct(x: Double) = "${(x * 100).toInt()}%"

    /** The parts of today's score for one pair and the part that cost the most points. */
    class Parts(val score: Double, val title: Double, val artist: Double?, val length: Double, val lengthDiffMs: Long, val version: Double, val album: Double, val lostMost: String, val unexplained: Double)

    fun parts(src: Track, cand: Track, policy: MatchPolicy): Parts {
        val e = MatchExplain.explain(src, cand, policy)
        val base = if (e.artist != null) 0.6 * e.title + 0.4 * e.artist!! else 0.85 * e.title + 0.15 * 0.5
        val losses = LinkedHashMap<String, Double>()
        losses["title"] = (if (e.artist != null) 0.6 else 0.85) * (1 - e.title)
        if (e.artist != null) losses["artist"] = 0.4 * (1 - e.artist!!)
        var running = base
        losses["length"] = running * (1 - e.length); running *= e.length
        losses["version"] = running * (1 - e.version); running *= e.version
        losses["album"] = running * (1 - e.album); running *= e.album
        // What the parts shown do not account for: a cap or a lift inside the matcher (a held song, guests, file names).
        val rest = running - e.score
        if (kotlin.math.abs(rest) > 0.004) losses["other rules"] = rest
        val worst = losses.maxByOrNull { it.value }?.takeIf { it.value > 0.004 }
        return Parts(e.score, e.title, e.artist, e.length, e.lengthDiffMs, e.version, e.album, worst?.let { "${it.key} −${(it.value * 100).toInt().coerceAtLeast(1)}" } ?: "nothing", rest)
    }

    fun report(): String = shipped {
        buildString {
            appendLine("# Matching cases of 25/12/2026: measurements (invented songs)")
            appendLine()
            appendLine("Thresholds today: taken from ${pct(MatchPolicy().acceptThreshold)}, sure from ${pct(MatchPolicy().reviewThreshold)}; between the two the song is taken and asked about (\"uncertain\").")
            appendLine()
            appendLine("## 1. Today's score and its parts")
            appendLine()
            appendLine("| case | shape | today | band | title | artist | length | version | album | lost most |")
            appendLine("|---|---|---|---|---|---|---|---|---|---|")
            for (c in MatchCases.cases) {
                val o = today(c.source, c.candidates, c.policy)
                val cand = o.chosen?.let { c.candidates[it] } ?: continue
                val p = parts(c.source, cand, c.policy)
                val picked = if (c.candidates.size > 1) " (picked: \"${cand.title}\"${if (o.chosen == c.right) "" else ", not the right one"})" else ""
                appendLine("| ${c.id} | ${c.shape}$picked | ${f(o.score)} | ${o.band} | ${f(p.title)} | ${p.artist?.let(::f) ?: "-"} | ${f(p.length)} (${MatchExplain.signedLength(p.lengthDiffMs)}) | ${f(p.version)} | ${f(p.album)} | ${p.lostMost} |")
            }
            appendLine()
            appendLine("### Case 6, every candidate, in today's order")
            appendLine()
            val six = MatchCases.cases.first { it.id == "6-spaced-letters" }
            appendLine("| place | candidate | length | today | title | length part |")
            appendLine("|---|---|---|---|---|---|")
            six.candidates.sortedByDescending { Matcher.score(six.source, it, six.policy) }.forEachIndexed { i, t ->
                val p = parts(six.source, t, six.policy)
                appendLine("| ${i + 1} | ${t.title} | ${t.durationMs / 60000}:${String.format(Locale.ROOT, "%02d", t.durationMs / 1000 % 60)} | ${f(p.score)} | ${f(p.title)} | ${f(p.length)} |")
            }
            appendLine()
            val asExpected = MatchCases.cases.count { asWanted(it, today(it.source, it.candidates, it.policy)) }
            appendLine("As a person expects today: $asExpected of ${MatchCases.cases.size} pairs.")
        }
    }
}
