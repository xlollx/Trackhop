package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.RemovalsLimited
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Songs taken out of the playlist a service keeps for the likes (Amazon Music), one request each: ten
 * at a time, so that Stop acts in between, and what a limit left is asked again by the next run, never
 * remembered as a song the service refuses to remove.
 */
class RemovalsLimitedTest {
    /** Limits the requests after [removalLimit] removals; [likes] is the playlist it keeps for the likes. */
    private class Likes : MemoryService("mdst") {
        var likes: String? = "t"
        var removalLimit: Int? = null
        val blocks = ArrayList<Int>()
        private var done = 0
        override fun isLikes(playlistId: String?) = playlistId == likes
        override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
            blocks += tracks.size
            val taken = tracks.take(((removalLimit ?: Int.MAX_VALUE) - done).coerceAtLeast(0))
            removeTracks(ctx, playlistId, taken)
            done += taken.size
            if (taken.size < tracks.size) throw RemovalsLimited(tracks.drop(taken.size).map { it.id }.toSet(), "too many requests")
            return emptySet()
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Likes

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = Likes()
        Providers.testDoubles = listOf(src, dst)
        val all = (1..100).map { Track(id = "s$it", title = "Song $it", artists = listOf("Band"), durationMs = 200_000) }
        src.lists["p"] = all.take(75).toMutableList()
        dst.lists["t"] = all.map { it.copy(id = "d${it.id}") }.toMutableList()
        dst.catalogue += dst.lists["t"]!!
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job() = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = true).also { env.store.upsertJob(it) }

    @Test fun whatALimitLeftIsRemovedByTheNextRun() = runBlocking {
        dst.removalLimit = 13
        val r = SyncEngine(env).run(job())
        assertNull(r.error)
        assertEquals(13, r.removed)
        // Ten, then the block the limit cut; the third is not asked.
        assertEquals(listOf(10, 10), dst.blocks)
        assertTrue(r.notes.toString(), "note_not_removed_limited(12,mdst)" in r.notes)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("removing stopped") && it.contains("12 tracks left for the next run") })
        assertTrue(env.logs.none { it.contains("that removing does not take away") })
        dst.removalLimit = null
        val r2 = SyncEngine(env).run(job())
        assertEquals(12, r2.removed)
        assertEquals(75, dst.lists["t"]!!.size)
    }

    @Test fun stopActsBetweenBlocks() = runBlocking {
        var steps = 0
        try {
            SyncEngine(env).run(job()) { p -> if (p.step == Progress.Step.REMOVING && ++steps == 2) throw CancellationException("stopped") }
            fail()
        } catch (e: CancellationException) { }
        assertEquals(listOf(10), dst.blocks)
        assertEquals(90, dst.lists["t"]!!.size)
    }

    @Test fun anyOtherPlaylistIsAskedInOneCallAsBefore() = runBlocking {
        dst.likes = null
        assertEquals(25, SyncEngine(env).run(job()).removed)
        assertEquals(listOf(25), dst.blocks)
    }
}
