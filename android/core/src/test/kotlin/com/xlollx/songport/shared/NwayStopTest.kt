package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.ParallelRuns
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.SyncLog
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.sync.UsageStats
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

/** Stop on a multi sync stops the whole of that run, and only that run ([NwayStop]). */
class NwayStopTest {
    private class Service(id: String) : MemoryService(id) {
        /** Reading a playlist waits for this. */
        var gate: CompletableDeferred<Unit>? = null
        val reading = CompletableDeferred<Unit>()
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            gate?.let { reading.complete(Unit); it.await() }
            return super.tracks(ctx, playlistId)
        }
    }

    private val services = listOf("nsa", "nsb", "nsc", "nsd", "nse", "nsf").map { Service(it) }
    private lateinit var env: ContractEnv
    private lateinit var group: SharedGroup
    private val started = java.util.Collections.synchronizedList(ArrayList<String>())
    private val hour = 3_600_000L

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        for (s in services) {
            s.catalogue += (1..20).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = ArrayList()
        }
        services[0].lists["mix"]!! += services[0].catalogue.take(10)
        Providers.testDoubles = services
        // The source, and five targets.
        group = Nway.create(env, "Mix", services.mapIndexed { i, s -> PlaylistRef(s.id, "mix", "mix") to (i == 0) })
    }

    @After fun tearDown() {
        SyncState.batches.value.keys.forEach { SyncState.batchEnd(it) }
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun jobs() = Nway.jobsOf(env.store.data, group.id)
    private fun into(i: Int) = jobs().first { it.target.provider == services[i].id }
    private fun last(id: String) = env.store.data.reports.firstOrNull { it.jobId == id }
    private fun songs(i: Int) = services[i].lists["mix"]!!.size

    /** The group's run as the app's worker and the server do it. */
    private suspend fun batch(id: String = "b", max: Int = ParallelRuns.MAX): SyncState.Batch? {
        val order = Nway.order(env, group, manual = true)
        SyncState.batchStart(id, group.id, order.map { it.id })
        ParallelRuns.run(order, max) { j ->
            if (!SyncState.startInBatch(id, j.id)) return@run SyncState.batchDone(id, j.id, SyncState.JobResult(skipped = SyncState.STOPPED))
            started += j.id
            try {
                val r = withContext(Dispatchers.IO) { SyncEngine(env).run(env.store.job(j.id)!!) { SyncState.progress(j.id, it); SyncState.stopCheck(env, j.id) } }
                SyncState.batchDone(id, j.id, SyncLog.result(r))
            } finally { SyncState.finish(j.id) }
        }
        return SyncState.batchEnd(id)
    }

    @Test fun theOnesAtWorkStopAndTheOnesThatWaitNeverStart() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        services[1].gate = gate
        var end: SyncState.Batch? = null
        val run = launch(Dispatchers.Default) { end = batch(max = 1) }
        services[1].reading.await()
        val never = NwayStop.stop(env, group.id)
        assertEquals("all but the one at work and those done", jobs().map { it.id }.toSet() - started.toSet(), never.toSet())
        assertTrue(never.size >= 4)
        // Pressed again: nothing more is written, nothing more stopped.
        val reports = env.store.data.reports
        assertTrue(NwayStop.stop(env, group.id).isEmpty())
        assertEquals(reports, env.store.data.reports)
        gate.complete(Unit)
        run.join()
        assertTrue("none started after the stop", never.none { it in started })
        assertEquals("the one at work: as a single sync", "sync_stopped", last(into(1).id)!!.error)
        for (id in never) last(id)!!.let {
            assertTrue(it.stopped); assertTrue("not a failure", it.ok); assertTrue(it.skipped)
        }
        val t = SyncLog.totals(end!!)
        assertEquals("only the one at work", 1, t.failed)
        (2..5).forEach { assertEquals(0, songs(it)) }
        // The next run goes on as usual.
        services[1].gate = null
        batch("next")
        (1..5).forEach { assertEquals(10, songs(it)) }
    }

    @Test fun betweenTwoTargetsAndWhileItWaitsForItsPlace() = runBlocking {
        val ids = jobs().map { it.id }
        SyncState.batchStart("b", group.id, ids)
        SyncState.batchDone("b", ids[0], SyncState.JobResult(added = 1))
        // Nothing at work this very moment.
        assertEquals(ids.drop(1).toSet(), NwayStop.stop(env, group.id).toSet())
        assertFalse(SyncState.startInBatch("b", ids[1]))
        assertTrue(SyncState.running.value.isEmpty())
        assertNull("the one that was through has no such line", last(ids[0]))
        val line = NwayHistory.runs(env.store.data.reports, Nway.members(env.store.data.jobs, group.id)).last()
        assertTrue(line.stopped); assertTrue(line.ok)
        assertEquals("not a run of the statistics", 0, UsageStats.compute(env.store.data, System.currentTimeMillis(), ZoneId.of("UTC")).runs)
        // Nothing runs: nothing to stop, and nothing written.
        SyncState.batchEnd("b")
        val before = env.store.data.reports.size
        assertTrue(NwayStop.stop(env, group.id).isEmpty())
        assertEquals(before, env.store.data.reports.size)
    }

    @Test fun whatTheLastRunLeftStillStandsAndTheScheduleStaysOn() {
        val job = into(2)
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()) }) }
        env.store.addReport(SyncReport("old", job.id, job.name, 1_000, 5, sourceCount = 10, added = 3))
        SyncState.batchStart("b", group.id, jobs().map { it.id })
        val now = 10 * hour
        assertTrue(job.id in NwayStop.stop(env, group.id, now))
        val after = env.store.job(job.id)!!
        assertEquals("its card still shows the run before", "old", after.lastReportId)
        assertTrue(after.enabled)
        assertFalse("not due again a minute later", Timing.isDue(after, now + 60_000))
        assertTrue("the next one as usual", Timing.isDue(after, now + hour))
    }

    /** On the phone every sync has its own scheduled work: one running, the others about to be woken. */
    @Test fun theScheduledRunWithoutABatchIsStoppedWholeTooAndOnlyThatRound() {
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()).copy(lastRunEpoch = 9 * hour) }) }
        val now = 10 * hour
        val (first, second) = jobs().map { it.id }
        // Paused: not of the run.
        val paused = jobs().last().id
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == paused) it.copy(enabled = false) else it }) }
        SyncState.start(first, scheduled = true)
        val never = NwayStop.stop(env, group.id, now)
        assertTrue(second in never); assertFalse(first in never); assertFalse(paused in never)
        assertTrue(first in SyncState.stopping.value)
        fun holds(at: Long) = NwayStop.holds(env.store.data, env.store.job(second)!!, at)
        assertTrue("woken a quarter of an hour later: the same run", holds(now + 15 * 60_000))
        assertFalse("the next hour's runs", holds(now + hour))
    }

    /** By hand at ten to nine, with a schedule at nine: the nine o'clock run is the next one. */
    @Test fun aRunByHandStoppedDoesNotTakeTheScheduledOneAfterIt() {
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()).copy(lastRunEpoch = 9 * hour) }) }
        val now = 10 * hour - 10 * 60_000
        SyncState.batchStart("b", group.id, jobs().map { it.id })
        val never = NwayStop.stop(env, group.id, now)
        fun holds(at: Long) = NwayStop.holds(env.store.data, env.store.job(never.first())!!, at)
        assertTrue("fired at the same moment", holds(now + 5_000))
        assertFalse(holds(10 * hour))
    }

    /** One of its syncs run alone by hand: only that one. */
    @Test fun aSyncOfItsOwnRunAloneTakesNoOtherWithIt() {
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()) }) }
        SyncState.start(into(1).id)
        assertTrue(NwayStop.stop(env, group.id).isEmpty())
        assertEquals(setOf(into(1).id), SyncState.stopping.value)
        assertTrue(env.store.data.reports.isEmpty())
    }

    /** The continuation after the day's limit goes with the run stopped, for every one of its syncs: run as one batch or, by the schedule, one work each. */
    @Test fun nothingComesBackByItselfAfterTheLimitOfTheDay() {
        val now = System.currentTimeMillis()
        val ids = jobs().map { it.id }.toSet()
        fun side(p: PlaylistRef) = FileStore.sideKey(p.provider, p.playlistId)
        fun waitForTheLimit() = env.store.update { d ->
            d.copy(dailyResume = jobs().associate { it.id to DailyResume.Plan("youtube", now + hour, now, side(it.source) + ">" + side(it.target)) })
        }
        fun due() = DailyResume.due(env.store.data, now + 2 * hour).map { it.id }.toSet()

        waitForTheLimit()
        assertEquals("without a stop all of them go on", ids, due())
        SyncState.batchStart("b", group.id, ids.toList())
        SyncState.batchDone("b", into(1).id, SyncState.JobResult(added = 1))
        NwayStop.stop(env, group.id)
        assertEquals(emptySet<String>(), due())
        assertTrue(env.store.data.dailyResume.values.all { it.off })
        SyncState.batchEnd("b")

        waitForTheLimit()
        SyncState.start(into(2).id, scheduled = true)
        NwayStop.stop(env, group.id)
        assertEquals("one work each", emptySet<String>(), due())
        SyncState.finish(into(2).id)

        // One of them run alone by hand: the others still go on.
        waitForTheLimit()
        SyncState.start(into(3).id)
        NwayStop.stop(env, group.id)
        assertEquals(ids - into(3).id, due())
    }

    /** Many starts against one stop: whatever started was stopped, whatever did not start is in the history. */
    @Test fun noneSlipsBetween() = repeat(200) { n ->
        val ids = jobs().map { it.id }
        SyncState.batchStart("r$n", group.id, ids)
        val took = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val threads = ids.map { id -> Thread { if (SyncState.startInBatch("r$n", id)) took += id } }
        threads.forEach { it.start() }
        val never = NwayStop.stop(env, group.id)
        threads.forEach { it.join() }
        assertEquals(ids.toSet(), took + never)
        assertTrue(took.none { it in never })
        assertEquals(took, SyncState.stopping.value)
        ids.forEach { SyncState.finish(it) }
        SyncState.batchEnd("r$n")
    }
}
