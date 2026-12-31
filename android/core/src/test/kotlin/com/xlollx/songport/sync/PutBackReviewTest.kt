package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What a second pair of eyes found in the way back from a sync ([RunMoment], [RunCopies], [AfterPutBack]): each stays mended. */
class PutBackReviewTest {
    private class Svc(id: String) : MemoryService(id) {
        /** Songs it says it did not list. */
        /** Songs it counts and never lists. */
        var more = 0
        override val requiresAuth get() = more > 0
        /** False: a service that does not say how many songs a playlist has. */
        var counts = true
        /** What happens while a run gets its copy ready. */
        var onLeftOut: (() -> Unit)? = null
        /** While songs are put back. */
        var onAdd: (() -> Unit)? = null
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { onAdd?.invoke(); super.addTracks(ctx, playlistId, tracks) }
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override fun leftOut(playlistId: String): Int { onLeftOut?.invoke(); return 0 }
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { if (counts) it.copy(trackCount = it.trackCount + more) else it.copy(trackCount = -1) }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = Svc("pra")
    private val b = Svc("prb")
    private val c = Svc("prc")
    private val reread = rereadAfterMs
    private val pause = shrinkRereadMs
    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song $n" }
    private fun songs(s: MemoryService, list: String = "mix") = s.lists[list]!!.map { it.title.removePrefix("Song ").toInt() }
    private fun set(s: MemoryService, n: Iterable<Int>, list: String = "mix") { s.lists[list] = n.map { song(s, it) }.toMutableList() }

    @Before fun setUp() {
        Features.build = true
        shrinkRereadMs = 1
        env = ContractEnv()
        engine = SyncEngine(env)
        for (s in listOf(a, b, c)) s.catalogue += (1..200).map { Track("${s.serviceId}$it", "Song $it", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + it.toString().padStart(5, '0')) }
        Providers.testDoubles = listOf(a, b, c)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
        rereadAfterMs = reread
        shrinkRereadMs = pause
    }

    private fun ref(s: MemoryService, list: String = "mix") = PlaylistRef(s.serviceId, list, list)
    private fun job(from: MemoryService, to: MemoryService, id: String = "j", mirror: Boolean = false, list: String = "mix"): SyncJob =
        SyncJob(id = id, name = "sync $id", source = ref(from), target = ref(to, list), mirrorRemovals = mirror, everyMinutes = 60).also { env.store.upsertJob(it) }
    private fun run(id: String = "j"): SyncReport = runBlocking { engine.run(env.store.job(id)!!) }.also { assertNull(it.error) }
    private fun before(r: SyncReport) = RunMoment.before(env, r, env.store.job(r.jobId)!!)
    private fun plan(s: MusicProvider, r: SyncReport) = runBlocking { TimeMachine.plan(env, s, "mix", "mix", TimeMachine.moment(env, s, "mix", "mix", before(r)!!.id!!)!!) }

    // ------------------------------------------------------------------ a copy with holes

    /** Two songs of a hundred not listed: near enough for a sync, not to take songs out by. */
    @Test fun aCopyWithAFewHolesTakesNothingOut() {
        set(a, 1..101); set(b, 1..98)
        b.more = 2
        job(a, b)
        val r = run()
        val m = before(r)!!
        assertFalse(m.exact)
        assertEquals(2, m.unread)
        b.more = 0
        val p = plan(b, r)
        assertEquals(setOf(TimeMachine.How.COPY), p.ways)
        assertTrue(p.holes, "2" in p.holes!!)
        assertTrue("nor by the version the run noted with the same songs", TimeMachine.moments(env, b, "mix", "mix").filter { it.count == 98 }.let { l -> l.isNotEmpty() && l.all { it.holes } })
    }

    /** The service left two out, then gives the same songs and counts no more: from that reading on it is whole, the one before stays as it was. */
    @Test fun aVersionWithHolesStaysOneAndTheNextReadingIsWhole() {
        val l = (1..71).map { song(b, it) }
        val day = System.currentTimeMillis() - 86_400_000L
        for ((i, unread) in listOf(2, 0, 2, 0).withIndex()) PlaylistHistory.record(env, b, "mix", "mix", l, day + i * 1000L, unread = unread)
        assertEquals(listOf(true, false), TimeMachine.moments(env, b, "mix", "mix").asReversed().map { it.holes })
    }

    /** No count, and the reading ended where a page ends: the rest of the playlist would look like songs that came since. */
    @Test fun aReadingThatMayHaveEndedEarlyTakesNothingOut() {
        set(a, listOf(150)); set(b, 1..70)
        b.counts = false
        job(a, b)
        b.shortReads += 50
        val r = run()
        assertEquals(71, songs(b).size)
        assertFalse(before(r)!!.exact)
        assertFalse(TimeMachine.How.EXACT in plan(b, r).ways)
    }

    /** The same service on a good day: as long as what was known before is there to its end, the copy is exact. */
    @Test fun withoutACountAReadingThatReachesTheKnownEndIsExact() {
        set(a, listOf(1)); set(b, 1..71)
        b.counts = false
        job(a, b)
        run()
        set(a, listOf(1, 150)); set(b, 1..73)
        val r = run()
        assertTrue(before(r)!!.exact)
        assertTrue(TimeMachine.How.EXACT in plan(b, r).ways)
    }

    // ------------------------------------------------------------------ the syncs of the playlist

    /** Already started, waiting for the playlist while it is put back: paused, it must not go on after all. */
    @Test fun aRunThatWaitedDoesNotStartOnceItIsPaused() {
        set(a, listOf(1, 2, 3)); set(b, listOf(3, 9))
        val j = job(a, b, mirror = true)
        val keys = listOf(TargetLocks.key(j.target)!!)
        runBlocking {
            assertNull(TargetLocks.lockRun(keys))
            val waiting = async(Dispatchers.Default) { engine.run(env.store.job("j")!!) }
            delay(400)
            AfterPutBack.pause(env, AfterPutBack.syncs(env, "prb", "mix"))
            TargetLocks.unlockRun(keys)
            val r = waiting.await()
            assertNull(r.error)
            assertEquals(0, r.added + r.removed)
        }
        assertEquals(listOf(3, 9), songs(b))
    }

    /** Off, and started by hand: it runs, as ever. */
    @Test fun aSyncThatIsOffStillRunsByHand() {
        set(a, listOf(1, 2)); set(b, listOf(1))
        env.store.upsertJob(job(a, b).copy(enabled = false))
        assertEquals(1, run().added)
    }

    /** One way out of the playlist, without its removals: it would carry the songs put back. */
    @Test fun aSyncThatOnlyAddsElsewhereIsNamedAndPaused() {
        set(b, listOf(1, 2)); set(c, listOf(1))
        job(b, c, id = "k")
        val syncs = AfterPutBack.syncs(env, "prb", "mix")
        assertEquals(listOf("sync k"), syncs.map { it.name })
        assertEquals(setOf("k"), AfterPutBack.pause(env, syncs))
    }

    /** The app is ended while it puts the songs back: opened again, it still knows which syncs it turned off, and why. */
    @Test fun aProcessEndedHalfWayLeavesAWord() {
        set(a, listOf(1, 2, 3)); set(b, listOf(3, 9))
        job(a, b, mirror = true)
        val r = run()
        runBlocking {
            val p = plan(b, r)
            var there: StoreData? = null
            b.onAdd = {
                assertEquals("nothing to ask while it goes on", 0, AfterPutBack.left(env.store.data).size)
                there = com.xlollx.songport.data.FileStore(env.dataDir).data
            }
            TimeMachine.restore(env, b, p, TimeMachine.How.EXACT, pause = true)
            assertFalse(there!!.jobs.single().enabled)
            assertEquals(listOf(setOf("j") to "mix"), there!!.undoPauses.map { it.ids to it.playlist })
        }
        assertEquals(listOf(1), AfterPutBack.left(env.store.data).map { it.second })
        // Turned on by any way, it is not asked about; nor once the person said to leave it off.
        env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(enabled = true) }) }
        assertEquals(0, AfterPutBack.left(env.store.data).size)
        AfterPutBack.pause(env, AfterPutBack.syncs(env, "prb", "mix"), "mix")
        AfterPutBack.answer(env, on = false)
        assertEquals(0, AfterPutBack.left(env.store.data).size)
        assertFalse(env.store.job("j")!!.enabled)
        AfterPutBack.resume(env, setOf("j"))
        AfterPutBack.pause(env, AfterPutBack.syncs(env, "prb", "mix"), "mix")
        AfterPutBack.answer(env, on = true)
        assertTrue(env.store.job("j")!!.enabled)
    }

    // ------------------------------------------------------------------ which playlist

    /** The liked songs have one id on every service: a sync turned to another one must not open that one's. */
    @Test fun theRowOfAnEditedSyncOpensNoOtherServicesPlaylist() {
        val liked = MusicProvider.LIKED_ID
        set(a, listOf(1, 2)); set(b, listOf(2, 5), liked); set(c, listOf(7), liked)
        job(a, b, list = liked)
        val r = run()
        PlaylistHistory.record(env, c, liked, "Liked songs", listOf(song(c, 7)), now = r.startedEpoch - 60_000)
        env.store.upsertJob(env.store.job("j")!!.copy(target = ref(c, liked)))
        assertTrue("its own copy is still found", before(r)!!.exact)
        assertEquals(2, before(r)!!.count)
        RunCopies.clear(env)
        assertTrue(before(r)?.let { it.id == null || it.count == 2 } ?: true)
    }

    /** The file of the runs names the playlists of then. */
    @Test fun theCsvNamesThePlaylistsOfTheRun() {
        set(a, listOf(1, 2)); set(b, listOf(1)); set(c, listOf(1), "other")
        job(a, b)
        run()
        env.store.upsertJob(env.store.job("j")!!.copy(source = ref(c, "other"), target = ref(c, "other")))
        val sb = StringBuilder()
        RunsCsv.write(sb, RunsCsv.rows(env.store.data), env.store.data.jobs) { it }
        assertEquals(listOf("pra", "mix", "prb", "mix"), CsvCodec.parseRows(sb.toString())[1].subList(4, 8))
    }

    /** A run of before the names were kept, of a sync that writes elsewhere now: left empty rather than wrong. */
    @Test fun theCsvLeavesOutWhatItCannotKnow() {
        val j = job(a, b)
        val old = SyncReport("1", "j", j.name, 1_800_000_000_000, 0, targetId = "another")
        val sb = StringBuilder()
        RunsCsv.write(sb, RunsCsv.rows(StoreData(reports = listOf(old))), listOf(j)) { it }
        assertEquals(listOf("", "", "", ""), CsvCodec.parseRows(sb.toString())[1].subList(4, 8))
    }

    // ------------------------------------------------------------------ the copy itself

    /** The run read the playlist again before writing: the copy is that reading, with the song added by hand in between. */
    @Test fun theCopyIsOfTheLastReadingBeforeTheRunWrote() {
        set(a, listOf(1, 2)); set(b, listOf(1))
        val j = job(a, b)
        rereadAfterMs = -1
        val r = runBlocking {
            val plan = engine.plan(j, interactive = true)
            b.lists["mix"]!! += song(b, 9)
            engine.apply(j, plan, System.currentTimeMillis(), "late")
        }
        env.store.addReport(r)
        assertEquals(listOf(1, 9, 2), songs(b))
        assertEquals(2, before(r)!!.count)
        assertEquals(listOf("Song 2"), plan(b, r).extra.map { it.title })
    }

    /** Turned off while a run was handing its copy over: none is left behind. */
    @Test fun zeroCopiesMeansNone() {
        set(a, listOf(1, 2)); set(b, listOf(1))
        job(a, b)
        RunCopies.dir(env)
        var off = false
        b.onLeftOut = { if (!off && Throwable().stackTrace.any { it.className.endsWith("RunCopies") }) { off = true; DestinationCopies.setKeep(env, 0) } }
        run()
        assertTrue(off)
        assertEquals(0, RunCopies.of(env, "prb", "mix").size)
    }

    /** An entry without an id cannot be put back or taken out: it is in neither count and in neither list. */
    @Test fun aSongWithoutAnIdIsNeitherThenNorNow() {
        set(a, listOf(1, 2)); set(b, listOf(1))
        b.lists["mix"]!! += Track("", "Unavailable", listOf("Nobody"))
        job(a, b)
        val r = run()
        val p = plan(b, r)
        assertEquals(1, before(r)!!.count)
        assertEquals(listOf("Song 2"), p.extra.map { it.title })
        assertEquals(1, p.moment.count)
    }
}
