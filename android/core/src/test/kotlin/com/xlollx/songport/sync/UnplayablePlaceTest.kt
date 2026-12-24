package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Where "Unplayable tracks" leaves the new versions, by what the service lets it do, and what the result says. */
class UnplayablePlaceTest {
    private val env = ContractEnv()

    @Before fun noPause() { shrinkRereadMs = 0 }
    @After fun pause() { shrinkRereadMs = 3_000 }

    private open inner class Service(val moves: Boolean = true, val quota: Boolean = false, val whole: Boolean = false) : MemoryService("mem") {
        var moved = 0
        override val canReorder: Boolean get() = moves
        override val movesCostQuota: Boolean get() = quota
        override val reorderWritesWhole: Boolean get() = whole
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            moved++; lists[playlistId] = ordered.toMutableList()
        }
    }

    private fun song(id: String) = Track(id, "Song $id", listOf("Band"))
    private fun Service.fill(vararg ids: String) = apply { lists["P"] = ids.map(::song).toMutableList() }
    private fun Service.ids() = lists["P"]!!.map { it.id }
    private fun Service.fix() = runBlocking { LibraryTools.applyUnplayable(env, this@fix, Playlist("P", "P"), listOf(UnplayableEntry(song("dead"), 1) to song("new")), emptyList()) }

    @Test fun whereMovesCostQuotaNoneIsMadeAndTheResultSaysIt() {
        val s = Service(quota = true).fill("a", "dead", "b")
        val r = s.fix()
        assertEquals(listOf("a", "b", "new"), s.ids())
        assertEquals(0, s.moved)
        assertEquals("unplayable_at_end_quota(mem)", LibraryTools.atEndNote(env, s, r.atEnd))
        val u = runBlocking { LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!) }
        assertEquals(listOf("a", "b", "dead"), s.ids())
        assertTrue(u.atEnd)
        assertEquals(0, s.moved)
    }

    @Test fun alreadyInItsPlaceNothingIsMovedOrSaid() {
        val s = Service(quota = true).fill("a", "dead")
        val r = s.fix()
        assertEquals(listOf("a", "new"), s.ids())
        assertEquals("", LibraryTools.atEndNote(env, s, r.atEnd))
    }

    @Test fun aServiceThatCannotMoveSaysTheEnd() {
        val s = Service(moves = false).fill("a", "dead", "b")
        assertEquals("unplayable_at_end", LibraryTools.atEndNote(env, s, s.fix().atEnd))
    }

    @Test fun movedInPlaceNothingIsSaid() {
        val s = Service().fill("a", "dead", "b")
        assertFalse(s.fix().atEnd)
        assertEquals(listOf("a", "new", "b"), s.ids())
    }

    /** Deezer writes the whole list: one that does not show the new song yet would take it out again. */
    @Test fun aListingThatLagsIsNeverWrittenBack() {
        val s = Service(whole = true).fill("a", "dead", "b")
        s.shortReads += listOf(2, 2, 2, 2)
        val r = s.fix()
        assertEquals(0, s.moved)
        assertEquals(listOf("a", "b", "new"), s.ids())
        assertTrue(r.atEnd)
    }

    /** A moment late only: read again, and the new song goes to its place. */
    @Test fun aListingThatLagsOnceIsReadAgain() {
        val s = Service(whole = true).fill("a", "dead", "b")
        s.shortReads += 2
        assertFalse(s.fix().atEnd)
        assertEquals(listOf("a", "new", "b"), s.ids())
    }

    @Test fun aFixKeptByAnOlderVersionIsStillUndone() {
        val s = Service().fill("a", "b", "new")
        val old = """{"provider":"mem","playlistId":"P","playlistName":"P","at":1,"swaps":[{"removed":{"id":"dead","title":"Song dead"},"added":{"id":"new","title":"Song new"}}]}"""
        env.keyValues("unplayable_fixes")["mem|P"] = old
        val u = runBlocking { LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!) }
        assertEquals(listOf("a", "b", "dead"), s.ids())
        assertTrue(u.atEnd)
    }

    @Test fun aPlaylistThatCannotBeReadIsLeftAsItIs() {
        val s = Service().fill("a", "dead", "b")
        s.fix()
        s.failure = java.io.IOException("no answer")
        assertTrue(runCatching { runBlocking { LibraryTools.undoUnplayable(env, s, LibraryTools.lastUnplayableFix(env, s, "P")!!) } }.isFailure)
        assertEquals(listOf("a", "new", "b"), s.ids())
        assertEquals("still there to undo", 1, LibraryTools.lastUnplayableFix(env, s, "P")!!.swaps.size)
    }
}
