package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An exact copy asked for by a script on a playlist that has songs of its own (2.5.0): they stay until the user says they may go. */
class NwayUnconfirmedExactTest {
    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val a = MemoryService("nua")
    private val b = MemoryService("nub")

    private fun song(s: MemoryService, n: Int) = s.catalogue.first { it.title == "Song $n" }
    private fun songs(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun group() = env.store.data.groups.single()
    private fun draft() = NwayEdit.draftOf(group(), Nway.members(env, group()))
    private fun copy() = Nway.members(env, group()).single { it.playlist.provider == b.id }.down
    private fun run(): SyncReport = runBlocking { Nway.run(env, engine, group()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }.single { it.jobId == copy().id }

    /** [b]'s playlist, with its own songs 11 and 12, an exact copy of [a]'s, as [asked] says; or [mode]. */
    private fun multi(asked: Boolean?, mode: NwayEdit.Mode = NwayEdit.Mode.EXACT) = NwayEdit.create(env, NwayEdit.Draft("Mix",
        NwayEdit.Item(a.id, "mix", "mix", mode = NwayEdit.Mode.TWO_WAY), listOf(NwayEdit.Item(b.id, "mix", "mix", mode = mode, asked = asked))))

    /** The way of [b]'s playlist changed, as the page and the API do it. */
    private fun way(mode: NwayEdit.Mode, asked: Boolean? = null) = draft().let { d ->
        assertTrue(env.store.commit { NwayEdit.applied(it, group().id, d.copy(targets = d.targets.map { t -> t.copy(mode = mode, asked = asked) })) })
    }

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        env = ContractEnv()
        engine = SyncEngine(env)
        for ((s, p) in listOf(a to "a", b to "b")) s.catalogue += (1..20).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
        a.lists["mix"] = (1..8).map { song(a, it) }.toMutableList()
        b.lists["mix"] = listOf(1, 2, 3, 11, 12).map { song(b, it) }.toMutableList()
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() {
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    /** Whoever asked with nobody to confirm: the songs of the source arrive, those only the copy has stay, run after run, and the report says so. */
    @Test fun whatOnlyThePlaylistHasStaysUntilConfirmed() {
        multi(asked = false)
        repeat(3) {
            val r = run()
            assertEquals((1..8).toList() + listOf(11, 12), songs(b))
            assertEquals(2, r.heldBack)
            assertTrue(r.notes.toString(), r.notes.any { it == "note_multi_exact_unconfirmed(2,${b.displayName})" })
        }
        // What the source removes goes: that is no song of the playlist's own.
        a.lists["mix"]!!.removeAll { it.id == "a3" }
        run()
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8, 11, 12), songs(b))
        // Seen in the preview, and confirmed there.
        val plan = runBlocking { engine.plan(copy(), createTarget = false, interactive = true) }
        assertEquals(setOf("b11", "b12"), plan.toRemove.map { it.id }.toSet())
        assertTrue(plan.removalsNeedConfirmation)
        run()
        assertTrue("a preview alone confirms nothing", 11 in songs(b))
        env.store.confirmRemovals(copy().id, plan.toRemove.map { it.id })
        run()
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8), songs(b))
        // Asked once: from then on an exact copy like any other.
        assertFalse(copy().unconfirmedExact)
        b.lists["mix"]!! += song(b, 13)
        run()
        assertEquals(listOf(1, 2, 4, 5, 6, 7, 8), songs(b))
    }

    /** A playlist with nothing of its own needs no answer: it is an exact copy from its first run on. */
    @Test fun aPlaylistWithNothingOfItsOwnIsAnExactCopyAtOnce() {
        b.lists["mix"] = listOf(1, 2).map { song(b, it) }.toMutableList()
        multi(asked = false)
        run()
        assertFalse(copy().unconfirmedExact)
        b.lists["mix"]!! += song(b, 13)
        assertEquals(0, run().heldBack)
        assertEquals((1..8).toList(), songs(b))
    }

    /** The service sent a part of it: nothing of its own was listed, and yet it counts two songs more. That confirms nothing. */
    @Test fun aPlaylistThatCountsMoreThanItListsConfirmsNothing() {
        multi(asked = false)
        b.shortReads += 3
        run()
        assertTrue(copy().unconfirmedExact)
        assertEquals(2, run().heldBack)
        assertEquals((1..8).toList() + listOf(11, 12), songs(b))
    }

    /** Asked and answered on a page or in the app: as before. */
    @Test fun whoWasAskedGetsAnExactCopyAtOnce() {
        multi(asked = true)
        run()
        assertEquals((1..8).toList(), songs(b))
    }

    /** Whoever forgets to say whether the user was asked has not asked, however the playlist becomes an exact copy. */
    @Test fun whoSaysNothingHasNotAsked() {
        multi(asked = null)
        assertTrue(copy().unconfirmedExact)
        run()
        assertTrue(11 in songs(b))
        val member = { Nway.members(env, group()).single { it.playlist.provider == b.id } }
        // Its additions kept for a while, then an exact copy again: nobody confirmed anything meanwhile.
        way(NwayEdit.Mode.KEEP); assertFalse(copy().unconfirmedExact)
        way(NwayEdit.Mode.EXACT); assertTrue(copy().unconfirmedExact)
        Nway.setKeepMine(env, member(), true); Nway.setKeepMine(env, member(), false)
        assertTrue(copy().unconfirmedExact)
        run()
        assertTrue(11 in songs(b))
        // Two-way for a while: the same.
        way(NwayEdit.Mode.TWO_WAY); way(NwayEdit.Mode.EXACT)
        assertTrue(copy().unconfirmedExact)
        // Saved again as it is, one that was agreed to stays agreed to.
        way(NwayEdit.Mode.EXACT, asked = true); way(NwayEdit.Mode.EXACT)
        assertFalse(copy().unconfirmedExact)
        // A target that takes the place of another one.
        assertTrue(env.store.commit { NwayEdit.applied(it, group().id, draft().let { d -> d.copy(targets = d.targets.map { t -> t.copy(downId = null, playlistId = "other") }) }) })
        assertTrue(copy().unconfirmedExact)
    }

    /**
     * Nothing waits in a run where another rule keeps the playlist's own songs, and that is no answer
     * from the user: they are like songs of the source that were not found, or the playlist came back empty.
     */
    @Test fun aRunThatKeepsThemForAnotherReasonConfirmsNothing() {
        // Songs of the source not on the service, and two of the playlist's own that are like them.
        for (n in listOf(21, 22)) {
            a.catalogue += Track("a$n", "Night Train Home $n", listOf("The Travellers"), "Album", 200_000)
            a.lists["mix"]!! += a.catalogue.last()
            b.lists["mix"]!! += Track("own$n", "Night Train Home $n", listOf("The Travellers"), "Other Album", 230_000)
        }
        b.lists["mix"]!!.removeAll { it.id == "b11" || it.id == "b12" }
        multi(asked = false)
        val r = run()
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_removals_kept_lookalike(2") })
        assertTrue("still to confirm", copy().unconfirmedExact)
        // The source loses them: they are only the playlist's own, and wait.
        a.lists["mix"]!!.removeAll { it.id == "a21" || it.id == "a22" }
        val next = run()
        assertEquals(2, next.heldBack); assertEquals(2, b.lists["mix"]!!.count { it.id.startsWith("own") })
    }

    @Test fun aPlaylistThatCameBackEmptyConfirmsNothing() {
        multi(asked = false)
        val own = ArrayList(b.lists["mix"]!!)
        b.lists["mix"]!!.clear()
        run()
        assertTrue(copy().unconfirmedExact)
        b.lists["mix"]!! += own.filter { t -> b.lists["mix"]!!.none { it.id == t.id } }
        assertEquals(2, run().heldBack)
        assertTrue(11 in songs(b) && 12 in songs(b))
    }

    /** The way changed later: the same; confirmed afterwards, or no longer an exact copy, the mark goes. */
    @Test fun theWayChangedByAScript() {
        multi(asked = null, mode = NwayEdit.Mode.KEEP)
        run()
        way(NwayEdit.Mode.EXACT, asked = false)
        run()
        assertEquals((1..8).toList() + listOf(11, 12), songs(b))
        // Another change of the multi sync, and the same thing asked again: it still waits.
        assertTrue(env.store.commit { NwayEdit.applied(it, group().id, draft().copy(name = "Other")) })
        way(NwayEdit.Mode.EXACT, asked = false)
        assertTrue(copy().unconfirmedExact)
        way(NwayEdit.Mode.KEEP)
        assertFalse(copy().unconfirmedExact)
        way(NwayEdit.Mode.EXACT, asked = false)
        way(NwayEdit.Mode.EXACT, asked = true)
        assertFalse(copy().unconfirmedExact)
        run()
        assertEquals((1..8).toList(), songs(b))
        // One that was agreed to is not asked about again by a script that repeats itself.
        way(NwayEdit.Mode.EXACT, asked = false)
        assertFalse(copy().unconfirmedExact)
    }

    /** Handed over to a server, the question goes along; a multi sync with nothing to ask is handed over as before. */
    @Test fun aHandOverTakesTheQuestionAlong() {
        multi(asked = false)
        fun body() = HandOver.groupBody(group(), Nway.members(env, group()), HandOver.Plan.Group(mapOf(a.id to a.id, b.id to b.id))).toString()
        assertTrue(body(), body().contains("\"way\":\"exact\",\"confirm\":false"))
        way(NwayEdit.Mode.EXACT, asked = true)
        assertFalse(body(), body().contains("confirm"))
    }
}
