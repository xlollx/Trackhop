package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Offer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What was put right with "Unplayable tracks" is not asked again: the playlists' news let go of it, and
 * two jobs on one playlist (an undo and a fix, the undo twice) wait for each other.
 */
class UnplayableAgainTest {
    private val env = ContractEnv()

    private inner class Service : MemoryService("mem") {
        var onAdd: (suspend () -> Unit)? = null
        /** What the service says of a song asked by its id; null: it has no such lookup. */
        var offers: Map<String, Offer>? = null
        val asked = ArrayList<String>()
        override suspend fun offer(ctx: Env, trackId: String): Offer? { asked += trackId; return offers?.let { it[trackId] ?: Offer.UNKNOWN } }
        override val detectsUnplayable: Boolean get() = true
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            onAdd?.invoke()
            super.addTracks(ctx, playlistId, tracks.filter { it.id !in refuses })
            tracks.filter { it.id in refuses }.let { no -> if (no.isNotEmpty()) throw com.xlollx.songport.model.TracksRefused(no.associate { it.id to "not here" }) }
        }
        var refuses = emptySet<String>()
    }

    private fun song(id: String, title: String = "Song $id", plays: Boolean? = true) = Track(id, title, listOf("Band"), "Album", 200_000, available = plays)
    private val s = Service().apply { lists["P"] = mutableListOf(song("a"), song("d1", "One", false), song("b"), song("d2", "Two", false)) }
    private val playlist = Playlist("P", "P")
    private fun ids() = s.lists["P"]!!.map { it.id }
    private fun dead(id: String) = runBlocking { s.unplayable(env, "P").first { it.track.id == id } }
    private fun gone() = PlaylistNotices.entries(env).filter { it.kind == PlaylistNotices.Kind.GONE }.flatMap { it.went }.map { it.id }
    private fun noted() = SongSwaps.noteGone(env, "mem", "P", "P", s.lists["P"]!!.filter { it.available == false }, System.currentTimeMillis())
    private fun fix() = LibraryTools.lastUnplayableFix(env, s, "P")!!

    @Test fun whatIsReplacedOrRemovedLeavesTheNews() = runBlocking {
        noted()
        assertEquals(listOf("d1", "d2"), gone())
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList())
        assertEquals("the one not touched stays", listOf("d2"), gone())
        LibraryTools.applyUnplayable(env, s, playlist, emptyList(), listOf(dead("d2")))
        assertTrue(PlaylistNotices.entries(env).isEmpty())
    }

    @Test fun anUndoBringsTheNewsBackWithoutTellingItAgain() = runBlocking {
        noted()
        PlaylistNotices.markSeen(env)
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One"), dead("d2") to song("n2", "Two")), emptyList())
        assertEquals(emptyList<String>(), gone())
        LibraryTools.undoUnplayable(env, s, fix())
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
        assertEquals(setOf("d1", "d2"), gone().toSet())
        assertTrue("the person did it: no notice of it", PlaylistNotices.untold(env).isEmpty() && PlaylistNotices.entries(env).all { it.told })
    }

    /** Applied to all the playlists at once, the last fix is all of it; a later one, of one playlist, is that one alone. */
    @Test fun theLastFixIsOfAllThePlaylistsItTouched() = runBlocking {
        s.lists["Q"] = mutableListOf(song("e1", "Three", false), song("e2", "Four", false))
        val q = Playlist("Q", "Q")
        val all = listOf(playlist, q)
        fun last(of: List<Playlist> = all) = LibraryTools.lastFixes(env, s, of).map { it.playlistId to it.swaps.size }
        suspend fun put(pl: Playlist, id: String, new: String) = LibraryTools.applyUnplayable(env, s, pl, listOf(s.unplayable(env, pl.id).first { it.track.id == id } to song(new)), emptyList()).fix!!
        assertEquals(emptyList<Any>(), last())
        val old = put(q, "e1", "o1")
        LibraryTools.undoUnplayable(env, s, old)
        LibraryTools.oneFix(env, listOf(put(playlist, "d1", "n1"), put(q, "e2", "n4")))
        assertEquals(listOf("P" to 1, "Q" to 1), last())
        assertEquals("only of the playlists asked about", listOf("Q" to 1), last(listOf(q)))
        LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!)
        assertEquals("what is left of it", listOf("Q" to 1), last())
        put(playlist, "d2", "n2")
        assertEquals(listOf("P" to 1), last())
        LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!)
        assertEquals("then the one before", listOf("Q" to 1), last())
    }

    /** Two fixes in one tick of the clock, or with the clock put back in between: the last one is the one made last. */
    @Test fun theLastFixDoesNotHangOnTheClock() = runBlocking {
        s.lists["Q"] = mutableListOf(song("e1", "Three", false))
        val q = Playlist("Q", "Q")
        suspend fun put(pl: Playlist, id: String, new: String) = LibraryTools.applyUnplayable(env, s, pl, listOf(s.unplayable(env, pl.id).first { it.track.id == id } to song(new)), emptyList()).fix!!
        LibraryTools.fixClock = { 1_000 }
        try {
            LibraryTools.oneFix(env, listOf(put(q, "e1", "o1"), put(playlist, "d1", "n1")))
            LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!)
            LibraryTools.fixClock = { 500 }
            put(playlist, "d2", "n2")
            assertEquals(listOf("P"), LibraryTools.lastFixes(env, s, listOf(q, playlist)).map { it.playlistId })
        } finally { LibraryTools.fixClock = System::currentTimeMillis }
    }

    /** As on 26 December: a fix asked while an undo is between its two steps. */
    @Test fun aFixWaitsForTheUndoAtWork() = runBlocking {
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList())
        val entry = dead("d2")
        val began = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        s.onAdd = { began.complete(Unit); go.await() }
        val undo = async { LibraryTools.undoUnplayable(env, s, fix()) }
        began.await()
        s.onAdd = null
        val fix = async { LibraryTools.applyUnplayable(env, s, playlist, listOf(entry to song("n2", "Two")), emptyList()) }
        repeat(20) { yield() }
        assertTrue("nothing written in between", "n2" !in ids())
        go.complete(Unit)
        undo.await(); fix.await()
        assertEquals(listOf("a", "d1", "b", "n2"), ids())
        assertEquals("the later fix can still be undone", listOf("d2"), fix().swaps.map { it.removed.id })
    }

    @Test fun theSameUndoAskedTwiceAtOncePutsNothingBackTwice() = runBlocking {
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList())
        val fix = fix()
        val go = CompletableDeferred<Unit>()
        s.onAdd = { go.await() }
        val both = List(2) { async { LibraryTools.undoUnplayable(env, s, fix) } }
        repeat(20) { yield() }
        go.complete(Unit)
        assertEquals(listOf(0, 1), both.map { it.await().back }.sorted())
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
    }

    /** The page left while an undo is at work: it goes on to its end. */
    @Test fun anUndoWhosePageIsLeftIsNotCutHalfWay() = runBlocking {
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList())
        val began = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        s.onAdd = { began.complete(Unit); go.await() }
        val page = launch { LibraryTools.undoUnplayable(env, s, fix()) }
        began.await(); page.cancel(); go.complete(Unit); page.join()
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
        assertNull(LibraryTools.lastUnplayableFix(env, s, "P"))
    }

    private fun propose(id: String) = runBlocking { LibraryTools.proposeReplacement(env, s, dead(id)) }
    private fun put(id: String, new: Track) = runBlocking { LibraryTools.applyUnplayable(env, s, playlist, listOf(dead(id) to new), emptyList()) }
    private fun scan() = runBlocking { LibraryTools.scanUnplayable(env, s, listOf(playlist)) }

    /** The recording is there under several ids and none of them plays: each is tried once, not in turn for ever. */
    @Test fun aVersionThatDidNotPlayIsNotProposedAgain() {
        s.catalogue += listOf(song("d1", "One", null), song("n1", "One", null), song("n2", "One", null))
        assertEquals("n1", propose("d1")!!.track.id)
        assertTrue(propose("d1")!!.sure)
        // It goes in, and the playlist then lists it as unplayable.
        val r = put("d1", song("n1", "One", false))
        assertEquals(listOf("n1" to 1), r.unplayable.map { it.track.id to it.index })
        scan()
        assertTrue(LibraryTools.putInByTrackhop(env, s, dead("n1")))
        val next = propose("n1")!!
        assertEquals("neither the first one nor the one put in", "n2", next.track.id)
        assertFalse("another one is for the person to choose", next.sure)
        put("n1", song("n2", "One", false))
        scan()
        assertNull(propose("n2"))
        // Undone, the first song does not start the round again either.
        runBlocking { LibraryTools.undoUnplayable(env, s, fix()) }
        assertNull(propose("n1"))
    }

    /** Taken out by an undo, not because it does not play: offered again, and no longer chosen for the person. */
    @Test fun aVersionThePersonTookOutIsOfferedNotChosen() {
        s.catalogue += song("n1", "One")
        put("d1", song("n1", "One"))
        runBlocking { LibraryTools.undoUnplayable(env, s, fix()) }
        assertEquals("n1" to false, propose("d1")!!.let { it.track.id to it.sure })
    }

    /** The same song in another playlist: what was right there is right here. */
    @Test fun aVersionThatWentWellIsChosenInAnotherPlaylistToo() {
        s.catalogue += song("n1", "One")
        val there = dead("d1")
        put("d1", song("n1", "One"))
        assertEquals("n1" to true, runBlocking { LibraryTools.proposeReplacement(env, s, there) }!!.let { it.track.id to it.sure })
    }

    /** The service does not take an old entry back: its new version stays, so the song is not lost, and the others are undone, once. */
    @Test fun anOldEntryRefusedByTheUndoKeepsItsNewVersion() = runBlocking {
        LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One"), dead("d2") to song("n2", "Two")), emptyList())
        s.refuses = setOf("d1")
        repeat(2) {
            assertEquals("not here", runCatching { LibraryTools.undoUnplayable(env, s, fix()) }.exceptionOrNull()?.message)
            assertEquals(listOf("a", "n1", "b", "d2"), ids())
        }
        s.refuses = emptySet()
        assertEquals(1, LibraryTools.undoUnplayable(env, s, fix()).back)
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
    }

    @Test fun aVersionIsAskedAboutByItsIdBeforeItIsChosen() {
        s.catalogue += listOf(song("n1", "One", null), song("n2", "One", null), song("m1", "Two", null))
        s.offers = mapOf("n1" to Offer.UNAVAILABLE, "n2" to Offer.PLAYABLE)
        assertEquals("n2" to true, propose("d1")!!.let { it.track.id to it.sure })
        assertEquals(listOf("n1", "n2"), s.asked)
        assertEquals("the service does not say: offered, not chosen", "m1" to false, propose("d2")!!.let { it.track.id to it.sure })
    }

    @Test fun whatIsFineLikeThisIsNotOfferedAgainUntilAsked() {
        noted()
        LibraryTools.leaveUnplayable(env, s, "P", dead("d1"))
        assertEquals(listOf("d2"), gone())
        val r = scan()
        assertEquals(listOf("d2"), r.found.single().entries.map { it.track.id })
        assertEquals(listOf("d1"), r.fine.single().entries.map { it.track.id })
        LibraryTools.askAgain(env, s, r.fine)
        assertEquals(2, scan().count)
    }

    /** News of a fix made before the news let go of what was fixed: the next check clears it. */
    @Test fun aCheckLetsGoOfNewsThatIsNoLongerSo() {
        noted()
        s.lists["P"]!!.removeAll { it.id == "d1" }
        scan()
        assertEquals(listOf("d2"), gone())
    }

    @Test fun theNewVersionThatDoesNotPlayEitherIsInTheNews() {
        noted()
        put("d1", song("n1", "One", false))
        assertEquals(setOf("d2", "n1"), gone().toSet())
        runBlocking { LibraryTools.undoUnplayable(env, s, fix()) }
        assertEquals(setOf("d2", "d1"), gone().toSet())
    }

    /** A service that takes songs in and lets none go: the version is in, and the entry left there is not asked about for ever. */
    @Test fun whereNothingCanBeRemovedTheEntryIsDealtWith() {
        val keeps = object : com.xlollx.songport.providers.MusicProvider by s { override val canRemoveTracks: Boolean get() = false }
        noted()
        runBlocking { LibraryTools.applyUnplayable(env, keeps, playlist, listOf(dead("d1") to song("n1", "One")), emptyList()) }
        assertEquals(listOf("d2"), gone())
        assertEquals(listOf("d2"), scan().found.single().entries.map { it.track.id })
    }

    @Test fun eachStepIsSaid() {
        val steps = ArrayList<com.xlollx.songport.model.Progress.Step>()
        runBlocking {
            LibraryTools.applyUnplayable(env, s, playlist, listOf(dead("d1") to song("n1", "One")), emptyList()) { steps += it.step }
            assertEquals("[ADDING, REMOVING, FETCH_TARGET, ORDERING]", steps.toString())
            steps.clear()
            LibraryTools.undoUnplayable(env, s, fix()) { steps += it.step }
        }
        assertEquals("[FETCH_TARGET, ADDING, REMOVING, FETCH_TARGET, ORDERING]", steps.toString())
    }

    /** On another device, brought there by a backup: the round does not start again, and what the person took out is not chosen for them. */
    @Test fun aBackupTakesTheVersionsPutInWithIt() {
        s.catalogue += listOf(song("d1", "One", null), song("n1", "One", null), song("n2", "One", null), song("m1", "Two"))
        put("d1", song("n1", "One", false)); scan()
        put("d2", song("m1", "Two"))
        runBlocking { LibraryTools.undoUnplayable(env, s, fix()) }
        val text = ConfigBackup.export(env, "test")
        val putIn = ConfigBackup.read(text).putIn
        assertEquals("the services' song ids and nothing else", setOf("mem|d1", "mem|n1", "mem|d2", "mem|m1"), putIn.keys)
        assertFalse("One" in putIn.values.joinToString() || "Band" in putIn.values.joinToString())

        val other = ContractEnv()
        PutIn.put(other, "mem", "x", "n1")
        repeat(2) { ConfigBackup.import(other, ConfigBackup.read(text)) }
        assertEquals(setOf("d1", "x", "n1"), PutIn.spent(other, "mem", "n1"))
        assertTrue(PutIn.has(other, "mem", "m1"))
        assertEquals(setOf("m1"), PutIn.outAgain(other, "mem", "d2"))
        // Put in once more on that device: its own word stays.
        PutIn.put(other, "mem", "d2", "m1")
        ConfigBackup.import(other, ConfigBackup.read(text))
        assertEquals(emptySet<String>(), PutIn.outAgain(other, "mem", "d2"))
    }

    /** A file of before has none of it, and one with a note that cannot be read is brought in all the same. */
    @Test fun aBackupWithoutThemOrWithOneSpoiltIsRead() {
        PutIn.put(env, "mem", "d1", "n1")
        val before = ConfigBackup.read(ConfigBackup.export(ContractEnv(), "test"))
        assertFalse("putIn" in ConfigBackup.export(ContractEnv(), "test"))
        ConfigBackup.import(env, before)
        assertTrue(PutIn.has(env, "mem", "n1"))
        ConfigBackup.import(env, before.copy(putIn = mapOf("mem|q" to "{", "no" to "{}", "mem|r" to """{"gave":["w"],"later":1}""", "mem|w" to """{"from":["r"]}""")))
        assertTrue(PutIn.has(env, "mem", "w") && PutIn.has(env, "mem", "n1"))
    }
}
