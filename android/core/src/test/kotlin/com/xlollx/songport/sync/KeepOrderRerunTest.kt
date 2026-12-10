package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** #169: "Keep source order" on a source that only reorders (a Top 100) is applied on later runs, scheduled or not. */
class KeepOrderRerunTest {
    private class Movable(id: String) : MemoryService(id) {
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            lists[playlistId] = ordered.toMutableList()
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: Movable
    private lateinit var dst: Movable
    private fun song(i: Int) = Track(id = "s$i", title = "Song $i", artists = listOf("Band $i"), durationMs = 200_000)

    @Before fun setUp() {
        env = ContractEnv()
        src = Movable("osrc"); dst = Movable("odst")
        Providers.testDoubles = listOf(src, dst)
        dst.catalogue += (1..6).map { song(it).copy(id = "ds$it") }
        src.lists["p"] = (1..6).map { song(it) }.toMutableList()
        dst.lists["t"] = ArrayList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun order() = dst.lists["t"]!!.map { it.id }

    /** [versioned]: both services report one version that does not change with the order (as a count or a timestamp may). */
    private fun scenario(unattended: Boolean, versioned: Boolean) = runBlocking {
        if (versioned) { src.versions["p"] = "v1"; dst.versions["t"] = "v1" }
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("osrc", "p", "p"), target = PlaylistRef("odst", "t", "t"), keepOrder = true)
            .also { env.store.upsertJob(it) }
        val engine = SyncEngine(env)
        engine.run(job)
        assertEquals((1..6).map { "ds$it" }, order())
        // The source reorders, nothing added or removed.
        src.lists["p"] = listOf(3, 1, 2, 6, 5, 4).map { song(it) }.toMutableList()
        engine.run(env.store.job("j")!!, unattended = unattended)
        assertEquals(listOf(3, 1, 2, 6, 5, 4).map { "ds$it" }, order())
    }

    @Test fun scheduledRunRealigns() = scenario(unattended = true, versioned = false)
    @Test fun manualRunRealigns() = scenario(unattended = false, versioned = false)
    @Test fun scheduledRunRealignsWithOrderBlindVersions() = scenario(unattended = true, versioned = true)
    @Test fun manualRunRealignsWithOrderBlindVersions() = scenario(unattended = false, versioned = true)
}
