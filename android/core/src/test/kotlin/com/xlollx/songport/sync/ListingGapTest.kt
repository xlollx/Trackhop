package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A listing a few songs short of the service's own count, too few for [answeredShort]: a page's end the
 * service did not send, or songs it counts for good and never lists. A removal waits for the first kind
 * and goes on being made with the second; the gap seen again a while later tells them apart ([ListingGap]).
 */
class ListingGapTest {
    /** [hidden]: entries that it counts and does not list. [unlisted]: playlists that are not the user's, opened by their id. */
    private class Counting(id: String) : MemoryService(id) {
        val hidden = HashSet<String>()
        val unlisted = HashSet<String>()
        override val requiresAuth get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).filter { it.id !in unlisted }
        override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = Playlist(playlistId, playlistId, lists.getValue(playlistId).size, ownedByMe = false)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).filter { it.id !in hidden }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = Counting("lga")
    private val b = Counting("lgb")
    private val x = Counting("lgx")
    private val reread = shrinkRereadMs
    private var now = 1_800_000_000_000L

    private fun ref(s: MemoryService) = PlaylistRef(s.id, "mix", "mix")
    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song number $n" }
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song number ").toInt() }.sorted()
    private fun remove(s: MemoryService, vararg n: Int) { s.lists["mix"]!!.removeAll { t -> n.any { t.title == "Song number $it" } } }
    private fun later(minutes: Int = 24 * 60) { now += minutes * 60_000L }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        shrinkRereadMs = 0
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        Providers.testDoubles = listOf(a, b, x)
        for ((s, p) in listOf(a to "a", b to "b", x to "x")) {
            s.catalogue += (1..1000).map { Track("$p$it", "Song number $it", listOf("Band"), "Album", 200_000) }
        }
        fill(1000)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        shrinkRereadMs = reread
        Features.build = false
    }

    /** The same [n] songs everywhere. */
    private fun fill(n: Int) { for (s in listOf(a, b, x)) s.lists["mix"] = s.catalogue.take(n).toMutableList() }

    private fun mirror(ran: Boolean = false) = SyncJob("j", "mirror", ref(a), ref(b), mirrorRemovals = true, lastRunEpoch = if (ran) now else 0).also { env.store.upsertJob(it) }
    private fun run(): SyncReport = runBlocking { engine.run(env.store.job("j")!!) }.also { assertTrue(it.error, it.ok) }
    private fun waits(r: SyncReport) = r.notes.any { it.startsWith("note_removals_wait_listing") }

    // ------------------------------------------------------------ a mirror

    /** 980 of the 1,000 it counts is within what a count may differ by: twenty songs that nobody removed. */
    @Test fun aListingAFewSongsShortRemovesNothing() {
        mirror()
        run(); later()
        a.shortReads += 980
        val r = run()
        assertEquals(0, r.removed); assertEquals(1000, b.lists["mix"]!!.size)
        assertEquals(20, r.heldBack)
        assertTrue(r.notes.toString(), "note_removals_wait_listing(20,lga,980,1000)" in r.notes)
        // Whole again, nothing is missing any more.
        later()
        assertEquals(0, run().let { it.removed + it.heldBack })
        // The first run of all has nothing to compare with: it waits too.
        env.store.update { it.copy(listingGaps = emptyMap(), jobs = emptyList()) }
        mirror()
        a.shortReads += 980
        assertEquals(20, run().heldBack)
        assertEquals(1000, b.lists["mix"]!!.size)
    }

    /** Its first run failed, or it copies from another playlist now: it has "already run", and yet nobody knows whether this gap was there before. */
    @Test fun aRunThatReadNothingOfItSaysNothingOfItsGap() {
        mirror()
        a.failure = com.xlollx.songport.model.ProviderException("lga: not now")
        runBlocking { assertFalse(engine.run(env.store.job("j")!!).ok) }
        a.failure = null
        later()
        a.shortReads += 980
        assertEquals("after a first run that failed", 20, run().heldBack)
        assertEquals(1000, b.lists["mix"]!!.size)
        // One of before 2.5.0, given another source before it ran again.
        for (edit in listOf<(SyncJob) -> Unit>({ env.store.upsertJob(it) }, { j -> env.store.changeJob("j") { j } })) {
            env.store.deleteJob("j")
            val job = mirror(ran = true)
            a.lists["other"] = a.catalogue.take(1000).toMutableList()
            edit(job.copy(source = PlaylistRef(a.id, "other", "other")))
            later()
            a.shortReads += 980
            assertEquals("after another source was chosen", 20, run().heldBack)
            // And back: the first one was not looked at either.
            edit(env.store.job("j")!!.copy(source = ref(a)))
            later()
            a.shortReads += 980
            assertEquals("after the first source was chosen again", 20, run().heldBack)
            assertEquals(1000, b.lists["mix"]!!.size)
        }
    }

    /** A configuration file brought to another device: it has run there, not here. */
    @Test fun aSyncBroughtFromAnotherDeviceHasNotLookedHereYet() {
        mirror(ran = true)
        val file = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        com.xlollx.songport.data.ConfigBackup.import(env, com.xlollx.songport.data.ConfigBackup.read(file), replacesOther = true)
        assertTrue(env.store.job("j")!!.lastRunEpoch > 0)
        a.shortReads += 980
        assertEquals(20, run().heldBack)
        assertEquals(1000, b.lists["mix"]!!.size)
    }

    /** Three deleted videos that the service counts for good: what the user takes out leaves the copy at once, on every run. */
    @Test fun aPlaylistThatAlwaysCountsAFewMoreGoesOnBeingCleaned() {
        a.hidden += listOf("a10", "a20", "a30"); remove(b, 10, 20, 30)
        mirror()
        run(); later(); run()
        for (n in 1..5) {
            later()
            remove(a, 100 + n)
            val r = run()
            assertEquals("run $n: ${r.notes}", 1, r.removed); assertFalse(waits(r))
            assertFalse(100 + n in songs(b))
        }
    }

    /** One more deleted video: that run's removals wait once, and are made by the next one. */
    @Test fun aVideoThatHasJustGoneIsWaitedForOnce() {
        mirror()
        run(); later()
        a.hidden += "a10"; remove(a, 50)
        val r = run()
        assertEquals(0, r.removed); assertEquals(2, r.heldBack); assertTrue(waits(r))
        // Asked again at once, it proves nothing yet.
        later(minutes = 2)
        assertEquals(0, run().removed)
        later()
        val next = run()
        assertEquals(2, next.removed); assertEquals(0, next.heldBack); assertFalse(waits(next))
        later()
        remove(a, 51)
        assertEquals(1, run().removed)
        // Back in the list, and gone again: a gap already known may come and go.
        assertEquals(997, b.lists["mix"]!!.size)
    }

    /** A video goes on every day: each of them waits a day, and none for ever. */
    @Test fun aGapThatGrowsOnEveryRunStopsNothingForGood() {
        mirror()
        run()
        for (n in 1..6) {
            later()
            a.hidden += "a$n"
            val r = run()
            assertEquals(1, r.heldBack); assertEquals(if (n == 1) 0 else 1, r.removed)
        }
        assertEquals((6..1000).toList(), songs(b))
    }

    /** The user sees them in the preview and says so: they go at once. */
    @Test fun whatWaitsCanBeConfirmed() = runBlocking<Unit> {
        val j = mirror()
        run(); later()
        a.hidden += "a10"
        val seen = engine.plan(j, createTarget = false, interactive = true)
        assertEquals(listOf("b10"), seen.toRemove.map { it.id }); assertTrue(seen.removalsNeedConfirmation)
        assertTrue(seen.notes.toString(), "note_removals_wait_listing(1,lga,999,1000)" in seen.notes)
        assertEquals("a preview is not a run", 0, env.store.listingGap("j")!!.gap)
        env.store.confirmRemovals(j.id, seen.toRemove.map { it.id })
        assertEquals(1, run().removed)
    }

    /** A sync that ran before 2.5.0 knows nothing of gaps: its next run is what it was, and from then on it knows. */
    @Test fun aSyncOfBeforeGoesOnAsItDid() {
        a.hidden += listOf("a10", "a20"); remove(b, 10, 20)
        mirror(ran = true)
        remove(a, 50)
        assertEquals(1, run().removed)
        later()
        a.shortReads += 990
        assertEquals(0, run().removed)
        assertEquals(997, b.lists["mix"]!!.size)
    }

    /** Another playlist as the source: what was known of the first says nothing of it. */
    @Test fun theGapIsThePlaylistsOwn() {
        a.hidden += listOf("a10", "a20"); remove(b, 10, 20)
        mirror()
        run(); later(); run(); later()
        a.lists["other"] = a.catalogue.take(1000).toMutableList()
        env.store.upsertJob(env.store.job("j")!!.copy(source = PlaylistRef(a.id, "other", "other"), lastRunEpoch = 0))
        b.lists["mix"] = b.catalogue.take(1000).toMutableList()
        assertEquals(2, run().heldBack)
    }

    // ------------------------------------------------------------ a playlist opened by its link

    /** Only its own page counts its songs, and that count was thrown away: 38 of the 40 looked like two songs taken out. */
    @Test fun aPlaylistOpenedByItsLinkAndCutShort() {
        fill(40); a.unlisted += "mix"
        mirror()
        run(); later()
        a.shortReads += 38
        val r = run()
        assertEquals(0, r.removed); assertEquals(2, r.heldBack); assertEquals(40, b.lists["mix"]!!.size)
        // Half of it missing, and read once more to no avail: the same, and the run goes on.
        later()
        a.shortReads += listOf(20, 20)
        assertEquals(20, run().heldBack); assertEquals(40, b.lists["mix"]!!.size)
        later()
        remove(a, 7)
        assertEquals(1, run().removed)
    }

    /** Many count songs that nobody can play here: seen again later, it is how that playlist is. */
    @Test fun aPlaylistOpenedByItsLinkThatNeverListsThemAll() {
        fill(40); a.unlisted += "mix"
        a.hidden += (1..10).map { "a$it" }
        // It ran before 2.5.0, which did not look: this is new, so it waits once.
        mirror(ran = true)
        assertEquals(10, run().heldBack)
        later()
        assertEquals(10, run().removed)
        later()
        remove(a, 20)
        assertEquals(1, run().removed)
    }

    // ------------------------------------------------------------ a multi sync

    private fun group() = env.store.data.groups.single()
    private fun multi(): List<SyncReport> = runBlocking { Nway.run(env, engine, group()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
    private fun item(s: MemoryService, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode)

    @Test fun aMultiSyncThatCopiesFromAPlaylistOpenedByItsLink() {
        fill(40); a.unlisted += "mix"
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT), item(x, NwayEdit.Mode.KEEP))))
        multi(); later()
        a.shortReads += 38
        multi()
        assertEquals(40, b.lists["mix"]!!.size); assertEquals(40, x.lists["mix"]!!.size)
        later()
        remove(a, 7)
        multi()
        assertFalse(7 in songs(b)); assertFalse(7 in songs(x))
        // Two of them can't be played here for good: the songs its owner takes out still leave the others.
        later()
        a.hidden += listOf("a10", "a20")
        multi(); later(); multi(); later()
        remove(a, 8)
        multi()
        assertFalse(8 in songs(b)); assertFalse(8 in songs(x))
    }

    /** The same from its first run on: it counts 40 and lists 36, and the exact copy holds all of them. */
    @Test fun aNewOneWhoseSourceIsCutAtTheFirstRun() {
        fill(40)
        for (linked in listOf(false, true)) {
            env = ContractEnv(); engine = SyncEngine(env, clock = { now })
            fill(40); a.unlisted.clear(); if (linked) a.unlisted += "mix"
            NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
            a.shortReads += listOf(36, 36, 36)
            val r = multi()
            a.shortReads.clear()
            assertEquals("linked $linked", 40, b.lists["mix"]!!.size); assertEquals(4, r.sumOf { it.heldBack })
            later()
            multi(); later(); multi()
            assertEquals(40, b.lists["mix"]!!.size)
            remove(a, 5)
            multi()
            assertFalse("linked $linked", 5 in songs(b))
        }
    }

    /**
     * A main playlist with a video that is counted and never listed: it never has a state in common with
     * the list (as before), and an exact copy is still kept to the list once all it does list is there.
     */
    @Test fun aMainPlaylistThatAlwaysCountsOneMore() {
        fill(40)
        a.hidden += "a10"; remove(b, 10); remove(x, 10)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.TWO_WAY), item(x, NwayEdit.Mode.EXACT))))
        x.lists["mix"]!! += song(x, 99)
        multi()
        assertTrue("nobody knows yet", 99 in songs(x))
        later(); multi(); later(); multi()
        assertFalse(99 in songs(x))
        assertEquals((1..40).toList() - 10, songs(x))
    }
}
