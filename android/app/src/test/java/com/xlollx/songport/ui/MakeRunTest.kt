package com.xlollx.songport.ui

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.LibraryTools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The playlists of a split: made with the page gone too, and never twice. */
class MakeRunTest {
    private val run = MakeRun(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
    private val five = MakePlan("svc", "choices", (1..5).map { n -> "part $n" to listOf(Track("t$n", "Song $n", listOf("A"))) })
    private val made = ArrayList<String>()
    private val toasts = ArrayList<String>()

    private fun make(plan: MakePlan = five, before: suspend (String) -> Unit = {}) = run.start(
        { plan }, create = { name, tracks, _ -> before(name); made += name; LibraryTools.Created(Playlist(name, name), tracks.size, emptyList()) },
        done = { "done ${it.made}, ${it.added} songs" }, problem = { it.message.orEmpty() }, partly = { "${it.made} of ${it.parts.size}" }, away = { toasts += it },
    )

    @Test fun aSecondRunMakesOnlyTheMissingParts() {
        run.watch(1)
        make { if (it == "part 3") throw java.io.IOException("no network") }
        assertEquals(listOf("part 1", "part 2"), made)
        assertFalse(run.busy)
        assertEquals(2, run.left?.made)
        assertEquals("no network", run.left?.stopped)
        made.clear()
        make(run.left!!)
        assertEquals(listOf("part 3", "part 4", "part 5"), made)
        assertNull(run.left)
        assertEquals("done 5, 5 songs", run.end?.text)
        assertTrue(toasts.isEmpty())
    }

    @Test fun nothingMadeIsJustTheError() {
        run.watch(1)
        make { throw java.io.IOException("no network") }
        assertNull("nothing to continue", run.left)
        assertEquals("no network", run.end?.text)
    }

    @Test fun leavingThePageDoesNotStopIt() {
        val gate = CompletableDeferred<Unit>()
        val page = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        run.watch(1)
        page.launch { make { if (it == "part 2") gate.await() } }
        assertTrue(run.busy)
        page.cancel(); run.watch(-1)
        gate.complete(Unit)
        assertEquals(5, made.size)
        assertFalse(run.busy)
        // Nobody on the page: said once, elsewhere.
        assertEquals(listOf("done 5, 5 songs"), toasts)
        assertNull(run.end)
    }
}
