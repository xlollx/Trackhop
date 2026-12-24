package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What a run wrote and found stays known, and what it did not write stays on the target, when a later step does not go as planned. */
class WrittenAnywayTest {
    /** A server of one's own that lists a write late ([behind]: ids it does not show yet) and takes ids it no longer has. */
    private class Server(id: String) : MemoryService(id) {
        var removeFailure: Exception? = null
        var behind = emptySet<String>()
        var renumbers = false
        override val losesIds: Boolean get() = renumbers
        /** Null: it cannot say which ids it no longer has. */
        var saysLost = false
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? =
            if (saysLost) ids.toSet() - catalogue.mapTo(HashSet()) { it.id } else null
        /** Titles found once, then refused: the search right after the addition fails. */
        val refusedLater = HashSet<String>()
        override suspend fun search(ctx: Env, track: Track): List<Track> =
            super.search(ctx, track).also { if (track.title in refusedLater) failingSearches += track.title }
        /** The order is written as a whole list, as Subsonic takes it; else each song is moved. */
        var writesOrder = false
        override val reorderWritesWhole: Boolean get() = writesOrder
        override val canReorder: Boolean get() = true
        var reorders = 0
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            reorders++
            if (writesOrder) { lists[playlistId] = ordered.toMutableList(); return }
            val places = lists.getValue(playlistId).indices.filter { lists.getValue(playlistId)[it].id !in behind }
            places.forEachIndexed { i, at -> lists.getValue(playlistId)[at] = ordered[i] }
        }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            val known = catalogue.mapTo(HashSet()) { it.id }
            return super.tracks(ctx, playlistId).filter { it.id !in behind && (!renumbers || it.id in known) }
        }
        override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean {
            lists[playlistId] = tracks.toMutableList()
            return true
        }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            removeFailure?.let { throw it }
            super.removeTracks(ctx, playlistId, tracks)
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Server
    private fun song(n: Int, id: String) = Track(id = "$id$n", title = "Song number $n", artists = listOf("Band $n"), durationMs = 200_000)

    @Before fun setUp() {
        shrinkRereadMs = 0
        env = ContractEnv()
        src = MemoryService("wsrc"); dst = Server("wdst")
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = 3_000 }

    private fun job(mirror: Boolean, order: Boolean = false) = SyncJob(keepOrder = order, id = "j", name = "j", source = PlaylistRef("wsrc", "p", "p"), target = PlaylistRef("wdst", "t", "t"), mirrorRemovals = mirror)
        .also { env.store.upsertJob(it) }

    /** The songs went in, then the service refused the removals: the next run still knows what this one added and matched. */
    @Test fun aFailedRemovalForgetsNeitherTheAdditionsNorTheMatches() = runBlocking {
        src.lists["p"] = (1..8).map { song(it, "s") }.toMutableList()
        dst.catalogue += (1..9).map { song(it, "d") }
        dst.lists["t"] = ((1..6) + 9).map { song(it, "d") }.toMutableList()
        dst.removeFailure = ProviderException("wdst: HTTP 500")
        val r = SyncEngine(env).run(job(mirror = true))
        assertEquals("wdst: HTTP 500", r.error)
        assertTrue(dst.lists["t"]!!.map { it.id }.containsAll(listOf("d7", "d8")))
        assertEquals(setOf("d7", "d8"), env.store.lastWrites("j")?.added)
        assertEquals(emptySet<String>(), env.store.lastWrites("j")?.removed)
        assertEquals("d8", env.store.cachedMatch("wsrc", "s8", "wdst"))
    }

    /**
     * Two songs added: the listing read right after leaves the first out for a moment (a search finds it
     * under that very id: it is there), and shows no second, whose id the server no longer has. Writing the
     * target anew from that listing took the first one off, and no later run put it back: "added before".
     */
    @Test fun aSongTheListingDoesNotShowYetIsNotTakenOff() = runBlocking {
        src.lists["p"] = (1..3).map { song(it, "s") }.toMutableList()
        dst.renumbers = true
        dst.catalogue += listOf(song(1, "d"), song(2, "d"), song(3, "new"))
        dst.lists["t"] = mutableListOf(song(1, "d"))
        env.store.putMatches(mapOf(FileStore.cacheKey("wsrc", "s3", "wdst") to "old3"))
        env.store.putIdCheck("wdst")
        dst.behind = setOf("d2")
        val r = SyncEngine(env).run(job(mirror = false))
        assertEquals(null, r.error)
        dst.behind = emptySet()
        val now = dst.lists["t"]!!.map { it.id }
        // Both are there, and the entry that led to no song (old3) went in the same write: no later run
        // would have taken it out, and in a two-way pair it held the removals back on every run.
        assertEquals(listOf("d1", "d2", "new3"), now)
        assertEquals(2, r.added)
        assertNotNull(env.store.cachedMatch("wsrc", "s2", "wdst"))
    }

    /**
     * The same, and the search for the first song fails right after it went in: nothing says it is lost,
     * so it is written again with the others, unless the server says it no longer has that id.
     */
    @Test fun aSongThatCouldNotBeSearchedIsWrittenAgainWithTheOthers() = runBlocking {
        for (says in listOf(false, true)) {
            setUp()
            src.lists["p"] = (1..4).map { song(it, "s") }.toMutableList()
            dst.renumbers = true; dst.saysLost = says
            dst.catalogue += listOf(song(1, "d"), song(2, "d"), song(3, "new"), song(4, "new"))
            dst.lists["t"] = mutableListOf(song(1, "d"))
            env.store.putMatches(mapOf(FileStore.cacheKey("wsrc", "s3", "wdst") to "old3", FileStore.cacheKey("wsrc", "s4", "wdst") to "old4"))
            env.store.putIdCheck("wdst")
            dst.behind = setOf("d2")
            dst.refusedLater += song(2, "s").title
            dst.failingSearches += song(4, "s").title
            val r = SyncEngine(env).run(job(mirror = false))
            assertEquals(null, r.error)
            dst.behind = emptySet()
            // old4 leads to no song: only a server that says so has it taken out.
            assertEquals("$says", if (says) listOf("d1", "d2", "new3") else listOf("d1", "d2", "old4", "new3"), dst.lists["t"]!!.map { it.id })
        }
    }

    /** "Keep the source's order", the order written as a whole list: from a listing without the song just added, it was gone for good. */
    @Test fun theOrderIsNotWrittenFromAListingWithoutASongJustAdded() = runBlocking {
        orderScene(whole = true)
        assertEquals(listOf("d3", "d1", "d2"), dst.lists["t"]!!.map { it.id })
        assertEquals(0, dst.reorders)
        // The next run reads it whole: the order is the source's.
        dst.behind = emptySet()
        assertEquals(null, SyncEngine(env).run(env.store.job("j")!!).error)
        assertEquals(listOf("d1", "d2", "d3"), dst.lists["t"]!!.map { it.id })
    }

    /** Where each song is moved, none can be lost: the songs listed are put in order at once, as ever. */
    @Test fun theOrderIsStillMadeWhereSongsAreMoved() = runBlocking {
        orderScene(whole = false)
        assertEquals(1, dst.reorders)
        assertEquals(listOf("d1", "d3", "d2"), dst.lists["t"]!!.map { it.id })
    }

    private suspend fun orderScene(whole: Boolean) {
        src.lists["p"] = (1..3).map { song(it, "s") }.toMutableList()
        dst.writesOrder = whole
        dst.catalogue += (1..3).map { song(it, "d") }
        dst.lists["t"] = mutableListOf(song(3, "d"), song(1, "d"))
        dst.behind = setOf("d2")
        val r = SyncEngine(env).run(job(mirror = false, order = true))
        assertEquals(null, r.error)
        assertEquals(1, r.added)
    }
}
