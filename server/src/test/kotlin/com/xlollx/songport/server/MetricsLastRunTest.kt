package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The `_last_` and `_source_` series of /api/v1/metrics are each sync's last run. The store keeps only
 * the last [FileStore.MAX_REPORTS] runs of all the syncs together, so the last run of a sync that runs
 * rarely leaves it: its numbers then come from the run history, and a sync whose last run neither has
 * is left out of those series (never a 0 it does not know).
 */
class MetricsLastRunTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private lateinit var env: ServerEnv
    private val t0 = System.currentTimeMillis() - 3_600_000L

    private fun job(id: String, name: String) = SyncJob(id, name, PlaylistRef("csv", "In", "In"), PlaylistRef("csv", null, "Out"))

    @Before fun start() {
        dir = tmp.newFolder("data")
        env = ServerEnv(dir, Strings(emptyMap()), "https://songport.example.org")
        for ((id, name) in listOf("a" to "Songs", "b" to "Busy", "c" to "Broken", "d" to "Quiet", "n" to "Never run")) env.store.upsertJob(job(id, name))
    }

    /** A run that did something: [source] tracks read (none when it failed before reading). */
    private fun run(id: String, sync: String, at: Long, added: Int = 0, removed: Int = 0, notFound: Int = 0, source: Int = 10, error: String? = null) = SyncReport(
        id = id, jobId = sync, jobName = "Sync $sync", startedEpoch = at, durationMs = 1_000, sourceCount = source,
        added = added, removed = removed, unmatched = List(notFound) { "Band - Song $it" }, error = error,
    )

    /** A run that read and wrote nothing. */
    private fun skipped(id: String, sync: String, at: Long) = SyncReport(id = id, jobId = sync, jobName = "Sync $sync", startedEpoch = at, durationMs = 300)

    /** A run ends as the Runner ends it: in the store, in the run history, in the counters. */
    private fun end(r: SyncReport, inHistory: Boolean = true) {
        env.store.addReport(r)
        if (inHistory) RunHistory.of(env).record(r)
        Api.countRun(env, r.jobId, r)
    }

    /** The store forgets the older runs: [FileStore.MAX_REPORTS] runs of the busy sync push them out. */
    private fun forgetOldRuns(inHistory: Boolean = true) = repeat(FileStore.MAX_REPORTS) { end(run("b$it", "b", t0 + 100_000L + it * 1_000L, added = 1), inHistory) }

    private val series = listOf("last_ok", "last_added", "last_removed", "last_not_found", "source_tracks")

    /** The value of a series of [sync], null when the sync has no line in it. */
    private fun value(text: String, name: String, sync: String): Long? =
        text.lines().firstOrNull { it.startsWith("trackhop_sync_$name{id=\"$sync\",") }?.substringAfterLast(' ')?.toLong()

    private fun lastRun(text: String, sync: String): List<Long?> = series.map { value(text, it, sync) }

    @Test fun aLastRunTheStoreForgotIsReadFromTheHistory() {
        end(run("ra", "a", t0, added = 5, removed = 2, notFound = 3, source = 40))
        end(run("rc", "c", t0 + 1_000, error = "the service did not answer", source = 0))
        end(skipped("rd", "d", t0 + 2_000))
        val known = Api.metrics(env, emptySet())
        // What each says while the store still has the runs: a run that did something, one that failed, one with nothing to do.
        assertEquals(listOf<Long?>(1, 5, 2, 3, 40), lastRun(known, "a"))
        assertEquals("a failed run: not ok, and what it did not read is 0, as before", listOf<Long?>(0, 0, 0, 0, 0), lastRun(known, "c"))
        assertEquals("a run with nothing to do still reads 0 for what it did not look at, as before", listOf<Long?>(1, 0, 0, 0, 0), lastRun(known, "d"))

        forgetOldRuns()
        for (id in listOf("ra", "rc", "rd")) assertNull("the store forgot $id", env.store.report(id))
        assertEquals("the sync still points at its last run", "ra", env.store.data.jobs.first { it.id == "a" }.lastReportId)

        val now = Api.metrics(env, emptySet())
        for (sync in listOf("a", "c", "d")) assertEquals("$sync: the same numbers, from the run history", lastRun(known, sync), lastRun(now, sync))
        // Its time is the sync's own, and the busy one reads its own last run (still in the store).
        assertEquals((t0 / 1000).toString(), now.lines().first { it.startsWith("trackhop_sync_last_run_timestamp_seconds{id=\"a\"") }.substringAfterLast(' '))
        assertEquals(listOf<Long?>(1, 1, 0, 0, 10), lastRun(now, "b"))
    }

    @Test fun aSyncWhoseLastRunNeitherHasIsLeftOutNotShownAsZero() {
        // An older run of the same sync is in the history (made first: a history that does not exist yet
        // starts with the runs the store has), but it is not the last one: never taken for it.
        RunHistory.of(env).record(run("ra-older", "a", t0 - 86_400_000L, added = 9, notFound = 1, source = 30))
        end(run("ra", "a", t0, added = 5, removed = 2, notFound = 3, source = 40), inHistory = false)
        forgetOldRuns(inHistory = false)
        assertNull(env.store.report("ra"))

        val text = Api.metrics(env, setOf("a"))
        assertEquals("a: its last run is in neither the store nor the history", listOf<Long?>(null, null, null, null, null), lastRun(text, "a"))
        assertEquals("a sync that never ran has none either", listOf<Long?>(null, null, null, null, null), lastRun(text, "n"))
        assertEquals("a sync whose last run is in the store keeps its numbers", listOf<Long?>(1, 1, 0, 0, 10), lastRun(text, "b"))
        // What is not from a run is still there for every sync: its time (0: never), whether it runs, the counters.
        assertEquals((t0 / 1000), value(text, "last_run_timestamp_seconds", "a"))
        assertEquals(0L, value(text, "last_run_timestamp_seconds", "n"))
        assertEquals(1L, value(text, "running", "a"))
        assertEquals(0L, value(text, "running", "n"))
        for (name in listOf("added_total", "removed_total", "runs_failed_total")) assertNotNull("$name for a sync that never ran", value(text, name, "n"))
        assertEquals("the counters count the run the store forgot", 5L, value(text, "added_total", "a"))
        // The families are still declared, so a scraper sees the same metrics whoever has a last run.
        for (name in series.map { "trackhop_sync_$it" }) assertTrue(name, text.contains("# TYPE $name gauge\n"))
    }

    @Test fun aRestartKeepsTheNumbersThroughTheHistory() {
        end(run("ra", "a", t0, added = 5, removed = 2, notFound = 3, source = 40))
        end(run("rc", "c", t0 + 1_000, error = "boom", source = 0))
        forgetOldRuns()
        val before = Api.metrics(env, emptySet())
        assertEquals(listOf<Long?>(1, 5, 2, 3, 40), lastRun(before, "a"))
        env.store.flush()

        // The server starts again on the same data folder: the store is read from store.json, the run
        // history from run-history.json (its first read, no memory of this process).
        val restarted = ServerEnv(dir, Strings(emptyMap()), "https://songport.example.org")
        assertNull("the store forgot it before the restart too", restarted.store.report("ra"))
        val fresh = RunHistory(File(dir, RunHistory.FILE))
        val after = Api.metrics(restarted, emptySet(), history = { fresh.entries() })
        assertEquals(listOf<Long?>(1, 5, 2, 3, 40), lastRun(after, "a"))
        assertEquals(listOf<Long?>(0, 0, 0, 0, 0), lastRun(after, "c"))
        assertEquals(listOf<Long?>(1, 1, 0, 0, 10), lastRun(after, "b"))
        assertEquals("a sync that never ran is still left out", listOf<Long?>(null, null, null, null, null), lastRun(after, "n"))

        // Without the history file (deleted, or never there) what only it knew is left out, not zeroed.
        File(dir, RunHistory.FILE).delete()
        val lost = RunHistory(File(dir, RunHistory.FILE))
        assertEquals(listOf<Long?>(null, null, null, null, null), lastRun(Api.metrics(restarted, emptySet(), history = { lost.entries() }), "a"))
    }

    @Test fun theCountersAndTheLastRunNumbersWorkTogether() {
        end(run("ra", "a", t0, added = 5, removed = 2, notFound = 3, source = 40))
        end(run("rc", "c", t0 + 1_000, added = 1, error = "boom", source = 0))
        forgetOldRuns()
        val text = Api.metrics(env, emptySet())
        // The counters of the earlier fix: every run since the start, the forgotten ones too.
        assertEquals(5L, value(text, "added_total", "a"))
        assertEquals(2L, value(text, "removed_total", "a"))
        assertEquals(0L, value(text, "runs_failed_total", "a"))
        assertEquals(1L, value(text, "runs_failed_total", "c"))
        assertEquals(FileStore.MAX_REPORTS.toLong(), value(text, "added_total", "b"))
        assertEquals(0L, value(text, "added_total", "n"))
        assertTrue(text.contains("# TYPE trackhop_sync_added_total counter\n"))
        // And the last run of the forgotten ones, beside them.
        assertEquals(listOf<Long?>(1, 5, 2, 3, 40), lastRun(text, "a"))
        assertEquals(0L, value(text, "last_ok", "c"))
    }

    @Test fun skippedRunsInARowAreOneLineOfTheHistoryAndStillTheSyncsLastRun() {
        end(run("rd0", "d", t0, added = 4, source = 8))
        end(skipped("rd1", "d", t0 + 1_000))
        end(skipped("rd2", "d", t0 + 2_000))
        // The history joins the two skipped runs in one line, under the id of the newer: the last run's.
        val lines = RunHistory.of(env).entries().filter { it.sync == "d" && it.skipped }
        assertEquals(1, lines.size)
        assertEquals("rd2", lines.single().id)
        assertEquals(2, lines.single().runs)
        val known = Api.metrics(env, emptySet())
        assertEquals(listOf<Long?>(1, 0, 0, 0, 0), lastRun(known, "d"))

        forgetOldRuns()
        assertNull(env.store.report("rd2"))
        assertEquals(lastRun(known, "d"), lastRun(Api.metrics(env, emptySet()), "d"))
    }

    @Test fun aLineOfTheHistoryGivesTheNumbersOfItsReport() {
        val review = listOf(MatchReview(Track("s", "Song"), Track("t", "Song (Live)"), 0.6))
        val reports = listOf(
            run("r1", "a", t0, added = 3, removed = 1, notFound = 2, source = 40).copy(reviewTracks = review),
            run("r2", "a", t0 + 1, error = "boom", source = 0),
            skipped("r3", "a", t0 + 2),
        )
        for (r in reports) assertEquals(r.id, RunNumbers.of(r), RunNumbers.of(RunHistory.Entry.of(r)))
    }
}
