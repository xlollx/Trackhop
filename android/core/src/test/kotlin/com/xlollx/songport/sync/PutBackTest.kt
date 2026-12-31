package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * "Put it back as it was before this sync": the copy every run makes of the playlist it is about to change, the moment
 * a run's row opens, and what the next sync does after it. It must not undo it without a word, nor take
 * songs off other playlists.
 */
class PutBackTest {
    /** A service that counts more songs than it lists. */
    private class Svc(id: String) : MemoryService(id) {
        var hides = 0
        var reads = 0
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; return super.tracks(ctx, playlistId) }
        override fun leftOut(playlistId: String): Int = hides
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = Svc("pba")
    private val b = Svc("pbb")
    private val c = Svc("pbc")
    private fun isrc(n: Int) = "QZABC26" + n.toString().padStart(5, '0')
    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song $n" }
    private fun songs(s: MemoryService, list: String = "mix") = s.lists[list]!!.map { it.title.removePrefix("Song ").toInt() }
    private fun set(s: MemoryService, vararg n: Int, list: String = "mix") { s.lists[list] = n.map { song(s, it) }.toMutableList() }

    @Before fun setUp() {
        Features.build = true
        env = ContractEnv()
        engine = SyncEngine(env)
        for (s in listOf(a, b, c)) s.catalogue += (1..60).map { Track("${s.serviceId}$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = isrc(it)) }
        Providers.testDoubles = listOf(a, b, c)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
        RunCopies.maxBytes = null
    }

    private fun ref(s: MemoryService, list: String = "mix") = PlaylistRef(s.serviceId, list, list)
    private fun job(from: MemoryService, to: MemoryService, id: String = "j", mirror: Boolean = false, change: (SyncJob) -> SyncJob = { it }): SyncJob =
        change(SyncJob(id = id, name = "sync $id", source = ref(from), target = ref(to), mirrorRemovals = mirror, everyMinutes = 60)).also { env.store.upsertJob(it) }
    private fun run(id: String = "j"): SyncReport = runBlocking { engine.run(env.store.job(id)!!) }.also { assertNull(it.error) }
    private fun before(r: SyncReport) = RunMoment.before(env, r, env.store.job(r.jobId)!!)

    /** What the button on [r]'s row does. */
    private fun putBack(s: MusicProvider, r: SyncReport, pause: Boolean): TimeMachine.Result = runBlocking {
        val m = TimeMachine.moment(env, s, "mix", "mix", before(r)!!.id!!)!!
        TimeMachine.restore(env, s, TimeMachine.plan(env, s, "mix", "mix", m), TimeMachine.How.EXACT, pause)
    }

    // ------------------------------------------------------------------ the copy

    @Test fun aSmallSyncKeepsAnExactCopyToo() {
        set(a, 1, 2, 3); set(b, 3, 9)
        job(a, b, mirror = true)
        val r = run()
        assertEquals(listOf(3, 1, 2), songs(b))
        val m = before(r)!!
        assertTrue(m.exact)
        assertEquals(2, m.count)
        val res = putBack(b, r, pause = false)
        assertEquals(1 to 2, res.added to res.removed)
        assertEquals(listOf(3, 9), songs(b))
    }

    @Test fun theLastRunsAreKeptAndTheHistoryNeedNotBeOn() {
        env.store.updateSettings { it.copy(historyDays = 0) }
        set(a, 1); set(b, 1)
        job(a, b)
        val runs = (2..8).map { n -> set(a, *(1..n).toList().toIntArray()); run() }
        assertEquals(listOf(null, null) + (3..7).toList(), runs.map { before(it)?.count })
        assertEquals((1..4).toList(), TimeMachine.moment(env, b, "mix", "mix", before(runs[3])!!.id!!)!!.tracks.map { it.title.removePrefix("Song ").toInt() })
        assertTrue(TimeMachine.moments(env, b, "mix", "mix").all { it.from == TimeMachine.From.RUN })
    }

    @Test fun aRunWithNothingToDoTakesNoRoom() {
        set(a, 1, 2); set(b, 1, 2)
        job(a, b)
        assertNull(before(run()))
        assertEquals(0, RunCopies.of(env, "pbb", "mix").size)
    }

    @Test fun likedSongsToo() {
        set(a, 1, 2); set(b, 2, 5, list = MusicProvider.LIKED_ID)
        job(a, b) { it.copy(target = PlaylistRef("pbb", MusicProvider.LIKED_ID, "Liked songs")) }
        val r = run()
        assertEquals(listOf(true, 2), before(r)!!.let { listOf(it.exact, it.count) })
        assertEquals("tester", RunCopies.of(env, "pbb", MusicProvider.LIKED_ID).single().account)
    }

    @Test fun aPlaylistNotReadWholeSaysSoInsteadOfPretending() {
        set(a, 1, 2, 3); set(b, 3)
        b.hides = 40
        job(a, b)
        val m = before(run())!!
        assertFalse(m.exact)
        assertEquals(40, m.unread)
        assertNull("nothing older either", m.id)
    }

    @Test fun turnedOffThereAreNone() {
        set(a, 1, 2); set(b, 1)
        job(a, b)
        run()
        assertEquals(1, RunCopies.of(env, "pbb", "mix").size)
        DestinationCopies.setKeep(env, 0)
        assertEquals(0L, RunCopies.bytes(env))
        set(a, 1, 2, 3)
        run()
        assertEquals(0, RunCopies.of(env, "pbb", "mix").size)
    }

    /** A folder nothing can be written in: the sync goes on as ever. */
    @Test fun aCopyThatFailsStopsNoSync() {
        java.io.File(env.dataDir, "run-copies").writeText("not a folder")
        set(a, 1, 2); set(b, 1)
        job(a, b)
        assertEquals(1, run().added)
        assertEquals(listOf(1, 2), songs(b))
    }

    @Test fun pastTheRoomTheOldestGo() {
        for (l in listOf("one", "two", "three")) { set(b, *(1..50).toList().toIntArray(), list = l); set(a, *(1..51).toList().toIntArray(), list = l); job(a, b, id = l) { it.copy(source = ref(a, l), target = ref(b, l)) } }
        run("one")
        val one = RunCopies.bytes(env)
        RunCopies.dir(env).listFiles()!!.forEach { it.setLastModified(1000) }
        RunCopies.maxBytes = one * 2
        run("two"); run("three")
        assertEquals(listOf(0, 1, 1), listOf("one", "two", "three").map { RunCopies.of(env, "pbb", it).size })
    }

    @Test fun theServiceIsNotAskedAgainForIt() {
        fun reads(keep: Int): Int {
            env = ContractEnv(); engine = SyncEngine(env)
            env.store.updateSettings { it.copy(destinationCopies = keep) }
            set(a, 1, 2, 3); set(b, 1)
            job(a, b)
            b.reads = 0
            run()
            return b.reads
        }
        assertEquals(reads(0), reads(5))
    }

    // ------------------------------------------------------------------ what the next sync does

    @Test fun oneWayItsNextRunWouldDoTheSameAgainSoItIsPaused() {
        set(a, 1, 2, 3); set(b, 3, 9)
        job(a, b, mirror = true)
        val r = run()
        assertEquals(listOf(AfterPutBack.Effect.AGAIN), AfterPutBack.syncs(env, "pbb", "mix").map { it.effect })
        val res = putBack(b, r, pause = true)
        assertEquals(listOf("sync j"), res.paused)
        assertFalse(env.store.job("j")!!.enabled)
        assertEquals(listOf(3, 9), songs(b))
    }

    @Test fun nothingIsPausedWhenItCannotBeDone() {
        set(a, 1, 2, 3); set(b, 3, 9)
        job(a, b, mirror = true)
        val r = run()
        runBlocking {
            val plan = TimeMachine.plan(env, b, "mix", "mix", TimeMachine.moment(env, b, "mix", "mix", before(r)!!.id!!)!!)
            b.failure = com.xlollx.songport.model.ProviderException("pbb: down")
            assertTrue(runCatching { TimeMachine.restore(env, b, plan, TimeMachine.How.EXACT, pause = true) }.isFailure)
        }
        b.failure = null
        assertTrue(env.store.job("j")!!.enabled)
    }

    @Test fun aSyncThatFollowsThePlaylistWithItsRemovalsIsNamedToo() {
        set(a, 1, 2, 3); set(b, 1); set(c, 1)
        job(a, b); job(b, c, id = "k", mirror = true)
        val r = run(); run("k")
        assertEquals(listOf(1, 2, 3), songs(c))
        assertEquals(mapOf("sync j" to AfterPutBack.Effect.AGAIN, "sync k" to AfterPutBack.Effect.CARRIED), AfterPutBack.syncs(env, "pbb", "mix").associate { it.name to it.effect })
        assertEquals(listOf("sync j", "sync k"), putBack(b, r, pause = true).paused)
        assertEquals(listOf(1), songs(b))
    }

    /** A sync only started by hand cannot undo it behind the person's back: named, and left on. */
    @Test fun aSyncStartedByHandStaysOn() {
        set(a, 1, 2); set(b, 1)
        job(a, b) { it.copy(everyMinutes = 0, schedule = com.xlollx.songport.model.Schedule.MANUAL) }
        val r = run()
        assertEquals(listOf(false), AfterPutBack.syncs(env, "pbb", "mix").map { it.byItself })
        assertEquals(emptyList<String>(), putBack(b, r, pause = true).paused)
        assertTrue(env.store.job("j")!!.enabled)
    }

    private fun pair() {
        job(a, b, id = "ab") { it.copy(linkedJobId = "ba", twoWayRemovals = true) }
        job(b, a, id = "ba") { it.copy(linkedJobId = "ab", twoWayRemovals = true, twin = true) }
    }

    /** The one that matters most: what a put-back takes out of one side is no removal of the person's to carry to the other. */
    @Test fun aTwoWaySyncTakesNothingOffTheOtherSide() {
        set(a, *(1..8).toList().toIntArray()); set(b, *(1..8).toList().toIntArray())
        pair(); run("ab"); run("ba")
        set(a, *(2..10).toList().toIntArray())
        val r = run("ab"); run("ba")
        assertEquals((2..10).toSet(), songs(b).toSet())
        assertEquals(listOf(AfterPutBack.Effect.BOTH), AfterPutBack.syncs(env, "pbb", "mix").map { it.effect })
        putBack(b, r, pause = false)
        // The one put back is at the end: this service has no way to move songs.
        assertEquals((1..8).toList(), songs(b).sorted())
        val next = listOf(run("ab"), run("ba"))
        assertEquals("no song left either side", 0, next.sumOf { it.removed })
        assertEquals((1..10).toSet(), songs(a).toSet())
        assertEquals((1..10).toSet(), songs(b).toSet())
    }

    @Test fun aTwoWaySyncIsPausedWhole() {
        set(a, *(1..8).toList().toIntArray()); set(b, *(1..7).toList().toIntArray())
        pair()
        val r = run("ab")
        assertEquals(1, putBack(b, r, pause = true).paused.size)
        assertEquals(listOf(false, false), listOf("ab", "ba").map { env.store.job(it)!!.enabled })
    }

    @Test fun aMultiSyncTakesNothingOffTheOthers() {
        set(a, *(1..8).toList().toIntArray()); set(b, *(1..8).toList().toIntArray()); set(c, *(1..8).toList().toIntArray())
        val g = Nway.create(env, "Road trip", listOf(ref(a) to true, ref(b) to true, ref(c) to true))
        runBlocking { Nway.run(env, engine, g) }
        set(a, *(2..10).toList().toIntArray())
        val down = Nway.members(env, g).first { it.playlist.provider == "pbb" }.down
        val r = runBlocking { Nway.run(env, engine, g) }.first { it.jobId == down.id && it.added > 0 }
        assertEquals((2..10).toSet(), songs(b).toSet())
        assertEquals(listOf("Road trip" to AfterPutBack.Effect.BOTH), AfterPutBack.syncs(env, "pbb", "mix").map { it.name to it.effect })
        putBack(b, r, pause = false)
        // The one put back is at the end: this service has no way to move songs.
        assertEquals((1..8).toList(), songs(b).sorted())
        val next = runBlocking { Nway.run(env, engine, g) }
        assertEquals(0, next.sumOf { it.removed })
        for (s in listOf(a, b, c)) assertEquals(s.serviceId, (1..10).toSet(), songs(s).toSet())
        // And paused, all of it is.
        set(a, *(3..10).toList().toIntArray())
        val again = runBlocking { Nway.run(env, engine, g) }.first { it.jobId == down.id && it.removed > 0 }
        putBack(b, again, pause = true)
        assertTrue(Nway.jobsOf(env.store.data, g.id).none { it.enabled })
    }

    /** Most of the playlist gone after the put-back: the sync that is still on stops and asks, as for any playlist that shrank. */
    @Test fun aPlaylistMuchSmallerAfterItIsNotFilledAgainWithoutAsking() {
        set(a, *(1..60).toList().toIntArray()); set(b, 1, 2)
        job(a, b)
        val r = run()
        putBack(b, r, pause = false)
        assertEquals(listOf(1, 2), songs(b))
        val next = runBlocking { engine.run(env.store.job("j")!!) }
        assertNotNull(next.error)
        assertEquals(listOf(1, 2), songs(b))
    }

    // ------------------------------------------------------------------ runs from before the copies

    @Test fun anOlderRunSaysWhenOnlyTheNearestIsThere() {
        set(a, 1, 2, 3); set(b, 1)
        val j = job(a, b)
        val hour = 3_600_000L
        val now = 1_800_000_000_000L
        val report = SyncReport("old", j.id, j.name, now - 5 * hour, 60_000, targetCount = 1, targetId = "mix", added = 2).of(j)
        assertNull("nothing kept at all", RunMoment.before(env, report, j, now))
        PlaylistHistory.record(env, b, "mix", "mix", listOf(song(b, 1)), now - 5 * hour + 2000)
        assertTrue("noted by the run itself", RunMoment.before(env, report, j, now)!!.exact)
        val later = report.copy(id = "later", startedEpoch = now - hour)
        assertTrue("unchanged since", RunMoment.before(env, later, j, now)!!.exact)
        assertFalse("another number of songs", RunMoment.before(env, later.copy(targetCount = 7), j, now)!!.exact)
        assertFalse("days later some versions are gone", RunMoment.before(env, later.copy(startedEpoch = now + 90 * hour), j, now + 100 * hour)!!.exact)
        assertNull(RunMoment.before(env, report.copy(added = 0), j, now))
        assertNull(RunMoment.before(env, report.copy(partial = true), j, now))
    }

    /** 200 playlists, 50,000 songs, five runs each: what it takes, and what it costs a sync. Printed for the note in docs-dev. */
    @Test fun aBigLibraryFitsTheRoom() {
        env.store.updateSettings { it.copy(historyDays = 0) }
        val r = java.util.Random(1)
        fun word() = (1..(4 + r.nextInt(6))).map { 'a' + r.nextInt(26) }.joinToString("")
        fun id(n: Int) = (1..n).map { ("ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789")[r.nextInt(56)] }.joinToString("")
        fun track() = id(22).let { Track(it, "${word()} ${word()}", listOf("${word()} ${word()}"), "${word()} ${word()}", 150_000L + r.nextInt(200_000), isrc = "QZ" + id(10).uppercase(), uri = "svc:track:$it") }
        val j = job(a, b)
        var handing = 0L
        repeat(20) { p ->
            var list = List(250) { track() }
            repeat(5) { n ->
                val add = List(5) { track() }
                val plan = com.xlollx.songport.model.SyncPlan("p$p", 0, 0, add, emptyList(), emptyList(), 0, emptyList(), emptyList(), emptyMap(), false, targetCount = list.size, targetTracks = list)
                val t = System.nanoTime()
                RunCopies.before(env, j, b, plan, "r$p-$n")
                handing += System.nanoTime() - t
                list = list + add
            }
        }
        val t = System.nanoTime()
        PlaylistHistory.settle()
        val bytes = RunCopies.bytes(env)
        println("RUN-COPIES 20 playlists x 250 songs x 5 runs: $bytes bytes, ${bytes / 5000} a song; handed over in ${handing / 100 / 1000} us a run; writer still ${(System.nanoTime() - t) / 1_000_000} ms")
        assertTrue("200 playlists take ${bytes * 10}", bytes * 10 < RunCopies.MAX_BYTES * 6 / 10)
    }
}
