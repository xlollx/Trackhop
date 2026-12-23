package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A target its server left with a part of its songs while it was written again: the run says so as its error, never as a note under "done". */
class PlaylistCutTest {
    private class Cut(id: String) : MemoryService(id) {
        var cut = true
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            if (cut) throw PlaylistCut(1, ordered.size, "cut")
            lists[playlistId] = ordered.toMutableList()
        }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun aTargetLeftShortFailsTheRun() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("csrc"); val dst = Cut("cdst")
        Providers.testDoubles = listOf(src, dst)
        fun song(i: Int, id: String) = Track(id = "$id$i", title = "Song $i", artists = listOf("Band $i"), durationMs = 200_000)
        src.lists["p"] = mutableListOf(song(2, "s"), song(1, "s"))
        dst.catalogue += listOf(song(1, "d"), song(2, "d"))
        dst.lists["t"] = mutableListOf(song(1, "d"), song(2, "d"))
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("csrc", "p", "p"), target = PlaylistRef("cdst", "t", "t"), keepOrder = true)
        env.store.upsertJob(job)
        assertEquals("cut", SyncEngine(env).run(job).error)
        assertNotNull(env.store.job("j")!!.lastReportId)
        dst.cut = false
        assertNull(SyncEngine(env).run(env.store.job("j")!!).error)
        assertEquals(listOf("d2", "d1"), dst.lists["t"]!!.map { it.id })
    }

    /** Left short while the songs just added were checked: what the run added and matched is kept all the same. */
    @Test fun theRunsAdditionsAndMatchesAreKept() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("csrc")
        val dst = object : MemoryService("cdst") {
            override val losesIds: Boolean get() = true
            override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> = ids.toSet() - catalogue.mapTo(HashSet()) { it.id }
            override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
                val known = catalogue.mapTo(HashSet()) { it.id }
                return super.tracks(ctx, playlistId).filter { it.id in known }
            }
            override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean = throw PlaylistCut(1, tracks.size, "cut")
        }
        Providers.testDoubles = listOf(src, dst)
        fun song(i: Int, id: String) = Track(id = "$id$i", title = "Song $i", artists = listOf("Band $i"), durationMs = 200_000)
        src.lists["p"] = (1..3).map { song(it, "s") }.toMutableList()
        dst.catalogue += listOf(song(1, "d"), song(2, "d"), song(3, "new"))
        dst.lists["t"] = mutableListOf(song(1, "d"))
        // The saved match of the third is an id the server no longer has; checked today, so found out after adding.
        env.store.putMatches(mapOf(FileStore.cacheKey("csrc", "s3", "cdst") to "old3"))
        env.store.putIdCheck("cdst")
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("csrc", "p", "p"), target = PlaylistRef("cdst", "t", "t"))
        env.store.upsertJob(job)
        assertEquals("cut", SyncEngine(env).run(job).error)
        assertEquals(setOf("d2", "new3"), env.store.lastWrites("j")?.added)
        assertEquals("d2", env.store.cachedMatch("csrc", "s2", "cdst"))
        assertEquals("new3", env.store.cachedMatch("csrc", "s3", "cdst"))
    }
}
