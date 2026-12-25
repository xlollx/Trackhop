package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Review of 2.6.0 (25 December 2026): the doubts that the author of `sync-short-target` named, each as
 * a number measured on made-up services. A test here says what happens TODAY on the trial merge of that
 * branch into int-260; where the review asks for a mend, the comment says what the number should be.
 */
class ReviewShortTargetTest {
    /** A target that holds more than it says (as ShortTargetTest's). */
    private class Shelf : MemoryService("std") {
        val hidden = HashSet<String>()
        var countless = false
        private var old = emptyList<Track>()
        private var oldReads = 0
        var breaksAt: String? = null
        var lateAfterFailure = 0
        var reads = 0
        fun freeze(was: List<Track>, reads: Int = 1_000) { old = was; oldReads = reads }
        private fun now(id: String): List<Track> = if (oldReads > 0) old else lists.getValue(id)
        override val requiresAuth get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = if (countless) -1 else now(it.id).size) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            reads++
            super.tracks(ctx, playlistId)
            return now(playlistId).filter { it.id !in hidden }.also { if (oldReads > 0) oldReads-- }
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            val at = tracks.indexOfFirst { it.id == breaksAt }
            if (at >= 0) {
                if (tracks.size > 1) { freeze(lists.getValue(playlistId).toList(), lateAfterFailure); lists.getValue(playlistId) += tracks.take(at) }
                throw ProviderException("no such song (HTTP 404)")
            }
            super.addTracks(ctx, playlistId, tracks)
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var src: MemoryService
    private lateinit var dst: Shelf
    private val reread = shrinkRereadMs
    private var now = 1_800_000_000_000L

    @Before fun setUp() { shrinkRereadMs = 0; fresh(200) }
    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = reread; Features.build = false }

    private fun song(p: String, n: Int) = Track("$p$n", "Song number $n", listOf("Band"), "Album", 200_000)

    private fun fresh(n: Int, mirror: Boolean = false) {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        src = MemoryService("sts"); dst = Shelf()
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = (1..n).mapTo(ArrayList()) { song("s", it) }
        dst.catalogue += (1..6_000).map { song("d", it) }
        dst.lists["t"] = ArrayList()
        env.store.upsertJob(SyncJob("j", "copy", PlaylistRef("sts", "p", "p"), PlaylistRef("std", "t", "t"), mirrorRemovals = mirror))
    }

    private fun later(minutes: Int) { now += minutes * 60_000L }
    private fun run(): SyncReport = runBlocking { engine.run(env.store.job("j")!!, false) }.also { assertTrue(it.error, it.ok) }
    private fun there() = dst.lists.getValue("t").map { it.id }
    private fun doubles() = there().size - there().toSet().size
    private fun hide(n: Int, from: Int = 60) { dst.hidden += (from until from + n).map { "d$it" } }
    private fun settled(n: Int = 200) { fresh(n); assertEquals(n, run().added); later(24 * 60); assertEquals(0, run().added); later(24 * 60) }

    /**
     * Doubt 1. The 75th of 80 is refused; the listing AND the count read after the failure are those of before the
     * block for two readings running (six seconds, at the real pace). TODAY: the 24 songs that went in go in again.
     * 2.5.0 does the same with one late reading. WANTED: 0, or at most 1.
     */
    @Test fun doubt1_aFailedBlockWithTwoLateReadings() {
        fresh(80)
        dst.breaksAt = "d75"; dst.lateAfterFailure = 2
        run()
        assertEquals("songs twice after one run", 24, doubles())
    }

    /**
     * Doubt 2. A page of 50 is missing from the listing at two daily runs, and the count is right both times
     * (200 counted, 150 listed). TODAY: the second run takes the 50 for gone and adds them; when the page is back
     * the playlist holds them twice. WANTED: 0 while the service goes on counting them.
     */
    @Test fun doubt2_aPageMissingAtTwoDailyRunsWhileTheCountIsRight() {
        settled()
        hide(50)
        assertEquals(0, run().added)
        later(24 * 60)
        val second = run()
        dst.hidden.clear()
        assertEquals("added by the second daily run", 50, second.added)
        assertEquals("songs twice once the page is back", 50, doubles())
        // And it stops there.
        later(24 * 60)
        assertEquals(0, run().added)
        assertEquals(50, doubles())
    }

    /**
     * Doubt 3. The first run of 2.6.0 over a sync that 2.5.0 ran for months: nothing is remembered of the target
     * (2.5.0 kept no history of playlists), and its listing is short by 5 with a right count at that very run.
     * TODAY: 5 twice, as 2.5.0 does at every such run, and 5 more at the next short listing if no whole one came between.
     */
    @Test fun doubt3_theFirstRunAfterTheUpdate() {
        settled()
        env.store.update { it.copy(targetSongs = emptyMap()) }
        PlaylistHistory.settle(); PlaylistHistory.delete(env, "std", "t")
        hide(5)
        assertEquals("added again by the first run that remembers nothing", 5, run().added)
        dst.hidden.clear()
        assertEquals(5, doubles())
        // The run that remembered nothing took "5 counted and not listed" for how this playlist is. The next run lacks 5 other
        // songs: no more than that gap, so they are taken for removed and added at once. WANTED: 0.
        later(60)
        hide(5, from = 100)
        assertEquals("the next short listing, of 5 other songs", 5, run().added)
        dst.hidden.clear()
        assertEquals(10, doubles())
        // One whole listing does not take that gap back: it has to be gone for six hours ([HiddenSongs.less]).
        later(60); assertEquals(0, run().added)
        later(7 * 60); assertEquals(0, run().added)
        later(60); hide(5, from = 120)
        assertEquals("a short listing once whole listings have lasted", 0, run().added)
    }

    /** Doubt 6. What a sync keeps of a target of 5,000 songs, as it is written in the store's file. */
    @Test fun doubt6_whatIsKeptOfALongPlaylist() {
        fresh(5_000)
        assertEquals(5_000, run().added)
        later(24 * 60); run()
        val kept = env.store.data.targetSongs.getValue("j")
        val bytes = Json.encodeToString(TargetSongs.serializer(), kept).length
        println("REVIEW doubt 6: ${kept.ids.size} ids, $bytes bytes in store.json for one sync (ids of 5 characters here; a Spotify id has 22, a YouTube one 11)")
        assertEquals(5_000, kept.ids.size)
        assertTrue("$bytes", bytes in 30_000..60_000)
    }

    // ------------------------------------------------------------ multi sync and pairs

    private class Slow(id: String) : MemoryService(id) {
        val late = HashSet<String>()
        var reads = 0
        /** Songs that it counts and never lists: a gap that is how the playlist is. */
        var dead = 0
        override val requiresAuth get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = it.trackCount + dead) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; return super.tracks(ctx, playlistId).filter { it.id !in late } }
    }

    /**
     * Doubt 4. A multi sync of two playlists, the second an exact copy. Its listing lacks 5 songs for one run, with a
     * right count (23 counted, 18 listed). TODAY: the 5 are added again, and the copy holds them twice.
     */
    @Test fun doubt4_anExactCopyOfAMultiSyncIsNotCovered() {
        Features.build = true; SigCache.clear()
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        val all = (1..2).map { Slow("rv$it") }
        Providers.testDoubles = all
        for (s in all) {
            s.catalogue += (1..40).map { Track("${s.id}-$it", "Song number $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = s.catalogue.take(23).toMutableList()
        }
        fun item(s: Slow, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(all[0], NwayEdit.Mode.TWO_WAY), listOf(item(all[1], NwayEdit.Mode.EXACT))))
        fun sync(minutes: Int = 60): List<SyncReport> {
            now += minutes * 60_000L
            return runBlocking { Nway.run(env, engine, env.store.data.groups.single()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
        }
        sync(); sync(24 * 60)
        val copy = all[1]
        assertEquals(23, copy.lists.getValue("mix").size)
        copy.late += (5..9).map { "${copy.id}-$it" }
        val added = sync().sumOf { it.added }
        copy.late.clear()
        val twice = copy.lists.getValue("mix").let { l -> l.size - l.map { it.id }.toSet().size }
        assertEquals("added again to the exact copy", 5, added)
        assertEquals("songs twice on the exact copy", 5, twice)
    }

    /**
     * Doubt 5. A two-way pair that follows removals; one side counts 2 songs that it never lists, for good. Every
     * run of the pair reads that side a second time: 2 more whole listings of it at each run, for ever.
     */
    @Test fun doubt5_aPairWithAGapThatLastsReadsTwiceAtEveryRun() = runBlocking {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        val a = Slow("rva"); val b = Slow("rvb")
        Providers.testDoubles = listOf(a, b)
        for (s in listOf(a, b)) {
            s.catalogue += (1..40).map { Track("${s.id}-$it", "Song number $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = s.catalogue.take(23).toMutableList()
        }
        env.store.upsertJob(SyncJob(id = "ab", name = "pair", source = PlaylistRef("rva", "mix", "mix"), target = PlaylistRef("rvb", "mix", "mix"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = PlaylistRef("rvb", "mix", "mix"), target = PlaylistRef("rva", "mix", "mix"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
        suspend fun pair() { now += 24 * 3_600_000L; for (id in listOf("ab", "ba")) engine.run(env.store.job(id)!!, false).also { assertTrue(it.error, it.ok) } }
        repeat(2) { pair() }
        val whole = b.reads.let { before -> pair(); b.reads - before }
        b.dead = 2
        val perRun = (1..5).map { b.reads.let { before -> pair(); b.reads - before } }
        println("REVIEW doubt 5: listings of the side with the gap, per run of the pair: $whole without the gap, $perRun with it")
        assertEquals("one reading for each half", 2, whole)
        assertEquals("and one more for each half, at every run", List(5) { 4 }, perRun)
    }
}
