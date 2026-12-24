package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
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
 * #95 on a Jellyfin-like server: a scan of its library gives songs new ids, and a saved match is then
 * an id it answers 404 for. Adding one failed the block, the song counted as not found with nothing
 * in the log ("s!r!" chosen in the review came back not found; "failed a block of 25 (404) after
 * taking 3" on every run to Favourite tracks). The ids it no longer has are now searched again and
 * added in the same run, a song it refuses for another reason is rejected with its answer (never
 * "not found"), and a scan since the sync last looked has every saved match checked before adding.
 */
class RescannedServerTest {
    /**
     * A Jellyfin-like server: [lostIds] says which ids it no longer has (those not in its catalogue),
     * [lastScan] when it last scanned its library, and adding goes one id at a time, in order, as
     * for its favourites: the first id it no longer has answers 404 (what came before it stays), one
     * in [refusing] is refused with that answer.
     */
    class RescannedServer(id: String) : MemoryService(id) {
        override val losesIds: Boolean get() = true
        var scannedAt: Long? = 2_000L
        override suspend fun lastScan(ctx: Env): Long? = scannedAt
        /** Every id asked about, in order. */
        val asked = ArrayList<String>()
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> {
            asked += ids
            val known = catalogue.mapTo(HashSet()) { it.id }
            return ids.filterTo(LinkedHashSet()) { it !in known }
        }
        /** Songs the server has and its search does not give (#220): listed among their artist's only. */
        val unsearched = HashSet<String>()
        override suspend fun search(ctx: Env, track: Track): List<Track> = super.search(ctx, track).filter { it.id !in unsearched }
        override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = catalogue.filter { Matcher.isBy(names, it) }
        val refusing = HashMap<String, String>()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            addCalls++
            val list = lists.getOrPut(playlistId) { ArrayList() }
            val known = catalogue.mapTo(HashSet()) { it.id }
            for (t in tracks) {
                if (t.id !in known) throw ProviderException("$serviceId API 404: Item not found", code = 404)
                refusing[t.id]?.let { throw ProviderException("$serviceId API 403: $it", code = 403) }
                if (list.none { it.id == t.id }) list += t
            }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: RescannedServer

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = RescannedServer("jelly")
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun song(n: Int) = Track(id = "s$n", title = "Song $n", artists = listOf("Band"), durationMs = 200_000)
    private fun job(target: String = "t") =
        SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jelly", target, target)).also { env.store.upsertJob(it) }
    private fun key(id: String, target: String = "t") = FileStore.cacheKey("msrc", id, FileStore.matchTarget("jelly", target))
    private fun ids(target: String = "t") = dst.lists[target]!!.map { it.id }
    private fun run(target: String = "t") = runBlocking { SyncEngine(env).run(job(target)) }
    private fun scans() = env.keyValues(LIBRARY_SCANS)

    /** "s!r!", chosen by hand in the review as "Strange Request" (a search by its own names finds nothing), saved under [old]. */
    private val sir = Track(id = "x", title = "s!r!", artists = listOf("Band"), durationMs = 200_000)
    private val chosenSong = Track(id = "new", title = "Strange Request", artists = listOf("Band"), durationMs = 200_000)
    private fun choseSir(old: String = "old") {
        env.store.putMatches(mapOf(key("x") to old))
        env.store.recordDecisions(mapOf(key("x") to ReviewDecision(DecisionKind.MATCH, old, System.currentTimeMillis(), Named.of(sir), Named.of(chosenSong))))
    }

    private fun sirSetUp(onTarget: Boolean) {
        src.lists["p"] = mutableListOf(song(1), sir)
        dst.catalogue += song(1).copy(id = "d1")
        dst.catalogue += chosenSong
        dst.lists["t"] = if (onTarget) mutableListOf(song(1).copy(id = "d1"), chosenSong) else mutableListOf(song(1).copy(id = "d1"))
        env.store.putMatches(mapOf(key("s1") to "d1"))
        choseSir()
        // Checked today: the daily sample does not look, the addition finds the id gone.
        env.store.putIdCheck("jelly")
        runBlocking { assertTrue(dst.search(env, sir).isEmpty()) }
    }

    @Test fun aSongChosenInTheReviewWhoseIdChangedIsAddedInTheSameRun() {
        sirSetUp(onTarget = false)
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("d1", "new"), ids())
        assertEquals(1, r.added)
        // Not found, rejected: neither. The song is there.
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals(emptyList<Track>(), r.unmatchedTracks)
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertTrue("old" in dst.asked)
        // The match and the user's choice follow the song to its new id.
        assertEquals("new", env.store.cachedMatch("msrc", "x", "jelly"))
        val choice = env.store.data.reviewDecisions[key("x")]
        assertEquals(DecisionKind.MATCH, choice?.kind)
        assertEquals("new", choice?.track)
        assertTrue(r.notes.toString(), "note_lost_matches(jelly,1)" in r.notes)
        assertTrue(env.logs.toString(), env.logs.any { "no longer has 1 of the 1 track" in it && "Band – Strange Request" in it })
        // The next run finds it there: nothing tried again.
        val calls = dst.addCalls
        val again = run()
        assertEquals(0, again.added)
        assertEquals(calls, dst.addCalls)
        assertEquals(emptyList<String>(), again.unmatched)
    }

    /** #220: chosen by hand because the search does not give it. Under its new id too it is found among the artist's songs. */
    @Test fun aSongChosenByHandThatTheSearchDoesNotGiveIsFoundUnderItsNewId() {
        sirSetUp(onTarget = false)
        dst.unsearched += "new"
        assertEquals(emptyList<String>(), run().unmatched)
        assertEquals(listOf("d1", "new"), ids())
        assertEquals("new", env.store.data.reviewDecisions[key("x")]?.track)
    }

    @Test fun aSongChosenInTheReviewThatTheTargetListsUnderItsNewIdIsThere() {
        sirSetUp(onTarget = true)
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("d1", "new"), ids())
        assertEquals(0, r.added)
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals(emptyList<Track>(), r.unmatchedTracks)
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertEquals("new", env.store.cachedMatch("msrc", "x", "jelly"))
        assertEquals("new", env.store.data.reviewDecisions[key("x")]?.track)
        assertTrue(env.logs.toString(), env.logs.any { "1 there already" in it })
    }

    @Test fun aSongChosenInTheReviewFollowsItsNewIdAfterAScanBeforeAnythingIsAdded() {
        sirSetUp(onTarget = false)
        scans()["j>jelly"] = "1000"
        val r = run()
        assertEquals(listOf("d1", "new"), ids())
        assertEquals(1, r.added)
        // Checked before adding: no block failed.
        assertEquals(1, dst.addCalls)
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals("new", env.store.data.reviewDecisions[key("x")]?.track)
        assertEquals("2000", scans()["j>jelly"])
    }

    @Test fun aBlockOfFavouritesWithThreeLostIdsAddsTheOthersAndTheThreeFoundAgain() {
        val lost = setOf(5, 12, 20)
        val songs = (1..25).map(::song)
        src.lists["p"] = songs.toMutableList()
        dst.lists[MusicProvider.LIKED_ID] = ArrayList()
        // A scan gave three of them new ids; the matches saved before still name the old ones.
        songs.forEach { s -> dst.catalogue += s.copy(id = (if (s.id.drop(1).toInt() in lost) "n" else "d") + s.id) }
        env.store.putMatches(songs.associate { key(it.id, MusicProvider.LIKED_ID) to "d${it.id}" })
        env.store.putIdCheck("jelly")
        val r = run(MusicProvider.LIKED_ID)
        assertNull(r.error)
        val liked = ids(MusicProvider.LIKED_ID)
        assertEquals(25, liked.size)
        assertEquals(songs.map { s -> (if (s.id.drop(1).toInt() in lost) "n" else "d") + s.id }.toSet(), liked.toSet())
        assertEquals(25, r.added)
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertEquals(emptyList<String>(), r.notAdded)
        for (n in lost) assertEquals("ns$n", env.store.cachedMatch("msrc", "s$n", FileStore.matchTarget("jelly", MusicProvider.LIKED_ID)))
        assertTrue(dst.asked.containsAll(lost.map { "ds$it" }))
        assertTrue(r.notes.toString(), "note_lost_matches(jelly,3)" in r.notes)
        assertTrue(env.logs.toString(), env.logs.any { "failed a block of 25" in it })
        assertTrue(env.logs.toString(), env.logs.any { "no longer has 3 of the" in it && "3 found under a new id" in it })
        // The next run has nothing left to add, and nothing fails.
        val calls = dst.addCalls
        val again = run(MusicProvider.LIKED_ID)
        assertEquals(0, again.added)
        assertEquals(calls, dst.addCalls)
    }

    @Test fun aLostIdWhoseSongIsGoneIsNotFound() {
        src.lists["p"] = mutableListOf(song(1), song(2))
        dst.catalogue += song(1).copy(id = "d1")
        dst.lists["t"] = ArrayList()
        env.store.putMatches(mapOf(key("s1") to "d1", key("s2") to "d2"))
        env.store.putIdCheck("jelly")
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("d1"), ids())
        assertEquals(1, r.added)
        assertEquals(listOf("Band – Song 2"), r.unmatched)
        assertEquals(listOf("s2"), r.unmatchedTracks.map { it.id })
        assertEquals(emptyMap<String, String>(), r.rejected)
        assertNull(env.store.cachedMatch("msrc", "s2", "jelly"))
    }

    @Test fun aSongTheServerRefusesIsRejectedWithItsAnswerApartFromTheNotFound() {
        src.lists["p"] = (1..3).map(::song).toMutableList()
        (1..3).forEach { dst.catalogue += song(it).copy(id = "ds$it") }
        dst.lists["t"] = ArrayList()
        dst.refusing["ds2"] = "Forbidden"
        val r = run()
        assertNull(r.error)
        assertEquals(listOf("ds1", "ds3"), ids())
        assertEquals(2, r.added)
        assertEquals(mapOf("s2" to "jelly API 403: Forbidden"), r.rejected)
        assertEquals(emptyList<String>(), r.unmatched)
        assertEquals(listOf("s2"), r.unmatchedTracks.map { it.id })
        assertTrue(r.notes.toString(), "note_rejected_adds(1,jelly,Band – Song 2: jelly API 403: Forbidden)" in r.notes)
        assertTrue(env.logs.toString(), env.logs.any { "rejected 1 track when added (\"jelly API 403: Forbidden\"): Band – Song 2" in it })
        // A song the server has: never lost, never searched again.
        assertEquals(emptyList<String>(), dst.asked.filter { it == "ds1" })
        assertTrue(SyncLog.end(r).let { "nf=0" in it && "rejected=1" in it })
    }

    private fun savedSetUp(gone: Set<Int> = emptySet()) {
        val songs = (1..12).map(::song)
        src.lists["p"] = songs.toMutableList()
        dst.lists["t"] = ArrayList()
        songs.forEach { s -> dst.catalogue += s.copy(id = (if (s.id.drop(1).toInt() in gone) "n" else "d") + s.id) }
        // Matched by another sync to the same server: about to be added from saved matches.
        env.store.putMatches(songs.associate { key(it.id) to "d${it.id}" })
    }

    @Test fun aScanSinceTheSyncLastLookedChecksEverySavedMatchBeforeAdding() {
        savedSetUp(gone = setOf(4, 9))
        env.store.putIdCheck("jelly")
        scans()["j>jelly"] = "1000"
        val r = run()
        assertNull(r.error)
        assertEquals((1..12).map { "ds$it" }.toSet(), dst.asked.toSet())
        assertEquals((1..12).map { (if (it == 4 || it == 9) "n" else "d") + "s$it" }.toSet(), ids().toSet())
        assertEquals(12, r.added)
        assertEquals(1, dst.addCalls)
        assertEquals("ns4", env.store.cachedMatch("msrc", "s4", "jelly"))
        assertTrue(r.notes.toString(), "note_lost_matches(jelly,2)" in r.notes)
        assertEquals("2000", scans()["j>jelly"])
    }

    @Test fun theSameScanLeavesTheDailySample() {
        savedSetUp()
        scans()["j>jelly"] = "2000"
        run()
        assertEquals(LostMatches.SAMPLE, dst.asked.size)
    }

    @Test fun theSameScanCheckedTodayAsksNothing() {
        savedSetUp()
        env.store.putIdCheck("jelly")
        scans()["j>jelly"] = "2000"
        val r = run()
        assertEquals(emptyList<String>(), dst.asked)
        assertEquals(12, r.added)
    }

    @Test fun theFirstLookNotesTheScanAndAsksNoMore() {
        savedSetUp()
        env.store.putIdCheck("jelly")
        run()
        assertEquals(emptyList<String>(), dst.asked)
        assertEquals("2000", scans()["j>jelly"])
    }

    @Test fun aServerThatCannotTellLeavesTheScanToTheNextRun() {
        val server = object : MemoryService("jelly") {
            override val losesIds: Boolean get() = true
            override suspend fun lastScan(ctx: Env): Long? = 2_000L
        }
        Providers.testDoubles = listOf(src, server)
        src.lists["p"] = (1..3).map(::song).toMutableList()
        (1..3).forEach { server.catalogue += song(it).copy(id = "ds$it") }
        server.lists["t"] = ArrayList()
        env.store.putMatches((1..3).associate { key("s$it") to "ds$it" })
        scans()["j>jelly"] = "1000"
        val r = runBlocking { SyncEngine(env).run(job()) }
        assertNull(r.error)
        assertEquals(3, r.added)
        assertEquals("1000", scans()["j>jelly"])
        assertFalse(env.logs.any { "no longer has" in it })
    }
}
