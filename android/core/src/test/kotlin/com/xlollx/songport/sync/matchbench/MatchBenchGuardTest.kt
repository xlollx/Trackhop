package com.xlollx.songport.sync.matchbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guard: what the Matcher chose on the gold set (snapshot.tsv, one line per entry) must not
 * get worse. An entry gets worse when its outcome ranks lower than the snapshot's (wrong accepted <
 * wrong in review < missed < right but off its band < right). Better outcomes pass; to keep them, run
 * `:core:matchBench --args=--update-snapshot` and commit snapshot.tsv. A new gold entry needs a snapshot line.
 */
class MatchBenchGuardTest {
    private val gold = MatchBench.loadGold()
    private val snapshot: Map<String, Pair<String, String>> =
        MatchBench::class.java.getResourceAsStream("/matchbench/snapshot.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }
            .associate { l -> l.split('\t').let { it[0] to (it[1] to it[2]) } }

    @Test fun goldSetHasNoDuplicateIdsAndASnapshotLineEach() {
        assertEquals("duplicate ids", gold.size, gold.map { it.id }.toSet().size)
        val ids = gold.map { it.id }.toSet()
        assertEquals("gold entries without a snapshot line", emptySet<String>(), ids - snapshot.keys)
        assertEquals("snapshot lines without a gold entry", emptySet<String>(), snapshot.keys - ids)
    }

    @Test fun noEntryGetsWorseThanTheSnapshot() {
        val worse = ArrayList<String>()
        for (o in MatchBench.runAll(gold)) {
            val (chosen, band) = snapshot[o.entry.id] ?: continue
            val before = rankOf(o.entry, chosen.toIntOrNull(), band)
            if (o.rank < before) worse += "[${o.entry.id}] ${MatchBench.snapshotLine(o)}  (was $chosen/$band)  ${o.entry.source.title}"
        }
        assertTrue("Matcher got worse on the gold set:\n" + worse.joinToString("\n"), worse.isEmpty())
    }

    private fun rankOf(e: MatchBench.Entry, chosen: Int?, band: String): Int {
        val right = chosen == e.expected
        return when {
            !right && band == "sure" -> 0
            !right -> 1
            e.expected != null && chosen == null -> 2
            chosen != null && e.band != null && e.band != band -> 3
            else -> 4
        }
    }
}
