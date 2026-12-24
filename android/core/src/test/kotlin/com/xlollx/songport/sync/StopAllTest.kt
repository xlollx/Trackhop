package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Stop all" ([StopAll]): what is at work stops, and what waits for its turn never starts, plain syncs and multi syncs the same. */
class StopAllTest {
    private class Service(id: String) : MemoryService(id) {
        /** Reading a playlist waits for this. */
        var gate: CompletableDeferred<Unit>? = null
        val reading = CompletableDeferred<Unit>()
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            gate?.let { reading.complete(Unit); it.await() }
            return super.tracks(ctx, playlistId)
        }
    }

    private val from = Service("saa")
    private val to = Service("sab")
    private val other = Service("sac")
    private lateinit var env: ContractEnv
    private val hour = 3_600_000L

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        for (s in listOf(from, to, other)) s.catalogue += (1..5).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000) }
        Providers.testDoubles = listOf(from, to, other)
        from.lists["mix"] = from.catalogue.toMutableList()
        // Four syncs between the same two accounts: one at a time.
        env.store.update { d -> d.copy(jobs = (1..4).map { i -> to.lists["copy$i"] = ArrayList(); SyncJob("p$i", "Plain $i", PlaylistRef(from.id, "mix", "mix"), PlaylistRef(to.id, "copy$i", "copy$i")) }) }
    }

    @After fun tearDown() {
        SyncState.batches.value.keys.forEach { SyncState.batchEnd(it) }
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun plain() = env.store.data.jobs.filter { it.id.startsWith("p") }
    private fun last(id: String) = env.store.data.reports.firstOrNull { it.jobId == id }

    /** Several syncs in one worker, as the app runs them ("Sync all", a batch transfer). */
    private suspend fun batch(id: String, jobs: List<SyncJob>, group: String? = null): SyncState.Batch? {
        SyncState.batchStart(id, group, jobs.map { it.id })
        ParallelRuns.run(jobs) { j ->
            if (!SyncState.startInBatch(id, j.id)) return@run SyncState.batchDone(id, j.id, SyncState.JobResult(skipped = SyncState.STOPPED))
            try {
                val r = withContext(Dispatchers.IO) { SyncEngine(env).run(env.store.job(j.id)!!) { SyncState.progress(j.id, it); SyncState.stopCheck(env, j.id) } }
                SyncState.batchDone(id, j.id, SyncLog.result(r))
            } finally { SyncState.finish(j.id) }
        }
        return SyncState.batchEnd(id)
    }

    @Test fun theSyncsThatWaitTheirTurnNeverStart() = runBlocking {
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()) }) }
        val gate = CompletableDeferred<Unit>()
        from.gate = gate
        var end: SyncState.Batch? = null
        val run = launch(Dispatchers.Default) { end = batch("all", plain()) }
        from.reading.await()
        assertEquals(setOf("p1"), SyncState.running.value.keys)
        val now = 10 * hour
        assertEquals(listOf("p2", "p3", "p4"), StopAll.stop(env, now).sorted())
        // Pressed again: nothing more is written.
        val reports = env.store.data.reports
        assertTrue(StopAll.stop(env, now).isEmpty())
        assertEquals(reports, env.store.data.reports)
        gate.complete(Unit)
        run.join()
        (1..4).forEach { assertTrue("copy$it", to.lists["copy$it"]!!.isEmpty()) }
        assertEquals("the one at work: as Stop on its card", "sync_stopped", last("p1")!!.error)
        for (id in listOf("p2", "p3", "p4")) last(id)!!.let {
            assertTrue(id, it.stopped); assertTrue("not a failure", it.ok)
            val job = env.store.job(id)!!
            assertTrue("nothing is switched off", job.enabled)
            assertTrue("its next turn as usual", Timing.isDue(job, now + hour))
        }
        assertEquals("only the one at work", 1, SyncLog.totals(end!!).ran)
        // The next run is whole.
        from.gate = null
        batch("next", plain())
        (1..4).forEach { assertEquals("copy$it", 5, to.lists["copy$it"]!!.size) }
    }

    /** A multi sync at the same time: whole, as its own Stop, in the same press. */
    @Test fun multiSyncsAndPlainOnesInOnePress() {
        val group: SharedGroup = Nway.create(env, "Mix", listOf(from, to, other).mapIndexed { i, s -> s.lists["m"] = ArrayList(); PlaylistRef(s.id, "m", "m") to (i == 0) })
        val members = Nway.jobsOf(env.store.data, group.id).map { it.id }
        SyncState.batchStart("b1", null, plain().map { it.id })
        SyncState.batchStart("b2", group.id, members)
        assertTrue(SyncState.startInBatch("b2", members[0]))
        val never = StopAll.stop(env)
        assertEquals((plain().map { it.id } + members.drop(1)).sorted(), never.sorted())
        assertEquals(setOf(members[0]), SyncState.stopping.value)
        assertEquals("one line each in the history", never.sorted(), env.store.data.reports.map { it.jobId }.sorted())
        assertTrue(env.store.data.reports.all { it.stopped && it.ok })
    }

    /** What the day's limit had stopped: the ones of this run do not come back by themselves, the others do. */
    @Test fun onlyTheSyncsOfTheRunNoLongerGoOnAfterTheLimit() {
        val now = System.currentTimeMillis()
        fun side(p: PlaylistRef) = FileStore.sideKey(p.provider, p.playlistId)
        env.store.update { d -> d.copy(dailyResume = plain().associate { it.id to DailyResume.Plan("youtube", now + hour, now, side(it.source) + ">" + side(it.target)) }) }
        SyncState.batchStart("b", null, listOf("p1", "p2"))
        StopAll.stop(env)
        assertEquals(listOf("p3", "p4"), DailyResume.due(env.store.data, now + 2 * hour).map { it.id }.sorted())
    }

    /** One deleted while it waited, and nothing at work: no line for the first, nothing at all for the second. */
    @Test fun nothingIsWrittenOfASyncThatIsGoneNorWhenNothingRuns() {
        assertTrue(StopAll.stop(env).isEmpty())
        SyncState.batchStart("b", null, listOf("p1", "gone"))
        StopAll.stop(env)
        assertEquals(listOf("p1"), env.store.data.reports.map { it.jobId })
        assertNull(last("gone"))
    }

    /** Many starts against one stop: whatever started was stopped, whatever did not start is in the history. */
    @Test fun noneSlipsBetween() = repeat(200) { n ->
        val ids = plain().map { it.id }
        SyncState.batchStart("r$n", null, ids)
        val took = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val threads = ids.map { id -> Thread { if (SyncState.startInBatch("r$n", id)) took += id } }
        threads.forEach { it.start() }
        val never = StopAll.stop(env)
        threads.forEach { it.join() }
        assertEquals(ids.toSet(), took + never)
        assertTrue(took.none { it in never })
        assertEquals(took, SyncState.stopping.value)
        ids.forEach { SyncState.finish(it) }
        SyncState.batchEnd("r$n")
    }
}
