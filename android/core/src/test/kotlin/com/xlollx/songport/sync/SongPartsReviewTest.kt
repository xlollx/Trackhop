package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.PairState
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * One song that is several tracks on the other service, chosen by hand ([SongParts]): there only with all of them, added
 * together and in order, taken off together; in a pair no track of it is copied back as a song of its own, and one of them
 * taken off by the person takes nothing else away. Invented songs, two or three services in memory.
 */
class SongPartsReviewTest {
    /** A personal server, which may give its songs new ids ([MemoryService.catalogue] says which it has). */
    private class Own(id: String) : MemoryService(id) {
        override val losesIds: Boolean get() = true
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> = catalogue.mapTo(HashSet()) { it.id }.let { known -> ids.filterTo(HashSet()) { it !in known } }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: MemoryService
    private lateinit var b: Own
    private lateinit var c: MemoryService
    private lateinit var engine: SyncEngine

    private fun t(id: String, title: String, ms: Long = 200_000, no: Int = 0) = Track(id = id, title = title, artists = listOf("Marrowbrook"), album = "Thin Weather", durationMs = ms, trackNo = no)
    private val whole = t("a-w", "Lantern Street / Copper Rain", 400_000)
    private val p1 = t("b-1", "Lantern Street", 190_000, 4)
    private val p2 = t("b-2", "Copper Rain", 210_000, 5)
    private fun other(side: String, n: Int) = t("$side-o$n", listOf("Harbour Glass", "Velvet Compass", "Orchard Signal", "Winter Almanac", "Paper Meridian", "Quiet Engine", "Saffron Tide", "Hollow Parade")[n])
    private val listA get() = a.lists["p"]!!
    private val listB get() = b.lists["p"]!!
    private fun ids(l: List<Track>) = l.map { it.id }

    @Before fun setUp() {
        com.xlollx.songport.Features.build = true
        com.xlollx.songport.shared.SigCache.clear()
        env = ContractEnv()
        a = MemoryService("spa"); b = Own("spb"); c = MemoryService("spc")
        Providers.testDoubles = listOf(a, b, c)
        engine = SyncEngine(env)
        a.lists["p"] = (0..3).map { other("a", it) }.toMutableList().also { it.add(2, whole) }
        b.lists["p"] = (0..3).map { other("b", it) }.toMutableList()
        a.catalogue += (0..7).map { other("a", it) } + whole + t("a-1", "Lantern Street", 190_000) + t("a-2", "Copper Rain", 210_000)
        b.catalogue += (0..7).map { other("b", it) } + p1 + p2
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); com.xlollx.songport.Features.build = false }

    private fun one(mirror: Boolean = false) = SyncJob("j", "One", PlaylistRef("spa", "p", "p"), PlaylistRef("spb", "p", "p"), mirrorRemovals = mirror).also { env.store.upsertJob(it) }
    private fun pair() {
        env.store.upsertJob(SyncJob("ab", "Pair", PlaylistRef("spa", "p", "p"), PlaylistRef("spb", "p", "p"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob("ba", "Pair ↔", PlaylistRef("spb", "p", "p"), PlaylistRef("spa", "p", "p"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
    }
    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { id -> engine.run(env.store.job(id)!!).also { assertTrue("$id: ${it.error}", it.ok) } } }
    /** The person's choice, as the review writes it. */
    private fun choose(from: String = "spa", song: Track = whole, to: String = "spb", tracks: List<Track> = listOf(p1, p2)) {
        val key = FileStore.cacheKey(from, song.id, to)
        env.store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, tracks.first().id, 1_000, Named.of(song), Named.of(tracks.first()), SongParts.chosen(tracks))))
        env.store.putMatches(mapOf(key to tracks.first().id))
    }
    private fun key() = FileStore.cacheKey("spa", whole.id, "spb")


    private fun partsNow() = SongParts.of(env.store.data, key()).map { it.id }

    /** Another playlist whose target holds another track of the same name: the chosen track must stay the chosen one. */
    @Test fun aTrackOfTheSameNameInAnotherPlaylistDoesNotTakeTheChosenOnesPlace() {
        val live = Track(id = "b-2x", title = "Copper Rain", artists = listOf("Marrowbrook"), album = "Live Rooms", durationMs = 260_000)
        b.catalogue += live
        a.lists["q"] = mutableListOf(other("a", 0), whole)
        b.lists["q"] = mutableListOf(other("b", 0), live)
        env.store.upsertJob(SyncJob("q", "Q", PlaylistRef("spa", "q", "q"), PlaylistRef("spb", "q", "q")))
        choose()
        val r = run("q").single()
        assertEquals("the person's choice", listOf("b-1", "b-2"), partsNow())
        assertTrue("b-2" in ids(b.lists["q"]!!))
    }

    /** The same title by the same artist under another id and of another length is not the song the choice was made for. */
    @Test fun anotherRecordingOfTheSameNameIsNotGivenTheChoice() {
        val liveWhole = Track(id = "a-w2", title = whole.title, artists = listOf("Marrowbrook"), album = "Live Rooms", durationMs = 655_000)
        a.catalogue += liveWhole
        a.lists["q"] = mutableListOf(other("a", 0), liveWhole)
        b.lists["q"] = mutableListOf(other("b", 0))
        env.store.upsertJob(SyncJob("q", "Q", PlaylistRef("spa", "q", "q"), PlaylistRef("spb", "q", "q")))
        choose()
        val r = run("q").single()
        assertEquals("nothing added without asking", listOf("b-o0"), ids(b.lists["q"]!!))
    }

    @Test fun aTrackSharedWithAnotherSongStaysWhenThatOneIsTakenOff() {
        listA += t("a-2", "Copper Rain", 210_000)
        pair(); choose(); repeat(3) { run("ab", "ba") }
        listA.removeAll { it.id == "a-2" }
        repeat(3) { run("ab", "ba") }
        assertTrue("b-2 stays: the song of two still needs it", "b-2" in ids(listB))
        assertTrue(whole.id in ids(listA)); assertTrue("b-1" in ids(listB))
        assertFalse("a-2" in ids(listA))
    }

    @Test fun aTrackSharedWithAnotherSongStaysWhenTheSongOfTwoIsTakenOff() {
        listA += t("a-2", "Copper Rain", 210_000)
        pair(); choose(); repeat(3) { run("ab", "ba") }
        listA.removeAll { it.id == whole.id }
        repeat(3) { run("ab", "ba") }
        assertTrue("b-2" in ids(listB)); assertTrue("a-2" in ids(listA))
        assertFalse(whole.id in ids(listA))
        assertFalse("b-1" in ids(listB))
        assertFalse("a-1" in ids(listA))
    }

    /** One way from the side with the two tracks, Mirror: the one song there is theirs. */
    @Test fun aMirrorFromTheSideOfTheTracks() {
        listB += listOf(p1, p2)
        env.store.upsertJob(SyncJob("m", "M", PlaylistRef("spb", "p", "p"), PlaylistRef("spa", "p", "p"), mirrorRemovals = true))
        choose()
        repeat(3) { run("m") }
        assertEquals(5, listA.size); assertTrue(whole.id in ids(listA))
        listB.removeAll { it.id == "b-1" }
        repeat(2) { run("m") }
        assertTrue(whole.id in ids(listA)); assertFalse("a-1" in ids(listA)); assertFalse("a-2" in ids(listA))
        listB.removeAll { it.id == "b-2" }
        repeat(2) { run("m") }
        assertFalse(whole.id in ids(listA))
    }

    /** The service takes the first track and then stops: the pair must end whole, with nothing copied back. */
    @Test fun stoppedHalfWayThePairEndsWhole() = runBlocking {
        pair(); choose()
        b.limitAfter = 1
        val r1 = engine.run(env.store.job("ab")!!)
        val r2 = engine.run(env.store.job("ba")!!)
        b.limitAfter = null
        repeat(3) { engine.run(env.store.job("ab")!!); engine.run(env.store.job("ba")!!) }
        assertEquals(5, listA.size); assertTrue(whole.id in ids(listA))
        assertEquals(listOf("b-1", "b-2"), ids(listB).filter { it in setOf("b-1", "b-2") })
        assertEquals(6, listB.size)
    }

    /** A listing that comes short once, on either side of a pair, takes nothing away. */
    @Test fun aShortListingTakesNothingAwayAndSaysNothing() = runBlocking {
        pair(); choose(); repeat(2) { run("ab", "ba") }
        b.shortReads.addLast(5)
        val r = engine.run(env.store.job("ab")!!)
        assertEquals("a page that did not come is no track taken off", emptyList<String>(), r.notes.filter { "parts_taken_off" in it })
        b.shortReads.clear()
        repeat(2) { engine.run(env.store.job("ba")!!); engine.run(env.store.job("ab")!!) }
        assertEquals(5, listA.size); assertEquals(6, listB.size); assertEquals(1, listB.count { it.id == "b-2" })
        b.shortReads.addLast(4)
        val r2 = engine.run(env.store.job("ba")!!)
        b.shortReads.clear()
        repeat(2) { engine.run(env.store.job("ab")!!); engine.run(env.store.job("ba")!!) }
        assertTrue(whole.id in ids(listA)); assertEquals(5, listA.size); assertEquals(6, listB.size)
    }

    /** Three services kept equal, two of them with the two tracks and no single one: nothing grows run after run. */
    @Test fun aMultiSyncWithTwoSidesOfTracksDoesNotGrow() {
        listB += listOf(p1, p2); choose()
        c.lists["p"] = ((0..3).map { other("c", it) } + t("c-1", "Lantern Street", 190_000) + t("c-2", "Copper Rain", 210_000)).toMutableList()
        c.catalogue += (0..7).map { other("c", it) } + t("c-1", "Lantern Street", 190_000) + t("c-2", "Copper Rain", 210_000)
        Nway.create(env, "Equal", listOf("spa", "spb", "spc").map { PlaylistRef(it, "p", "p") to true })
        fun all() = runBlocking { Nway.run(env, engine, env.store.data.groups.single()) }
        repeat(2) { all() }
        val after2 = Triple(ids(listA).sorted(), ids(listB).sorted(), ids(c.lists["p"]!!).sorted())
        repeat(4) { all() }
        val after6 = Triple(ids(listA).sorted(), ids(listB).sorted(), ids(c.lists["p"]!!).sorted())
        assertEquals(after2, after6)
        assertEquals("no track twice", after6.second.size, after6.second.toSet().size)
        assertTrue(whole.id in after6.first)
    }

    /** The choice changed to one track where the song was two, then an older file with the two is read: the newer word stays. */
    @Test fun anOlderChoiceOfTwoDoesNotComeBackOverTheNewerOne() {
        choose()
        val two = env.store.data.reviewDecisions.getValue(key())
        // the person now says: only the first track (as the review writes it through recordDecisions)
        env.store.recordDecisions(mapOf(key() to ReviewDecision(DecisionKind.MATCH, "b-1", 5_000, Named.of(whole), Named.of(p1))))
        val now = env.store.data.reviewDecisions.getValue(key())
        val merged = ReviewDecisions.merge(mapOf(key() to now), mapOf(key() to two))
        assertEquals(now, merged.values.single())
        // One chosen with this version on a device that never had the two: newer, it wins. From 2.5, which cannot say so, the two stay.
        val here = ReviewDecision(DecisionKind.MATCH, "b-1", 9_000, Named.of(whole), Named.of(p1), SongParts.said(listOf(p1)))
        assertEquals(here, ReviewDecisions.merge(mapOf(key() to here), mapOf(key() to two)).values.single())
        assertEquals(two, ReviewDecisions.merge(mapOf(key() to here.copy(tracks = emptyList())), mapOf(key() to two)).values.single())
    }

    private class Quiet(id: String) : MemoryService(id) {
        val asked = ArrayList<String>(); val hide = HashSet<String>()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { asked += tracks.map { it.id }; super.addTracks(ctx, playlistId, tracks.filter { it.id !in hide }) }
    }

    /** A service that takes a track and never lists it: a track of a song of two is asked for no more often than any other song. */
    @Test fun aTrackTakenAndNeverListedIsNotAskedForAgain() {
        for (mode in listOf("adds", "mirror", "pair")) {
            tearDown(); setUp()
            val q = Quiet("spb").also { it.lists.putAll(b.lists); it.catalogue += b.catalogue; it.hide += listOf("b-2", "b-o5") }
            Providers.testDoubles = listOf(a, q, c)
            listA += other("a", 5)
            val ids = if (mode == "pair") arrayOf("ab", "ba") else arrayOf("j")
            if (mode == "pair") pair() else one(mirror = mode == "mirror")
            choose()
            val notes = ArrayList<String>()
            repeat(6) { runBlocking { ids.forEach { id -> val r = engine.run(env.store.job(id)!!); notes += r.notes.filter { it.startsWith("note_parts") } } } }
            assertTrue("$mode: the track of a song of two is asked for more often than another song", q.asked.count { it == "b-2" } <= q.asked.count { it == "b-o5" })
            assertTrue("$mode: the song stays", whole.id in ids(listA))
            assertTrue("$mode: its first track stays", "b-1" in ids(q.lists["p"]!!))
        }
    }

    private fun q(aSong: Track, bSong: Track? = null) {
        if (a.catalogue.none { it.id == aSong.id }) a.catalogue += aSong
        a.lists["q"] = mutableListOf(other("a", 0), aSong); b.lists["q"] = listOfNotNull(other("b", 0), bSong).toMutableList()
        env.store.upsertJob(SyncJob("q", "Q", PlaylistRef("spa", "q", "q"), PlaylistRef("spb", "q", "q")))
    }

    /** The same recording back under a new id: the choice goes with it, as before. */
    @Test fun theSameRecordingUnderANewIdKeepsTheChoice() {
        choose(); q(whole.copy(id = "a-w2", durationMs = 401_000, album = "Best Of"))
        run("q")
        assertEquals(listOf("b-o0", "b-1", "b-2"), ids(b.lists["q"]!!))
        assertEquals(2, SongParts.of(env.store.data, FileStore.cacheKey("spa", "a-w2", "spb")).size)
    }

    @Test fun aLiveAlbumOrAnUnknownLengthIsAskedAbout() {
        choose()
        for (other in listOf(whole.copy(id = "a-w3", album = "Live at Harbour Hall"), whole.copy(id = "a-w4", durationMs = 0))) {
            q(other); run("q")
            assertFalse(env.store.hasDecision("spa", other.id, "spb"))
        }
    }

    /** The other way: a track of this playlist that has the name of one chosen elsewhere is a song of its own. */
    @Test fun fromTheSideOfTheTracksASameNamedOneIsNotTheChosenOne() {
        choose()
        val live = Track(id = "b-2x", title = "Copper Rain", artists = listOf("Marrowbrook"), album = "Live Rooms", durationMs = 260_000)
        b.catalogue += live
        b.lists["r"] = mutableListOf(other("b", 0), p1, live); a.lists["r"] = mutableListOf(other("a", 0))
        env.store.upsertJob(SyncJob("r", "R", PlaylistRef("spb", "r", "r"), PlaylistRef("spa", "r", "r")))
        run("r")
        assertEquals(listOf("b-1", "b-2"), partsNow())
    }

    /** A service that cannot say which ids are gone and lists the same recording under another one: nothing is added twice. */
    @Test fun whereNobodyCanTellTheVerySameRecordingStandsForIt() {
        val s = MemoryService("spb").also { it.lists.putAll(b.lists); it.catalogue += b.catalogue }
        Providers.testDoubles = listOf(a, s, c)
        one(); choose()
        s.lists["p"]!! += listOf(p1, p2.copy(id = "b-2r", durationMs = 210_400))
        assertEquals(0, run("j").single().added)
        assertEquals(listOf("b-1", "b-2r"), partsNow())
        // One of another length is another recording.
        s.lists["p"]!!.removeAll { it.id == "b-2r" }; s.lists["p"]!! += p2.copy(id = "b-2x", durationMs = 260_000); s.catalogue += p2.copy(id = "b-2r", durationMs = 210_400)
        run("j")
        assertTrue("b-2r" in ids(s.lists["p"]!!))
    }

    /** Taken off for good while a listing came short: said by the first run that sees it all, once, and never put back. */
    @Test fun aTrackTakenOffIsSaidOnceTheListingIsWhole() {
        pair(); choose(); repeat(2) { run("ab", "ba") }
        listB.removeAll { it.id == "b-2" }; listB += other("b", 4)
        b.shortReads.addLast(5)
        fun said(r: List<SyncReport>) = r.sumOf { x -> x.notes.count { "parts_taken_off" in it } }
        val short = said(run("ab"))
        b.shortReads.clear()
        val after = said(run("ab")) + said(run("ab"))
        assertEquals("once in all", 1, short + after)
        assertFalse("b-2" in ids(listB)); assertTrue(whole.id in ids(listA))
    }

    /** After a restore the automatic match of the first search may be back: the person's word beats it. */
    @Test fun aRestoredChoiceOfTwoBeatsAnAutomaticMatch() {
        choose()
        val decisions = env.store.data.reviewDecisions
        env.store.update { it.copy(matchCache = emptyMap(), autoMatches = emptyMap(), reviewDecisions = emptyMap()) }
        env.store.putMatches(mapOf(key() to "b-o1"), auto = true)
        env.store.update { it.copy(reviewDecisions = decisions) }
        assertEquals(listOf("b-1", "b-2"), partsNow())
        one(); run("j")
        assertTrue(ids(listB).containsAll(listOf("b-1", "b-2")))
        assertEquals("b-1", env.store.data.matchCache[key()])
        // A match the person made since is theirs.
        env.store.putMatches(mapOf(key() to "b-o1")); assertTrue(partsNow().isEmpty())
    }

    /** Offered, then the server numbered its songs anew: "Add both" adds them under the ids they have now. */
    @Test fun addBothAfterTheServerNumberedItsSongsAnew() = runBlocking {
        one()
        env.store.addReport(SyncReport("r", "j", "One", 1, 1, unmatched = listOf(whole.toString()), unmatchedTracks = listOf(whole), targetId = "p"))
        env.store.offerParts(mapOf(key() to PartsOffer(SongPart.of(whole), listOf(p1, p2).map(SongPart::of), listOf(4, 5), 1)))
        b.catalogue.removeAll { it.id == "b-1" || it.id == "b-2" }; b.catalogue += listOf(p1.copy(id = "b-1n"), p2.copy(id = "b-2n"))
        assertTrue(engine.takeOffer(key(), "r"))
        assertEquals(listOf("b-1n", "b-2n"), ids(listB).takeLast(2)); assertEquals(listOf("b-1n", "b-2n"), partsNow())
    }

    @Test fun addBothOfTracksThatAreGoneAddsNothing() = runBlocking {
        one()
        env.store.addReport(SyncReport("r", "j", "One", 1, 1, unmatched = listOf(whole.toString()), unmatchedTracks = listOf(whole), targetId = "p"))
        env.store.offerParts(mapOf(key() to PartsOffer(SongPart.of(whole), listOf(p1, p2).map(SongPart::of), listOf(4, 5), 1)))
        b.catalogue.removeAll { it.id == "b-2" }
        assertFalse(engine.takeOffer(key(), "r"))
        assertEquals(4, listB.size); assertTrue(env.store.data.partsOffers.isEmpty())
    }

    /** The playlist holds the whole song as one track of its own: the saved match says one thing, and is not written to and fro by each run. */
    @Test fun aWholeSongThatIsThereLeavesTheSavedMatchAlone() = runBlocking {
        val asOne = t("b-w", whole.title, 400_000)
        b.catalogue += asOne; listB += asOne
        one(); choose()
        repeat(2) { run("j") }
        val seen = LinkedHashSet<String?>(); val before = env.store.data.matchCache[key()]
        val watch = launch(kotlinx.coroutines.Dispatchers.Unconfined) { env.store.state.collect { seen += it.matchCache[key()] } }
        repeat(2) { run("j") }
        watch.cancel()
        assertEquals("the saved match at every moment of two runs", setOf(before), seen)
        assertEquals("the person's choice is kept", listOf("b-1", "b-2"), partsNow())
        assertEquals(1, listB.count { it.id == "b-w" }); assertEquals(0, listB.count { it.id == "b-1" || it.id == "b-2" })
    }
}
