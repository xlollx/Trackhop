package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "I've got them": which servers are asked to read their files again, how long they are waited for, and which syncs follow. */
class LibraryRescanTest {
    private val env = ContractEnv()

    /** A server whose scan answers [states] one after the other, the last for ever. */
    private class Scanning(id: String, private val states: List<Boolean?>, private val admin: Boolean = true, private val error: String? = null) : MemoryService(id) {
        var asked = 0
        var polls = 0
        override val canStartScan: Boolean get() = true
        override suspend fun startScan(ctx: Env): Boolean { asked++; error?.let { throw ProviderException(it) }; return admin }
        override suspend fun scanRunning(ctx: Env): Boolean? = states[minOf(polls++, states.size - 1)]
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun ask(p: MusicProvider, waitMs: Long = 1_000) = runBlocking {
        Providers.testDoubles = listOf(p)
        LibraryRescan.run(env, listOf(p.id), waitMs, pollMs = 1).single().result
    }

    @Test fun waitsUntilTheServerHasReadItsFiles() {
        val p = Scanning("jelly", listOf(false, true, true, false))
        assertEquals(LibraryRescan.Result.READ, ask(p))
        // The first "no" came before the scan had begun: it is not taken as the end.
        assertEquals(4, p.polls)
        assertEquals(1, p.asked)
        // One so quick that it was never seen at work.
        assertEquals(LibraryRescan.Result.READ, ask(Scanning("jelly", listOf(false))))
    }

    @Test fun aServerThatRefusesOrGoesOnOrFailsSaysWhich() {
        assertEquals(LibraryRescan.Result.ADMIN, ask(Scanning("jelly", listOf(false), admin = false)))
        assertEquals(LibraryRescan.Result.SLOW, ask(Scanning("jelly", listOf(true)), waitMs = 5))
        assertEquals(LibraryRescan.Result.SLOW, ask(Scanning("jelly", listOf(null)), waitMs = 5))
        assertEquals(LibraryRescan.Result.FAILED, ask(Scanning("jelly", listOf(false), error = "no answer")))
    }

    @Test fun onlyTheTickedSongsServersAndSyncs() {
        val hey = Track("s1", "First Song", listOf("Band"))
        val other = Track("s2", "Second Song", listOf("Band"))
        fun job(id: String, dst: String) = SyncJob(id, "Sync $id", PlaylistRef("spotify", "p-$id", "p"), PlaylistRef(dst, "t-$id", "t"))
        fun run(id: String, vararg missing: Track) = SyncReport("r-$id", id, "Sync $id", 1_780_000_000_000L, 1000, sourceCount = 9, unmatched = missing.map { it.title }, unmatchedTracks = missing.toList())
        env.store.update { it.copy(jobs = listOf(job("a", "subsonic"), job("b", "subsonic@2"), job("c", "funkwhale")), reports = listOf(run("a", hey), run("b", other), run("c", hey))) }
        val services = { id: String -> when (id) { "subsonic" -> SubsonicProvider(); "subsonic@2" -> SubsonicProvider("2"); else -> FunkwhaleProvider() } }
        assertNull(LibraryRescan.plan(env.store.data, services))
        Wanted.mark(env.store, Wanted.list(env.store.data).filter { it.title == "First Song" }.map { it.id }, got = true)
        val plan = LibraryRescan.plan(env.store.data, services)!!
        // Funkwhale has no such call, and nothing of the second server's is ticked.
        assertEquals(LibraryRescan.Plan(listOf("subsonic"), listOf("a"), 1), plan)
        assertEquals(listOf("a"), LibraryRescan.ready(env, plan).map { it.id })
        assertTrue(SubsonicProvider().canStartScan)
        assertFalse(FunkwhaleProvider().canStartScan)
    }
}
