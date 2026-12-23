package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A block of additions that fails after the service took part of it (YouTube one video at a time,
 * a timeout after the write) is tried track by track only for what the target does not hold:
 * the tracks already in never go in twice.
 */
class PartialAddRetryTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Partial

    /**
     * A target that, on the first block, takes [takes] tracks and then fails with [error]; one by one it adds as ever.
     * The failed block does not drop the listing kept ([keepsListings]): every Bridge up to 1.15.5.
     */
    class Partial : MemoryService("mdst") {
        var takes = 0
        var error: Exception? = null
        /** Thrown by reads once the block failed: a target that cannot be read again. */
        var readFailureAfter: Exception? = null
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            val e = error
            if (e != null && tracks.size > 1) {
                addCalls++
                lists.getOrPut(playlistId) { ArrayList() } += tracks.take(takes)
                error = null
                readFailureAfter?.let { failure = it }
                throw e
            }
            super.addTracks(ctx, playlistId, tracks)
        }
    }

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = Partial()
        Providers.testDoubles = listOf(src, dst)
        val tracks = (1..45).map { Track(id = "s$it", title = "Song $it", artists = listOf("Band"), durationMs = 200_000) }
        src.lists["p"] = tracks.toMutableList()
        dst.lists["t"] = ArrayList()
        tracks.forEach { dst.catalogue += it.copy(id = "d${it.id}") }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job() = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t")).also { env.store.upsertJob(it) }

    @Test fun aBlockThatFailedPartWayAddsOnlyWhatIsMissing() = runBlocking {
        // 29 went in, then the 30th (a video gone) failed the block; one by one it is refused again.
        dst.takes = 29
        dst.error = ProviderException("video not found (HTTP 404)")
        dst.refuseIds = setOf("ds30")
        val r = SyncEngine(env).run(job())
        val ids = dst.lists["t"]!!.map { it.id }
        assertEquals(44, ids.size)
        assertEquals(44, ids.distinct().size)
        assertEquals(44, r.added)
        // The block, then only the 16 it did not take, one by one.
        assertEquals(1 + 16, dst.addCalls)
        // Refused one by one: rejected with the service's answer, by its source track, not "not found" (#95).
        assertEquals(setOf("s30"), r.rejected.keys)
        assertTrue(r.unmatched.toString(), r.unmatched.none { it.contains("Song 30") })
        assertTrue(r.unmatchedTracks.any { it.id == "s30" })
    }

    @Test fun aTimeoutAfterTheWholeBlockWentInAddsNothingTwice() = runBlocking {
        dst.takes = 45
        dst.error = java.net.SocketTimeoutException("timeout")
        val r = SyncEngine(env).run(job())
        assertEquals(45, dst.lists["t"]!!.size)
        assertEquals(45, dst.lists["t"]!!.map { it.id }.distinct().size)
        assertEquals(45, r.added)
        assertEquals(1, dst.addCalls)
        assertEquals(null, r.error)
    }

    /**
     * Spotify (web) through a Bridge that still serves the listing it read before the write: Spotify
     * took the whole block and answered 502. The read that follows asks for the playlist as it is now.
     */
    @Test fun theTargetIsReadAgainAsItIsNowNotAsTheConnectorKeptIt() = runBlocking {
        dst.keepsListings = true
        dst.takes = 45
        dst.error = ProviderException("Spotify addToPlaylist: HTTP 502, outcome unknown")
        val r = SyncEngine(env).run(job())
        assertEquals(45, dst.lists["t"]!!.size)
        assertEquals(45, dst.lists["t"]!!.map { it.id }.distinct().size)
        assertEquals(45, r.added)
        assertEquals(1, dst.addCalls)
    }

    @Test fun aTargetThatCannotBeReadAgainLeavesTheBlockForTheNextRun() = runBlocking {
        dst.takes = 10
        dst.error = ProviderException("HTTP 500")
        dst.readFailureAfter = ProviderException("HTTP 400")
        val r = SyncEngine(env).run(job())
        // Nothing tried one by one: the 10 it took stay once, the block waits for the next run.
        assertEquals(1, dst.addCalls)
        assertEquals(10, dst.lists["t"]!!.size)
        assertEquals(45, r.notAdded.size)
        dst.failure = null
        val next = SyncEngine(env).run(env.store.job("j")!!)
        assertEquals(45, dst.lists["t"]!!.size)
        assertEquals(45, dst.lists["t"]!!.map { it.id }.distinct().size)
        assertEquals(35, next.added)
    }
}
