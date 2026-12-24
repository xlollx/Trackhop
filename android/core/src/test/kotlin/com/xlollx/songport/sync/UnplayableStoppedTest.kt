package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.RemovalsLimited
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Unplayable tracks" when the service stops part way: what went in is finished and can be undone, the
 * rest is as it was, and asking again never adds a song twice.
 */
class UnplayableStoppedTest {
    private val env = ContractEnv()

    private inner class Service : MemoryService("mem") {
        /** Thrown by the next removals when set, after taking out the first of what is asked if [takesOne]. */
        var removalFailure: ((List<Track>) -> Exception)? = null
        var takesOne = false
        var onAdd: (suspend () -> Unit)? = null
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { onAdd?.invoke(); super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            val f = removalFailure ?: return super.removeTracks(ctx, playlistId, tracks)
            if (takesOne) super.removeTracks(ctx, playlistId, tracks.take(1))
            throw f(if (takesOne) tracks.drop(1) else tracks)
        }
    }

    private fun song(id: String) = Track(id, "Song $id", listOf("Band"))
    private val s = Service().apply { lists["P"] = listOf("a", "d1", "b", "d2", "d3", "c", "d4").map(::song).toMutableList() }
    private val start = listOf("a", "d1", "b", "d2", "d3", "c", "d4")
    private fun ids() = s.lists["P"]!!.map { it.id }
    private fun dead(n: Int) = UnplayableEntry(song("d$n"), start.indexOf("d$n"))
    private fun swap(n: Int) = dead(n) to song("n$n")
    private fun apply(replace: List<Pair<UnplayableEntry, Track>>, remove: List<UnplayableEntry> = emptyList()) =
        runBlocking { LibraryTools.applyUnplayable(env, s, Playlist("P", "P"), replace, remove) }
    private fun fix() = LibraryTools.lastUnplayableFix(env, s, "P")?.takeIf { it.swaps.isNotEmpty() }
    private fun undo() = runBlocking { LibraryTools.undoUnplayable(env, s, fix()!!) }

    @Test fun aLimitPartWayFinishesWhatWentInAndCanBeUndone() {
        s.limitAfter = 2
        val r = apply(listOf(swap(1), swap(2), swap(3)), listOf(dead(4)))
        assertEquals("the third as it was, and nothing removed that was not replaced", listOf("a", "n1", "b", "n2", "d3", "c", "d4"), ids())
        assertEquals(2, r.replaced); assertEquals(0, r.removed); assertEquals(2, r.toDo)
        assertEquals(listOf("d3", "d4"), r.left.map { it.track.id })
        assertEquals("the service's answer, not how many songs a second time", "mem: too many requests", r.why!!.message)
        s.limitAfter = null
        undo()
        assertEquals(start, ids())
    }

    @Test fun theRestAppliedLaterAddsNothingTwice() {
        s.limitAfter = 2
        val r = apply(listOf(swap(1), swap(2), swap(3)), listOf(dead(4)))
        s.limitAfter = null
        val again = apply(listOf(swap(1), swap(2), swap(3)).filter { it.first in r.left }, listOf(dead(4)).filter { it in r.left })
        assertEquals(listOf("a", "n1", "b", "n2", "n3", "c"), ids())
        assertEquals(1, again.replaced); assertEquals(1, again.removed); assertNull(again.why)
    }

    /** Any answer that is not a refusal of that one song stops there: a lost connection, a session. */
    @Test fun aFailurePartWayIsTheSameAsALimit() {
        s.limitAfter = 1
        s.limitAnswer = { java.io.IOException("no answer") }
        val r = apply(listOf(swap(1), swap(2)))
        assertEquals(listOf("a", "n1", "b", "d2", "d3", "c", "d4"), ids())
        assertEquals(listOf("d2"), r.left.map { it.track.id })
        assertEquals(1, fix()!!.swaps.size)
    }

    @Test fun withNothingInItFailsAsBeforeAndNothingIsKept() {
        s.limitAfter = 0
        assertTrue(runCatching { apply(listOf(swap(1)), listOf(dead(4))) }.isFailure)
        assertEquals(start, ids())
        assertNull(fix())
        s.limitAfter = null
        s.removalFailure = { ProviderException("not now") }
        assertTrue(runCatching { apply(emptyList(), listOf(dead(4))) }.isFailure)
        assertNull(fix())
    }

    /** One song the service refuses does not keep the others waiting, nor is its entry taken out. */
    @Test fun aRefusedSongLeavesItsEntryAndTheOthersGoOn() {
        val refusing = object : com.xlollx.songport.providers.MusicProvider by s {
            override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
                if (tracks.any { it.id == "n1" }) throw com.xlollx.songport.model.TracksRefused(mapOf("n1" to "not here"))
                s.addTracks(ctx, playlistId, tracks)
            }
        }
        val r = runBlocking { LibraryTools.applyUnplayable(env, refusing, Playlist("P", "P"), listOf(swap(1), swap(2)), listOf(dead(4))) }
        assertEquals(listOf("a", "d1", "b", "n2", "d3", "c"), ids())
        assertEquals(listOf("d1"), r.refused.map { it.track.id })
        assertEquals(1, r.replaced); assertEquals(1, r.removed); assertTrue(r.left.isEmpty())
        undo()
        assertEquals(start, ids())
    }

    /** The new versions are in, the old entries stay: said, undone without doubling them, and finished by removing alone. */
    @Test fun aRemovalThatFailsLeavesNoDoubleBehindAnUndo() {
        s.removalFailure = { ProviderException("not now") }
        val r = apply(listOf(swap(1), swap(2)))
        assertEquals(listOf("a", "n1", "d1", "b", "n2", "d2", "d3", "c", "d4"), ids())
        assertEquals(listOf("d1", "d2"), r.stays.map { it.track.id })
        assertTrue(r.left.isEmpty())
        s.removalFailure = null
        undo()
        assertEquals(start, ids())
    }

    @Test fun whatStaysIsThenOnlyRemoved() {
        s.removalFailure = { RemovalsLimited(it.map { t -> t.id }.toSet(), "too many requests") }
        s.takesOne = true
        val r = apply(listOf(swap(1), swap(2)), listOf(dead(4)))
        assertEquals(listOf("a", "n1", "b", "n2", "d2", "d3", "c", "d4"), ids())
        assertEquals(listOf("d2", "d4"), r.stays.map { it.track.id })
        assertEquals(0, r.removed)
        s.removalFailure = null
        apply(emptyList(), r.stays)
        assertEquals(listOf("a", "n1", "b", "n2", "d3", "c"), ids())
    }

    /** The page closed while it works: what went in is finished and kept to undo, as after a limit. */
    @Test fun leavingThePagePartWayKeepsTheUndo() = runBlocking {
        val second = CompletableDeferred<Unit>()
        var n = 0
        s.onAdd = { if (++n == 2) { second.complete(Unit); kotlinx.coroutines.awaitCancellation() } }
        val page = launch { LibraryTools.applyUnplayable(env, s, Playlist("P", "P"), listOf(swap(1), swap(2)), listOf(dead(4))) }
        second.await(); page.cancel(); page.join()
        s.onAdd = null
        assertTrue(page.isCancelled)
        assertEquals(listOf("a", "n1", "b", "d2", "d3", "c", "d4"), ids())
        undo()
        assertEquals(start, ids())
    }

    /** An undo stopped between its two steps, asked again: the old entries come back once. */
    @Test fun anUndoAskedAgainPutsNothingBackTwice() {
        apply(listOf(swap(1), swap(2)))
        s.removalFailure = { RemovalsLimited(it.map { t -> t.id }.toSet(), "too many requests") }
        s.takesOne = true
        assertTrue(runCatching { undo() }.isFailure)
        s.removalFailure = null
        undo()
        assertEquals(start.sorted(), ids().sorted())
        assertNull(fix())
    }

    @Test fun anUndoStoppedWhilePuttingBackGoesOnWithTheRest() {
        apply(listOf(swap(1), swap(2)))
        s.limitAfter = 1
        assertTrue(runCatching { undo() }.isFailure)
        s.limitAfter = null
        undo()
        assertEquals(start.sorted(), ids().sorted())
    }
}
