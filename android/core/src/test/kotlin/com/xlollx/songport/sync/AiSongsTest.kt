package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.AiSongs.Why
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** The tool "AI-made songs": whose song it is, what the numbers count, the look that goes on where it was, and what is done to the songs. */
class AiSongsTest {
    private val env = ContractEnv()
    private val list = AiArtists.parse(
        """{"updated":"2026-12-01","sources":[],"artists":[
          {"spotify":"id1","name":"Velvet Echoes","src":["cennoxx"]},
          {"spotify":"id2","name":"Nox","src":["cennoxx"]},
          {"spotify":"id3","name":"Twin Name","src":["cennoxx"]},
          {"spotify":"id4","name":"twin name!","src":["loved"]},
          {"spotify":"id5","name":"Northlight","src":["cennoxx"]}]}""",
    )!!

    @Before fun noPause() { shrinkRereadMs = 0 }
    @After fun pause() { shrinkRereadMs = 3_000 }

    private fun t(id: String, vararg artists: String, ids: List<String> = emptyList(), title: String = "Song $id") = Track(id, title, artists.toList(), artistIds = ids)
    private fun why(vararg artists: String, ids: List<String> = emptyList(), title: String = "Song") = AiSongs.judge(t("1", *artists, ids = ids, title = title), list)?.why

    // ---------------------------------------------------------------- whose song is it

    @Test fun theIdOfTheMainArtistDecides() {
        assertEquals(Why.ID, why("Velvet Echoes", ids = listOf("id1")))
        // Listed under a name it no longer has, or one too short to go by.
        assertEquals(Why.ID, why("New Name", ids = listOf("id1")))
        assertEquals(Why.ID, why("Nox", ids = listOf("id2")))
    }

    @Test fun anotherArtistOfTheSameNameIsNotTheOneListed() {
        assertNull(why("Velvet Echoes", ids = listOf("somebody")))
        assertNull(why("Northlight", ids = listOf("somebody")))
    }

    @Test fun withoutAnIdTheExactNameDecides() {
        assertEquals(Why.NAME, why("Velvet Echoes"))
        assertEquals(Why.NAME, why("the velvet  ECHOES"))
        for (other in listOf("Velvet Echo", "Velvet Echoes Tribute", "Velvet", "Echoes", "Velvet Echoes Orchestra")) assertNull(other, why(other))
    }

    @Test fun aNameThatCouldBeAnybodysIsLeftOut() {
        assertNull("too short", why("Nox"))
        assertNull("two artists of the list have it", why("Twin Name"))
        assertEquals("one word", Why.SAME_NAME, why("Northlight"))
        assertTrue(Why.SAME_NAME.toCheck && Why.NAME.toCheck)
        assertEquals("only an id is sure", listOf(Why.ID), Why.entries.filter { it.sure })
    }

    @Test fun aGuestDoesNotMakeTheSongTheirs() {
        assertEquals(Why.GUEST, why("Real Singer", "Velvet Echoes"))
        assertEquals(Why.GUEST, why("Real Singer", "Velvet Echoes", ids = listOf("r", "id1")))
        assertEquals(Why.GUEST, why("Real Singer", title = "Song (feat. Velvet Echoes)"))
        assertEquals(Why.GUEST, why("Real Singer feat. Velvet Echoes"))
        assertNull("a guest by a name of one word says nothing", why("Real Singer", "Northlight"))
        // The main one listed, with real guests: theirs.
        assertEquals(Why.NAME, why("Velvet Echoes", "Real Singer"))
        assertEquals(Why.NAME, why("Velvet Echoes, Real Singer"))
        assertEquals(Why.ID, why("Velvet Echoes", "Real Singer", ids = listOf("id1", "r")))
        assertFalse(Why.GUEST.sure || Why.GUEST.toCheck)
    }

    @Test fun fewerIdsThanArtistsAreToldByTheName() {
        assertEquals(Why.GUEST, why("Real Singer", "Velvet Echoes", ids = listOf("id1")))
        assertEquals(Why.ID, why("Velvet Echoes", "Real Singer", ids = listOf("id1")))
    }

    @Test fun aSongWithNoArtistIsNobodys() {
        assertNull(why())
        assertNull(why(""))
        assertNull(AiSongs.judge(t("1", "Real Singer", title = "Velvet Echoes"), list))
    }

    // ---------------------------------------------------------------- the numbers

    @Test fun thePercentageIsNeverMoreThanItIs() {
        fun p(a: Int, b: Int, l: Locale = Locale.ENGLISH) = AiSongs.percent(a, b, l)
        assertEquals("2%", p(14, 700))
        assertEquals("0%", p(0, 700))
        assertEquals("0%", p(0, 0))
        assertEquals("66%", p(2, 3))
        assertEquals("100%", p(3, 3))
        assertEquals("99%", p(999, 1000))
        assertEquals("1.4%", p(149, 10_000))
        assertEquals("0.02%", p(1, 5000))
        assertEquals("0.002%", p(1, 50_000))
        assertEquals("1,4\u00a0%", p(149, 10_000, Locale.GERMANY))
    }

    private open class Service : MemoryService("mem") {
        val reads = ArrayList<String>()
        var broken = emptySet<String>()
        var onRead: (String) -> Unit = {}
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            reads += playlistId; onRead(playlistId)
            if (playlistId in broken) throw ProviderException("not now")
            return super.tracks(ctx, playlistId)
        }
    }

    private fun ai(id: String) = t(id, "Velvet Echoes", ids = listOf("id1"))
    private fun service() = Service().apply {
        lists["A"] = mutableListOf(t("a1", "Real Singer"), ai("ai1"), t("a2", "Someone"), ai("ai1"), t("g1", "Someone", "Velvet Echoes"))
        lists["B"] = mutableListOf(ai("ai1"), ai("ai2"), t("n1", "Northlight"), t("b1", "Someone"))
        lists["C"] = mutableListOf(t("c1", "Someone"))
    }

    private fun MusicProvider.look(playlist: String? = null, anew: Boolean = false) = runBlocking { AiSongs.look(env, this@look, playlist, anew, list) }
    private fun Service.ids(id: String) = lists[id]!!.map { it.id }

    @Test fun aSongIsCountedOnceInHoweverManyPlaylists() {
        val r = service().look()
        assertEquals(8, r.songs)
        assertEquals("the two by the artist listed; not the guest, not the one with the same name", 2, r.sure(emptySet()))
        assertEquals("the one with the same name", 1, r.toCheck(emptySet()))
        assertEquals(listOf("A", "B"), r.found(emptySet()).map { it.id })
        assertEquals(listOf("ai1", "g1"), r.found(emptySet())[0].found.map { it.track.id })
        assertEquals("3 songs of C are none", 3, r.parts.size)
        assertTrue(r.ended > 0)
        assertEquals("2026-12-01", r.list)
    }

    @Test fun onePlaylistOnly() {
        val s = service()
        val r = s.look("B")
        assertEquals(listOf("B"), s.reads)
        assertEquals(1, r.lists)
        assertEquals(4, r.songs)
        try { s.look("nope"); fail() } catch (e: ProviderException) { assertEquals("ai_songs_no_playlist", e.message) }
    }

    @Test fun notAiIsForGoodAndCanBeTakenBack() {
        val s = service(); val r = s.look()
        AiSongs.notAi(env.store, listOf("Velvet Echoes"))
        val notAi = env.store.data.settings.aiNotAi.toSet()
        assertEquals(0, r.sure(notAi))
        assertEquals(listOf("n1"), r.found(notAi).flatMap { p -> p.found.map { it.track.id } })
        assertEquals("a new look too", 0, s.look(anew = true).sure(notAi))
        AiSongs.aiAfterAll(env.store, listOf("Velvet Echoes"))
        assertEquals(2, r.sure(env.store.data.settings.aiNotAi.toSet()))
    }

    // ---------------------------------------------------------------- goes on where it was

    @Test fun stoppedItGoesOnWhereItWas() {
        val s = service()
        s.onRead = { if (it == "C") throw CancellationException("stop") }
        try { s.look(); fail() } catch (e: CancellationException) { }
        val half = AiSongs.last(env, s)!!
        assertEquals(0L, half.ended)
        assertEquals("what was read is shown", 2, half.sure(emptySet()))
        s.reads.clear(); s.onRead = {}
        val r = s.look()
        assertEquals("only what was left", listOf("C"), s.reads)
        assertEquals(8, r.songs)
        assertTrue(r.ended > 0)
        s.reads.clear(); s.look()
        assertEquals("ended, it begins anew", listOf("A", "B", "C"), s.reads)
    }

    @Test fun anotherChoiceOrStartAgainBeginsAnew() {
        val s = service()
        s.onRead = { if (it == "B") throw CancellationException("stop") }
        fun half() = try { s.look(); fail() } catch (e: CancellationException) { }
        half(); s.reads.clear(); s.onRead = {}
        s.look(anew = true)
        assertEquals(listOf("A", "B", "C"), s.reads)
        s.onRead = { if (it == "B") throw CancellationException("stop") }
        half(); s.onRead = {}
        assertEquals(1, s.look("A").lists)
        assertEquals(1, AiSongs.last(env, s)!!.parts.size)
    }

    @Test fun aPlaylistNotReadIsSaidAndTheOthersGoOn() {
        val s = service().apply { broken = setOf("A") }
        val r = s.look()
        assertEquals(listOf("A"), r.notRead.map { it.name })
        assertEquals(listOf("B", "C"), r.parts.map { it.id })
        assertTrue(r.ended > 0)
    }

    @Test fun aServiceOutOfReachIsNotAskedForEveryPlaylist() {
        val s = Service().apply { for (i in 1..9) lists["P$i"] = mutableListOf(t("x$i", "Velvet Echoes")); broken = (3..9).map { "P$it" }.toSet() }
        val r = s.look()
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5"), s.reads)
        assertEquals("not now", r.stopped)
        assertEquals(0L, r.ended)
        s.broken = emptySet(); s.reads.clear()
        val whole = s.look()
        assertEquals("goes on from the first not read", (3..9).map { "P$it" }, s.reads)
        assertEquals((1..9).map { "P$it" }, whole.parts.map { it.id })
        assertEquals(emptyList<AiSongs.NotRead>(), whole.notRead)
    }

    @Test fun theLookWritesNothing() {
        val s = service(); val before = s.lists.mapValues { it.value.toList() }
        s.look()
        assertEquals(before, s.lists.mapValues { it.value.toList() })
        assertTrue(env.store.data.settings.blocklist.isEmpty())
    }

    // ---------------------------------------------------------------- what is done to the songs

    private fun Service.out(picks: Map<String, Set<String>>, to: AiSongs.Target? = null) = runBlocking { AiSongs.takeOut(env, this@out, picks, to) }
    private fun Service.undo() = runBlocking { AiSongs.undo(env, this@undo) }

    @Test fun removedEveryCopyGoesAndTheUndoPutsThemWhereTheyWere() {
        val s = service(); s.look()
        val r = s.out(mapOf("A" to setOf("ai1"), "B" to setOf("ai2")))
        assertEquals(2, r.done); assertEquals(0, r.left)
        assertEquals(listOf("a1", "a2", "g1"), s.ids("A"))
        assertEquals(listOf("ai1", "n1", "b1"), s.ids("B"))
        val now = AiSongs.last(env, s)!!
        assertEquals("still one, in B", 1, now.sure(emptySet()))
        assertEquals(7, now.songs)
        assertEquals(2, now.change!!.songs)
        assertEquals(2, s.undo())
        assertEquals(listOf("a1", "ai1", "a2", "ai1", "g1"), s.ids("A"))
        assertEquals(listOf("ai1", "ai2", "n1", "b1"), s.ids("B"))
        assertEquals(2, AiSongs.last(env, s)!!.sure(emptySet()))
        assertNull(AiSongs.last(env, s)!!.change)
        assertEquals("once", 0, s.undo())
        assertEquals(5, s.ids("A").size)
    }

    @Test fun onlyWhatWasFoundCanBeTakenOut() {
        val s = service(); s.look()
        assertEquals(0, s.out(mapOf("A" to setOf("a1", "a2"), "nope" to setOf("ai1"))).done)
        assertEquals(5, s.ids("A").size)
    }

    @Test fun theOtherToolsUndoIsLeftAlone() {
        val s = service(); s.look()
        runBlocking { LibraryTools.applyUnplayable(env, s, Playlist("A", "A"), emptyList(), listOf(com.xlollx.songport.model.UnplayableEntry(s.lists["A"]!![0], 0))) }
        val fix = LibraryTools.lastUnplayableFix(env, s, "A")
        s.out(mapOf("A" to setOf("ai1")))
        assertEquals(fix, LibraryTools.lastUnplayableFix(env, s, "A"))
        s.undo()
        assertEquals(fix, LibraryTools.lastUnplayableFix(env, s, "A"))
    }

    @Test fun aSongTakenOutHereIsNotOneThatStoppedPlaying() {
        val s = service(); s.look()
        s.out(mapOf("A" to setOf("ai1")))
        assertEquals("nothing to ask about later", emptyList<PlaysAgain.Song>(), PlaysAgain.songs(env))
        assertNull("nor for a sync to hold back", PlaysAgain.takenOut(env, s.id, "A"))
        s.undo()
        assertEquals(emptyList<PlaysAgain.Song>(), PlaysAgain.songs(env))
    }

    @Test fun movedToANewPlaylistAndBack() {
        val s = service(); s.look()
        val r = s.out(mapOf("A" to setOf("ai1"), "B" to setOf("ai1", "ai2")), AiSongs.Target.New("To hear again"))
        assertEquals(3, r.done); assertEquals(2, r.added)
        val to = r.to!!.id
        assertEquals("each once", listOf("ai1", "ai2"), s.ids(to))
        assertEquals(listOf("a1", "a2", "g1"), s.ids("A"))
        assertEquals(listOf("n1", "b1"), s.ids("B"))
        assertEquals(3, s.undo())
        assertEquals(listOf("a1", "ai1", "a2", "ai1", "g1"), s.ids("A"))
        assertEquals(listOf("ai1", "ai2", "n1", "b1"), s.ids("B"))
        assertEquals("made for them: empty, and still there", emptyList<String>(), s.ids(to))
    }

    @Test fun movedToOneThatHasItAlreadyTheUndoLeavesItThere() {
        val s = service(); s.look()
        val r = s.out(mapOf("A" to setOf("ai1"), "B" to setOf("ai1", "ai2")), AiSongs.Target.Existing(Playlist("B", "B")))
        assertEquals("those of B itself stay", 1, r.done)
        assertEquals(0, r.added)
        assertEquals(listOf("ai1", "ai2", "n1", "b1"), s.ids("B"))
        assertEquals(listOf("a1", "a2", "g1"), s.ids("A"))
        s.undo()
        assertEquals(listOf("ai1", "ai2", "n1", "b1"), s.ids("B"))
        assertEquals(5, s.ids("A").size)
    }

    @Test fun aSongThatDidNotGetThereStaysWhereItWas() {
        val s = object : Service() {
            override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
                if (tracks.any { it.id == "ai2" }) throw com.xlollx.songport.model.TracksRefused(mapOf("ai2" to "no such song")).also { super.addTracks(ctx, playlistId, tracks.filter { it.id != "ai2" }) }
                super.addTracks(ctx, playlistId, tracks)
            }
        }.apply { lists.putAll(service().lists) }
        s.look()
        val r = s.out(mapOf("B" to setOf("ai1", "ai2")), AiSongs.Target.Existing(Playlist("C", "C")))
        assertEquals(1, r.done); assertEquals(1, r.left)
        assertEquals(listOf("ai2", "n1", "b1"), s.ids("B"))
        assertEquals(listOf("c1", "ai1"), s.ids("C"))
    }

    @Test fun goneAlreadyIsNotPutBack() {
        val s = service(); s.look()
        s.lists["A"]!!.removeAll { it.id == "ai1" }
        val r = s.out(mapOf("A" to setOf("ai1")))
        assertEquals(0, r.done); assertEquals(0, r.left)
        assertEquals(listOf("g1"), AiSongs.last(env, s)!!.parts[0].found.map { it.track.id })
        assertEquals(0, s.undo())
        assertEquals(3, s.ids("A").size)
    }

    @Test fun blockingAnArtistIsOnceAndUndoable() {
        val s = service(); val r = s.look()
        val songs = r.found(emptySet()).flatMap { it.found }.filter { it.why.sure }
        val new = AiSongs.block(env.store, songs.map(AiSongs::artist))
        assertEquals(listOf("Velvet Echoes"), new.map { it.toString() })
        assertTrue(Blocklist.checker(env.store.data.settings).blocks(t("x", "Velvet Echoes")))
        assertEquals(emptyList<Blocklist.Entry>(), AiSongs.block(env.store, songs.map(AiSongs::artist)))
    }

    @Test fun theArtistIsNamedAsThePersonKnowsThem() {
        assertEquals("New Name", AiSongs.artist(AiSongs.judge(t("1", "New Name", ids = listOf("id1")), list)!!))
        assertEquals("Velvet Echoes", AiSongs.artist(AiSongs.judge(t("1", "Real Singer", "Velvet Echoes"), list)!!))
    }

    // ---------------------------------------------------------------- what the review of 31/12 found

    @Test fun twoArtistsInOneFieldAreNotAnArtistWithBothNames() {
        val luna = AiArtists.parse("""{"updated":"1","artists":[{"spotify":"l","name":"Luna Nova"},{"spotify":"m","name":"Amber, Slate & Co"}]}""")!!
        fun j(vararg a: String) = AiSongs.judge(t("1", *a), luna)?.why
        for (two in listOf("Luna, Nova", "Luna & Nova", "Luna / Nova", "Luna; Nova")) { assertNull(two, j(two)); assertNull("$two, a guest", j("Real Singer", two)) }
        assertEquals(Why.NAME, j("Luna Nova"))
        assertEquals("a name that has the comma itself", Why.NAME, j("amber, slate & co"))
    }

    @Test fun whatIsDoneIsKeptAfterEachPlaylistForItsUndo() {
        val s = service(); s.look()
        val kept = ArrayList<List<String>>()
        s.onRead = { kept += AiSongs.last(env, s)!!.change?.taken.orEmpty().map { it.id } }
        s.out(mapOf("A" to setOf("ai1"), "B" to setOf("ai1", "ai2")))
        assertTrue("$kept: cut off in B, what left A has its undo", kept.last().contains("A"))
    }

    @Test fun theUndoCountsOnlyWhatCameBack() {
        val s = service(); s.look()
        s.out(mapOf("A" to setOf("ai1"), "B" to setOf("ai2")))
        // Put back by another hand: that of A has nothing left to undo.
        env.keyValues("unplayable_fixes").let { kv -> kv.keys.filter { "|A|" in it }.forEach { kv[it] = "" } }
        assertEquals(1, s.undo())
        assertEquals(listOf("a1", "a2", "g1"), s.ids("A"))
    }

    @Test fun movedWhereItCannotBeSeenNothingIsRemoved() {
        for (new in listOf(true, false)) {
            val s = service(); s.look()
            var wrote = false
            val into = object : Service() {
                override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { super.addTracks(ctx, playlistId, tracks); wrote = true }
                override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { if (wrote && playlistId !in setOf("A", "B")) throw ProviderException("not now"); return super.tracks(ctx, playlistId) }
            }.apply { lists.putAll(s.lists) }
            val before = into.ids("B")
            try { into.out(mapOf("B" to setOf("ai1", "ai2")), if (new) AiSongs.Target.New("Apart") else AiSongs.Target.Existing(Playlist("C", "C"))); fail("it says so") }
            catch (e: ProviderException) { assertEquals("ai_songs_not_read_back", e.message!!.substringBefore("(")) }
            assertEquals("what did not surely arrive stays where it was", before, into.ids("B"))
        }
    }

    @Test fun severalChangesAreUndoneOneByOneTheLastFirst() {
        val s = service(); val before = s.lists.mapValues { it.value.map(Track::id) }
        s.look()
        s.out(mapOf("A" to setOf("ai1")))
        s.out(mapOf("A" to setOf("g1")))
        assertEquals(listOf("a1", "a2"), s.ids("A"))
        assertEquals(1, s.undo())
        assertEquals(listOf("a1", "a2", "g1"), s.ids("A"))
        assertEquals(1, s.undo())
        assertEquals(before["A"], s.ids("A"))
        assertEquals(0, s.undo())
    }

    @Test fun onlyTheLastFewChangesAreKept() {
        val s = Service().apply { lists["A"] = (0..6).mapTo(ArrayList()) { t("x$it", "Velvet Echoes") } }
        s.look()
        for (i in 0..6) s.out(mapOf("A" to setOf("x$i")))
        assertEquals(AiSongs.KEPT, AiSongs.last(env, s)!!.changes.size)
        repeat(AiSongs.KEPT) { assertEquals(1, s.undo()) }
        assertEquals(0, s.undo())
        assertEquals((2..6).map { "x$it" }, s.ids("A"))
        assertEquals("nothing of the others is left behind", 0, env.keyValues("unplayable_fixes").let { kv -> kv.keys.count { "ai-songs" in it && !kv[it].isNullOrEmpty() } })
    }

    @Test fun aRemovalThatFailsLeavesNothingToUndo() {
        val s = object : Service() { override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("not now") }.apply { lists.putAll(service().lists) }
        s.look()
        val r = s.out(mapOf("A" to setOf("ai1")))
        assertEquals(0, r.done); assertEquals(1, r.left)
        assertNull(AiSongs.last(env, s)!!.change)
    }

    @Test fun aNameIsNeverSure() {
        val s = Service().apply { lists["A"] = mutableListOf(t("x1", "Velvet Echoes"), t("x2", "Northlight"), ai("x3"), t("x4", "Someone")) }
        val r = s.look()
        assertEquals(1, r.sure(emptySet())); assertEquals(2, r.toCheck(emptySet()))
        assertEquals(1, r.toCheck(setOf(AiArtists.key("Velvet Echoes"))))
    }

    // ---------------------------------------------------------------- the number of a song

    private fun MusicProvider.numbers() = AiSongs.last(env, this)!!.parts.flatMap { p -> p.found.map { "${it.n} ${p.id} ${it.track.id}" } }

    @Test fun aSongKeepsItsNumberForAsLongAsTheLookIsTheLastOne() {
        val s = service(); val first = s.look()
        assertEquals(listOf("1 A ai1", "2 A g1", "3 B ai1", "4 B ai2", "5 B n1"), s.numbers())
        s.out(mapOf("A" to setOf("g1")))
        assertEquals("a gap, not the next one", listOf("1 A ai1", "3 B ai1", "4 B ai2", "5 B n1"), s.numbers())
        s.undo()
        assertEquals(listOf("1 A ai1", "2 A g1", "3 B ai1", "4 B ai2", "5 B n1"), s.numbers())
        assertEquals(first.mark, AiSongs.last(env, s)!!.mark)
        assertTrue("another look, other numbers", s.look(anew = true).mark != first.mark)
    }

    @Test fun aSongMovedToAnotherPlaylistHasANewNumberThere() {
        val s = service(); s.look()
        s.out(mapOf("B" to setOf("ai2")), AiSongs.Target.Existing(Playlist("C", "C")))
        assertEquals(listOf("1 A ai1", "2 A g1", "3 B ai1", "5 B n1", "6 C ai2"), s.numbers())
        s.undo()
        assertEquals(listOf("1 A ai1", "2 A g1", "3 B ai1", "4 B ai2", "5 B n1"), s.numbers())
    }

    @Test fun anUndoAfterAnotherLookGivesNoNumberTwice() {
        val s = service(); s.look()
        s.out(mapOf("A" to setOf("ai1")))
        s.look(anew = true)
        assertEquals(listOf("1 A g1", "2 B ai1", "3 B ai2", "4 B n1"), s.numbers())
        s.undo()
        assertEquals(listOf("1 A g1", "5 A ai1", "2 B ai1", "3 B ai2", "4 B n1"), s.numbers())
    }

    @Test fun goneOnWithTheNumbersStay() {
        val s = service()
        s.onRead = { if (it == "B") throw CancellationException("stop") }
        try { s.look(); fail() } catch (e: CancellationException) { }
        val mark = AiSongs.last(env, s)!!.mark
        s.onRead = {}
        assertEquals(mark, s.look().mark)
        assertEquals(listOf("1 A ai1", "2 A g1", "3 B ai1", "4 B ai2", "5 B n1"), s.numbers())
    }

    // ---------------------------------------------------------------- the syncs

    @Test fun whatTheSyncsWouldMakeOfItIsSaidBefore() {
        val s = service(); val look = s.look()
        fun job(name: String, from: String, to: String, how: (SyncJob) -> SyncJob = { it }) =
            how(SyncJob(id = name, name = name, source = PlaylistRef(from.substringBefore(':'), from.substringAfter(':')), target = PlaylistRef(to.substringBefore(':'), to.substringAfter(':'))))
        env.store.update {
            it.copy(jobs = listOf(
                job("Mirror", "mem:A", "tidal:x") { j -> j.copy(mirrorRemovals = true) },
                job("Only adds", "mem:A", "tidal:y"),
                job("Fills B", "tidal:z", "mem:B"),
                job("Off", "tidal:z", "mem:A") { j -> j.copy(enabled = false) },
            ))
        }
        val e = AiSongs.effects(env, s, look.parts)
        assertEquals(listOf("A", "B"), e.map { it.id })
        assertEquals(listOf("Mirror"), e[0].reaches.map { it.sync }); assertEquals(emptyList<String>(), e[0].putBack)
        assertEquals("tidal", e[0].reaches[0].service)
        assertEquals(emptyList<AiSongs.Effect.Reach>(), e[1].reaches); assertEquals(listOf("Fills B"), e[1].putBack)
        assertEquals(1, e[0].words(env).size)
        assertEquals(emptyList<AiSongs.Effect>(), AiSongs.effects(env, s, look.parts.filter { it.id == "C" }))
    }
}
