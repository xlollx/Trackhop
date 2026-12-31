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
class SongPartsTest {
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

    // ------------------------------------------------------------------ one way

    @Test fun addedTogetherInOrderAndInTheSongsPlace() {
        one(); choose()
        val r = run("j").single()
        assertEquals(listOf("b-o0", "b-o1", "b-o2", "b-o3", "b-1", "b-2"), ids(listB))
        assertEquals(2, r.added)
        assertTrue(r.unmatchedTracks.isEmpty() && r.reviewTracks.isEmpty())
        assertEquals("nothing more on the next run", 0, run("j").single().added)
        assertEquals(6, listB.size)
    }

    @Test fun twoNewSongsKeepTheSourcesOrderAroundIt() {
        b.lists["p"] = ArrayList()
        one(); choose(); run("j")
        assertEquals(listOf("b-o0", "b-o1", "b-1", "b-2", "b-o2", "b-o3"), ids(listB))
    }

    @Test fun thereOnlyWithAllOfItsTracks() {
        listB += p1
        one(mirror = true); choose()
        assertEquals(1, run("j").single().added)
        assertTrue(ids(listB).containsAll(listOf("b-1", "b-2")))
        // An ordinary sync follows the source: a track taken off by hand is put back, as any other.
        listB.removeAll { it.id == "b-1" }
        assertEquals(1, run("j").single().added)
        assertEquals(6, listB.size)
    }

    @Test fun mirrorTakesBothOffWithTheSongAndNeverBefore() {
        one(mirror = true); choose(); run("j")
        repeat(2) { assertEquals(0, run("j").single().removed) }
        listA.removeAll { it.id == whole.id }
        assertEquals(2, run("j").single().removed)
        assertEquals(4, listB.size)
    }

    @Test fun aTrackThatIsAlsoAnotherSongOfTheSourceStays() {
        listA += t("a-2", "Copper Rain", 210_000)
        one(mirror = true); choose(); run("j")
        assertEquals("once for both", 1, listB.count { it.id == "b-2" })
        listA.removeAll { it.id == whole.id }
        run("j")
        assertTrue("b-2" in ids(listB) && "b-1" !in ids(listB))
    }

    @Test fun oneTrackRefusedLeavesNoHalfSong() {
        b.refuseIds = setOf("b-2")
        one(); choose()
        val r = run("j").single()
        assertEquals(listOf("b-o0", "b-o1", "b-o2", "b-o3"), ids(listB))
        assertEquals(0, r.added)
        assertEquals(listOf(whole.id), r.unmatchedTracks.map { it.id })
        assertTrue(whole.id in r.rejected)
    }

    @Test fun thePreviewSaysBothAndSoDoesOneOfAPlaylistStillToBeMade() = runBlocking {
        one(); choose()
        assertEquals(listOf("b-1", "b-2"), engine.plan(env.store.job("j")!!, createTarget = false, interactive = true).toAdd.map { it.id })
        env.store.upsertJob(SyncJob("n", "New", PlaylistRef("spa", "p", "p"), PlaylistRef("spb", null, "Made")))
        val plan = engine.plan(env.store.job("n")!!, createTarget = false, interactive = true)
        assertEquals(listOf("b-o0", "b-o1", "b-1", "b-2", "b-o2", "b-o3"), plan.toAdd.map { it.id })
        assertTrue(plan.unmatched.isEmpty())
    }

    @Test fun keepTheOrderPutsItsTracksWhereTheSongIs() {
        b.lists["p"] = mutableListOf(other("b", 3), p2, other("b", 0), p1, other("b", 1), other("b", 2))
        val moved = ArrayList<List<String>>()
        val ordered = object : MemoryService("spb") {
            override val canReorder: Boolean get() = true
            override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { moved += ordered.map { it.id }; lists[playlistId] = ordered.toMutableList() }
        }.also { it.lists.putAll(b.lists); it.catalogue += b.catalogue }
        Providers.testDoubles = listOf(a, ordered)
        env.store.upsertJob(one().copy(keepOrder = true)); choose()
        run("j")
        assertEquals(listOf("b-o0", "b-o1", "b-1", "b-2", "b-o2", "b-o3"), ids(ordered.lists["p"]!!))
        assertEquals(1, moved.size)
    }

    // ------------------------------------------------------------------ two ways

    @Test fun aPairCopiesNoTrackBackAsASongOfItsOwn() {
        pair(); choose()
        repeat(3) { run("ab", "ba") }
        assertEquals(5, listA.size); assertEquals(6, listB.size)
        assertFalse(ids(listA).any { it == "a-1" || it == "a-2" })
        run("ba", "ab")
        assertEquals(5, listA.size); assertEquals(6, listB.size)
    }

    @Test fun oneTrackTakenOffTakesNothingElseAndIsNotPutBack() {
        pair(); choose(); repeat(2) { run("ab", "ba") }
        listB.removeAll { it.id == "b-2" }
        val first = run("ab", "ba")
        assertTrue(whole.id in ids(listA))
        assertFalse("b-2" in ids(listB)); assertTrue("b-1" in ids(listB))
        assertEquals("said once", 1, first.sumOf { r -> r.notes.count { it.startsWith("note_parts_taken_off") } })
        repeat(2) { assertEquals(0, run("ab", "ba").sumOf { r -> r.notes.count { it.startsWith("note_parts_taken_off") } }) }
        assertTrue(whole.id in ids(listA)); assertEquals(5, listB.size)
        // The other one too: now the song has left.
        listB.removeAll { it.id == "b-1" }
        repeat(2) { run("ab", "ba") }
        assertFalse(whole.id in ids(listA)); assertEquals(4, listB.size)
    }

    @Test fun theWayBackFirstChangesNothingOfThat() {
        pair(); choose(); repeat(2) { run("ab", "ba") }
        listB.removeAll { it.id == "b-1" }
        repeat(3) { run("ba", "ab") }
        assertTrue(whole.id in ids(listA)); assertEquals(listOf("b-2"), ids(listB).filter { it in setOf("b-1", "b-2") })
        listB += p1
        repeat(2) { run("ba", "ab") }
        assertEquals(6, listB.size); assertEquals(5, listA.size)
    }

    @Test fun theSongTakenOffTakesBoth() {
        pair(); choose(); repeat(2) { run("ab", "ba") }
        listA.removeAll { it.id == whole.id }
        repeat(2) { run("ba", "ab") }
        assertEquals(listOf("b-o0", "b-o1", "b-o2", "b-o3"), ids(listB).sorted())
        assertEquals(4, listA.size)
    }

    @Test fun chosenInAPairThatRanAlready() {
        // What 2.5.0 left: the song not found, and the two tracks copied to the other side as songs of their own.
        listB += listOf(p1, p2)
        pair(); run("ab", "ba")
        assertTrue(ids(listA).containsAll(listOf("a-1", "a-2")))
        val before = ids(listA)
        choose()
        repeat(3) { run("ab", "ba") }
        assertEquals("nothing leaves for a choice", before, ids(listA))
        assertEquals(6, listB.size)
    }

    /** Both ways at once: "A / B" is two there, and a medley of there is two here: the links need room for both. */
    @Test fun songsOfSeveralTracksOnEitherSide() {
        val medley = t("b-m", "Quiet Engine / Saffron Tide", 400_000)
        listB += medley; b.catalogue += medley
        listA += listOf(other("a", 5), other("a", 6))
        pair(); choose(); choose("spb", medley, "spa", listOf(other("a", 5), other("a", 6)))
        repeat(3) { run("ab", "ba") }
        assertEquals(7, listA.size); assertEquals(7, listB.size)
        listB.removeAll { it.id == "b-2" }; listA.removeAll { it.id == "a-o6" }
        repeat(3) { run("ab", "ba") }
        assertEquals(6, listA.size); assertEquals(6, listB.size)
        assertTrue(whole.id in ids(listA)); assertTrue("b-m" in ids(listB))
        listB.removeAll { it.id == "b-m" }
        repeat(2) { run("ab", "ba") }
        assertFalse("a-o5" in ids(listA)); assertTrue(whole.id in ids(listA))
    }

    // ------------------------------------------------------------------ a multi sync

    private fun multi() {
        c.lists["p"] = (0..3).map { other("c", it) }.toMutableList()
        c.catalogue += (0..7).map { other("c", it) } + t("c-w", whole.title, 400_000) + t("c-1", "Lantern Street", 190_000) + t("c-2", "Copper Rain", 210_000)
        Nway.create(env, "Equal", listOf("spa", "spb", "spc").map { PlaylistRef(it, "p", "p") to true })
    }
    private fun all() = runBlocking { Nway.run(env, engine, env.store.data.groups.single()) }.also { l -> assertTrue(l.joinToString { "${it.jobName}: ${it.error}" }, l.all { it.ok }) }

    @Test fun aMultiSyncHasItOnceInItsList() {
        // The two tracks are on the server's playlist already, as songs of their own for whoever does not know.
        listB += listOf(p1, p2); choose(); multi()
        repeat(3) { all() }
        assertEquals(5, listA.size); assertEquals(6, listB.size)
        assertEquals(listOf("c-o0", "c-o1", "c-o2", "c-o3", "c-w"), ids(c.lists["p"]!!).sorted())
        listB.removeAll { it.id == "b-2" }
        repeat(2) { all() }
        assertEquals(5, listA.size); assertEquals(5, listB.size); assertEquals(5, c.lists["p"]!!.size)
        listB.removeAll { it.id == "b-1" }
        repeat(2) { all() }
        assertEquals(4, listA.size); assertEquals(4, listB.size); assertEquals(4, c.lists["p"]!!.size)
    }

    // ------------------------------------------------------------------ a server that numbers its songs anew

    private fun renumber(lost: Set<String> = emptySet()) {
        fun of(t: Track) = t.copy(id = "n" + t.id)
        val songs = b.catalogue.filter { it.id !in lost }.map(::of); b.catalogue.clear(); b.catalogue += songs
        b.lists["p"] = listB.filter { it.id !in lost }.map(::of).toMutableList()
    }

    @Test fun numberedAnewItsTracksAreFoundByTheirOwnNames() {
        one(mirror = true); choose(); run("j"); renumber()
        val r = run("j").single()
        assertEquals(0, r.added + r.removed)
        assertEquals(listOf("nb-1", "nb-2"), SongParts.of(env.store.data, key()).map { it.id })
        pair(); repeat(2) { run("ab", "ba") }; val lists = ids(listA) to ids(listB)
        renumber(); repeat(2) { run("ab", "ba") }
        assertEquals(lists.first, ids(listA)); assertEquals(6, listB.size)
    }

    @Test fun aTrackTheServerHasNoMoreIsAskedAboutAndNothingLeaves() {
        for (two in listOf(false, true)) {
            tearDown(); setUp()
            val ids = if (two) arrayOf("ab", "ba") else arrayOf("j")
            if (two) pair() else one(mirror = true)
            choose(); repeat(2) { run(*ids) }
            b.catalogue.removeAll { it.id == "b-2" }; listB.removeAll { it.id == "b-2" }
            repeat(2) {
                val r = run(*ids)
                assertEquals("two=$two", listOf(whole.id), r.flatMap { it.reviewTracks }.map { it.source.id })
                assertTrue(r.first().notes.any { it.startsWith("note_parts_gone") })
            }
            assertTrue("b-1" in ids(listB)); assertTrue(whole.id in ids(listA)); assertEquals(5, listA.size)
            // "It is right": the song is the one track left, and nothing is asked any more.
            val rep = env.store.data.reports.first { it.reviewTracks.isNotEmpty() }
            engine.confirmMatches(rep.id, rep.reviewTracks)
            assertTrue(run(*ids).all { it.reviewTracks.isEmpty() })
            assertTrue("b-1" in ids(listB)); assertEquals(5, listA.size)
        }
    }

    // ------------------------------------------------------------------ the review's hand

    @Test fun chosenInTheReviewAddsBothAndRemembers() = runBlocking {
        val job = one(mirror = true)
        val r = run("j").single()
        assertEquals(listOf(whole.id), r.unmatchedTracks.map { it.id })
        engine.resolveManually(job, r.id, whole, listOf(p1, p2))
        assertTrue(ids(listB).containsAll(listOf("b-1", "b-2")))
        assertTrue(env.store.report(r.id)!!.unmatchedTracks.isEmpty())
        repeat(2) { val n = run("j").single(); assertEquals(0, n.added + n.removed); assertTrue(n.unmatchedTracks.isEmpty()) }
        // Changed for one track: the others leave.
        engine.replaceMatch(job, null, MatchReview(whole, p1, 1.0), listOf(p1))
        assertFalse("b-2" in ids(listB)); assertTrue("b-1" in ids(listB))
        assertTrue(SongParts.of(env.store.data, key()).isEmpty())
        engine.replaceMatch(job, null, MatchReview(whole, p1, 1.0), listOf(p1, p2))
        assertTrue(ids(listB).containsAll(listOf("b-1", "b-2")))
        // "Not this": both leave, and the song is not looked for again.
        engine.discardMatches(job, null, listOf(MatchReview(whole, p1, 1.0)))
        assertEquals(4, listB.size)
        assertEquals(0, run("j").single().added)
    }

    @Test fun refusedInTheReviewItAddsNeither() {
        val job = one(); val r = run("j").single()
        b.refuseIds = setOf("b-2")
        try { runBlocking { engine.resolveManually(job, r.id, whole, listOf(p1, p2)) }; throw AssertionError("not refused") } catch (e: ProviderException) { }
        catch (e: com.xlollx.songport.model.TracksRefused) { throw AssertionError("a refusal the screens do not know") }
        assertEquals(4, listB.size)
        assertEquals(1, env.store.report(r.id)!!.unmatchedTracks.size)
        assertTrue(SongParts.of(env.store.data, key()).isEmpty())
    }

    // ------------------------------------------------------------------ files and other versions

    @Test fun aFileOf250ReadsAsBeforeAndWritesNoWordOfIt() {
        val old = """{"matchCache":{"spa:x>spb":"y"},"reviewDecisions":{"spa:x>spb":{"kind":"MATCH","track":"y","at":5}},"pairStates":{"k":{"a":"spa|p","b":"spb|p","links":{"x":"y"},"at":3}}}"""
        val d = json.decodeFromString(StoreData.serializer(), old)
        assertEquals("y", d.reviewDecisions.values.single().track)
        assertEquals(listOf("x" to "y"), d.pairStates.values.single().pairs)
        val again = json.encodeToString(StoreData.serializer(), d)
        listOf("\"tracks\"", "\"more\"", "\"partsTold\"", "\"parts\"").forEach { assertFalse(it, it in again) }
    }

    @kotlinx.serialization.Serializable private data class Choice250(val kind: DecisionKind, val track: String? = null, val at: Long, val source: Named? = null, val chosen: Named? = null)

    @Test fun aFileOf260KeepsTheFirstTrackFor250() {
        choose()
        val said = json.encodeToString(ReviewDecision.serializer(), env.store.data.reviewDecisions.getValue(key()))
        assertEquals("b-1", json.decodeFromString(Choice250.serializer(), said).track)
        assertEquals("b-1", env.store.data.matchCache[key()])
    }

    @Test fun choicesGoOnlyToWhoReadsThem() {
        choose()
        val mine = mapOf(whole.id to env.store.data.reviewDecisions.getValue(key()))
        assertTrue(ReviewDecisions.toJson(mine, several = false).isEmpty())
        val there = ReviewDecisions.parse(ReviewDecisions.toJson(mine), 2_000)
        assertEquals(listOf("b-1", "b-2"), there.getValue(whole.id).tracks.map { it.id })
        // The first track alone, from a version that knows one track: the several stay. Said by one that knows them: it is one.
        val one = ReviewDecision(DecisionKind.MATCH, "b-1", 9_000)
        assertEquals(mine, ReviewDecisions.merge(mine, mapOf(whole.id to one)))
        assertEquals(mine, ReviewDecisions.merge(mapOf(whole.id to one), mine))
        val said = one.copy(tracks = listOf(SongPart("b-1")))
        assertEquals(said, ReviewDecisions.merge(mine, mapOf(whole.id to said)).values.single())
    }

    @Test fun aStateRoomForBothWaysReadsAsItWasWritten() {
        val st = PairState("a", "b", mapOf("w" to "1"), more = mapOf("w" to listOf("2")), partsTold = setOf("2"))
        assertEquals(st, json.decodeFromString(PairState.serializer(), json.encodeToString(PairState.serializer(), st)))
        assertEquals(listOf("w" to "1", "w" to "2"), st.pairs)
        assertEquals(listOf("w" to "1"), st.only { _, y -> y != "2" }.pairs)
    }
}
