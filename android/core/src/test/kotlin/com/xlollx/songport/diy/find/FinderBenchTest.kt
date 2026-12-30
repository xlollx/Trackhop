package com.xlollx.songport.diy.find

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bench as a guard: what the search finds today it finds tomorrow, and it accepts nothing wrong. Prints its table.
 *
 * Two measures on cases not seen before, each one run on frozen rules (24/12/2026). The first, mostly shapes of our own connectors: 12 lists of JSON, 8 right first time,
 * 1 accepted and wrong, 1 asked with neither right, 1 not found and said why, 1 crash. The second, real pages of music services: 9 lists, 4 right first time, 4 asked
 * with neither right, 1 accepted that should have been asked about. The design asks 8 of 10 first time and 19 of 20 within two: not reached. The floors below are on
 * cases all seen by now: a guard, never a measure.
 *
 * Since 30/12/2026 some lists that are found are not kept, and are said not to be: asked for with a POST that is no GraphQL query (3 cases), from another site than the
 * page's (2), or with what may be a key in the address (6). The floors went down with them, from 25, 11 and 10.
 */
class FinderBenchTest {
    @Test fun theCasesTheRulesWereWrittenOn() = guard(FinderBench.names().filter { it !in FinderBench.held && it !in FinderBench.second }, first = 15, accepted = emptySet())

    /** Kept aside for the first measure, seen since. */
    @Test fun theCasesKeptAside() = guard(FinderBench.names().filter { it in FinderBench.held }, first = 8, accepted = emptySet())

    /** The second measure's cases, seen since: nothing is accepted without asking but what is right, and nothing at all where there is nothing. */
    @Test fun theSecondMeasuresCases() = guard(FinderBench.second.keys.toList(), first = 7, accepted = emptySet())

    /** Apple Music's rows have two codes, the library's copy and the song everybody has: the list accepted without asking carries the second. */
    @Test fun aLibraryRowIsReadByTheCataloguesCode() {
        val case = FinderBench.case("apple-music-api")
        val f = FinderBench(case)
        val l = (f.tracks as com.xlollx.songport.diy.Finding.Sure).list
        assertEquals("attributes.playParams.catalogId", l.call!!.map.fields[com.xlollx.songport.diy.RowField.ID].toString())
        assertEquals(case.tracks.map { it.id }, l.all.map { it.id })
    }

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
