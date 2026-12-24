package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.NwayEdit.Item
import com.xlollx.songport.shared.NwayEdit.Mode
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.providers.Why
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The multi sync's editor of 2.5.0 ([NwayForm]): "Copy from one" or "Keep them equal" over the draft
 * the engine saves. A multi sync made before opens as what it is and, saved untouched, is the same.
 */
class NwayFormTest {
    private lateinit var env: ContractEnv
    private val a = MemoryService("nfa")
    private val b = MemoryService("nfb")
    private val c = MemoryService("nfc")
    private val all = listOf(a, b, c)
    private fun ref(s: MemoryService, list: String = "mix") = PlaylistRef(s.id, list, list)
    private fun item(s: MemoryService, mode: Mode = Mode.KEEP, list: String? = "mix") = Item(s.id, list, list.orEmpty(), mode = mode)
    private fun ways(f: NwayForm) = f.items.map { it.provider to it.mode }

    @Before fun setUp() {
        Features.build = true
        env = ContractEnv()
        for (s in all) { s.lists["mix"] = ArrayList(); s.lists["other"] = ArrayList() }
        Providers.testDoubles = all
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false }

    /** Every way three playlists can be together, saved before 2.5.0: what it opens as, and nothing changed when saved as it is. */
    @Test fun everyMultiSyncOpensAsWhatItIsAndSavedUntouchedIsTheSame() {
        for (ways in listOf(Mode.EXACT, Mode.KEEP, Mode.TWO_WAY).let { m -> m.flatMap { x -> m.map { y -> listOf(Mode.TWO_WAY, x, y) } } }) for (first in 0..2) {
            env.store.update { it.copy(jobs = emptyList(), groups = emptyList()) }
            // The source is not always the first of the list.
            val order = ways.drop(1).toMutableList().also { it.add(first, Mode.TWO_WAY) }
            val g = Nway.create(env, "Mix", all.mapIndexed { i, s -> ref(s) to (order[i] == Mode.TWO_WAY) })
            all.forEachIndexed { i, s -> if (order[i] == Mode.EXACT) Nway.setKeepMine(env, Nway.members(env, g).first { it.playlist.provider == s.id }, false) }
            val group = env.store.data.groups.single()
            val members = Nway.members(env, group)
            val form = NwayForm.of(NwayEdit.draftOf(group, members))
            val main = order.count { it == Mode.TWO_WAY }
            assertEquals("$order", if (main == 1) NwayKind.FROM_ONE else if (main == 3) NwayKind.EQUAL else NwayKind.MIXED, form.kind)
            assertEquals(form.kind, NwayKind.of(members))
            assertEquals(main > 1, form.equal)
            val draft = form.draft("Mix")
            assertEquals("$order", emptyList<NwayEdit.Change>(), NwayEdit.changes(group, members, draft))
            val d = env.store.data
            assertSame("$order", d, NwayEdit.applied(d, group.id, draft))
        }
    }

    @Test fun copyFromOneStartsFromOneAndTheOthersReceive() {
        var f = NwayForm.new()
        assertNull(f.start)
        assertEquals(NwayEdit.Missing.SOURCE, NwayEdit.missing(f.draft("Mix")))
        f = f.startingFrom(item(a)).plus(item(b)).plus(item(c))
        assertEquals(listOf(a.id to Mode.TWO_WAY, b.id to Mode.KEEP, c.id to Mode.KEEP), ways(f))
        assertEquals(NwayKind.FROM_ONE, f.kind)
        assertEquals(a.id, f.draft("Mix").source!!.provider)
        assertNull(NwayEdit.missing(f.draft("Mix")))
        // Another start from outside takes its place; one that is in already trades places, and the old one keeps its songs.
        assertEquals(listOf(a.id, b.id, c.id), f.startingFrom(item(a, list = "other")).items.map { it.provider })
        assertEquals("other", f.startingFrom(item(a, list = "other")).start!!.playlistId)
        assertEquals(listOf(c.id to Mode.TWO_WAY, a.id to Mode.KEEP, b.id to Mode.KEEP), ways(f.startingFrom(f.items[2])))
        // One that cannot be written to does not stay to receive.
        val friends = f.startingFrom(item(a, list = "other").copy(owned = false))
        assertEquals("a friend's playlist gives its songs", null, NwayEdit.problem(env, friends.draft("Mix")))
        assertEquals(listOf(c.id to Mode.TWO_WAY, b.id to Mode.KEEP), ways(friends.startingFrom(friends.items[2], env)))
        assertSame("the same one again changes nothing", f, f.startingFrom(f.items[0]))
    }

    @Test fun theOtherChoiceTakesNothingFromAnyone() {
        val one = NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT), item(c, Mode.KEEP)), false)
        val equal = one.withEqual(true)
        assertEquals(NwayKind.EQUAL, equal.kind)
        assertEquals(listOf(a.id, b.id, c.id), equal.items.map { it.provider })
        // Back to "Copy from one": the first starts, the others receive and keep what the user added. Never an exact copy, which removes.
        val back = equal.withEqual(false)
        assertEquals(listOf(a.id to Mode.TWO_WAY, b.id to Mode.KEEP, c.id to Mode.KEEP), ways(back))
        // A playlist that receives as an exact copy goes on as it was.
        val mixed = NwayForm(listOf(item(a, Mode.EXACT), item(b, Mode.TWO_WAY), item(c, Mode.TWO_WAY)), true)
        assertEquals(listOf(b.id to Mode.TWO_WAY, a.id to Mode.EXACT, c.id to Mode.KEEP), ways(mixed.withEqual(false)))
        assertSame(one, one.withEqual(false))
        // One nobody but its owner writes to can't be one of the equals: it stays, and why it can't is said.
        val friends = NwayForm(listOf(item(a, Mode.TWO_WAY).copy(owned = false), item(b), item(c)), false).withEqual(true, env)
        assertEquals(Why.NOT_YOURS, NwayEdit.problem(env, friends.draft("Mix"))!!.why)
        // Left with one that gives, where a change is saved at once: "Copy from one" again.
        assertEquals(NwayKind.FROM_ONE, equal.without(0).without(0).settled().kind)
    }

    @Test fun likedSongsThatCannotSendOnlyReceiveAmongEquals() {
        val liked = Item(b.id, MusicProvider.LIKED_ID, "Liked", mode = Mode.KEEP)
        assertFalse(Mode.TWO_WAY in NwayEdit.modes(b.id, MusicProvider.LIKED_ID))
        val f = NwayForm(listOf(item(a, Mode.TWO_WAY), item(c)), false).withEqual(true).plus(liked)
        assertEquals(NwayKind.MIXED, f.kind)
        assertEquals(listOf(liked), f.receiving)
        assertEquals(listOf(liked), NwayForm(listOf(item(a, Mode.TWO_WAY), liked), false).withEqual(true).receiving)
    }

    @Test fun oneAnswerChangesOnePlaylist() {
        val one = NwayForm(listOf(item(a, Mode.TWO_WAY), item(b), item(c)), false)
        // "It reaches all the others", said of one that receives: it and the start update each other, the third goes on receiving.
        val mixed = one.withMode(1, Mode.TWO_WAY)
        assertTrue(mixed.equal)
        assertEquals(NwayKind.MIXED, mixed.kind)
        assertEquals(listOf(a.id, b.id), mixed.updating.map { it.provider })
        // An exact copy is still "Copy from one".
        assertEquals(NwayKind.FROM_ONE, one.withMode(1, Mode.EXACT).kind)
        // Fewer than two that update each other: nothing to keep equal.
        assertTrue(mixed.withMode(1, Mode.KEEP).needsEquals)
        assertTrue(mixed.without(0).needsEquals)
        assertFalse(mixed.needsEquals)
        // The first of the list gone or receiving, the next one is what the engine starts from.
        val three = one.withEqual(true)
        assertEquals(b.id, three.without(0).draft("Mix").source!!.provider)
        assertEquals(b.id, three.withMode(0, Mode.KEEP).draft("Mix").source!!.provider)
        assertNull(NwayEdit.missing(three.withMode(0, Mode.KEEP).draft("Mix")))
    }

    /** Two exact copies made by a script wait for a yes: the one the user is told about gets it, the other goes on waiting whatever else is saved. */
    @Test fun aYesIsForThePlaylistItNames() {
        val g = NwayEdit.create(env, NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT).copy(asked = false), item(c, Mode.EXACT).copy(asked = false)), false).draft("Mix"))
        fun members() = Nway.members(env, g)
        fun down(s: MemoryService) = members().single { it.playlist.provider == s.id }.down
        assertTrue(down(b).unconfirmedExact && down(c).unconfirmedExact)
        fun save(what: (NwayForm) -> NwayForm) = runBlocking { NwayEdit.change(env, g) { d -> what(NwayForm.of(d)).draft(d.name) } }
        save { it }
        assertTrue(down(b).unconfirmedExact && down(c).unconfirmedExact)
        save { f -> f.agreed(down(b).id) }
        assertFalse(down(b).unconfirmedExact); assertTrue(down(c).unconfirmedExact)
    }

    /** A yes to the question is for the playlists that become exact copies by this save; without one they wait, however often the answer changes. */
    @Test fun onlyAYesLetsTheSongsOfANewExactCopyGo() {
        val g = NwayEdit.create(env, NwayForm(listOf(item(a, Mode.TWO_WAY), item(b), item(c, Mode.EXACT)), false).let { it.answered(true) }.draft("Mix"))
        fun members() = Nway.members(env, g)
        fun down(s: MemoryService) = members().single { it.playlist.provider == s.id }.down
        fun waits(s: MemoryService) = members().single { it.playlist.provider == s.id }.toConfirm
        assertFalse("agreed to when it was made", waits(c))
        fun save(yes: Boolean, what: (NwayForm) -> NwayForm) {
            val next = what(NwayForm.of(NwayEdit.draftOf(g, members())))
            val changes = next.changes(g, members(), "Mix")
            assertTrue(env.store.commit { d -> NwayEdit.applied(d, g.id, next.answered(yes, changes).draft("Mix")) })
        }
        fun NwayForm.way(s: MemoryService, m: Mode) = withMode(items.indexOfFirst { it.provider == s.id }, m)
        // Asked about nothing, and saved: it waits, and there and back does not make it a yes.
        repeat(2) { save(false) { it.way(b, Mode.EXACT) }; assertTrue(waits(b)); save(false) { it.way(b, Mode.KEEP) }; assertFalse(waits(b)) }
        save(false) { it.way(b, Mode.EXACT) }
        // A yes to another save says nothing about it: only what becomes an exact copy by that save was named.
        save(true) { it.way(c, Mode.KEEP) }
        assertTrue(waits(b))
        save(true) { it.way(c, Mode.EXACT) }
        assertTrue(waits(b)); assertFalse(waits(c))
        save(false) { it.way(b, Mode.KEEP) }
        val form = NwayForm.of(NwayEdit.draftOf(g, members())).way(b, Mode.EXACT)
        assertEquals(listOf(b.id), form.losing(form.changes(g, members(), "Mix")).map { it.provider })
        save(true) { it.way(b, Mode.EXACT) }
        assertFalse(waits(b)); assertFalse(down(b).unconfirmedExact)
        // A new playlist has nothing to ask about.
        assertTrue(NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT, list = null)), false).losing().isEmpty())
    }

    @Test fun aNewPlaylistIsAmongEqualsButNeverWhatTheEngineStartsFrom() {
        val f = NwayForm(emptyList(), true).plus(item(a, list = null)).plus(item(b)).plus(item(c))
        assertEquals(3, f.updating.size)
        assertEquals(b.id, f.draft("Mix").source!!.provider)
        assertNull(NwayEdit.missing(f.draft("Mix")))
        assertEquals(b.id, f.withEqual(false).start!!.provider)
    }

    @Test fun anotherPlaylistGoesTheSameWay() {
        val f = NwayForm(listOf(item(a, Mode.TWO_WAY), item(b, Mode.EXACT)), false)
        assertEquals(Mode.EXACT, f.replaced(1, item(b, list = "other")).items[1].mode)
        assertEquals("a liked list is never an exact copy", Mode.KEEP, f.replaced(1, Item(c.id, MusicProvider.LIKED_ID, "Liked")).items[1].mode)
    }

    @Test fun whatSavingBringsIsSaid() {
        val g = Nway.create(env, "Mix", listOf(ref(a) to true, ref(b) to false, ref(c) to false))
        val members = Nway.members(env, g)
        val f = NwayForm.of(NwayEdit.draftOf(g, members))
        fun said(x: NwayForm) = NwayForm.consequences(x.changes(g, members, "Mix"))
        assertEquals(emptySet<NwayForm.Consequence>(), said(f))
        assertEquals(setOf(NwayForm.Consequence.MERGES), said(f.withEqual(true)))
        assertEquals(setOf(NwayForm.Consequence.REMOVES), said(f.withMode(1, Mode.EXACT)))
        val equal = Nway.create(env, "Equal", all.map { ref(it) to true })
        val em = Nway.members(env, equal)
        val whole = NwayForm.of(NwayEdit.draftOf(equal, em))
        val changes = whole.withEqual(false).changes(equal, em, "Equal")
        assertEquals(setOf(NwayForm.Consequence.STOPS), NwayForm.consequences(changes))
        // Among equals the engine's own first playlist is no news; one that only received until now is said.
        assertEquals(listOf(a.id to NwayEdit.Change.Kind.REMOVED), whole.without(0).changes(equal, em, "Equal").map { it.item.provider to it.kind })
        val swapped = f.withEqual(true).withMode(0, Mode.KEEP).changes(g, members, "Mix")
        assertEquals(setOf(a.id to Mode.TWO_WAY, b.id to Mode.KEEP, c.id to Mode.KEEP), swapped.map { it.item.provider to it.was }.toSet())
        // "Copy from one" from a playlist of outside: one line for it, and nothing about merging.
        val moved = f.startingFrom(item(a, list = "other")).changes(g, members, "Mix")
        assertEquals(setOf("other" to NwayEdit.Change.Kind.SOURCE, "mix" to NwayEdit.Change.Kind.REMOVED), moved.map { it.item.playlistId to it.kind }.toSet())
        assertEquals(emptySet<NwayForm.Consequence>(), NwayForm.consequences(moved))
    }
}
