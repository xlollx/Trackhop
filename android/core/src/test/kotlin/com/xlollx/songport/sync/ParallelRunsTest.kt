package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class ParallelRunsTest {
    private fun job(id: String, src: String, dst: String, dstList: String? = "p") =
        SyncJob(id, id, PlaylistRef(src, "s", "S"), PlaylistRef(dst, dstList, "T"))

    @Test fun differentAccountsTogetherTheSameAccountInTurn() = runBlocking {
        val jobs = listOf(
            job("a", "spotify", "ytm"), job("b", "deezer", "navidrome"), job("c", "spotify", "amazon"),
            job("d", "tidal", "jellyfin"), job("e", "plex", "csv", "x"), job("f", "lastfm", "csv", "y"),
        )
        val running = Collections.synchronizedSet(HashSet<String>())
        var most = 0
        val order = Collections.synchronizedList(ArrayList<String>())
        ParallelRuns.run(jobs) { j ->
            synchronized(running) {
                // No account held twice at once.
                jobs.filter { it.id in running }.forEach { other -> assertTrue(ParallelRuns.keys(other).intersect(ParallelRuns.keys(j)).isEmpty()) }
                running += j.id
                most = maxOf(most, running.size)
            }
            delay(50)
            order += j.id
            running -= j.id
        }
        assertEquals(6, order.size)
        assertEquals(ParallelRuns.MAX, most)
        // "c" shares Spotify with "a": it ends after it.
        assertTrue(order.indexOf("c") > order.indexOf("a"))
    }

    // ------------------------------------------------------------------ a multi sync: its list, one writer or many readers

    private fun up(service: String, hub: String = "g") = SyncJob("up-$service-$hub", service, PlaylistRef(service, "p", "P"), PlaylistRef("shared", hub, "Mix"))
    private fun down(service: String, hub: String = "g") = SyncJob("down-$service-$hub", service, PlaylistRef("shared", hub, "Mix"), PlaylistRef(service, "p", "P"))

    /** What ran when, by a test clock: [seconds] each sync takes; answers "start-end" per sync and the most at once. */
    private class Ran(val spans: Map<String, LongRange>, val total: Long) {
        fun together(a: String, b: String) = spans.getValue(a).let { x -> spans.getValue(b).let { y -> x.first < y.last && y.first < x.last } }
        fun most() = spans.values.maxOf { s -> spans.values.count { s.first >= it.first && s.first < it.last } }
    }
    private fun TestScope.now() = testScheduler.currentTime / 1000
    private suspend fun TestScope.ran(jobs: List<SyncJob>, max: Int = ParallelRuns.MAX, seconds: (SyncJob) -> Int): Ran {
        val spans = LinkedHashMap<String, LongRange>()
        val began = now()
        ParallelRuns.run(jobs, max) { j -> val s = now() - began; delay(seconds(j) * 1000L); spans[j.id] = s..(now() - began) }
        return Ran(spans, now() - began)
    }

    /** The user's own run of 23/12 (one main, the source; six more targets), each sync as long as it took there. */
    @Test fun aSlowTargetNoLongerHoldsTheOthersBack() = runTest {
        val took = mapOf("spotify_bridge" to 1, "ytm" to 43, "tidal" to 142, "qobuz_web" to 7, "deezer_bridge" to 8, "amazon" to 26, "lastfm" to 14)
        val jobs = listOf(up("spotify_bridge")) + took.keys.map { down(it) }
        val one = ran(jobs, max = 1) { took.getValue(it.name) }
        assertEquals(242, one.total)
        val now = ran(jobs) { took.getValue(it.name) }
        assertEquals("the source, then as long as the slowest", 143, now.total)
        assertTrue(now.together("down-tidal-g", "down-amazon-g"))
        assertEquals(ParallelRuns.MAX, now.most())
        // Six targets as long as each other, after the source's changes: 7 turns become 3.
        val even = listOf(up("a")) + listOf("b", "c", "d", "e", "f", "g").map { down(it) }
        assertEquals(700, ran(even, max = 1) { 100 }.total)
        assertEquals(300, ran(even) { 100 }.total)
    }

    @Test fun aSyncIntoTheListRunsAloneAndNoTargetStartsBeforeIt() = runTest {
        val r = ran(listOf(up("a"), up("b"), down("a"), down("b"), down("c"), down("d"))) { 10 }
        assertEquals(0L..10L, r.spans["up-a-g"])
        assertEquals(10L..20L, r.spans["up-b-g"])
        assertTrue(r.spans.filterKeys { it.startsWith("down") }.values.all { it.first >= 20 })
        // An "up" that waits for its account (held by another sync of the batch) still goes first, whatever could start meanwhile.
        val busy = ran(listOf(job("x", "a", "z"), up("a"), down("c"), down("d"))) { if (it.id == "x") 30 else 10 }
        assertEquals(30L..40L, busy.spans["up-a-g"])
        assertEquals(40L, busy.spans["down-c-g"]!!.first)
        // Asked the other way round (a shared playlist that follows): the reader first, then the writer.
        val back = ran(listOf(down("a"), up("a"))) { 10 }
        assertEquals(10L..20L, back.spans["up-a-g"])
        // And a writer waits for all the readers asked before it, those still to start too.
        val last = ran(listOf(down("a"), down("a", "g").copy(id = "a2"), down("b"), up("c"))) { 10 }
        assertEquals(20L..30L, last.spans["up-c-g"])
    }

    @Test fun oneServiceIsAskedByOneTargetAtATimeWhicheverItsRoute() = runTest {
        val r = ran(listOf(down("spotify"), down("spotify_bridge"), down("spotify@2"), down("tidal"))) { 10 }
        assertEquals(30, r.total)
        assertTrue(r.together("down-tidal-g", "down-spotify-g"))
    }

    /** Beside another target only where nothing else works: a group alone would otherwise ask a service while another sync does. */
    @Test fun aTargetJoinsOnlyWhereItsServiceIsFree() = runTest {
        val spans = LinkedHashMap<String, Long>()
        launch { ParallelRuns.noted(job("other", "deezer_bridge", "plex")) { delay(50_000) } }
        runCurrent()
        ParallelRuns.run(listOf(down("tidal"), down("deezer"), down("qobuz"))) { j -> spans[j.name] = now(); delay(100_000) }
        assertEquals(0L, spans["tidal"])
        assertEquals(0L, spans["qobuz"])
        assertEquals("Deezer once the other sync has let go of it", 50L, spans["deezer"])
        // The first of a group waits for nobody, as ever.
        launch { ParallelRuns.noted(job("other", "tidal", "plex")) { delay(50_000) } }
        runCurrent()
        val began = now()
        ParallelRuns.run(listOf(down("tidal"))) { assertEquals(began, now()) }
    }

    /** Two groups at once: the first sync of each waits for nobody, as ever; the ones beside it only while fewer than three run in all. So four at the very most, not six. */
    @Test fun twoGroupsShareThePlaces() = runTest {
        var active = 0
        var most = 0
        val ended = ArrayList<String>()
        fun group(id: String) = launch {
            ParallelRuns.run(listOf(up("src$id", id)) + (1..6).map { down("s$it", id) }) { j ->
                active++; most = maxOf(most, active); delay(10_000); active--; ended += j.id
            }
        }
        val a = group("g1"); val b = group("g2")
        a.join(); b.join()
        assertEquals(14, ended.size)
        assertTrue("$most at once", most in 2..ParallelRuns.MAX + 1)
    }

    /** Pause on the whole group: a service that ends all the same does not let the next one start. */
    @Test fun nothingNewStartsWhileAllThatRunIsPaused() = runTest {
        val started = ArrayList<String>()
        val gates = listOf("a", "b", "c", "d").associateWith { CompletableDeferred<Unit>() }
        val run = launch { ParallelRuns.run(gates.keys.map { down(it) }) { j -> started += j.name; try { gates.getValue(j.name).await() } finally { SyncState.finish(j.id) } } }
        runCurrent()
        assertEquals(listOf("a", "b", "c"), started)
        listOf("a", "b", "c").forEach { SyncState.pause("down-$it-g") }
        gates.getValue("a").complete(Unit)
        runCurrent()
        assertEquals("the group is paused", listOf("a", "b", "c"), started)
        listOf("b", "c").forEach { SyncState.resume("down-$it-g") }
        runCurrent()
        assertEquals(listOf("a", "b", "c", "d"), started)
        // One paused alone: the others go on (nothing left here), and all end.
        gates.values.forEach { it.complete(Unit) }
        run.join()
    }

    /** Stopped by the system: all that ran ends, nothing stays noted, and the next run starts as if new. */
    @Test fun aCancelledRunLeavesNothingBehind() = runTest {
        val run = launch { ParallelRuns.run(listOf(down("a"), down("b"), down("c"), down("d"))) { delay(1_000_000) } }
        runCurrent()
        run.cancelAndJoin()
        assertEquals(10, ran(listOf(down("a"), down("b"), down("c"))) { 10 }.total)
    }

    @Test fun twoFilesAreTwoThingsOneFileIsOne() {
        assertTrue(ParallelRuns.keys(job("a", "plex", "csv", "x")).intersect(ParallelRuns.keys(job("b", "deezer", "csv", "y"))).isEmpty())
        assertEquals(setOf("csv:x"), ParallelRuns.keys(job("a", "plex", "csv", "x")).intersect(ParallelRuns.keys(job("b", "deezer", "csv", "x"))))
    }
}
