package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Track
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Saved matches as a CSV: every list, row by row, a long one without ever holding it whole (2.3). */
class SavedMatchesCsvTest {
    private fun entry(i: Int, kind: SavedMatches.Kind = SavedMatches.Kind.AUTO, target: String = "tidal", source: String = "spotify") =
        SavedMatches.Entry(source, "s$i", target, kind, if (kind == SavedMatches.Kind.AUTO || kind == SavedMatches.Kind.CHOSEN) "t$i" else null, if (kind == SavedMatches.Kind.CHOSEN) 1_700_000_000_000 else 0, setOf("$source:s$i>$target"))

    private val service = { family: String, _: String? -> family.substringBefore('#').replaceFirstChar { it.uppercase() } }

    @Test fun everyRowHasItsIdsAndServicesAndTheNamesWhereKnown() {
        val names = mapOf(
            SavedMatches.nameKey("spotify", "s1") to Track("s1", "Amber, Lantern", listOf("Cobalt Raven", "Iron Finch")),
            SavedMatches.nameKey("tidal", "t1") to Track("t1", "Amber \"Lantern\"", listOf("Cobalt Raven")),
        )
        val out = StringBuilder()
        val n = SavedMatchesCsv.write(out, listOf(entry(1, SavedMatches.Kind.CHOSEN), entry(2), entry(3, SavedMatches.Kind.NOT_FOUND), entry(4, SavedMatches.Kind.IGNORED)), names, service)
        assertEquals(4, n)
        val rows = CsvCodec.parseRows(out.toString())
        assertEquals(SavedMatchesCsv.HEADER, rows[0])
        assertEquals(listOf("chosen", "Spotify", "s1", "Amber, Lantern", "Cobalt Raven, Iron Finch", "Tidal", "t1", "Amber \"Lantern\"", "Cobalt Raven", "2023-11-14T22:13:20Z"), rows[1])
        // No name known: the id stays, and the service.
        assertEquals(listOf("automatic", "Spotify", "s2", "", "", "Tidal", "t2", "", "", ""), rows[2])
        // Not found and ignored have no target song, yet the source's id and both services.
        assertEquals(listOf("not_found", "Spotify", "s3", "", "", "Tidal", "", "", "", ""), rows[3])
        assertEquals("ignored", rows[4][0])
        assertEquals(5, rows.size)
    }

    @Test fun theFiltersAreThePagesOwn() {
        val all = listOf(entry(1, SavedMatches.Kind.CHOSEN), entry(2, target = "deezer"), entry(3, SavedMatches.Kind.NOT_FOUND), entry(4, SavedMatches.Kind.IGNORED, target = "deezer#album"))
        val names = mapOf(SavedMatches.nameKey("spotify", "s2") to Track("s2", "Velvet Nebula", listOf("Quartz Willow")))
        assertEquals(4, SavedMatchesCsv.select(all, names).size)
        assertEquals(listOf("s1"), SavedMatchesCsv.select(all, names, kind = SavedMatches.Kind.CHOSEN).map { it.sourceId })
        assertEquals(listOf("s2", "s4"), SavedMatchesCsv.select(all, names, to = "deezer").map { it.sourceId })
        assertEquals(listOf("s2"), SavedMatchesCsv.select(all, names, query = "quartz").map { it.sourceId })
        assertEquals(emptyList<String>(), SavedMatchesCsv.select(all, names, kind = SavedMatches.Kind.NOT_FOUND, to = "deezer").map { it.sourceId })
    }

    @Test fun kindsAreAskedForByName() {
        assertEquals(null, SavedMatchesCsv.kindOf(null))
        assertEquals(null, SavedMatchesCsv.kindOf(" ALL "))
        assertEquals(SavedMatches.Kind.NOT_FOUND, SavedMatchesCsv.kindOf("not-found"))
        assertEquals(SavedMatches.Kind.AUTO, SavedMatchesCsv.kindOf("automatic"))
        assertEquals(SavedMatches.Kind.CHOSEN, SavedMatchesCsv.kindOf("chosen"))
        try { SavedMatchesCsv.kindOf("frob"); fail() } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("not_found")) }
    }

    /** A list of twenty thousand goes out in pieces of a row: nothing ever holds it whole, and it takes no time. */
    @Test fun twentyThousandRowsStreamInRowSizedPieces() {
        val names = HashMap<String, Track>()
        val entries = (1..20_466).map { i ->
            names[SavedMatches.nameKey("spotify", "s$i")] = Track("s$i", "Song number $i", listOf("Artist ${i % 500}"))
            names[SavedMatches.nameKey("tidal", "t$i")] = Track("t$i", "Song number $i", listOf("Artist ${i % 500}"))
            entry(i, if (i % 7 == 0) SavedMatches.Kind.CHOSEN else SavedMatches.Kind.AUTO)
        }
        var longest = 0
        var chars = 0L
        var lines = 0
        val sink = object : Appendable {
            override fun append(csq: CharSequence?): Appendable { longest = maxOf(longest, csq?.length ?: 0); chars += csq?.length ?: 0; lines += csq?.count { it == '\n' } ?: 0; return this }
            override fun append(csq: CharSequence?, start: Int, end: Int): Appendable = append(csq?.subSequence(start, end))
            override fun append(c: Char): Appendable = append(c.toString())
        }
        val seen = ArrayList<Int>()
        val started = System.nanoTime()
        val n = SavedMatchesCsv.write(sink, entries, names, service, progress = { seen += it })
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(20_466, n)
        assertEquals(20_467, lines)
        assertTrue("the longest piece is a row: $longest", longest < 400)
        assertTrue("took $ms ms", ms < 5_000)
        assertEquals(20_466, seen.last())
        assertTrue(seen.size in 40..45)
    }

    @Test fun cancellingStopsBetweenRows() {
        val out = StringBuilder()
        var asked = 0
        try {
            SavedMatchesCsv.write(out, (1..1000).map { entry(it) }, emptyMap(), service, cancelled = { ++asked > 10 })
            fail("not cancelled")
        } catch (e: CancellationException) { /* expected */ }
        assertEquals(11, out.lines().count { it.isNotEmpty() })
    }

    /** #the choice carries the names of its two songs: the row says them even when no playlist lists them any more. */
    @Test fun aChoiceKeepsItsSongsNames() {
        val env = ContractEnv()
        val src = Track("s9", "Paper Comet", listOf("Iron Finch"))
        val dst = Track("d9", "Paper Comet (Live)", listOf("Iron Finch"))
        env.store.update { it.copy(matchCache = mapOf("spotify:s9>deezer" to "old")) }
        val e = SavedMatches.entries(env.store.data).single()
        SavedMatches.choose(env.store, e, "d9", now = 5, chosen = dst, source = src)
        val names = SavedMatches.names(env.store.data)
        assertEquals("Paper Comet (Live)", names[SavedMatches.nameKey("deezer", "d9")]!!.title)
        assertEquals("Iron Finch", names[SavedMatches.nameKey("spotify", "s9")]!!.artistLine)
        // Without them (an older choice) the row still exists, named by its ids.
        env.store.update { it.copy(reviewDecisions = mapOf(FileStore.cacheKey("spotify", "x", "deezer") to ReviewDecision(DecisionKind.MATCH, "dx", 1))) }
        assertTrue(SavedMatches.names(env.store.data).keys.none { it.endsWith(":dx") })
    }
}
