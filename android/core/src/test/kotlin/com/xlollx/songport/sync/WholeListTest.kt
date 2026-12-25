package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Where a playlist is written as its whole list (Deezer, Subsonic, Synology, iBroadcast, SoundCloud), a
 * listing that comes late, or in part, must never be the one written: what it lacks would be gone for good.
 */
class WholeListTest {
    /** A service that takes an order as the whole list. [shows]: what its n-th listing (from 1, counted since [reads] was set) gives of the songs there. */
    private class Shop(id: String) : MemoryService(id) {
        var reads = 0
        var shows: (Int, List<Track>) -> List<Track> = { _, all -> all }
        /** What it says a playlist holds; null: it does not say. */
        var says: (Int) -> Int? = { it }
        var orders = 0
        var renumbers = false
        override val losesIds: Boolean get() = renumbers
        override val requiresAuth: Boolean get() = renumbers
        /** It can say which ids it no longer has. */
        var saysLost = false
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? = if (saysLost) ids.toSet() - catalogue.mapTo(HashSet()) { it.id } else null
        /** It writes the songs it did not list after the others, as iBroadcast's connector does. */
        var keepsUnlisted = false
        override fun orderDropsUnlisted(current: List<Track>): Boolean = !keepsUnlisted
        override val canReorder: Boolean get() = true
        override val reorderWritesWhole: Boolean get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = says(it.trackCount) ?: -1) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).let { if (playlistId == "t") shows(++reads, it) else it }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            orders++
            val given = ordered.map { it.id }.toSet()
            lists[playlistId] = (ordered + if (keepsUnlisted) lists.getValue(playlistId).filter { it.id !in given } else emptyList()).toMutableList()
        }
        override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean { lists[playlistId] = tracks.toMutableList(); return true }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Shop
    private val reread = shrinkRereadMs
    private fun song(n: Int, id: String) = Track(id = "$id$n", title = "Song number $n", artists = listOf("Band $n"), durationMs = 200_000)
    private fun List<Track>.but(vararg ids: String) = filter { it.id !in ids }
    private fun half(all: List<Track>) = all.take(all.size / 2)

    @Before fun setUp() {
        shrinkRereadMs = 0
        env = ContractEnv()
        src = MemoryService("wsrc"); dst = Shop("wdst")
        Providers.testDoubles = listOf(src, dst)
        // 100 songs on both sides, the last first on the target; the source has five more.
        src.lists["p"] = (1..105).map { song(it, "s") }.toMutableList()
        dst.catalogue += (1..105).map { song(it, "d") }
        dst.lists["t"] = (100 downTo 1).map { song(it, "d") }.toMutableList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = reread; Features.build = false }

    private fun run(mirror: Boolean = false): SyncReport = runBlocking {
        val job = env.store.job("j") ?: SyncJob(id = "j", name = "j", keepOrder = true, mirrorRemovals = mirror, source = PlaylistRef("wsrc", "p", "p"), target = PlaylistRef("wdst", "t", "t")).also { env.store.upsertJob(it) }
        dst.reads = 0
        SyncEngine(env).run(job)
    }
    private fun target() = dst.lists["t"]!!.map { it.id }
    private val inOrder = (1..105).map { "d$it" }
    private fun assertNoneLost(what: String = "") = assertEquals(what, inOrder.toSet(), target().toSet())
    private val waits = "note_order_failed(error_list_not_whole(wdst))"

    /** The sync read the target whole, wrote five songs, and the listing for the order comes short once: read again, in order. */
    @Test fun aListingShortOnceIsReadAgain() {
        for (says in listOf<(Int) -> Int?>({ it }, { null })) for ((what, part) in shortOnes) {
            setUp()
            dst.says = says
            dst.shows = { n, all -> if (n == 2) part(all) else all }
            val r = run()
            assertEquals(null, r.error)
            assertNoneLost(what)
            assertEquals(what, inOrder, target())
            assertTrue(r.notes.toString(), "note_order_aligned" in r.notes)
        }
    }

    /** Short every time: the order waits, the run says so, nothing is lost, and a later run puts it in order. */
    @Test fun aListingThatStaysShortLeavesTheOrderForTheNextRun() {
        for (says in listOf<(Int) -> Int?>({ it }, { null })) for ((what, part) in shortOnes) {
            setUp()
            dst.says = says
            dst.shows = { n, all -> if (n >= 2) part(all) else all }
            val r = run()
            assertEquals(null, r.error)
            assertNoneLost(what)
            assertEquals(what, 0, dst.orders)
            assertTrue("$what: ${r.notes}", waits in r.notes)
            dst.shows = { _, all -> all }
            assertTrue("note_order_aligned" in run().notes)
            assertEquals(what, inOrder, target())
        }
    }

    private val shortOnes = listOf<Pair<String, (List<Track>) -> List<Track>>>(
        "the five just added are not listed yet" to { l -> l.but("d101", "d102", "d103", "d104", "d105") },
        "two of the others are left out" to { l -> l.but("d7", "d60") },
        "half a listing" to { l -> half(l) },
        "nothing" to { emptyList() },
    )

    /** Two songs counted and never listed, from the start: writing the order would take them off. */
    @Test fun songsCountedAndNeverListedAreNotTakenOff() {
        dst.lists["t"] = (listOf(song(200, "d"), song(201, "d")) + (100 downTo 1).map { song(it, "d") }).toMutableList()
        dst.shows = { _, all -> all.but("d200", "d201") }
        val r = run()
        assertTrue(target().containsAll(listOf("d200", "d201")))
        assertEquals(107, target().size)
        assertTrue(r.notes.toString(), waits in r.notes)
    }

    /**
     * The same in a pair and in a multi sync that keep the order, on playlists whose gap has been there
     * long enough to be trusted for the removals ([ListingGap]): for the order it never is, on either side.
     */
    @Test fun aGapTrustedForTheRemovalsIsNotTrustedForTheOrder() {
        for (multi in listOf(false, true)) {
            setUp()
            Features.build = true
            SigCache.clear()
            var now = 1_800_000_000_000L
            val engine = SyncEngine(env, clock = { now })
            val a = Shop("pa"); val b = Shop("pb")
            Providers.testDoubles = listOf(a, b)
            // Both always count two songs that they never list; both take an order as the whole list.
            for (s in listOf(a, b)) {
                s.renumbers = true // signed in, so that its count is asked for
                s.catalogue += (1..60).map { song(it, s.id) }
                s.lists["t"] = s.catalogue.take(40).toMutableList()
                s.shows = { _, all -> all.but(s.id + 7, s.id + 23) }
            }
            if (multi) {
                fun item(s: Shop) = NwayEdit.Item(s.id, "t", "t", mode = NwayEdit.Mode.TWO_WAY, asked = true)
                NwayEdit.create(env, NwayEdit.Draft("Mix", item(a), listOf(item(b))))
                env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(keepOrder = true) }) }
            } else {
                env.store.upsertJob(SyncJob("ab", "pair", PlaylistRef("pa", "t", "t"), PlaylistRef("pb", "t", "t"), linkedJobId = "ba", twoWayRemovals = true, keepOrder = true))
                env.store.upsertJob(SyncJob("ba", "pair back", PlaylistRef("pb", "t", "t"), PlaylistRef("pa", "t", "t"), linkedJobId = "ab", twoWayRemovals = true, keepOrder = true, twin = true))
            }
            fun day(): List<SyncReport> = runBlocking {
                (if (multi) Nway.run(env, engine, env.store.data.groups.single()) else listOf("ab", "ba").map { engine.run(env.store.job(it)!!) })
                    .onEach { assertEquals(null, it.error) }.also { now += 24 * 3_600_000L }
            }
            repeat(3) { day() }
            // The person sorts the playlist another way.
            a.lists["t"] = a.lists["t"]!!.reversed().toMutableList()
            val said = (1..4).flatMap { day() }.flatMap { it.notes }
            for (s in listOf(a, b)) {
                val all = (1..40).map { s.id + it }.toSet()
                assertEquals("$multi ${s.id}", all, s.lists["t"]!!.map { it.id }.toSet())
                assertEquals("$multi ${s.id}", 0, s.orders)
            }
            assertTrue("$multi $said", said.any { it.startsWith("note_order_failed(error_list_not_whole(") })
        }
    }

    /** A count behind its own listing (as it was before this run), and one after removals: two readings alike will do. */
    @Test fun aCountThatLagsDoesNotHoldTheOrderBack() {
        dst.says = { minOf(it, 100) }
        assertTrue("note_order_aligned" in run().notes)
        assertEquals(inOrder, target())
    }

    /** A page given twice is not a listing to write from either: its songs would be there twice. */
    @Test fun aPageGivenTwiceIsNotWritten() {
        dst.shows = { n, all -> if (n >= 2) all + all.take(20) else all }
        run()
        assertEquals(105, target().size)
        assertEquals(0, dst.orders)
    }

    @Test fun withRemovalsTooTheOrderIsMadeInTheSameRun() {
        dst.catalogue += song(300, "d")
        dst.lists["t"]!! += song(300, "d")
        val r = run(mirror = true)
        assertEquals(1, r.removed)
        assertEquals(inOrder, target())
    }

    /** The listing (and, one time, the count) is behind: it still shows the song this run took out, and an order written from it would put the song back. */
    @Test fun aSongJustTakenOutIsNotWrittenBack() {
        // Its count: right at once, as late as the listing, none.
        for (keeps in listOf(false, true)) for (late in listOf(1, 99)) for (says in listOf<(Int) -> Int?>({ it }, { if (dst.reads in 1..late) it + 1 else it }, { null })) {
            setUp()
            dst.keepsUnlisted = keeps
            dst.catalogue += song(300, "d")
            dst.lists["t"]!! += song(300, "d")
            // The first reading is the plan's.
            dst.shows = { n, all -> if (n in 2..1 + late && all.none { it.id == "d300" }) all + song(300, "d") else all }
            dst.says = says
            val r = run(mirror = true)
            assertEquals("late $late", 1, r.removed)
            assertNoneLost("late $late, keeps the unlisted: $keeps")
            if (late == 1) assertEquals(inOrder, target())
            else { assertEquals(0, dst.orders); assertTrue(r.notes.toString(), waits in r.notes) }
            // The next run finds it whole.
            dst.shows = { _, all -> all }; dst.says = { it }
            run(mirror = true)
            assertEquals("late $late", inOrder, target())
        }
    }

    /** A playlist already in order asks for no second look. */
    @Test fun inOrderAlreadyNothingMoreIsRead() {
        run()
        run()
        assertEquals("the plan's and the order's", 2, dst.reads)
        assertEquals(1, dst.orders)
    }

    // ---- "Unplayable tracks"

    private fun fix(n: Int) = runBlocking { LibraryTools.applyUnplayable(env, dst, Playlist("t", "t"), listOf(UnplayableEntry(song(n, "d"), 100 - n) to song(n + 1000, "d")), emptyList()) }

    @Test fun theUnplayableToolWritesNoShortListing() {
        for (says in listOf<(Int) -> Int?>({ it }, { null })) {
            setUp()
            dst.says = says
            dst.shows = { n, all -> if (n == 1) all.but("d7", "d60") else all }
            val r = fix(50)
            assertEquals(100, target().size)
            assertEquals("d1050", target()[50])
            assertTrue(!r.atEnd)
        }
    }

    @Test fun theUnplayableToolLeavesTheEndWhenTheListingStaysShort() {
        dst.shows = { _, all -> all.but("d7", "d60") }
        val r = fix(50)
        assertEquals(100, target().size)
        assertEquals("d1050", target().last())
        assertTrue(r.atEnd)
        // The undo as well.
        dst.reads = 0
        val u = runBlocking { LibraryTools.undoUnplayable(env, dst, LibraryTools.lastUnplayableFix(env, dst, "t")!!) }
        assertEquals((1..100).map { "d$it" }.toSet(), target().toSet())
        assertTrue(u.atEnd)
    }

    /** The same for the version taken out, by the tool and by its undo. */
    @Test fun theUnplayableToolWritesBackNothingItTookOut() {
        for (keeps in listOf(false, true)) for (late in listOf(1, 99)) for (says in listOf<(Int) -> Int?>({ if (dst.reads in 1..late) it + 1 else it }, { null })) {
            setUp()
            dst.keepsUnlisted = keeps
            dst.catalogue += song(1050, "d")
            dst.says = says
            dst.shows = { n, all -> if (n <= late && all.none { it.id == "d50" }) all + song(50, "d") else all }
            val r = fix(50)
            val fixed = (1..100).map { "d$it" }.toSet() - "d50" + "d1050"
            assertEquals("late $late, keeps the unlisted: $keeps", fixed, target().toSet())
            assertEquals("late $late", late == 99, r.atEnd)
            dst.reads = 0
            // The first reading is the one before the undo writes.
            dst.shows = { n, all -> if (n in 2..1 + late && all.none { it.id == "d1050" }) all + song(1050, "d") else all }
            runBlocking { LibraryTools.undoUnplayable(env, dst, LibraryTools.lastUnplayableFix(env, dst, "t")!!) }
            assertEquals("undone, late $late, keeps the unlisted: $keeps", (1..100).map { "d$it" }.toSet(), target().toSet())
        }
    }

    /** It gives no count, and lists less after the undo wrote than it did just before. */
    @Test fun theUndoRemembersWhatItSaw() {
        fix(50)
        dst.says = { null }
        dst.reads = 0
        dst.shows = { n, all -> if (n >= 2) all.but("d7", "d60") else all }
        runBlocking { LibraryTools.undoUnplayable(env, dst, LibraryTools.lastUnplayableFix(env, dst, "t")!!) }
        assertEquals((1..100).map { "d$it" }.toSet(), target().toSet())
    }

    // ---- a server scanned again (#95): the target written anew with what it lists

    /** One saved match leads to an id the server no longer has: its song is found again and the target written anew. */
    private fun scanned() {
        dst.renumbers = true
        dst.catalogue.removeAll { it.id == "d105" }
        dst.catalogue += song(105, "new")
        env.store.putMatches(mapOf(FileStore.cacheKey("wsrc", "s105", "wdst") to "d105"))
        env.store.putIdCheck("wdst")
    }
    private fun gone(all: List<Track>) = all.but("d105")

    @Test fun whatWasAddedIsCheckedAndNoSongLeavesWithTheLostOnes() {
        for (says in listOf<(Int) -> Int?>({ it }, { null })) for (always in listOf(false, true)) {
            setUp()
            scanned()
            dst.says = says
            dst.shows = { n, all -> gone(if (n == 2 || always && n > 2) all.but("d7", "d60") else all) }
            val r = run()
            assertEquals(null, r.error)
            val all = (1..104).map { "d$it" } + "new105"
            assertTrue("$always ${target().size}", target().containsAll(all))
            assertEquals("once each", all.size, target().count { it in all })
        }
    }

    /** Entries that lead nowhere are taken out by writing what is listed: a listing short of more than them is not the one. */
    @Test fun theRepairWritesNoShortListing() {
        for (always in listOf(false, true)) {
            setUp()
            dst.renumbers = true; dst.saysLost = true
            // The target holds two ids from before the scan; their songs have new ones.
            dst.lists["t"]!! += listOf(song(101, "old"), song(102, "old"))
            env.store.putMatches(mapOf(FileStore.cacheKey("wsrc", "s101", "wdst") to "old101", FileStore.cacheKey("wsrc", "s102", "wdst") to "old102"))
            dst.shows = { n, all -> all.but("old101", "old102").let { if (n == 2 || always && n > 2) it.but("d7", "d60") else it } }
            val r = run()
            assertEquals(null, r.error)
            assertTrue("$always", target().containsAll(inOrder))
            assertEquals("the entries go from a whole listing only", always, target().any { it.startsWith("old") })
            if (!always) assertEquals(inOrder, target())
        }
    }
}
