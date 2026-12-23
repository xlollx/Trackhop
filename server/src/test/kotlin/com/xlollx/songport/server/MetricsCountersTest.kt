package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The `_total` series of /api/v1/metrics are counters: for Prometheus' increase() and rate() they must
 * never go down, though the store keeps only the last [FileStore.MAX_REPORTS] runs of all the syncs.
 */
class MetricsCountersTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private val job = SyncJob("j", "Songs", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", null, "Out"))

    @Before fun start() {
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        env.store.upsertJob(job)
    }

    private fun report(i: Int, added: Int, removed: Int, error: String? = null) = SyncReport(
        id = "r$i", jobId = job.id, jobName = job.name, startedEpoch = 1_000L + i, durationMs = 1, added = added, removed = removed, error = error,
    )

    private fun value(name: String): Long =
        Api.metrics(env, emptySet()).lines().first { it.startsWith("""$name{id="j",name="Songs"}""") }.substringAfterLast(' ').toLong()

    @Test fun theTotalsOnlyGoUpWhileTheHistoryForgetsOldRuns() {
        val runs = FileStore.MAX_REPORTS + 60
        var added = 0L
        var removed = 0L
        var failed = 0L
        repeat(runs) { n ->
            val i = n + 1
            val r = report(i, added = 2, removed = i % 3, error = "boom".takeIf { i % 10 == 0 })
            env.store.addReport(r)
            Api.countRun(env, job.id, r)
            // The first runs fall out of the history one by one: a total summed from it would go down here.
            if (i % 7 == 0 || i == runs) {
                val a = value("trackhop_sync_added_total"); val rm = value("trackhop_sync_removed_total"); val f = value("trackhop_sync_runs_failed_total")
                assertTrue("added went down at run $i: $added -> $a", a >= added)
                assertTrue("removed went down at run $i: $removed -> $rm", rm >= removed)
                assertTrue("failed went down at run $i: $failed -> $f", f >= failed)
                added = a; removed = rm; failed = f
            }
        }
        assertEquals("the history kept only the last runs", FileStore.MAX_REPORTS, env.store.data.reports.count { it.jobId == job.id })
        assertEquals("every run counted, also the ones the history forgot", 2L * runs, value("trackhop_sync_added_total"))
        assertEquals((1..runs).sumOf { it % 3 }.toLong(), value("trackhop_sync_removed_total"))
        assertEquals((runs / 10).toLong(), value("trackhop_sync_runs_failed_total"))
    }

    @Test fun aSyncThatNeverRanHasItsSeriesAtZeroAsCounters() {
        val text = Api.metrics(env, emptySet())
        for (name in listOf("trackhop_sync_added_total", "trackhop_sync_removed_total", "trackhop_sync_runs_failed_total")) {
            assertTrue("$name is a counter", text.contains("# TYPE $name counter\n"))
            assertEquals(0L, value(name))
        }
    }

    @Test fun aFailedRunCountsAsFailedAndItsTracksAsTheyWere() {
        Api.countRun(env, job.id, report(1, added = 3, removed = 1, error = "the service did not answer"))
        assertEquals(1L, value("trackhop_sync_runs_failed_total"))
        assertEquals(3L, value("trackhop_sync_added_total"))
        assertEquals(1L, value("trackhop_sync_removed_total"))
    }
}
