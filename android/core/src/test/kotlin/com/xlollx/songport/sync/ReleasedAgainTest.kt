package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Qobuz, log of 18/12/2026: an album released again under new track ids, the saved matches still
 * naming the old ones. Qobuz refused each with "You must pass at least one parameter when using an
 * IN() condition"; five refused one by one stopped the adding and failed the sync, every week. The
 * ids of a refused addition are now looked up ([MusicProvider.offer]) and those no longer offered
 * searched again in the same run; nothing is checked before adding, as for a catalogue.
 */
class ReleasedAgainTest {
    /**
     * A Qobuz-like catalogue: its ids do not change with a scan ([losesIds] false), but an id it no
     * longer offers fails the whole block when added, with Qobuz's answer. [offer] says what each id
     * is now: offered when in the catalogue, else unavailable. [refusing]: offered, refused anyway.
     */
    open class Catalogue(id: String) : MemoryService(id) {
        override val checksIdsAtWrite: Boolean get() = true
        val offered = ArrayList<String>()
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            offered += trackId
            return if (catalogue.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String>? = lostByOffer(ctx, ids)
        val refusing = HashSet<String>()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            addCalls++
            val known = catalogue.mapTo(HashSet()) { it.id }
            if (tracks.any { it.id !in known || it.id in refusing }) throw ProviderException("$serviceId: You must pass at least one parameter when using an IN() condition.")
            val list = lists.getOrPut(playlistId) { ArrayList() }
            for (t in tracks) if (list.none { it.id == t.id }) list += t
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Catalogue

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = Catalogue("qobuzish")
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun song(n: Int) = Track(id = "s$n", title = "Song $n", artists = listOf("Architects"), durationMs = 200_000)
    private fun job() = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("qobuzish", "t", "t")).also { env.store.upsertJob(it) }
    private fun key(id: String) = FileStore.cacheKey("msrc", id, FileStore.matchTarget("qobuzish", "t"))
    private fun run() = runBlocking { SyncEngine(env).run(job()) }

    /** Songs 1-3 on the target already; 4-13, a re-released album: saved under old ids, offered under new ones. */
    private fun releasedAgain() {
        val songs = (1..13).map(::song)
        src.lists["p"] = songs.toMutableList()
        songs.forEach { s -> dst.catalogue += s.copy(id = (if (s.id.drop(1).toInt() > 3) "new-" else "q-") + s.id) }
        dst.lists["t"] = songs.take(3).map { it.copy(id = "q-${it.id}") }.toMutableList()
        env.store.putMatches(songs.associate { key(it.id) to (if (it.id.drop(1).toInt() > 3) "old-" else "q-") + it.id })
    }

    @Test fun songsOfAnAlbumReleasedAgainAreAddedUnderTheirNewIdsInTheSameRun() {
        releasedAgain()
        val r = run()
        assertNull(r.error)
        assertEquals(10, r.added)
        assertEquals((1..13).map { if (it > 3) "new-s$it" else "q-s$it" }.toSet(), dst.lists["t"]!!.map { it.id }.toSet())
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertEquals(emptyList<String>(), r.unmatched)
        for (n in 4..13) assertEquals("new-s$n", env.store.cachedMatch("msrc", "s$n", FileStore.matchTarget("qobuzish", "t")))
        assertTrue(dst.offered.containsAll((4..13).map { "old-s$it" }))
        assertTrue(r.notes.toString(), "note_lost_matches_catalogue(qobuzish,10)" in r.notes)
        assertFalse(r.notes.toString(), r.notes.any { it.startsWith("note_lost_matches(") })
        assertTrue(env.logs.toString(), env.logs.any { "no longer has 10 of the" in it && "released again" in it && "10 found under a new id" in it })
        // The next run: nothing left to add, nothing looked up.
        val calls = dst.addCalls
        dst.offered.clear()
        val again = run()
        assertNull(again.error)
        assertEquals(0, again.added)
        assertEquals(calls, dst.addCalls)
        assertEquals(emptyList<String>(), dst.offered)
    }

    @Test fun nothingIsLookedUpWhenEveryAdditionGoesIn() {
        val songs = (1..3).map(::song)
        src.lists["p"] = songs.toMutableList()
        songs.forEach { dst.catalogue += it.copy(id = "q-${it.id}") }
        dst.lists["t"] = ArrayList()
        env.store.putMatches(songs.associate { key(it.id) to "q-${it.id}" })
        val r = run()
        assertNull(r.error)
        assertEquals(3, r.added)
        assertEquals(emptyList<String>(), dst.offered)
    }

    @Test fun aSongStillOfferedAndRefusedIsRejectedWithItsAnswer() {
        val songs = (1..2).map(::song)
        src.lists["p"] = songs.toMutableList()
        songs.forEach { dst.catalogue += it.copy(id = "q-${it.id}") }
        dst.lists["t"] = ArrayList()
        env.store.putMatches(songs.associate { key(it.id) to "q-${it.id}" })
        dst.refusing += "q-s2"
        val r = run()
        assertEquals(listOf("q-s1"), dst.lists["t"]!!.map { it.id })
        assertEquals(1, r.added)
        assertEquals(listOf("s2"), r.rejected.keys.map { it })
        // Still offered: its match is kept, never searched again.
        assertEquals("q-s2", env.store.cachedMatch("msrc", "s2", FileStore.matchTarget("qobuzish", "t")))
        assertEquals(emptyList<String>(), r.unmatched)
    }

    @Test fun aSongNoLongerOfferedAndNotFoundAgainIsNotFound() {
        src.lists["p"] = mutableListOf(song(1), song(2))
        dst.catalogue += song(1).copy(id = "q-s1")
        dst.lists["t"] = ArrayList()
        env.store.putMatches(mapOf(key("s1") to "q-s1", key("s2") to "old-s2"))
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("q-s1"), dst.lists["t"]!!.map { it.id })
        assertEquals(listOf("Architects – Song 2"), r.unmatched)
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertNull(env.store.cachedMatch("msrc", "s2", FileStore.matchTarget("qobuzish", "t")))
    }

    /** Found again under a name the blocklist refuses (a guest the source does not credit): left out, not remembered. */
    @Test fun aSongFoundAgainUnderABlockedNameIsLeftOut() {
        src.lists["p"] = mutableListOf(Track(id = "g", title = "Night", artists = listOf("Main"), durationMs = 200_000))
        dst.catalogue += Track(id = "new-g", title = "Night (feat. Blocked Band)", artists = listOf("Main"), durationMs = 200_000)
        dst.lists["t"] = ArrayList()
        env.store.putMatches(mapOf(key("g") to "old-g"))
        env.store.updateSettings { it.copy(blocklist = listOf(Blocklist.parse("Blocked Band", 1)!!)) }
        val r = run()
        assertTrue(dst.lists["t"]!!.isEmpty())
        assertNull(env.store.cachedMatch("msrc", "g", FileStore.matchTarget("qobuzish", "t")))
        assertTrue(env.logs.toString(), env.logs.any { "the blocklist refuses" in it })
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertEquals(1, r.blocked)
        assertTrue(r.notes.toString(), "note_blocked(1)" in r.notes)
        assertTrue(r.notAdded.isEmpty())
    }
}
