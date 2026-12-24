package com.xlollx.songport.sync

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
        override val canReorder: Boolean get() = true
        override val reorderWritesWhole: Boolean get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = says(it.trackCount) ?: -1) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).let { if (playlistId == "t") shows(++reads, it) else it }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { orders++; lists[playlistId] = ordered.toMutableList() }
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

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = reread }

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
