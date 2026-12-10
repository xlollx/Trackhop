package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #239: a search refusal the service said not to retry (Last.fm's website answering 429) stops the
 * sync's matching at once with its plain message: no wait ladder, no second request.
 */
class NoRetryStopTest {
    private lateinit var env: ContractEnv
    private var searches = 0

    private inner class Refusing : MemoryService("mdst") {
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            searches++
            throw ProviderException("lastfm_web_refused(429)", NoRetry(), 429)
        }
    }

    @Before fun setUp() { env = ContractEnv() }
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun aNoRetryRefusalStopsTheMatchingAtOnce() = runBlocking {
        val src = MemoryService("msrc"); val dst = Refusing()
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = (1..20).map { Track(id = "s$it", title = "Song $it", artists = listOf("Band"), durationMs = 200_000) }.toMutableList()
        dst.lists["t"] = ArrayList()
        // Two songs matched before: they still go in, the search stopping or not.
        env.store.putMatches(mapOf(com.xlollx.songport.data.FileStore.cacheKey("msrc", "s1", "mdst") to "d1", com.xlollx.songport.data.FileStore.cacheKey("msrc", "s2", "mdst") to "d2"))
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t")).also { env.store.upsertJob(it) }
        val outcome = withTimeout(8_000) { runCatching { SyncEngine(env).run(job) } }
        val said = outcome.exceptionOrNull()?.message ?: outcome.getOrNull()?.let { it.error + " " + it.notes } ?: ""
        assertTrue(said, said.contains("lastfm_web_refused(429)"))
        assertEquals(1, searches)
        assertFalse(env.logs.toString(), env.logs.any { it.contains("is throttling") })
        assertTrue(env.logs.toString(), env.logs.any { it.contains("not tried again") })
        // The sync is not a failure: the matched ones are added, the rest waits (never "not found").
        assertEquals(null, outcome.getOrNull()?.error)
        assertEquals(setOf("d1", "d2"), dst.lists["t"]!!.map { it.id }.toSet())
        assertEquals(0, outcome.getOrNull()!!.unmatchedTracks.size)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("18 tracks not searched, left for the next run") })
    }
}
