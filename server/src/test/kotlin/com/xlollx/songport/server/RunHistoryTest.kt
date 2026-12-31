package com.xlollx.songport.server

import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The run history behind Tools › Statistics: what a run leaves in it, skipped runs sharing a line, its bounds, a damaged file, runs ending together. */
class RunHistoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val utc: ZoneId = ZoneOffset.UTC
    private val hour = 3_600_000L
    private val day = 24 * hour
    /** Tuesday 15 December 2026, noon UTC. */
    private val now = LocalDateTime.of(2026, 12, 15, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun history(file: File = File(tmp.root, RunHistory.FILE), seed: List<SyncReport> = emptyList(), logged: MutableList<String> = mutableListOf()) =
        RunHistory(file, { seed }, { utc }, { logged += it })

    /** A run that did something: [source] tracks read, unless it failed before reading. */
    private fun run(id: String, sync: String, at: Long, added: Int = 0, removed: Int = 0, notFound: Int = 0, source: Int = 10, error: String? = null, partial: Boolean = false) =
        SyncReport(id, sync, "Sync $sync", at, 4_000, sourceCount = source, added = added, removed = removed, unmatched = List(notFound) { "Band - Song $it" }, error = error, partial = partial)

    /** A run that read and wrote nothing: the source had not changed. */
    private fun skipped(id: String, sync: String, at: Long) = SyncReport(id, sync, "Sync $sync", at, 300)

    @Test fun aRunKeepsTheNumbersTheMetricsGive() {
        val h = history()
        val r = run("r1", "j1", now - hour, added = 3, removed = 1, notFound = 2, source = 40)
            .copy(reviewTracks = listOf(MatchReview(Track("s", "Song"), Track("t", "Song (Live)"), 0.6)), netError = null)
        h.record(r, now)
        val e = h.entries().single()
        val n = RunNumbers.of(r)
        assertEquals(listOf(n.ok, n.added, n.removed, n.notFound, n.toReview, n.sourceTracks, n.skipped), listOf(e.ok, e.added, e.removed, e.notFound, e.toReview, e.sourceTracks, e.skipped))
        assertEquals(listOf(true, 3, 1, 2, 1, 40, false), listOf(e.ok, e.added, e.removed, e.notFound, e.toReview, e.sourceTracks, e.skipped))
        assertEquals("j1", e.sync); assertEquals("Sync j1", e.name)
        assertEquals(now - hour, e.started); assertEquals(now - hour + 4_000, e.ended)
        // A run still going (its partial report) waits for its end.
        h.record(run("r2", "j1", now, partial = true), now)
        assertEquals(1, h.entries().size)
        // On the disk: a new start reads the same, and no piece of a write is left beside the file.
        assertEquals(h.entries(), history().entries())
        assertEquals(listOf(RunHistory.FILE), tmp.root.list()!!.toList())
        // A failed run keeps why, cut short; a connection problem is told apart.
        h.record(run("r3", "j2", now, error = "x".repeat(1000), source = 0).copy(netError = "OFFLINE"), now)
        val failed = h.entries().first()
        assertFalse(failed.ok)
        assertTrue(failed.network)
        assertEquals(RunHistory.ERROR_CHARS, failed.error!!.length)
    }

    @Test fun skippedRunsInARowShareALineForTheDay() {
        val h = history()
        val start = now - 10 * hour
        h.record(skipped("a1", "a", start), now)
        h.record(skipped("b1", "b", start + hour), now)
        h.record(skipped("a2", "a", start + 2 * hour), now)
        h.record(skipped("a3", "a", start + 3 * hour), now)
        var a = h.entries().filter { it.sync == "a" }
        assertEquals(1, a.size)
        assertEquals(3, a[0].runs)
        assertEquals("a3", a[0].id)
        assertEquals(start, a[0].started)
        assertEquals(start + 3 * hour + 300, a[0].ended)
        // A run that did something starts a new line, and so does the next skipped one.
        h.record(run("a4", "a", start + 4 * hour, added = 1), now)
        h.record(skipped("a5", "a", start + 5 * hour), now)
        a = h.entries().filter { it.sync == "a" }
        assertEquals(listOf("a5", "a4", "a3"), a.map { it.id })
        assertEquals(listOf(1, 1, 3), a.map { it.runs })
        // The next day: a new line.
        h.record(skipped("a6", "a", now + day), now + day)
        assertEquals(listOf("a6", "a5", "a4", "a3"), h.entries().filter { it.sync == "a" }.map { it.id })
        assertEquals(1, h.entries().count { it.sync == "b" })
    }

    @Test fun theSameRunAgainTakesItsLinesPlace() {
        val h = history()
        h.record(run("r1", "j1", now - hour, error = "Spotify refused the request"), now)
        h.record(run("r1", "j1", now - hour, added = 4), now)
        val e = h.entries().single()
        assertTrue(e.ok)
        assertEquals(4, e.added)
        assertNull(e.error)
        // Lines are kept the newest first, whatever order the runs end in.
        h.record(run("r0", "j2", now - 5 * hour), now)
        h.record(run("r2", "j3", now), now)
        assertEquals(listOf("r2", "r1", "r0"), h.entries().map { it.id })
    }

    @Test fun oldRunsAndTooManyRunsGo() {
        val h = history()
        h.record(run("old", "j1", now - (RunHistory.KEEP_DAYS + 1) * day), now)
        h.record(run("kept", "j1", now - (RunHistory.KEEP_DAYS - 1) * day), now)
        h.record(run("new", "j1", now), now)
        assertEquals(listOf("new", "kept"), h.entries().map { it.id })
        // At most MAX_ENTRIES lines: the oldest go.
        val many = (0 until RunHistory.MAX_ENTRIES + 5).map { i -> RunHistory.Entry("r$i", "j1", "Sync", now - i * 60_000L, now - i * 60_000L + 1, true) }
        val pruned = RunHistory.prune(many, now)
        assertEquals(RunHistory.MAX_ENTRIES, pruned.size)
        assertEquals("r0", pruned.first().id)
        assertEquals("r${RunHistory.MAX_ENTRIES - 1}", pruned.last().id)
        // Written compactly: nothing zero or false on the disk.
        val text = RunHistory.encode(listOf(RunHistory.Entry("r", "j", "Sync", now, now, true)))
        assertFalse(text, text.contains("\"added\"") || text.contains("\"skipped\"") || text.contains("\"error\""))
        assertEquals(RunHistory.Entry("r", "j", "Sync", now, now, true), RunHistory.parse(text).single())
    }

    @Test fun aNewHistoryStartsWithTheRunsTheStoreHas() {
        // The first start with it: the syncs' own history (the store's reports, the newest first) is where it starts.
        val seed = listOf(run("r3", "j1", now - hour, added = 2), run("r2", "j1", now - 2 * hour, partial = true), skipped("r1", "j1", now - 3 * hour))
        val h = history(seed = seed)
        assertEquals(listOf("r3", "r1"), h.entries().map { it.id })
        assertTrue(File(tmp.root, RunHistory.FILE).isFile)
        // Recording a run the store already gave does not count it twice.
        h.record(seed[0], now)
        assertEquals(listOf("r3", "r1"), h.entries().map { it.id })
    }

    @Test fun anUnreadableFileIsKeptAsideAndTheHistoryStartsAgain() {
        val file = File(tmp.root, RunHistory.FILE)
        file.writeText("{\"version\":1,\"runs\":[{\"id\":\"r1\",")
        val logged = mutableListOf<String>()
        val h = history(file, seed = listOf(run("r9", "j1", now - hour, added = 1)), logged = logged)
        // The runs the store still has, not nothing; the damaged file beside it, as it was.
        assertEquals(listOf("r9"), h.entries().map { it.id })
        val kept = tmp.root.listFiles()!!.single { it.name.startsWith("${RunHistory.FILE}.damaged-") }
        assertEquals("{\"version\":1,\"runs\":[{\"id\":\"r1\",", kept.readText())
        assertTrue(logged.toString(), logged.any { it.contains("started again") })
        // A readable file again, so the next start does not set it aside once more.
        assertEquals(listOf("r9"), RunHistory.parse(file.readText()).map { it.id })
        h.record(run("r10", "j1", now), now)
        assertEquals(listOf("r10", "r9"), history(file).entries().map { it.id })
        assertEquals(1, tmp.root.listFiles()!!.count { it.name.contains(".damaged-") })
        // Not this JSON at all (an array): damaged too.
        file.writeText("[1, 2, 3]")
        assertTrue(history(file).entries().isEmpty())
        assertEquals(2, tmp.root.listFiles()!!.count { it.name.contains(".damaged-") })
    }

    @Test fun aLineItCannotReadIsLeftOutNotTheFile() {
        val file = File(tmp.root, RunHistory.FILE)
        file.writeText(
            """{"version":2,"later":true,"runs":[
              {"id":"r2","sync":"j1","name":"Mix","started":${now - hour},"ended":${now - hour + 5},"ok":true,"added":4,"somethingNew":[1,2]},
              {"sync":"j1","started":$now},
              "not a run",
              {"id":"r1","sync":"j1","name":"Mix","started":${now - 2 * hour},"ok":false,"error":"Refused","added":-3}
            ]}""",
        )
        val e = history(file).entries()
        assertEquals(listOf("r2", "r1"), e.map { it.id })
        assertEquals(4, e[0].added)
        // No "ended": it ended as it began; a negative count reads as none.
        assertEquals(e[1].started, e[1].ended)
        assertEquals(0, e[1].added)
        assertEquals("Refused", e[1].error)
        assertFalse(tmp.root.list()!!.any { it.contains("damaged") })
    }

    @Test fun runsEndingTogetherAreAllKept() {
        val h = history()
        val pool = Executors.newFixedThreadPool(8)
        val go = CountDownLatch(1)
        repeat(8) { t ->
            pool.execute {
                go.await()
                repeat(25) { i -> h.record(run("t$t-$i", "j$t", now - (t * 25 + i) * 1000L, added = 1), now) }
            }
        }
        go.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS))
        assertEquals(200, h.entries().size)
        assertEquals(200, history().entries().size)
        assertEquals(200, h.entries().map { it.id }.toSet().size)
    }

    /** Kept for as long as the server runs, it does not keep with it the whole store of a person who was closed. */
    @Test fun aHistoryDoesNotHoldAClosedPersonsStore() {
        val dir = tmp.newFolder("closed")
        fun opened(): java.lang.ref.WeakReference<ServerEnv> {
            val env = ServerEnv(dir, Strings.english, "http://localhost")
            RunHistory.of(env).record(run("r1", "j1", now), now)
            env.store.close()
            return java.lang.ref.WeakReference(env)
        }
        val gone = opened()
        val end = System.currentTimeMillis() + 10_000
        while (gone.get() != null && System.currentTimeMillis() < end) { System.gc(); Thread.sleep(50) }
        assertEquals(null, gone.get())
    }
}
