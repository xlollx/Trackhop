package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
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
        override val detectsUnplayable: Boolean get() = true
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { onAdd?.invoke(); super.addTracks(ctx, playlistId, tracks) }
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
}
