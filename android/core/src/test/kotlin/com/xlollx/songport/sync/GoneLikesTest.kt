package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A song gone from Liked songs in a two-way pair is an unlike only when the service still offers it
 * (the owner's log, 12/12: "19 removed on Qobuz since the last run", songs the service stopped
 * listing). The service counts its list (a listing that left a page out removes nothing) and looks a
 * song up by id: still there and playing, unliked; no longer offered, kept on both sides; a lookup
 * that fails, kept for the next run. Playlist A in memory, Liked songs on Y.
 */
class GoneLikesTest {
    /** Liked songs that a service counts and can look up by id, each switchable. */
    private class Likes(id: String) : MemoryService(id) {
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        /** Gives the count of its Liked songs (all of them, those it cannot read too). */
        var counts = true
        /** Liked songs it lists by id alone and cannot read: left out of the listing, given as skipped. */
        val unreadable = HashSet<String>()
        /** Entries it lists with no id at all: counted, given as skipped, never told apart. */
        var idless = 0
        /** Has a lookup by id. */
        var looksUp = true
        /** No longer offered (withdrawn, blocked in the country); the rest of the catalogue plays. */
        val withdrawn = HashSet<String>()
        /** Found, with no word on whether it plays. */
        val unsure = HashSet<String>()
        /** Every lookup fails with this, as the service down does (HTTP 503). */
        var lookupFailure: String? = null
        /** The lookup of these ids fails with their answer, every time: about that song alone. */
        val failing = HashMap<String, String>()
        val lookedUp = ArrayList<String>()

        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).filter { it.id !in unreadable }

        override suspend fun likedCount(ctx: Env): LikedCount? {
            if (!counts) return null
            val all = lists.getValue(MusicProvider.LIKED_ID)
            return LikedCount(all.size + idless, all.filter { it.id in unreadable }.map { Track(id = it.id, title = "") } + List(idless) { Track(id = "", title = "") })
        }

        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return null
            lookedUp += trackId
            lookupFailure?.let { throw ProviderException(it, code = 503) }
            failing[trackId]?.let { throw ProviderException(it) }
            return when {
                trackId in withdrawn || catalogue.none { it.id == trackId } -> Offer.UNAVAILABLE
                trackId in unsure -> Offer.UNKNOWN
                else -> Offer.PLAYABLE
            }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: MemoryService
    private lateinit var y: Likes
    private lateinit var engine: SyncEngine
    private val liked = MusicProvider.LIKED_ID

    private fun title(n: String) = "Song $n"
    private fun ta(n: String) = Track(id = "a-$n", title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun ty(n: String) = Track(id = "y-$n", title = title(n), artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private val listA get() = a.lists.getValue("pa")
    private val likes get() = y.lists.getValue(liked)

    @Before fun setUp() {
        env = ContractEnv()
        a = MemoryService("ma")
        y = Likes("my")
        Providers.testDoubles = listOf(a, y)
        engine = SyncEngine(env)
        val all = (1..40).map { it.toString() }
        a.catalogue += all.map { ta(it) }
        y.catalogue += all.map { ty(it) }
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        goneLookupsPerRun = 30
    }

    private suspend fun run(id: String): SyncReport = engine.run(env.store.job(id)!!)
    private suspend fun both(): Pair<SyncReport, SyncReport> = run("ab") to run("ba")
    private fun state() = env.store.pairState(env.store.job("ab")!!)!!

    /** Playlist A ↔ Liked songs on Y, run once: both hold songs 1 to [n]. "ba" reads Y's Liked songs. */
    private suspend fun pair(n: Int = 8) {
        a.lists["pa"] = (1..n).map { ta("$it") }.toMutableList()
        y.lists[liked] = (1..n).map { ty("$it") }.toMutableList()
        env.store.upsertJob(SyncJob(id = "ab", name = "likes", source = PlaylistRef("ma", "pa", "pa"), target = PlaylistRef("my", liked, "Liked songs"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "ba", name = "likes ↔", source = PlaylistRef("my", liked, "Liked songs"), target = PlaylistRef("ma", "pa", "pa"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
        both()
        assertEquals(n, state().links.size)
        y.lookedUp.clear()
    }

    private fun unlike(vararg n: Int) { likes.removeAll { t -> n.any { t.id == "y-$it" } } }

    @Test fun unlikesTheServiceStillOffersReachTheOtherSideEvenManyAtOnce() = runBlocking {
        pair(40)
        // Eight unliked on Y: more than the five that go without a confirmation where Y could not be asked.
        unlike(1, 2, 3, 4, 5, 6, 7, 8)
        val (_, ba) = both()
        assertEquals(8, ba.removed)
        assertEquals(0, ba.heldBack)
        assertEquals((1..8).map { "y-$it" }, y.lookedUp)
        assertEquals(32, listA.size)
        assertTrue(env.logs.toString(), env.logs.any { "8 songs gone from my's Liked songs looked up: 8 unliked, 0 no longer available, 0 waiting" in it })
        // Still a quarter of the pair's state asks first.
        unlike(*(9..18).toList().toIntArray())
        val held = both().second
        assertEquals(0, held.removed)
        assertEquals(10, held.heldBack)
    }

    @Test fun aSongTheServiceNoLongerOffersIsNotAnUnlikeAndIsNotAddedBack() = runBlocking {
        pair()
        // Y stops listing song 3: withdrawn, not unliked.
        unlike(3)
        y.withdrawn += "y-3"
        val (ab, ba) = both()
        assertEquals(0, ab.added)
        assertEquals(0, ba.removed)
        assertTrue("A keeps it", listA.any { it.id == "a-3" })
        assertTrue(env.logs.toString(), env.logs.any { "1 liked track no longer available on my (gone from its list, not unliked), kept on ma: Band – Song 3" in it })
        assertEquals(listOf("y-3"), y.lookedUp)
        // Run after run: kept, not looked up again (for a month), not added back to Y, its link kept.
        env.logs.clear()
        repeat(2) { both() }
        assertTrue(listA.any { it.id == "a-3" })
        assertFalse(likes.any { it.id == "y-3" })
        assertEquals(listOf("y-3"), y.lookedUp)
        assertEquals("y-3", state().links["a-3"] ?: state().links.entries.firstOrNull { it.value == "a-3" }?.key)
        // The other half says what it is, not "removed on my".
        assertTrue(env.logs.toString(), env.logs.any { "1 track no longer available on my, kept here and not added again: Band – Song 3" in it })
        assertTrue(env.logs.toString(), env.logs.none { "removed on my since the last run" in it })
        // An unlike beside it still goes.
        unlike(5)
        assertEquals(1, both().second.removed)
        assertFalse(listA.any { it.id == "a-5" })
        assertTrue(listA.any { it.id == "a-3" })
    }

    @Test fun aLookupThatFailsKeepsTheSongForTheNextRun() = runBlocking {
        pair(20)
        unlike(2, 4)
        y.lookupFailure = "my: HTTP 503"
        val ba = both().second
        assertEquals(0, ba.removed)
        assertEquals(0, ba.heldBack)
        assertEquals("the first failure ends the lookups of the run", listOf("y-2"), y.lookedUp)
        assertTrue(listA.any { it.id == "a-2" } && listA.any { it.id == "a-4" })
        assertTrue(env.logs.toString(), env.logs.any { "2 tracks gone from my's Liked songs not checked yet (the lookup failed: my: HTTP 503)" in it })
        assertEquals("their links wait in the state", 20, state().links.size)
        // The service answers again: unlikes, both.
        y.lookupFailure = null
        assertEquals(2, both().second.removed)
        assertFalse(listA.any { it.id == "a-2" || it.id == "a-4" })
    }

    @Test fun aSongWhoseLookupKeepsFailingHoldsBackNoOtherUnlike() = runBlocking {
        pair(20)
        unlike(2, 4)
        // Song 2's lookup fails on every run with an answer about that song alone; song 4 was unliked.
        y.failing["y-2"] = "my: no track in the answer for y-2"
        val ba = both().second
        assertEquals("song 4 goes in the same run", 1, ba.removed)
        assertEquals(listOf("y-2", "y-4"), y.lookedUp)
        assertTrue(listA.any { it.id == "a-2" })
        assertFalse(listA.any { it.id == "a-4" })
        assertTrue(env.logs.toString(), env.logs.any {
            "1 track gone from my's Liked songs could not be looked up, not unliked on ma before the next run: Band – Song 2 (my: no track in the answer for y-2)" in it
        })
        assertTrue(env.logs.toString(), env.logs.any { "2 songs gone from my's Liked songs looked up: 1 unliked, 0 no longer available, 1 waiting" in it })
        // Run after run it waits, its link kept; once the service answers, it goes.
        assertEquals(0, both().second.removed)
        assertTrue(listA.any { it.id == "a-2" })
        assertEquals(19, state().links.size)
        y.failing.clear()
        assertEquals(1, both().second.removed)
        assertFalse(listA.any { it.id == "a-2" })
    }

    @Test fun pastTheLookupsOfARunTheOthersWaitForTheNext() = runBlocking {
        goneLookupsPerRun = 3
        pair(40)
        unlike(1, 2, 3, 4, 5)
        assertEquals(3, both().second.removed)
        assertTrue(env.logs.toString(), env.logs.any { "2 tracks gone from my's Liked songs not checked yet (more than 3 lookups in a run)" in it })
        assertEquals(2, both().second.removed)
        assertEquals(35, listA.size)
    }

    @Test fun aLikedListShorterThanItsCountRemovesNothing() = runBlocking {
        pair()
        // Y sends 7 of the 8 liked songs it counts, and 7 again when it is read once more: song 8 looks unliked.
        y.shortReads += listOf(7, 7)
        val ba = run("ba")
        assertEquals(0, ba.removed)
        assertTrue(ba.notes.toString(), ba.notes.any { it == "note_two_way_listed_short(my,7,8)" })
        assertTrue("nothing looked up for a listing not trusted", y.lookedUp.isEmpty())
        assertEquals(8, listA.size)
    }

    @Test fun likesTheListingCannotReadMakeTheCountAndAreNoUnlikes() = runBlocking {
        pair()
        // Y lists song 3 by id alone: counted, not read. And song 5 was unliked.
        y.unreadable += "y-3"
        unlike(5)
        val (ab, ba) = both()
        assertEquals("song 3 is still on Y: not added again", 0, ab.added)
        assertEquals("only the unlike", 1, ba.removed)
        assertTrue(ba.notes.none { it.startsWith("note_two_way_listed_short") })
        assertTrue(listA.any { it.id == "a-3" })
        assertFalse(listA.any { it.id == "a-5" })
        assertEquals("song 3 needs no lookup", listOf("y-5"), y.lookedUp)
        assertTrue(env.logs.toString(), env.logs.any { "1 liked track my lists but cannot read, not unliked on ma: Band – Song 3" in it })
        assertTrue(env.logs.toString(), env.logs.none { "removed on my since the last run" in it && "Song 3" in it })
    }

    @Test fun whereTheServiceCannotBeAskedOrCountedOnlyAFewGoWithoutAConfirmation() = runBlocking {
        pair(40)
        // A lookup but no count: a listing that left a page out would look like unlikes of songs that play.
        y.counts = false
        unlike(1, 2, 3, 4, 5, 6)
        val noCount = both().second
        assertEquals(0, noCount.removed)
        assertEquals(6, noCount.heldBack)
        // No word on whether they play: not confirmed either.
        y.counts = true
        y.unsure += (1..6).map { "y-$it" }
        assertEquals(6, both().second.heldBack)
        // They play, but the count holds an entry without an id, which could be any of them: not confirmed.
        y.unsure.clear()
        y.idless = 1
        val idless = both().second
        assertEquals(6, idless.heldBack)
        assertTrue(idless.notes.none { it.startsWith("note_two_way_listed_short") })
        y.idless = 0
        // No lookup at all: as before, five at most.
        y.looksUp = false
        assertEquals(6, both().second.heldBack)
        assertEquals(40, listA.size)
    }
}
