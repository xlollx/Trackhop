package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review of 2.6.0 (25 December 2026), [GoneSongs]: a streaming service withdraws a song of a pair kept equal,
 * and its lookup of one song fails at that very run (a limit, an outage). What happens TODAY, on made-up services.
 */
class ReviewGoneLookupTest {
    private class Service(id: String) : MemoryService(id) {
        var looksUp = false
        /** What every lookup answers with, in place of a word about the song. */
        var fails: Int? = null
        val asked = ArrayList<String>()
        override suspend fun offer(ctx: Env, trackId: String): Offer? {
            if (!looksUp) return null
            asked += trackId
            fails?.let { throw ProviderException("$serviceId: HTTP $it", code = it) }
            return if (catalogue.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var a: Service
    private lateinit var m: Service

    private fun song(s: Service, n: Int) = Track("${s.id}$n", "Song $n", listOf("Band"), "Album", 200_000, isrc = "QZABC27" + n.toString().padStart(5, '0'))
    private fun songs(s: Service) = s.lists.getValue("mix").map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun sync() = runBlocking { listOf("ba", "ab").map { engine.run(env.store.job(it)!!) } }.onEach { assertTrue(it.error, it.ok) }

    private fun start() {
        env = ContractEnv(); engine = SyncEngine(env)
        a = Service("rga"); m = Service("rgm").apply { looksUp = true }
        for (p in listOf(a, m)) { p.catalogue += (1..100).map { song(p, it) }; p.lists["mix"] = p.catalogue.toMutableList() }
        Providers.testDoubles = listOf(a, m)
        env.store.upsertJob(SyncJob(id = "ab", name = "pair", source = PlaylistRef("rga", "mix", "Mix"), target = PlaylistRef("rgm", "mix", "Mix"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = PlaylistRef("rgm", "mix", "Mix"), target = PlaylistRef("rga", "mix", "Mix"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
        repeat(2) { sync() }
        assertEquals((1..100).toList(), songs(a))
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    /** The service says that it no longer has them: they stay on the other side (2.5.0's rule, as GoneFromServiceTest has it). */
    @Test fun withdrawnAndTheLookupAnswers() {
        start()
        m.lists.getValue("mix").removeAll { it.id == "rgm3" || it.id == "rgm40" }; m.catalogue.removeAll { it.id == "rgm3" || it.id == "rgm40" }
        repeat(2) { sync() }
        assertEquals((1..100).toList(), songs(a))
    }

    /**
     * The same two songs, and every lookup answers 429 or 503 at that run. TODAY: nobody is asked again, the songs count as
     * taken out by the person, and they leave the other side at once. WANTED: they wait for a run whose lookup answers,
     * as a like does in the same case (GoneLikesTest).
     */
    @Test fun withdrawnWhileTheLookupFails() {
        for (code in listOf(429, 503)) {
            start()
            m.fails = code
            m.lists.getValue("mix").removeAll { it.id == "rgm3" || it.id == "rgm40" }; m.catalogue.removeAll { it.id == "rgm3" || it.id == "rgm40" }
            val reports = sync()
            assertEquals("HTTP $code: asked once, then no more", listOf("rgm3"), m.asked)
            assertEquals("HTTP $code: removed from the other side", (1..100).toList() - listOf(3, 40), songs(a))
            assertEquals("and nothing is said of it", emptyList<String>(), reports.flatMap { it.notes }.filter { it.startsWith("note_gone_from_service") || "held" in it })
        }
    }
}
