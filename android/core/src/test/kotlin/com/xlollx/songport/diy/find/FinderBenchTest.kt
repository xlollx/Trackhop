package com.xlollx.songport.diy.find

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bench as a guard: what the search finds today it finds tomorrow, and it accepts nothing wrong. Prints its table.
 *
 * Measured on 24/12/2026, before anything was changed for them: the lists kept aside (12 of JSON) were 8 right first time, 1 accepted and wrong, 1 asked
 * with the songs in another order, 1 not found and said why, 1 crash. The design asks 8 of 10 first time, 19 of 20 within two: not reached yet.
 */
class FinderBenchTest {
    @Test fun theCasesTheRulesWereWrittenOn() = guard(FinderBench.names().filter { it !in FinderBench.held }, first = 23, accepted = emptySet())

    /** Apple Music: the right songs, read with the library's code where our connector takes the catalogue's. Known, and the only one. */
    @Test fun theCasesKeptAside() = guard(FinderBench.names().filter { it in FinderBench.held }, first = 8, accepted = setOf("apple-music-api"))

    private fun guard(names: List<String>, first: Int, accepted: Set<String>) {
        val (table, all) = FinderBench.table(names)
        println(table); println(FinderBench.totals(all))
        assertEquals(accepted, all.filter { it.third.outcome == Outcome.WRONG_ACCEPTED }.map { it.first }.toSet())
        assertTrue(table, all.count { !it.second.startsWith("HTML") && !it.second.startsWith("page data") && it.third.outcome == Outcome.FIRST } >= first)
        val benches = names.map { FinderBench(FinderBench.case(it)) }
        assertEquals("accepted though the right list was not there", emptyList<String>(), benches.flatMap { it.withoutTheRightOne() })
        assertEquals("part of a list accepted as the whole", emptyList<String>(), benches.mapNotNull { it.withOnePage() })
        assertEquals("the first step skipped", accepted, benches.mapNotNull { it.withoutTheFirstStep() }.map { it.substringBefore(':') }.toSet())
    }
}
