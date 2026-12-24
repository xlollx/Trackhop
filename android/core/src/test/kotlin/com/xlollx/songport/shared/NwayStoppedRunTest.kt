package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.SyncStoppedException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A run of a multi sync stopped by the person at any of its steps, between two of its syncs too: no playlist loses a song for it, and the next run ends what was left. */
class NwayStoppedRunTest {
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
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    /** [a] and [b] kept equal, [x] an exact copy. */
    private fun multi(inA: List<Int>, inB: List<Int>, inX: List<Int>) {
        SigCache.clear()
        env = ContractEnv(); engine = SyncEngine(env)
        put(a, inA); put(b, inB); put(x, inX)
        fun item(s: MemoryService, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.TWO_WAY), item(x, NwayEdit.Mode.EXACT))))
    }

    /** The group's run, stopped at its step [at]: the sync at work ends there and none of those after it starts. False when it was over before. */
    private fun stoppedAt(at: Int): Boolean = runBlocking {
        var step = 0
        for (job in Nway.order(env, group(), manual = true)) {
            // Between two syncs, and at each step of one.
            if (++step == at) return@runBlocking true
            engine.run(env.store.job(job.id)!!) { if (++step == at) throw SyncStoppedException("sync_stopped") }
            if (step >= at) return@runBlocking true
        }
        false
    }

    private fun wholeRun() = runBlocking { Nway.run(env, engine, group()) }.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    private fun everyStep(start: () -> Unit, afterStop: (String) -> Unit, end: List<Int>) {
        var at = 0
        do {
            start()
            val stopped = stoppedAt(++at)
            afterStop("step $at")
            // The copy's own turn comes before the others have finished.
            runBlocking { engine.run(copy()) }
            afterStop("step $at, then the copy alone")
            repeat(2) { wholeRun() }
            for (s in listOf(a, b, x)) assertEquals("${s.id}, stopped at step $at", end, songs(s))
        } while (stopped)
        assertTrue("it was stopped at every step: $at", at > 10)
    }

    @Test fun inItsFirstRun() = everyStep(
        { multi(inA = (1..8).toList(), inB = listOf(1, 2, 20), inX = (1..8) + listOf(20, 21)) },
        { at ->
            assertTrue(at + songs(a), songs(a).containsAll((1..8).toList()))
            assertTrue(at + songs(b), songs(b).containsAll(listOf(1, 2, 20)))
            assertTrue(at + songs(x), songs(x).containsAll((1..8) + 20))
        },
        (1..8) + 20,
    )

    @Test fun inALaterOneWithChangesOnEverySide() = everyStep(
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
