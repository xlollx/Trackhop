package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.ParallelRuns
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.TargetCoordinator
import com.xlollx.songport.sync.TargetLocks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** A multi sync's targets side by side, with the real engine on real threads: what one of them does is never lost to, or seen by, another. */
class NwayParallelTest {
    /** A service that counts how many of its kind are reading a playlist at the same moment, and can wait for them. */
    private class Service(id: String, private val reading: AtomicInteger, private val most: AtomicInteger) : MemoryService(id) {
        var meet: CompletableDeferred<Unit>? = null
        var wanted = 2
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            val n = reading.incrementAndGet()
            most.accumulateAndGet(n, ::maxOf)
            try {
                meet?.let { m -> if (n >= wanted) m.complete(Unit); withTimeoutOrNull(3_000) { m.await() } }
                return super.tracks(ctx, playlistId)
            } finally { reading.decrementAndGet() }
        }
    }

    private val reading = AtomicInteger()
    private val most = AtomicInteger()
    private val services = listOf("npa", "npb", "npc", "npd", "npe", "npf", "npg").map { Service(it, reading, most) }
    private lateinit var env: ContractEnv
    private lateinit var group: SharedGroup

    private fun ref(s: MemoryService) = PlaylistRef(s.id, "mix", "mix")
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun add(s: MemoryService, n: Int) { s.lists["mix"]!! += s.catalogue.first { it.title == "Song $n" } }
    private fun remove(s: MemoryService, n: Int) { s.lists["mix"]!!.removeAll { it.title == "Song $n" } }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        for (s in services) {
            s.catalogue += (1..60).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = ArrayList()
        }
        (1..20).forEach { add(services[0], it) }
        Providers.testDoubles = services
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun create(main: (Int) -> Boolean) {
        group = Nway.create(env, "Mix", services.mapIndexed { i, s -> ref(s) to main(i) })
    }

    /** As the app and the server run it: each sync on its own thread. */
    private fun sync(max: Int = ParallelRuns.MAX): List<SyncReport> = runBlocking {
        val out = Collections.synchronizedList(ArrayList<SyncReport>())
        ParallelRuns.run(Nway.order(env, group, manual = true), max) { j ->
            withContext(Dispatchers.IO) { out += SyncEngine(env).run(env.store.job(j.id)!!) }
        }
        out
    }

    /** Two-way targets too: each reads the group's list and none waits for another. They used to hold the list against each other. */
    @Test fun targetsReadTheListTogetherTwoWayOnesToo() {
        create { true }
        sync().forEach { assertTrue(it.error, it.ok) }
        most.set(0)
        val downs = Nway.members(env, group).map { it.down }.take(3)
        val meet = CompletableDeferred<Unit>()
        services.take(3).forEach { it.meet = meet; it.wanted = 3 }
        runBlocking { ParallelRuns.run(downs) { j -> withContext(Dispatchers.IO) { SyncEngine(env).run(j) } } }
        assertEquals(3, most.get())
    }

    /** Runs with changes on every main member: every playlist ends the same, once each, and a further run changes nothing (the pairs' states are whole). */
    @Test fun nothingIsLostOrDoneTwice() {
        create { it < 3 }
        sync().forEach { assertTrue(it.error, it.ok) }
        val want = (1..20).toMutableSet()
        for (round in 1..8) {
            for (i in 0..2) { val n = 20 + round * 3 + i; add(services[i], n); want += n }
            remove(services[round % 3], round); want -= round
            // The user's own song on a follower: stays there alone.
            if (round == 1) add(services[5], 60)
            val reports = sync()
            assertEquals(10, reports.size)
            reports.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
            services.forEachIndexed { i, s -> assertEquals("round $round, ${s.id}", (want + if (i == 5) setOf(60) else emptySet()).sorted(), songs(s)) }
        }
        val calls = services.map { it.addCalls }
        sync().forEach { assertEquals(it.jobName, 0, it.added + it.removed) }
        assertEquals(calls, services.map { it.addCalls })
        // Every sync's last report and time are its own.
        for (j in env.store.data.jobs) assertEquals(j.id, env.store.report(j.lastReportId!!)!!.jobId)
    }

    @Test fun oneThatFailsLeavesTheOthersAsTheyAre() {
        create { it == 0 }
        services[2].failure = ProviderException("Signed out")
        val reports = sync()
        assertEquals(listOf("npc"), reports.filter { !it.ok }.map { r -> env.store.job(r.jobId)!!.target.provider })
        for (s in services) assertEquals(s.id, if (s === services[2]) emptyList() else (1..20).toList(), songs(s))
        services[2].failure = null
        sync().forEach { assertTrue(it.ok) }
        assertEquals((1..20).toList(), songs(services[2]))
    }

    /** "Coordinate with my server": the group's list is on this device alone, and two targets reserving it would each find the other's reservation. */
    @Test fun targetsReserveTheirPlaylistsNotTheGroupsList() {
        create { it < 2 }
        val held = Collections.synchronizedSet(HashSet<String>())
        env.coordinator = object : TargetCoordinator {
            override suspend fun <T> holding(targets: List<String>, block: suspend () -> T): T {
                targets.forEach { if (!held.add(it)) throw com.xlollx.songport.sync.TargetBusyException("This phone", 0) }
                try { return block() } finally { held.removeAll(targets.toSet()) }
            }
        }
        val meet = CompletableDeferred<Unit>()
        services.take(2).forEach { it.meet = meet }
        val downs = Nway.members(env, group).map { it.down }.take(2)
        val reports = runBlocking { downs.map { j -> async(Dispatchers.IO) { SyncEngine(env).run(j) } }.map { it.await() } }
        assertTrue("both ran: ${reports.map { it.notes }}", reports.none { r -> r.notes.any { it.startsWith("note_running_elsewhere") } })
        val hub = TargetLocks.key(downs[0].source)!!
        assertFalse(TargetLocks.busyHere(listOf(hub)))
    }

    /**
     * On the phone each sync has its own scheduled work: a one-way target that starts while a main member's
     * changes are going into the list waits for them, and copies the list whole. It used to read the list between two writes.
     */
    @Test fun aOneWayTargetStartedAloneWaitsForTheListBeingWritten() {
        create { it == 0 }
        sync().forEach { assertTrue(it.error, it.ok) }
        add(services[0], 21)
        val up = Nway.members(env, group).first().up!!
        val down = Nway.members(env, group).map { it.down }.first { it.target.provider == services[3].id }
        assertTrue("one way", down.linkedJobId == null)
        val gate = CompletableDeferred<Unit>()
        services[0].meet = gate; services[0].wanted = Int.MAX_VALUE
        runBlocking {
            val before = reading.get()
            val writer = async(Dispatchers.IO) { SyncEngine(env).run(up) }
            while (reading.get() == before) kotlinx.coroutines.delay(5)
            val target = async(Dispatchers.IO) { SyncEngine(env).run(down) }
            assertEquals("it waits", null, withTimeoutOrNull(700) { target.await() })
            gate.complete(Unit)
            assertTrue(writer.await().ok)
            assertTrue(target.await().ok)
        }
        assertEquals("with what the member brought", (1..21).toList(), songs(services[3]))
        val hub = TargetLocks.key(down.source)!!
        assertFalse(TargetLocks.busyHere(listOf(hub, TargetLocks.key(down.target)!!)))
    }
}
