package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.ParallelRuns
import com.xlollx.songport.sync.SyncLog
import com.xlollx.songport.sync.SyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A run of a multi sync stopped by the person at any of its steps, between two of its syncs too: no playlist loses a song for it, and the next run ends what was left. */
class NwayRealStopTest {
    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = MemoryService("nta")
    private val b = MemoryService("ntb")
    private val x = MemoryService("ntx")

    private fun put(s: MemoryService, songs: List<Int>) { s.lists["mix"] = songs.map { n -> s.catalogue.first { it.title == "Song $n" } }.toMutableList() }
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun group() = env.store.data.groups.single()
    private fun copy() = Nway.members(env, group()).single { it.playlist.provider == x.id }.down

    @Before fun setUp() {
        Features.build = true
        for ((s, p) in listOf(a to "a", b to "b", x to "x")) s.catalogue += (1..30).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
        Providers.testDoubles = listOf(a, b, x)
    }

    @After fun tearDown() {
        val atWork = SyncState.running.value.keys
        // A stop can reach a sync that ends at that same moment: its mark stays until its next start, which clears it.
        // No sync here starts again, and the classes that run after in the same JVM look at the marks.
        (atWork + SyncState.stopping.value).forEach { SyncState.finish(it) }
        Providers.testDoubles = emptyList()
        Features.build = false
        assertEquals("still at work after its run was over", emptySet<String>(), atWork)
    }

    /** [a] and [b] kept equal, [x] an exact copy. */
    private fun multi(inA: List<Int>, inB: List<Int>, inX: List<Int>) {
        SigCache.clear()
        env = ContractEnv(); engine = SyncEngine(env)
        put(a, inA); put(b, inB); put(x, inX)
        fun item(s: MemoryService, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.TWO_WAY), item(x, NwayEdit.Mode.EXACT))))
    }

    private fun stoppedAt(at: Int, max: Int = 1): Boolean = runBlocking {
        val order = Nway.order(env, group(), manual = true)
        val step = java.util.concurrent.atomic.AtomicInteger()
        val seen = java.util.concurrent.atomic.AtomicBoolean()
        val late = java.util.Collections.synchronizedList(ArrayList<String>())
        fun tick() { if (step.incrementAndGet() == at) { NwayStop.stop(env, group().id); seen.set(true) } }
        SyncState.batchStart("b", group().id, order.map { it.id })
        try {
            ParallelRuns.run(order, max) { j ->
                tick()
                if (!SyncState.startInBatch("b", j.id)) return@run SyncState.batchDone("b", j.id, SyncState.JobResult(skipped = SyncState.STOPPED))
                if (seen.get() && max == 1) late += j.id
                try {
                    val r = withContext(Dispatchers.IO) { SyncEngine(env).run(env.store.job(j.id)!!) { tick(); SyncState.progress(j.id, it); SyncState.stopCheck(env, j.id) } }
                    SyncState.batchDone("b", j.id, SyncLog.result(r))
                } finally { SyncState.finish(j.id) }
            }
        } finally { SyncState.batchEnd("b") }
        assertTrue("started after the stop: $late", late.isEmpty())
        seen.get()
    }

    private fun wholeRun() = runBlocking { Nway.run(env, engine, group()) }.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    private fun everyStep(max: Int = 1, start: () -> Unit, afterStop: (String) -> Unit, end: List<Int>) {
        var at = 0
        do {
            start()
            val stopped = stoppedAt(++at, max)
            afterStop("step $at")
            // The copy's own turn comes before the others have finished.
            runBlocking { engine.run(copy()) }
            afterStop("step $at, then the copy alone")
            repeat(2) { wholeRun() }
            for (s in listOf(a, b, x)) assertEquals("${s.id}, stopped at step $at", end, songs(s))
        } while (stopped)
        assertTrue("it was stopped at every step: $at", at > 10)
    }

    @Test fun inItsFirstRun() = inItsFirstRun(1)
    @Test fun inItsFirstRunSideBySide() = inItsFirstRun(3)
    private fun inItsFirstRun(max: Int) = everyStep(max,
        { multi(inA = (1..8).toList(), inB = listOf(1, 2, 20), inX = (1..8) + listOf(20, 21)) },
        { at ->
            assertTrue(at + songs(a), songs(a).containsAll((1..8).toList()))
            assertTrue(at + songs(b), songs(b).containsAll(listOf(1, 2, 20)))
            assertTrue(at + songs(x), songs(x).containsAll((1..8) + 20))
        },
        (1..8) + 20,
    )

    @Test fun inALaterOne() = inALaterOne(1)
    @Test fun inALaterOneSideBySide() = inALaterOne(3)
    private fun inALaterOne(max: Int) = everyStep(max,
        {
            multi(inA = (1..12).toList(), inB = (1..12).toList(), inX = (1..12).toList())
            repeat(2) { wholeRun() }
            put(a, songs(a) - 3 + 13); put(b, songs(b) + 20); put(x, songs(x) + 21)
        },
        { at ->
            assertEquals("$at: 3 is all that may go", emptyList<Int>(), (1..12).toList() - 3 - songs(a).toSet())
            assertTrue(at + songs(a), 13 in songs(a)); assertTrue(at + songs(b), 20 in songs(b))
            for (s in listOf(b, x)) assertEquals("$at: 3 is all that may go", emptyList<Int>(), (1..12).toList() - 3 - songs(s).toSet())
        },
        (1..13).toList() - 3 + 20,
    )
}
