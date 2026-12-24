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
import org.junit.Assert.assertNull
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
        /** Playlists of somebody else's among the user's own. */
        val followed = HashSet<String>()
        /** Its count is this many ahead of its playlists. */
        var countOff = 0
        /** It lists its playlists without saying how many songs they have. */
        var countless = false
        /** Rows that it gave and that could not be read. */
        var unread = 0
        override fun leftOut(playlistId: String) = unread
        /** It says which entries it hides. */
        var tellsHidden = false
        override fun stillCounted(playlistId: String) = if (tellsHidden) lists.getValue(playlistId).map { it.id }.filter { it in hidden } else emptyList()
        override val requiresAuth get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).filter { it.id !in unlisted }.map { it.copy(ownedByMe = it.id !in followed, trackCount = if (countless) -1 else it.trackCount + countOff) }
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

    // ------------------------------------------------------------ the songs, not how many

    /** Entries [from] to [to] of the source's list are not sent, as a page that is lost; the others are, and all are counted. */
    private fun lost(from: Int, to: Int) { a.hidden.clear(); a.hidden += (from..to).map { "a$it" } }

    /** Pages have one size: another one lost an hour later, or the day after, is the same number of songs and not the same songs. */
    @Test fun twoDifferentPagesLostInTwoRuns() {
        for (minutes in listOf(60, 24 * 60)) for (linked in listOf(false, true)) {
            env = ContractEnv(); engine = SyncEngine(env, clock = { now })
            a.unlisted.clear(); a.hidden.clear()
            // Of the user's own a gap of 2% goes unsaid, of one opened by its link any does.
            fill(if (linked) 400 else 1000); if (linked) a.unlisted += "mix"
            val page = if (linked) 50 else 20
            val all = songs(b)
            mirror()
            run()
            for (n in listOf(3, 5, 7, 5)) {
                later(minutes)
                lost(page * (n - 1) + 1, page * n)
                val r = run()
                assertEquals("linked $linked, every $minutes minutes, page $n", all, songs(b))
                assertEquals(page, r.heldBack); assertTrue(waits(r))
            }
            later(minutes)
            a.hidden.clear()
            assertEquals(0, run().let { it.removed + it.heldBack })
            // A lost page that came back is forgotten: the next one is new again.
            later(minutes)
            lost(1, page)
            assertEquals(page, run().heldBack)
        }
    }

    /** The same page lost twice is taken for songs that went; it comes back with another one lost in its place: those are not. */
    @Test fun anotherPageLostInThePlaceOfOneTakenForRemoved() {
        mirror()
        run(); later()
        lost(41, 60)
        assertEquals(20, run().heldBack)
        later()
        assertEquals(20, run().removed)
        later()
        lost(101, 120)
        val r = run()
        assertEquals("${r.notes}", 0, r.removed); assertEquals(20, r.heldBack); assertEquals(20, r.added)
        assertEquals((1..1000).toList(), songs(b))
        // Nor is it later on, when the first one is back already.
        later()
        a.hidden.clear()
        run(); later()
        lost(201, 220)
        assertEquals(20, run().heldBack)
        assertEquals((1..1000).toList(), songs(b))
    }

    /** A service has bad hours, not bad minutes: what is missing twice within them has been seen missing once. */
    @Test fun aBadAfternoonOfTheService() {
        mirror()
        run(); later()
        lost(41, 60)
        repeat(4) { assertEquals(20, run().heldBack); later(minutes = 80) }
        a.hidden.clear()
        assertEquals(0, run().let { it.removed + it.heldBack })
        assertEquals(1000, b.lists["mix"]!!.size)
        // Still missing six hours after it was first seen to be: gone.
        remove(a, 7); a.hidden += "a8"
        assertEquals(2, run().heldBack)
        later(minutes = 5 * 60)
        assertEquals(2, run().heldBack)
        later(minutes = 61)
        assertEquals(2, run().removed)
    }

    // ------------------------------------------------------------ a gap over 2% that grows

    /** A chart opened by its link, that counts more songs nobody can play every day: what leaves it leaves the copy by the third run. */
    @Test fun aLinkedPlaylistWhoseGapGrowsOnEveryRun() {
        fill(100); a.unlisted += "mix"
        a.hidden += (91..100).map { "a$it" }; remove(b, *(91..100).toList().toIntArray())
        mirror()
        run()
        for (day in 1..6) {
            later()
            a.hidden += (0..1).map { "a${90 - 2 * day - it}" }
            remove(a, day)
            val r = run()
            // Three songs a day are missing: two not listed any more, one taken out.
            assertEquals("day $day: ${r.notes}", if (day < 3) 0 else 3, r.removed)
            if (day >= 3) assertFalse(day - 2 in songs(b))
            assertTrue(day in songs(b))
        }
    }

    /** The same in a multi sync that copies from it: its removals reach the targets, and a page that is lost once does not. */
    @Test fun aMultiSyncFromALinkedPlaylistWhoseGapGrows() {
        fill(100); a.unlisted += "mix"
        a.hidden += (91..100).map { "a$it" }; for (s in listOf(b, x)) remove(s, *(91..100).toList().toIntArray())
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT), item(x, NwayEdit.Mode.KEEP))))
        x.lists["mix"]!! += song(x, 500)
        multi()
        for (day in 1..8) {
            later()
            a.hidden += "a${80 - day}"
            remove(a, day)
            val r = multi()
            for (gone in 1..day - 2) for (s in listOf(b, x)) assertFalse("day $day, song $gone on ${s.id}", gone in songs(s))
            assertTrue(r.any { waits(it) })
            assertTrue(day in songs(b) && 500 in songs(x))
        }
        // A third of it is not sent, once: nothing of that goes.
        later()
        val before = songs(b)
        val hidden = a.hidden.toSet()
        a.hidden += (20..50).map { "a$it" }
        multi()
        assertEquals((20..50).toList(), songs(b).filter { it in 20..50 })
        a.hidden.clear(); a.hidden += hidden
        later()
        multi()
        assertTrue(songs(b).containsAll(before.filter { it in 20..50 })); assertTrue(500 in songs(x))
    }

    /** The first runs of it lose a page each: what an exact copy has of the first one lost is no song of its own. */
    @Test fun aMultiSyncFromALinkedPlaylistCutDifferentlyAtItsFirstRuns() {
        fill(100); a.unlisted += "mix"
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
        for (n in 1..4) {
            lost(20 * n, 20 * n + 10 + n)
            multi(); later()
            assertEquals("run $n", (1..100).toList(), songs(b))
        }
        a.hidden.clear()
        remove(a, 5)
        multi()
        assertEquals((1..100).toList() - 5, songs(b))
    }

    // ------------------------------------------------------------ a multi sync

    private fun group() = env.store.data.groups.single()
    private fun multi(): List<SyncReport> = runBlocking { Nway.run(env, engine, group()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
    private fun item(s: MemoryService, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = true)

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

    // ------------------------------------------------------------ a main playlist of the user's own, or one they follow

    /** A day goes by and everything is synced, [times] times over. */
    private fun days(times: Int = 1) = List(times) { later(); multi() }.flatten()

    /** YouTube counts the videos that were deleted, Spotify the files of the computer: what the user takes out must leave the copies all the same. */
    @Test fun copyFromOneOfTheUsersOwnThatAlwaysCountsAFewMore() {
        for (followed in listOf(false, true)) for (n in listOf(40, 400)) {
            env = ContractEnv(); engine = SyncEngine(env, clock = { now })
            fill(n); a.hidden.clear(); a.followed.clear(); if (followed) a.followed += "mix"
            a.hidden += listOf("a10", "a20", "a30"); for (s in listOf(b, x)) remove(s, 10, 20, 30)
            NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT), item(x, NwayEdit.Mode.KEEP))))
            multi(); days(2)
            remove(a, 5)
            days(2)
            for (s in listOf(b, x)) assertEquals("followed $followed, $n songs, ${s.id}", (1..n).toList() - setOf(5, 10, 20, 30), songs(s))
            assertEquals("nothing comes back", n - 1, a.lists["mix"]!!.size)
        }
    }

    /** Two equal playlists, one of which counts more than it lists: removals leave it, and reach it. */
    @Test fun twoEqualPlaylistsOfWhichOneAlwaysCountsAFewMore() {
        fill(40)
        a.hidden += listOf("a10", "a20"); for (s in listOf(b, x)) remove(s, 10, 20)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.TWO_WAY), item(x, NwayEdit.Mode.KEEP))))
        multi(); days(2)
        remove(a, 5)
        days(2)
        for (s in listOf(b, x)) assertEquals("from it to ${s.id}", (1..40).toList() - setOf(5, 10, 20), songs(s))
        remove(b, 6)
        days(2)
        for (s in listOf(a, x)) assertFalse("to it, ${s.id}", 6 in songs(s))
        assertEquals("what it counts and never lists is left alone", setOf("a10", "a20"), a.lists["mix"]!!.map { it.id }.filter { it in a.hidden }.toSet())
    }

    /** A video of the playlist is deleted on the service: it still counts it, and nobody took the song out. The other services keep it, for good. */
    @Test fun aSongTheServiceHidesIsNotTakenOutOfTheOthers() {
        for (mode in listOf(NwayEdit.Mode.TWO_WAY, NwayEdit.Mode.EXACT, NwayEdit.Mode.KEEP)) for (before in listOf(0, 3)) {
            env = ContractEnv(); engine = SyncEngine(env, clock = { now })
            fill(40); a.hidden.clear()
            for (n in 1..before) { a.hidden += "a$n"; remove(b, n) }
            NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, mode))))
            multi(); days(2)
            a.hidden += "a11"
            days(4)
            assertTrue("$mode, $before before", 11 in songs(b))
            assertEquals("not added a second time", 40, a.lists["mix"]!!.size)
            // What the user takes out after that still goes.
            remove(a, 12)
            days(2)
            assertFalse("$mode, $before before", 12 in songs(b))
            assertTrue("$mode, $before before", 11 in songs(b))
        }
    }

    private fun copyFromA(vararg to: Pair<Counting, NwayEdit.Mode>) = NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), to.map { (s, m) -> item(s, m) }))
    private fun saidGone(r: List<SyncReport>) = r.flatMap { it.notes }.count { it.startsWith("note_multi_hidden_gone") }
    private fun upA() = env.store.job(Nway.members(env, group()).first { it.playlist.provider == a.id }.up!!.id)!!
    private fun said(r: List<SyncReport>) = r.flatMap { it.notes }.count { it.startsWith("note_multi_hidden(") }

    /** A fresh start, with [before] songs that A counts and never lists, settled. */
    private fun settled(before: Int, vararg to: Pair<Counting, NwayEdit.Mode>) {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        fill(40); for (s in listOf(a, b, x)) { s.hidden.clear(); s.countOff = 0; s.countless = false; s.unread = 0; s.tellsHidden = false }
        for (n in 1..before) { a.hidden += "a$n"; for (s in listOf(b, x)) remove(s, n) }
        copyFromA(*to)
        multi(); days(2)
    }

    /** The user takes a song out and the count says so ten hours later. Until then nobody knows; then it goes. Said once, and no failure. */
    @Test fun aCountThatComesAfterItsListing() {
        for (before in listOf(0, 3)) {
            settled(before, b to NwayEdit.Mode.TWO_WAY)
            later()
            remove(a, 12); a.countOff = 1
            val first = multi()
            assertEquals("${first.flatMap { it.notes }}", 1, said(first)); assertEquals(0, first.sumOf { it.removed + it.heldBack })
            repeat(5) { later(minutes = 100); val r = multi(); assertEquals(0, said(r)); assertTrue(12 in songs(b)) }
            a.countOff = 0
            later(minutes = 100)
            multi()
            assertTrue("the count of another song may have come first", 12 in songs(b))
            later(minutes = 6 * 60)
            multi()
            assertFalse("$before before", 12 in songs(b)); assertFalse(12 in songs(a))
        }
    }

    /** The count falls first and the song is still listed: nothing goes for a count alone, not even one hidden long ago. It goes once it has not been listed for a while. */
    @Test fun aCountThatComesBeforeItsListing() {
        for (before in listOf(0, 1, 3)) for (hides in listOf(false, true)) {
            settled(before, b to NwayEdit.Mode.TWO_WAY)
            if (hides) { a.hidden += "a11"; days(4) }
            later()
            a.countOff = -1
            assertEquals(0, multi().sumOf { it.removed + it.heldBack })
            assertEquals(40 - before, b.lists["mix"]!!.size)
            later(minutes = 60)
            remove(a, 12); a.countOff = 0
            multi(); later(minutes = 6 * 60); multi()
            days(2)
            assertEquals("$before before, one more $hides", (before + 1..40).toList() - 12, songs(b))
        }
    }

    /** An entry that nobody can see leaves the count for good, and a day later a video is deleted: the gap is as it was, and the song is hidden all the same. */
    @Test fun aGapThatWentDownByItself() {
        for (days in 1..3) {
            settled(3, b to NwayEdit.Mode.TWO_WAY)
            a.lists["mix"]!!.removeAll { it.id == "a1" }
            days(days)
            a.hidden += "a11"
            days(5)
            assertEquals("after $days days", (4..40).toList(), songs(b))
        }
    }

    /** The service says which entries it hides: those stay, and a song taken out in the same hours goes as ever. Nothing to ask, nothing to say. */
    @Test fun aServiceThatNamesWhatItHides() {
        for (before in listOf(0, 3)) {
            settled(before, b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.TWO_WAY)
            a.tellsHidden = true
            days(2)
            a.hidden += "a11"; remove(a, 12)
            val r = days(3)
            assertEquals(0, said(r))
            for (s in listOf(b, x)) assertEquals("$before before, ${s.id}", (before + 1..40).toList() - 12, songs(s))
            val up = Nway.members(env, group()).first { it.playlist.provider == a.id }.up!!
            assertEquals("the preview does not offer it", 0, runBlocking { engine.plan(up, createTarget = false, interactive = true) }.toRemove.size)
            // Its owner makes the video public again.
            a.hidden -= "a11"
            days(2)
            assertEquals(39, a.lists["mix"]!!.size); assertTrue(11 in songs(b))
            // The user takes the dead entry out of the playlist, to tidy it: the song still plays elsewhere, and stays there. Said once, and the preview lets it go.
            a.hidden += "a11"
            days(2)
            remove(a, 11)
            val left = days()
            assertTrue("${left.flatMap { it.notes }}", left.any { "note_multi_hidden_gone(1,lga)" in it.notes })
            assertEquals(1, saidGone(left)); assertEquals("no removal is on hold", 0, left.sumOf { it.heldBack })
            assertEquals(0, days(3).let { r -> saidGone(r) + said(r) + r.sumOf { it.heldBack + it.removed } })
            for (s in listOf(b, x)) assertEquals("$before before, ${s.id}", (before + 1..40).toList() - 12, songs(s))
            assertFalse("not put back either", 11 in songs(a))
            val seen = runBlocking { engine.plan(upA(), createTarget = false, interactive = true) }
            assertEquals(1, seen.toRemove.size); assertTrue(seen.removalsNeedConfirmation); assertTrue("${seen.notes}", "note_multi_hidden_gone(1,lga)" in seen.notes)
            env.store.confirmRemovals(upA().id, seen.toRemove.map { it.id })
            multi()
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList() - setOf(11, 12), songs(s))
        }
    }

    /** The dead entry leaves the playlist, by the user's hand or the service's, on a day with a new song or without one: the song stays elsewhere for good, until it is back in the playlist and is taken out of there. */
    @Test fun aDeadEntryTakenOutOfThePlaylist() {
        for (names in listOf(true, false)) for (before in listOf(0, 3)) for (fresh in listOf(true, false)) for (back in listOf("a11", "a11live")) {
            val case = "names $names, $before before, new song $fresh, back as $back"
            settled(before, b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.TWO_WAY)
            a.tellsHidden = names
            days()
            a.hidden += "a11"
            days(4)
            remove(a, 11); if (fresh) a.lists["mix"]!! += song(a, 101)
            days(4)
            // Rows that cannot be read, in one run: what is known of the others is not lost with them.
            a.unread = 1; days(); a.unread = 0
            days(2)
            remove(a, 20)
            days(2)
            val all = (before + 1..40).toList() - 20 + if (fresh) listOf(101) else emptyList()
            for (s in listOf(b, x)) assertEquals("$case, ${s.id}", all, songs(s))
            a.hidden -= "a11"; a.lists["mix"]!! += song(a, 11).copy(id = back)
            days(2)
            for (s in listOf(b, x)) assertEquals("$case, ${s.id}", all, songs(s))
            remove(a, 11)
            days(2)
            for (s in listOf(b, x)) assertEquals("$case, ${s.id}", all - 11, songs(s))
        }
    }

    /** The count does not come in a run where a page is lost too: nothing says that those songs are gone, so they wait for the count, or for a second run hours later. */
    @Test fun aRunWithoutACount() {
        val page = (21..28).map { "a$it" }.toSet()
        for (before in listOf(0, 3)) {
            settled(before, b to NwayEdit.Mode.TWO_WAY, x to NwayEdit.Mode.KEEP)
            val all = (before + 1..40).toList()
            fun runWithout() { later(); a.countless = true; a.hidden += page; remove(a, 12); multi().let { r -> assertTrue("${r.flatMap { it.notes }}", r.any { "note_multi_uncounted(9,lga)" in it.notes }); assertEquals(9, r.sumOf { it.heldBack }) } }
            runWithout()
            for (s in listOf(b, x)) assertEquals("$before before, ${s.id}", all, songs(s))
            // The count never comes, the page does: what is still missing hours later was taken out.
            a.hidden -= page
            later(minutes = 60); multi()
            assertEquals(all, songs(b))
            later(minutes = 5 * 60); multi()
            for (s in listOf(b, x)) assertEquals("$before before, ${s.id}", all - 12, songs(s))
            // The count comes, the page does not: its songs are counted, and stay.
            settled(before, b to NwayEdit.Mode.TWO_WAY, x to NwayEdit.Mode.KEEP)
            runWithout()
            a.countless = false
            days(3)
            assertTrue(songs(b).containsAll((21..28).toList()))
            // The count and the page come: at once.
            settled(before, b to NwayEdit.Mode.TWO_WAY, x to NwayEdit.Mode.KEEP)
            runWithout()
            a.countless = false; a.hidden -= page
            days()
            for (s in listOf(b, x)) assertEquals("$before before, ${s.id}", all - 12, songs(s))
        }
        // A service that never says how many, and a state of before: as ever.
        for (never in listOf(true, false)) {
            settled(0, b to NwayEdit.Mode.TWO_WAY)
            if (never) { env = ContractEnv(); engine = SyncEngine(env, clock = { now }); a.countless = true; copyFromA(b to NwayEdit.Mode.TWO_WAY); multi(); days(2) }
            else env.store.update { d -> d.copy(pairStates = d.pairStates.mapValues { (_, p) -> p.copy(hidden = kotlinx.serialization.json.Json.decodeFromString("""{"gap":0,"songs":{},"less":0,"lessAt":0}""")) }) }
            a.countless = true
            remove(a, 12)
            days()
            assertEquals("never $never", (1..40).toList() - 12, songs(b))
        }
    }

    /** The first run of all loses a page and the next one another: the gap is the same, and each song has been missing once. */
    @Test fun aFirstRunThatLosesAPageAndTheNextAnother() {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        fill(40); a.hidden += (21..28).map { "a$it" }
        copyFromA(b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.KEEP)
        multi()
        a.hidden.clear(); a.hidden += (1..8).map { "a$it" }
        days()
        for (s in listOf(b, x)) assertEquals((1..40).toList(), songs(s))
        a.hidden.clear()
        days(2)
        remove(a, 5)
        days(2)
        for (s in listOf(b, x)) assertEquals((1..40).toList() - 5, songs(s))
    }

    /** It counts 40 songs and lists 30, always: that the other ten go from an exact copy that holds them is for the user to say, once for each copy. */
    @Test fun anExactCopyOfAPlaylistThatListsFarLessThanItCounts() {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        fill(40); a.hidden += (1..10).map { "a$it" }
        copyFromA(b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.EXACT)
        multi()
        val r = days(3)
        for (s in listOf(b, x)) assertEquals((1..40).toList(), songs(s))
        assertTrue("${r.flatMap { it.notes }}", r.last { it.heldBack > 0 }.notes.any { it.startsWith("note_multi_exact_unconfirmed(10,") })
        // What the user takes out of the main one goes, as ever.
        remove(a, 12)
        days()
        for (s in listOf(b, x)) assertEquals((1..40).toList() - 12, songs(s))
        val copy = Nway.members(env, group()).first { it.playlist.provider == b.id }.down
        val seen = runBlocking { engine.plan(copy, createTarget = false, interactive = true) }
        assertEquals(10, seen.toRemove.size); assertTrue(seen.removalsNeedConfirmation)
        env.store.confirmRemovals(copy.id, seen.toRemove.map { it.id })
        multi()
        assertEquals((11..40).toList() - 12, songs(b)); assertEquals((1..40).toList() - 12, songs(x))
        // From now on that copy is one like any other.
        b.lists["mix"]!! += song(b, 500); x.lists["mix"]!! += song(x, 500)
        days()
        assertFalse(500 in songs(b)); assertTrue(500 in songs(x))
    }

    /** It names them and does not count them: the end of the list that did not arrive is not one of them. */
    @Test fun aServiceThatNamesWhatItDoesNotCount() {
        settled(0, b to NwayEdit.Mode.EXACT)
        a.tellsHidden = true
        a.lists["mix"]!! += (101..110).map { song(a, it) }; a.hidden += (101..110).map { "a$it" }; a.countOff = -10
        days(2)
        a.lists["mix"]!!.removeAll { it.id in (33..40).map { n -> "a$n" } }; a.countOff = -2
        days(4)
        assertEquals((1..40).toList(), songs(b))
    }

    /** One video deleted and one song taken out between two runs: which is which cannot be told, so both stay. Said once, and the preview lets them go. */
    @Test fun aRemovalAndAHiddenSongThatCannotBeToldApart() = runBlocking<Unit> {
        for (before in listOf(0, 3)) {
            settled(before, b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.KEEP)
            later()
            a.hidden += "a11"; remove(a, 12)
            val first = multi()
            val up = Nway.members(env, group()).first { it.playlist.provider == a.id }.up!!
            assertTrue("${first.flatMap { it.notes }}", "note_multi_hidden(2,lga,${38 - before},39)" in first.single { it.jobId == up.id }.notes)
            assertEquals(1, said(first)); assertEquals("the user has something to say", 2, first.sumOf { it.heldBack })
            repeat(6) { val r = days(); assertEquals(0, said(r)); assertEquals(0, r.sumOf { it.heldBack + it.removed }) }
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList(), songs(s))
            // What is taken out later still goes, by itself.
            remove(a, 20)
            days(2)
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList() - 20, songs(s))
            val seen = engine.plan(env.store.job(up.id)!!, createTarget = false, interactive = true)
            assertEquals(2, seen.toRemove.size); assertTrue(seen.removalsNeedConfirmation); assertTrue(seen.notes.any { it.startsWith("note_multi_hidden(2,") })
            env.store.confirmRemovals(up.id, seen.toRemove.map { it.id })
            multi()
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList() - setOf(11, 12, 20), songs(s))
        }
    }

    /** What the multi sync's page and card lead to the preview for: songs in doubt, for as long as they are, whatever the last run said or did not read; none that is settled, or that a yes let go. */
    @Test fun songsInDoubtAreKeptInSightUntilTheyAreSettled() = runBlocking<Unit> {
        fun member(s: Counting) = Nway.members(env, group()).first { it.playlist.provider == s.id }
        fun inDoubt(s: Counting = a) = Nway.inDoubt(env.store.data, member(s), now)
        fun why() = Nway.waitsWhy(env.store.data, member(a), now)
        for (before in listOf(0, 3)) for (mixed in listOf(true, false)) {
            settled(before, b to NwayEdit.Mode.TWO_WAY, x to NwayEdit.Mode.KEEP)
            assertEquals("settled ones never", 0, inDoubt()); assertEquals(emptyList<String>(), why())
            a.hidden += "a11"; if (mixed) remove(a, 12)
            val n = if (mixed) 2 else 1
            later(); assertEquals(1, said(multi()))
            assertEquals(n, inDoubt()); assertEquals(0, inDoubt(b)); assertEquals(0, inDoubt(x))
            val reason = "note_multi_hidden($n,lga,${39 - before - (n - 1)},${41 - n})"
            assertEquals(listOf(reason), why())
            // The next runs say nothing new and hold nothing on their count: the way stays, with its reason.
            repeat(3) {
                later(minutes = 60); val r = multi()
                assertEquals(0, said(r)); assertEquals(0, r.sumOf { it.heldBack })
                assertEquals("run $it", n, inDoubt()); assertEquals(listOf(reason), why())
            }
            // Many other syncs ran since, and only the last reports are kept.
            env.store.update { d -> d.copy(reports = d.reports.filter { r -> d.jobs.any { it.lastReportId == r.id } }) }
            assertEquals(listOf(reason), why())
            // A run that read nothing takes nothing back.
            env.store.addReport(SyncReport("off", upA().id, "up", now, 1, error = "No internet", netError = "OFFLINE"))
            assertEquals(n, inDoubt()); assertEquals(listOf(reason), why())
            if (mixed) {
                // A yes in the preview lets them go, and nothing is left to say.
                val seen = engine.plan(upA(), createTarget = false, interactive = true)
                env.store.confirmRemovals(upA().id, seen.toRemove.map { it.id })
                assertTrue(engine.run(upA()).ok)
                assertEquals("at once", 0, inDoubt()); assertEquals(emptyList<String>(), why())
                multi()
                assertFalse(11 in songs(b)); assertEquals(0, inDoubt()); assertEquals(emptyList<String>(), why())
            } else {
                // Lasting: it is how the playlist is from now on.
                days(2)
                assertEquals(HiddenSongs.Why.SETTLED, env.store.pairState(upA())!!.hidden.songs.getValue("a11").why)
                assertEquals(0, inDoubt()); assertEquals(emptyList<String>(), why())
                // Nor once its entry leaves the playlist.
                if (before == 0) {
                    remove(a, 11); days(3)
                    assertEquals(HiddenSongs.Why.GONE, env.store.pairState(upA())!!.hidden.songs.getValue("a11").why)
                    assertEquals(0, inDoubt()); assertEquals(emptyList<String>(), why())
                }
            }
        }
        // Missing in a run without a count: until the time after which the next run takes them for removed.
        settled(0, b to NwayEdit.Mode.TWO_WAY)
        later(); a.countless = true; remove(a, 12); multi()
        assertEquals(1, inDoubt()); assertEquals(listOf("note_multi_uncounted(1,lga)"), why())
        now += ListingGap.SETTLES_MS
        assertEquals(0, inDoubt())
    }

    /** An exact copy nobody has said yes to, on a playlist that counts more than it lists and lists no song of its own: no run confirms it, and the preview has nothing to list. Its count tells why, and the yes ends it. */
    @Test fun anExactCopyThatCountsMoreThanItListsWaitsForAYes() = runBlocking<Unit> {
        fun down() = Nway.members(env, group()).first { it.playlist.provider == b.id }.down
        suspend fun preview() = engine.plan(down(), createTarget = false, interactive = true)
        fill(20); b.lists["mix"]!! += b.catalogue[30]; b.hidden += "b31"
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT).copy(asked = false))))
        multi(); days(6).let { assertEquals(0, it.sumOf { r -> r.heldBack }) }
        assertTrue("no run confirms it", down().unconfirmedExact)
        val seen = preview()
        assertTrue(seen.toRemove.isEmpty()); assertFalse(seen.removalsNeedConfirmation)
        assertEquals(21, Nway.countsMore(env, down(), seen.targetCount)); assertEquals(20, seen.targetCount)
        env.store.update { Nway.agreed(it, down().id) }
        days(2); assertFalse(down().unconfirmedExact)
        // Every song listed: the next run does it by itself.
        b.hidden.clear(); remove(b, 31)
        env.store.upsertJob(down().copy(unconfirmedExact = true))
        assertNull(Nway.countsMore(env, down(), preview().targetCount))
        days(); assertFalse(down().unconfirmedExact)
    }

    /** Only a mark that a run has said: the one the way there made is the next run's to say. */
    @Test fun aMarkThatNoRunHasSaidIsNotInSight() {
        fun of(why: HiddenSongs.Why, told: Boolean = true) = HiddenSongs(songs = mapOf("s" to HiddenSongs.Mark(now, why, told))).waiting(now).size
        assertEquals(mapOf("NAMED" to 0, "OPEN" to 1, "SETTLED" to 0, "GONE" to 0, "UNCOUNTED" to 1), HiddenSongs.Why.entries.associate { it.name to of(it) })
        for (w in HiddenSongs.Why.entries) assertEquals("$w", 0, of(w, told = false))
    }

    /** One hidden song is back while another one is hidden: the count and the gap are as they were, and nobody took the second one out. */
    @Test fun aHiddenSongThatComesBackWhileAnotherOneHides() {
        for (before in listOf(0, 3)) for (settle in listOf(1, 4)) {
            settled(before, b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.TWO_WAY)
            a.hidden += "a11"
            days(settle)
            a.hidden -= "a11"; a.hidden += "a13"
            days(5)
            for (s in listOf(b, x)) assertEquals("$before before, after $settle days", (before + 1..40).toList(), songs(s))
            // It is back too, and a song is really taken out: with the gap gone by one, that one waits its six hours and goes.
            a.hidden -= "a13"; remove(a, 14)
            later()
            val r = multi()
            if (before > 0) { assertEquals(1, r.sumOf { it.heldBack }); assertTrue(r.any { waits(it) }); assertTrue(14 in songs(b)) }
            later(minutes = 6 * 60)
            multi()
            for (s in listOf(b, x)) assertEquals("$before before, after $settle days", (before + 1..40).toList() - 14, songs(s))
        }
    }

    /** An entry that nobody can see leaves the count, and the day after a hidden song is back while another one is hidden: nobody took that one out. */
    @Test fun aHiddenSongThatComesBackTheDayAfterAnEntryLeft() {
        settled(3, b to NwayEdit.Mode.TWO_WAY)
        a.hidden += "a11"
        days(4)
        a.lists["mix"]!!.removeAll { it.id == "a1" }
        days()
        a.hidden -= "a11"; a.hidden += "a13"
        days(4)
        assertEquals((4..40).toList(), songs(b))
    }

    /** A page that does not arrive, today and tomorrow: of the user's own playlist its songs are counted all the same, and stay. Of one opened by its link, whose count is no word to go by, they are taken for removed: a stated limit. */
    @Test fun theSamePageLostInRunsADayApart() {
        for (before in listOf(0, 3)) {
            settled(before, b to NwayEdit.Mode.EXACT, x to NwayEdit.Mode.KEEP)
            val always = a.hidden.toSet()
            a.hidden += (21..32).map { "a$it" }
            days(4)
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList(), songs(s))
            a.hidden.clear(); a.hidden += always
            days()
            remove(a, 25)
            days(2)
            for (s in listOf(b, x)) assertEquals((before + 1..40).toList() - 25, songs(s))
        }
        a.hidden.clear(); a.unlisted += "mix"
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        fill(40)
        copyFromA(b to NwayEdit.Mode.EXACT)
        multi(); days(2)
        a.hidden += (21..28).map { "a$it" }
        days()
        assertEquals((1..40).toList(), songs(b))
        days(2)
        assertEquals((1..20) + (29..40), songs(b))
    }

    /** A song is taken out on one service while the page it is on does not arrive from the other: it leaves that one when the page is back, and does not return. */
    @Test fun aSongRemovedElsewhereWhileItsPageIsLost() {
        for (days in listOf(1, 3)) for (mode in listOf(NwayEdit.Mode.TWO_WAY, NwayEdit.Mode.KEEP)) {
            settled(3, b to NwayEdit.Mode.TWO_WAY, x to mode)
            val s = if (mode == NwayEdit.Mode.KEEP) x else a
            val p = if (s === x) "x" else "a"
            s.hidden += (21..32).map { "$p$it" }
            remove(b, 25)
            days(days)
            s.hidden -= (21..32).map { "$p$it" }.toSet()
            days(2)
            for (t in listOf(b, x)) assertEquals("$mode, $days days, ${t.id}", (4..40).toList() - 25, songs(t))
            assertFalse(25 in songs(a))
        }
    }

    /** Before 2.5.0 no removal of such a playlist passed: what was taken out then is not known from what the service hides, and stays. From now on they go. */
    @Test fun aMultiSyncOfBeforeWithAGap() {
        settled(0, b to NwayEdit.Mode.TWO_WAY)
        env.store.update { d -> d.copy(listingGaps = emptyMap()) }
        a.hidden += listOf("a1", "a2"); remove(a, 3)
        days(4)
        assertEquals((1..40).toList(), songs(b))
        remove(a, 4)
        days(2)
        assertEquals((1..40).toList() - 4, songs(b))
    }

    /** Weeks of songs taken out, added, hidden and shown again, of dead entries tidied away, of pages and counts that do not arrive, drawn by lot: a song that is still in the playlist, or that was known to be hidden when its entry left, is on the others. Where the service names what it hides, one taken out is gone everywhere by the third run too. */
    @Test fun weeksOfEverythingAtOnce() {
        for (named in listOf(true, false)) for (seed in 1..16) {
            val lot = java.util.Random(seed.toLong())
            val before = lot.nextInt(3)
            settled(before, b to (if (seed % 2 == 0) NwayEdit.Mode.EXACT else NwayEdit.Mode.TWO_WAY), x to NwayEdit.Mode.KEEP)
            a.tellsHidden = named
            days(2)
            val out = HashMap<Int, Int>(); val hides = ArrayList<Int>(); val seen = ArrayList<String>(); val stay = HashSet<Int>()
            var page = emptySet<String>(); var back = 0; var next = 101
            // Since the last run that got a count. A dead entry tidied away between the same two counts as another song hides looks like a removal of that one: a stated limit.
            var tidied = false; var hid = false; val uncounted = HashSet<Int>()
            fun marks() = env.store.data.pairStates.values.map { it.hidden.songs }.firstOrNull { it.isNotEmpty() }.orEmpty()
            fun out(n: Int, day: Int) {
                val known = marks()["a$n"]?.why.let { it == HiddenSongs.Why.NAMED || it == HiddenSongs.Why.SETTLED }
                if (known && !named && (hid || marks().values.any { it.why == HiddenSongs.Why.OPEN })) return
                if (known) { stay += n; tidied = true; seen += "$day:tidied:$n" } else { out[n] = day; seen += "$day:out:$n" }
                remove(a, n); a.hidden -= "a$n"; hides -= n
            }
            for (day in 1..20) {
                if (day == back) { a.hidden -= page; page = emptySet() }
                a.countless = !a.countless && lot.nextInt(5) == 0
                if (a.countless) { uncounted += day; seen += "$day:no count" }
                val since = next
                repeat(lot.nextInt(3)) {
                    val listed = songs(a).filter { "a$it" !in a.hidden }
                    val n = listed[lot.nextInt(listed.size)]
                    when (lot.nextInt(7)) {
                        0, 1 -> out(n, day)
                        2 -> if (n < since && (named || !tidied)) { a.hidden += "a$n"; hides += n; hid = true; seen += "$day:hidden:$n" }
                        3 -> hides.removeFirstOrNull()?.let { a.hidden -= "a$it"; seen += "$day:shown:$it" }
                        4 -> { a.lists["mix"]!! += song(a, next++); seen += "$day:new" }
                        5 -> if (!named && !tidied && page.isEmpty()) { page = listed.drop(5).take(8).map { "a$it" }.toSet(); a.hidden += page; back = day + 1 + lot.nextInt(3); hid = true; seen += "$day:lost:$page" }
                        6 -> hides.firstOrNull()?.let { out(it, day) }
                    }
                }
                days()
                if (!a.countless) { tidied = false; hid = false }
                for (s in listOf(b, x)) {
                    assertEquals("named $named, lot $seed, day $day, ${s.id}: $seen", emptyList<Int>(), songs(a) - songs(s).toSet() - (1..before).toSet())
                    assertEquals("named $named, lot $seed, day $day, ${s.id}, tidied: $seen", emptySet<Int>(), stay - songs(s).toSet())
                    if (named) assertEquals("lot $seed, day $day, ${s.id}: $seen", emptyList<Int>(), out.filter { (_, on) -> day > on + if (uncounted.any { it >= on }) 3 else 1 }.keys.filter { it in songs(s) })
                }
            }
        }
    }
}
