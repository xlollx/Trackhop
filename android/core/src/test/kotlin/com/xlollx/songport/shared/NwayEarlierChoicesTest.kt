package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A playlist that had a sync of its own from the source of a multi sync joins the multi sync: what
 * the user chose there still holds ([HubChoices]). "ecs" is the source, "ect" the target, "ecu" another service.
 *
 * Songs 1 to 5 are the same on both. The target lacks 6 (ignored), has 7 under another name (chosen
 * by hand), 8 with another length (kept in the review), and its search has stopped giving 9 (a saved match).
 */
class NwayEarlierChoicesTest {
    private class S(id: String) : MemoryService(id) {
        val asked = ArrayList<String>()
        val hidden = HashSet<String>()
        override suspend fun search(ctx: Env, track: Track): List<Track> { asked += track.title; return super.search(ctx, track).filter { it.id !in hidden } }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val s = S("ecs")
    private val t = S("ect")
    private val u = S("ecu")
    private val plain = SyncJob(id = "plain", name = "Mix", source = PlaylistRef("ecs", "mix", "mix"), target = PlaylistRef("ect", "mix", "mix"))
    private lateinit var group: SharedGroup

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        engine = SyncEngine(env)
        s.catalogue += (1..9).map { Track("s$it", "Tune number $it", listOf("The Lanterns"), "Album", 200_000) }
        u.catalogue += (1..9).map { Track("u$it", "Tune number $it", listOf("The Lanterns"), "Album", 200_000) }
        t.catalogue += listOf(1, 2, 3, 4, 5, 9).map { Track("t$it", "Tune number $it", listOf("The Lanterns"), "Album", 200_000) }
        t.catalogue += Track("t7", "Quiet harbour", listOf("Paper Boats"), "Else", 150_000)
        t.catalogue += Track("t8", "Tune number 8", listOf("The Lanterns"), "Album", 212_000)
        s.lists["mix"] = s.catalogue.toMutableList()
        for (x in listOf(t, u)) { x.lists["mix"] = ArrayList(); x.lists["new"] = ArrayList() }
        Providers.testDoubles = listOf(s, t, u)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun run(job: SyncJob): SyncReport = runBlocking { engine.run(env.store.job(job.id)!!) }.also { assertTrue("${it.error}", it.ok) }

    /** The sync of its own, run, and everything it asked about settled. */
    private fun settledPlain() {
        env.store.upsertJob(plain)
        val r = run(plain)
        assertEquals(listOf("s6", "s7"), r.unmatchedTracks.map { it.id })
        assertEquals(listOf("s8"), r.reviewTracks.map { it.source.id })
        engine.ignore(plain, r.id, r.unmatchedTracks[0])
        runBlocking { engine.resolveManually(plain, r.id, r.unmatchedTracks[1], t.catalogue.first { it.id == "t7" }) }
        engine.confirmMatches(r.id, r.reviewTracks)
        t.hidden += "t9"
        run(plain).let { assertEquals(0, it.unmatched.size + it.reviewTracks.size); assertEquals(8, it.sourceCount) }
        t.asked.clear()
    }

    private fun multi(vararg more: Pair<PlaylistRef, Boolean>) {
        group = Nway.create(env, "Mix", listOf(PlaylistRef("ecs", "mix", "mix") to true, *more))
        sync()
    }

    private fun sync(): Map<String, SyncReport> = runBlocking { Nway.run(env, engine, group) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }.associateBy { it.jobId }
    private fun member(service: String) = Nway.members(env, group).first { it.playlist.provider == service }
    private fun on(x: S, list: String) = x.lists.getValue(list).map { it.id }.sorted()

    private fun joins(list: String, main: Boolean = false): SyncReport {
        Nway.add(env, group, PlaylistRef("ect", list, list), main)
        return sync().getValue(member("ect").down.id)
    }

    private val chosen = listOf("t1", "t2", "t3", "t4", "t5", "t7", "t8", "t9")

    private fun nothingAsked(r: SyncReport) {
        assertEquals("not found", emptyList<String>(), r.unmatchedTracks.map { it.title })
        assertEquals("to review", emptyList<String>(), r.reviewTracks.map { it.source.title })
        assertEquals("searched again", emptyList<String>(), t.asked.filter { it.last() in "6789" })
        assertEquals(8, r.sourceCount)
        assertEquals(1, r.ignored)
    }

    @Test fun whatWasChosenHoldsInTheMultiSync() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        val r = joins("mix")
        nothingAsked(r)
        assertEquals(0, r.added + r.removed)
        assertEquals(chosen, on(t, "mix"))
        assertTrue(env.logs.toString(), env.logs.any { "plan ready" in it && it.endsWith("kept out by an earlier choice 1") })
        // Run after run.
        repeat(2) { sync().getValue(member("ect").down.id).let { nothingAsked(it); assertEquals(0, it.added + it.removed) } }
    }

    @Test fun alsoWhereTheSyncWasDeletedFirst() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        env.store.deleteJob(plain.id)
        nothingAsked(joins("mix"))
        assertEquals(chosen, on(t, "mix"))
    }

    @Test fun anEmptyPlaylistGetsTheSongsChosen() {
        settledPlain()
        env.store.deleteJob(plain.id)
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        nothingAsked(joins("new"))
        assertEquals(chosen, on(t, "new"))
    }

    @Test fun aNewMultiSyncAndAnEqualMemberToo() {
        settledPlain()
        env.store.deleteJob(plain.id)
        group = Nway.create(env, "Mix", listOf(PlaylistRef("ecs", "mix", "mix") to true, PlaylistRef("ect", "new", "new") to true))
        nothingAsked(sync().getValue(member("ect").down.id))
        assertEquals(chosen, on(t, "new"))
        sync()
        assertEquals(chosen, on(t, "new"))
        assertEquals((1..9).map { "s$it" }, on(s, "mix"))
    }

    /** The owner's phone: the member's first run was made by 2.4.6, which searched everything again. */
    @Test fun aMemberThatAlreadySearchedThemAgainIsMended() {
        settledPlain()
        env.store.deleteJob(plain.id)
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        val kept = env.store.data
        val before = kept.copy(matchCache = kept.matchCache.filterKeys { !it.startsWith("ecs:") || !it.endsWith(">ect") }, ignoredTracks = emptySet(), reviewDecisions = emptyMap())
        env.store.update { before }
        joins("mix").let { r ->
            assertEquals(listOf("Tune number 6", "Tune number 7"), r.unmatchedTracks.map { it.title })
        }
        env.store.update { d ->
            d.copy(matchCache = d.matchCache + kept.matchCache, autoMatches = d.autoMatches + kept.autoMatches.filterKeys { it.startsWith("ecs:") }, ignoredTracks = kept.ignoredTracks, reviewDecisions = kept.reviewDecisions)
        }
        t.asked.clear()
        nothingAsked(sync().getValue(member("ect").down.id))
        assertEquals(chosen, on(t, "mix"))
    }

    @Test fun aChoiceMadeOnTheMemberWins() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        joins("mix")
        val down = member("ect").down
        val hub = SharedGroups.localTracks(env, group)
        fun song(n: Int) = hub.first { it.title == "Tune number $n" }
        // Another song for 7, and one after all for 6, which was ignored.
        t.catalogue += Track("t7b", "Quiet harbour, again", listOf("Paper Boats"), "Else", 150_000)
        t.catalogue += Track("t6", "Lamp six", listOf("Paper Boats"), "Else", 150_000)
        val last = env.store.job(down.id)!!.lastReportId!!
        runBlocking {
            engine.resolveManually(down, last, song(7), t.catalogue.first { it.id == "t7b" })
            engine.resolveManually(down, last, song(6), t.catalogue.first { it.id == "t6" })
        }
        engine.ignore(down, last, song(9))
        repeat(2) { assertEquals(0, sync().getValue(down.id).let { it.unmatched.size + it.reviewTracks.size + it.added }) }
        assertEquals("t7b", env.store.cachedMatch(SharedProvider.ID, song(7).id, "ect"))
        assertEquals("t6", env.store.cachedMatch(SharedProvider.ID, song(6).id, "ect"))
        assertTrue(env.store.isIgnored(SharedProvider.ID, song(9).id, "ect"))
        assertTrue(on(t, "mix").containsAll(listOf("t6", "t7b")))
    }

    /** Ignored elsewhere, and on the member's playlist all the same: an exact copy does not lose it. */
    @Test fun aSongTheTargetHasIsNotRemovedForAnIgnore() {
        settledPlain()
        env.store.deleteJob(plain.id)
        t.catalogue += Track("t6", "Tune number 6", listOf("The Lanterns"), "Album", 200_000)
        t.lists.getValue("mix") += t.catalogue.last()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        joins("mix")
        Nway.setKeepMine(env, member("ect"), false, asked = true)
        repeat(2) { assertEquals(0, sync().getValue(member("ect").down.id).removed) }
        assertEquals((chosen + "t6").sorted(), on(t, "mix"))
    }

    @Test fun nothingChangesForAnotherServiceNorWithoutAnEarlierSync() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        // Nothing said about "ecu": all nine arrive there.
        assertEquals((1..9).map { "u$it" }, on(u, "mix"))
        val gone = env.store.data.let { d -> d.copy(matchCache = d.matchCache.filterKeys { !it.endsWith(">ect") }, ignoredTracks = emptySet(), reviewDecisions = emptyMap(), jobs = d.jobs.filter { it.id != plain.id }) }
        env.store.update { gone }
        env.logs.clear()
        val r = joins("new")
        assertEquals(listOf("Tune number 6", "Tune number 7", "Tune number 9"), r.unmatchedTracks.map { it.title })
        assertEquals(listOf("Tune number 8"), r.reviewTracks.map { it.source.title })
        assertFalse(env.logs.toString(), env.logs.any { "settled before" in it || "earlier choice" in it })
    }

    /** What an old sync kept on itself alone is kept for the member too, unless another sync has a match for the song. */
    @Test fun theSyncsOwnIgnoredSongsAreHandedOver() {
        env.store.upsertJob(plain.copy(ignoredSourceIds = listOf("s6", "s1")))
        env.store.putMatches(mapOf(FileStore.cacheKey("ecs", "s1", "ect") to "t1"))
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        assertFalse(env.store.isIgnored("ecs", "s6", "ect"))
        Nway.add(env, group, PlaylistRef("ect", "mix", "mix"), false)
        env.store.deleteJob(plain.id)
        assertTrue(env.store.isIgnored("ecs", "s6", "ect"))
        assertFalse(env.store.isIgnored("ecs", "s1", "ect"))
        val r = sync().getValue(member("ect").down.id)
        assertFalse("Tune number 6" in r.unmatchedTracks.map { it.title })
        assertTrue("t1" in on(t, "mix"))
    }

    /** The song kept out is in the run by name, with the playlist it was ignored from; let in again, it is there at the next sync, and nothing else is forgotten. */
    @Test fun aSongKeptOutIsNamedAndCanBeLetInAgain() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        val r = joins("mix")
        val out = r.keptOut.single()
        assertEquals("Tune number 6", out.track.title); assertEquals(listOf("The Lanterns"), out.track.artists); assertEquals("ecs", out.service)
        val m = member("ect")
        val ids = r.keptOut.map { it.track.id } + SharedGroups.localTracks(env, group).first { it.title == "Tune number 1" }.id
        assertEquals("only what the choice keeps out", setOf(out.track.id), KeptOut.still(env, m, ids))
        // The service has it by now.
        t.catalogue += Track("t6", "Tune number 6", listOf("The Lanterns"), "Album", 200_000)
        assertTrue(6 !in sync().getValue(m.down.id).addedTracks.map { it.title.last().digitToInt() })
        val before = env.store.data
        assertTrue(KeptOut.letIn(env, m, out.track.id))
        assertFalse("once", KeptOut.letIn(env, m, out.track.id))
        assertEquals(emptySet<String>(), KeptOut.still(env, m, ids))
        assertEquals("no other choice is touched", before.matchCache, env.store.data.matchCache)
        assertEquals(before.reviewDecisions.filterKeys { "s6>" !in it }, env.store.data.reviewDecisions)
        val next = sync().getValue(m.down.id)
        assertEquals(listOf("t6"), next.addedTracks.map { it.id })
        assertEquals(0, next.ignored); assertTrue(next.keptOut.isEmpty())
        assertEquals((chosen + "t6").sorted(), on(t, "mix"))
    }

    /** Ignored in the multi sync's own review: said as such, and taken back the same way, also where only the sync itself keeps it. */
    @Test fun aSongIgnoredInTheMultiSyncItselfToo() {
        multi(PlaylistRef("ect", "mix", "mix") to false)
        val m = member("ect")
        val six = store(m).unmatchedTracks.first { it.title == "Tune number 6" }
        engine.ignore(m.down, store(m).id, six)
        fun last() = sync().getValue(m.down.id)
        last().keptOut.single().let { assertEquals(six.id, it.track.id); assertNull(it.service) }
        env.store.update { d -> d.copy(ignoredTracks = emptySet(), reviewDecisions = emptyMap()) }
        assertEquals("the sync alone keeps it", setOf(six.id), KeptOut.still(env, m, listOf(six.id)))
        assertTrue(KeptOut.letIn(env, m, six.id))
        last().let { assertEquals(0, it.ignored); assertTrue(it.unmatchedTracks.any { x -> x.id == six.id }) }
    }

    private fun store(m: Nway.Member) = env.store.report(env.store.job(m.down.id)!!.lastReportId!!)!!

    /** What the user chose is still told from what the engine found. */
    @Test fun eachStaysWhatItWas() {
        settledPlain()
        multi(PlaylistRef("ecu", "mix", "mix") to false)
        joins("mix")
        val hub = SharedGroups.localTracks(env, group).associateBy { it.title.last() }
        fun key(n: Char) = FileStore.cacheKey(SharedProvider.ID, hub.getValue(n).id, "ect")
        assertEquals(DecisionKind.MATCH, env.store.data.reviewDecisions[key('7')]?.kind)
        assertEquals(DecisionKind.KEEP, env.store.data.reviewDecisions[key('8')]?.kind)
        assertNull(env.store.data.reviewDecisions[key('9')])
        assertEquals(env.store.autoRevision("ecs:s9>ect"), env.store.autoRevision(key('9')))
        assertEquals("t9", env.store.data.matchCache[key('9')])
    }
}
