package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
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

/** A split done without asking ([PartsOffers.byItself]): on the person's own server only, with every proof, listed, and undone without a trace. */
class PartsByThemselvesTest {
    private class Shop(id: String) : MemoryService(id) {
        var refuses: String? = null
        var noRemovals = false
        var whileAdding: suspend () -> Unit = {}
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            whileAdding()
            if (tracks.any { it.id == refuses }) throw IllegalStateException("not this one")
            super.addTracks(ctx, playlistId, tracks)
        }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            if (noRemovals) throw java.io.IOException("away")
            super.removeTracks(ctx, playlistId, tracks)
        }
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').containsAll(words) }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop

    private fun t(id: String, title: String, seconds: Int, no: Int = 0) = Track(id = id, title = title, artists = listOf("Marrowbrook"), album = "Thin Weather", durationMs = seconds * 1000L, trackNo = no)
    private val whole = t("a-w", "Lantern Street / Copper Rain", 401)
    private val parts = listOf(t("b-1", "Lantern Street", 190, 4), t("b-2", "Copper Rain", 210, 5))
    private fun other(side: String, n: Int) = t("$side-o$n", listOf("Harbour Glass", "Velvet Compass", "Orchard Signal", "Winter Almanac", "Paper Anchor", "Salt Meadow", "Quiet Engine", "Amber Hallway")[n], 200 + n)
    private val listA get() = a.lists["p"]!!
    private val listB get() = b.lists["p"]!!
    private fun ids(l: List<Track>) = l.map { it.id }

    @Before fun setUp() = start("spa", "jellyfin")
    private fun start(from: String, to: String) {
        com.xlollx.songport.Features.build = true
        com.xlollx.songport.shared.SigCache.clear()
        env = ContractEnv()
        a = Shop(from); b = Shop(to)
        Providers.testDoubles = listOf(a, b)
        a.lists["p"] = (0..7).map { other("a", it) }.toMutableList(); b.lists["p"] = (0..7).map { other("b", it) }.toMutableList()
        a.catalogue += listA; b.catalogue += listB
        a.catalogue += whole; listA.add(2, whole); b.catalogue += parts
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); com.xlollx.songport.Features.build = false }

    private fun one() = SyncJob("j", "One", PlaylistRef(a.serviceId, "p", "p"), PlaylistRef(b.serviceId, "p", "p")).also { env.store.upsertJob(it) }
    private fun run(id: String = "j"): SyncReport = runBlocking { SyncEngine(env).run(env.store.job(id)!!) }.also { assertTrue("${it.error}", it.ok) }
    private fun quiet(r: SyncReport) = assertEquals("${r.jobName}: ${r.addedTracks} ${r.removedTracks}", 0, r.added + r.removed)
    private fun undo(key: String) = runBlocking { SyncEngine(env).undoOffer(key) }
    private fun asks() = PartsOffers.all(env.store.data).size
    private fun done() = PartsOffers.applied(env.store.data)

    @Test fun onAnOwnServerItIsDoneListedAndUndone() {
        one()
        val r = run()
        assertEquals(listOf("b-1", "b-2"), ids(r.addedTracks)); assertTrue(r.unmatchedTracks.isEmpty())
        assertTrue(r.notes.toString(), r.notes.any { "note_parts_by_itself" in it || "by itself" in it })
        assertEquals(0, asks())
        val (key, o) = done().single()
        assertEquals(listOf(4, 5), o.numbers); assertEquals(mapOf("p" to listOf("b-1", "b-2")), o.added)
        run().let { quiet(it); assertTrue(it.unmatchedTracks.isEmpty()) }
        // Shown as found, not as chosen by the person, until they choose it.
        fun kept(d: com.xlollx.songport.data.StoreData) = SavedMatches.entries(d).single { it.sourceId == "a-w" }
        assertEquals(SavedMatches.Kind.AUTO, kept(env.store.data).kind); assertEquals(listOf("b-1", "b-2"), kept(env.store.data).parts.map { it.id })
        assertEquals(SavedMatches.Kind.CHOSEN, kept(env.store.data.let { d -> d.copy(reviewDecisions = d.reviewDecisions.mapValues { (_, v) -> v.copy(at = v.at + 60_000) }) }).kind)
        assertEquals(2, undo(key))
        assertEquals(8, listB.size); assertTrue(done().isEmpty()); assertEquals(0, undo(key))
        // Never done again, nor proposed; the song is one not found, as before.
        repeat(2) { run().let { quiet(it); assertEquals(listOf("a-w"), ids(it.unmatchedTracks)) }; env.store.forgetMisses(env.store.job("j")!!, listOf("a-w")) }
        assertEquals(0, asks()); assertTrue(done().isEmpty()); assertEquals(9, listA.size)
    }

    @Test fun alwaysAskMe() {
        env.store.updateSettings { it.copy(askParts = true) }
        one()
        assertEquals(0, run().added); assertEquals(1, asks()); assertTrue(done().isEmpty())
    }

    @Test fun onAStreamingServiceItAsks() {
        start("spa", "spb"); one()
        assertEquals(0, run().added); assertEquals(1, asks())
    }

    @Test fun withoutTheTracksPlacesItAsks() {
        b.catalogue.removeAll { it.id == "b-1" || it.id == "b-2" }; b.catalogue += parts.map { it.copy(trackNo = 0) }
        one()
        assertEquals(0, run().added); assertEquals(1, asks())
    }

    @Test fun severalSongsThatAreOneTrackAreAskedAboutOnAServerToo() {
        a.catalogue.remove(whole); listA.remove(whole); b.catalogue.removeAll { it in parts }
        val mine = parts.mapIndexed { i, p -> p.copy(id = "a-${i + 1}") }
        a.catalogue += mine; listA += mine; b.catalogue += whole.copy(id = "b-w")
        one()
        assertEquals(0, run().added); assertEquals(1, asks()); assertTrue(done().isEmpty())
    }

    @Test fun aRefusedOneIsNeverDone() {
        env.store.updateSettings { it.copy(askParts = true) }
        one(); run()
        SyncEngine(env).refuseOffer(PartsOffers.all(env.store.data).single().second.key)
        env.store.updateSettings { it.copy(askParts = false) }
        env.store.forgetMisses(env.store.job("j")!!, listOf("a-w"))
        assertEquals(0, run().added); assertTrue(done().isEmpty())
    }

    @Test fun aTrackThatWasThereStaysAfterTheUndo() {
        listB += parts[0]
        one()
        assertEquals(listOf("b-2"), ids(run().addedTracks))
        assertEquals(1, undo(done().single().first))
        assertTrue("b-1" in ids(listB)); assertFalse("b-2" in ids(listB))
    }

    @Test fun aTrackThatAnotherSongIsIsNeverTaken() {
        val alone = t("a-l", "Lantern Street", 190); a.catalogue += alone; listA += alone
        one()
        assertEquals(listOf("b-1"), ids(run().addedTracks)); assertTrue(done().isEmpty())
    }

    @Test fun twoCopiesOfTheSongTakeTheTracksOnce() {
        val twin = whole.copy(id = "a-w2", album = "Best Of"); a.catalogue += twin; listA += twin
        one()
        assertEquals(listOf("b-1", "b-2"), ids(run().addedTracks)); assertEquals(1, done().size)
        quiet(run()); assertEquals(10, listB.size)
    }

    /** The undo of one kept in two-way sync never reads as the person's removal. */
    @Test fun undoneInATwoWayPairTheSongStaysOnItsSide() {
        env.store.upsertJob(SyncJob("j", "There", PlaylistRef("spa", "p", "p"), PlaylistRef("jellyfin", "p", "p"), linkedJobId = "k", twoWayRemovals = true))
        env.store.upsertJob(SyncJob("k", "Back", PlaylistRef("jellyfin", "p", "p"), PlaylistRef("spa", "p", "p"), linkedJobId = "j", twoWayRemovals = true))
        run("j"); run("k")
        assertEquals(listOf("b-1", "b-2"), ids(listB).takeLast(2)); assertEquals(9, listA.size)
        repeat(2) { quiet(run("j")); quiet(run("k")) }
        assertEquals(2, undo(done().single().first))
        repeat(3) { quiet(run("j")); quiet(run("k")) }
        assertTrue("a-w" in ids(listA)); assertEquals(9, listA.size); assertEquals(8, listB.size)
    }

    @Test fun aMirrorTakesItOutWithTheSong() {
        one().let { env.store.upsertJob(it.copy(mirrorRemovals = true)) }
        run(); assertEquals(10, listB.size)
        listA.removeAll { it.id == "a-w" }
        assertEquals(2, run().removed); assertEquals(8, listB.size)
    }

    @Test fun inAMultiSyncItIsOneEntryAndTheUndoRemovesNothingElsewhere() {
        Nway.create(env, "Equal", listOf(PlaylistRef("spa", "p", "p") to true, PlaylistRef("jellyfin", "p", "p") to true))
        fun all() = runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) }.onEach { assertTrue("${it.error}", it.ok) }
        all()
        assertEquals(listOf("b-1", "b-2"), ids(listB).takeLast(2)); assertEquals(9, listA.size)
        repeat(2) { all().forEach(::quiet) }
        done().forEach { undo(it.first) }
        assertEquals(8, listB.size)
        repeat(3) { all().forEach(::quiet) }
        assertEquals(9, listA.size); assertTrue("a-w" in ids(listA)); assertEquals(8, listB.size)
    }

    /** A preview adds nothing: what the person then puts there is theirs, and an undo leaves it. */
    @Test fun aPreviewClaimsNoTrack() {
        val j = one()
        runBlocking { SyncEngine(env).plan(j, interactive = true) }
        assertEquals(8, listB.size); assertTrue(done().single().second.added.isEmpty())
        listB += parts
        assertEquals(0, undo(done().single().first)); assertEquals(10, listB.size)
    }

    @Test fun theRunAfterAPreviewSaysItToo() {
        val j = one()
        runBlocking { SyncEngine(env).plan(j, interactive = true) }
        val r = run()
        assertEquals(2, r.added); assertEquals(1, r.notes.count { "parts_by_itself" in it || "by itself" in it })
        assertEquals(listOf("b-1", "b-2"), done().single().second.added["p"])
    }

    @Test fun aTrackTheServerRefusesIsNotClaimed() {
        one(); b.refuses = "b-2"
        runBlocking { SyncEngine(env).run(env.store.job("j")!!) }
        val there = ids(listB).filter { it.startsWith("b-") && !it.startsWith("b-o") }
        assertEquals(there, done().single().second.added["p"].orEmpty())
    }

    /** While a run goes on, or with the server away, the undo changes nothing at all. */
    @Test fun anUndoThatCannotBeWholeChangesNothing() {
        env.store.upsertJob(SyncJob("j", "There", PlaylistRef("spa", "p", "p"), PlaylistRef("jellyfin", "p", "p"), linkedJobId = "k", twoWayRemovals = true))
        env.store.upsertJob(SyncJob("k", "Back", PlaylistRef("jellyfin", "p", "p"), PlaylistRef("spa", "p", "p"), linkedJobId = "j", twoWayRemovals = true))
        run("j"); run("k"); run("j")
        val key = done().single().first
        val before = env.store.data
        b.noRemovals = true
        assertTrue(runCatching { undo(key) }.isFailure)
        b.noRemovals = false
        env.store.data.let { assertEquals(before.partsOffers, it.partsOffers); assertEquals(before.reviewDecisions, it.reviewDecisions); assertEquals(before.pairStates, it.pairStates); assertEquals(before.matchCache[key], it.matchCache[key]) }
        val more = other("a", 0).copy(id = "a-n", title = "Night Ferry"); a.catalogue += more; listA += more; b.catalogue += more.copy(id = "b-n")
        var busy: Result<Int>? = null
        b.whileAdding = { busy = runCatching { SyncEngine(env).undoOffer(key) } }
        run("j")
        assertTrue("$busy", busy!!.isFailure); assertEquals(1, done().size)
        b.whileAdding = {}
        repeat(2) { quiet(run("k")); quiet(run("j")) }
        assertEquals(2, undo(key))
        repeat(2) { quiet(run("j")); quiet(run("k")) }
        assertEquals(10, listA.size); assertEquals(9, listB.size)
    }

    /** Out of the playlist as they did not play ([PlaysAgain]): back by the person's yes alone, also when they are one song. */
    private fun takeOut(vararg ids: String) {
        PlaysAgain.remember(env, b.id, "p", "p", parts.filter { it.id in ids }.map { it to 8 }, removed = true)
        listB.removeAll { it.id in ids }
    }

    @Test fun tracksTakenOutAsTheyDidNotPlayStayOut() {
        for (gone in listOf(listOf("b-1", "b-2"), listOf("b-1"), listOf("b-2"))) for (mirror in listOf(false, true)) {
            tearDown(); start("spa", "jellyfin")
            one().let { env.store.upsertJob(it.copy(mirrorRemovals = mirror)) }
            assertEquals(2, run().added)
            takeOut(*gone.toTypedArray())
            val r = run()
            assertEquals("$gone $mirror", 0, r.added + r.removed); assertEquals(10 - gone.size, listB.size)
            env.store.update { it.copy(pairStates = emptyMap(), presentUnlisted = emptyMap(), reports = emptyList()) }
            val later = run()
            assertEquals("$gone $mirror, nothing known of the last run: ${ids(later.addedTracks)}", 0, later.added)
            assertTrue(later.notes.toString(), later.notes.any { "taken_out" in it || "taken out" in it })
        }
    }

    @Test fun oneWithATrackTakenOutIsNeitherDoneNorOffered() {
        listB += parts[0]; takeOut("b-1")
        one()
        assertEquals(0, run().added); assertTrue(done().isEmpty()); assertEquals(0, asks()); assertEquals(8, listB.size)
    }

    /** The undo list goes with a backup. */
    @Test fun keptByABackup() {
        one(); run()
        val kept = PartsOffers.kept(env.store.data.partsOffers)
        assertEquals(1, kept.size); assertTrue(kept.values.single().applied > 0)
    }
}
