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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reported 05/12: in To review for a sync Metal & More → Jellyfin, "p a r a d 0 x 1 c" by STARSET
 * stayed not found, while "Why wasn't it matched?" showed the right song at 97% against a 70%
 * threshold. The explanation and the sync must agree: on the score, and on what the next run does.
 */
class ExplainAgreesTest {
    private val env = ContractEnv()
    private val src = MemoryService("msrc")
    private var scan: Long? = null
    /** A Jellyfin that, like the real one, finds a song by its name as the search names it. */
    private val dst = object : MemoryService("jellyfin") {
        override suspend fun lastScan(ctx: Env): Long? = scan
        override suspend fun search(ctx: Env, track: Track): List<Track> =
            catalogue.filter { it.title.contains(track.title, ignoreCase = true) }
    }

    private val paradox = Track(id = "s1", title = "p a r a d 0 x 1 c", artists = listOf("STARSET"), album = "Horizons", durationMs = 245_000)

    private fun job(): SyncJob {
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = mutableListOf(paradox)
        dst.lists["t"] = mutableListOf()
        return SyncJob(id = "metal", name = "Metal & More", source = PlaylistRef("msrc", "p", "Metal & More"), target = PlaylistRef("jellyfin", "t", "Metal & More"))
            .also { env.store.upsertJob(it) }
    }

    @After fun clear() { Providers.testDoubles = emptyList() }

    /**
     * The cause: the song reached the library after a run had missed it (Lidarr, slskd), the miss was
     * kept for a month, and the server's last scan (the scan task, the newest song's DateCreated, which
     * Jellyfin takes from the file) did not say anything new. The run asked nothing; the explanation
     * searched live and found it. Found above the threshold by that search, the miss is forgotten.
     */
    @Test fun aSongTheExplanationFindsIsSearchedAgainByTheNextRun() = runBlocking {
        val job = job()
        val engine = SyncEngine(env)
        assertEquals(1, engine.run(job).unmatchedTracks.size)
        // The file arrives with an older date than the miss, and no scan task newer than it.
        dst.catalogue += Track(id = "j1", title = "p a r a d 0 x 1 c", artists = listOf("Starset"), album = "Another Album", durationMs = 245_000)
        scan = System.currentTimeMillis() - 3_600_000
        assertEquals("the miss is kept: nothing asked", 1, engine.run(job).unmatchedTracks.size)
        // "Why wasn't it matched?": the song, above the threshold.
        val found = engine.searchOnTarget(job, "STARSET - p a r a d 0 x 1 c", paradox)
        val why = MatchExplain.explainAll(paradox, found.hits.map { it.track }, engine.matchPolicy(job))
        assertEquals("j1", why.first().track.id)
        assertTrue(why.first().matched)
        assertEquals(Matcher.score(paradox, why.first().track, engine.matchPolicy(job)), found.hits.first().score, 1e-9)
        // The next run agrees with it: searched again, found, added.
        val r = engine.run(job)
        assertEquals(0, r.unmatchedTracks.size)
        assertEquals(listOf("j1"), dst.lists["t"]!!.map { it.id })
    }

    /** A search that still finds nothing good keeps the miss: no search on every run for it. */
    @Test fun aSearchThatFindsNothingGoodKeepsTheMiss() = runBlocking {
        val job = job()
        val engine = SyncEngine(env)
        assertEquals(1, engine.run(job).unmatchedTracks.size)
        dst.catalogue += Track(id = "j2", title = "p a r a d 0 x 1 c (Live)", artists = listOf("Someone Else"), durationMs = 400_000)
        val found = engine.searchOnTarget(job, "STARSET - p a r a d 0 x 1 c", paradox)
        assertTrue(found.hits.none { it.score >= job.policy.acceptThreshold })
        assertTrue(env.store.cachedMiss("msrc", "s1", "jellyfin"))
    }

    /**
     * The explanation scores as the engine does on a personal server: its titles may be its files'
     * names ([com.xlollx.songport.model.MatchPolicy.fileNames]). It used the sync's plain policy, and
     * showed "06 In the End" under the threshold while the run took it.
     */
    @Test fun theExplanationUsesTheEnginesPolicyOnAServer() = runBlocking {
        val job = job()
        val engine = SyncEngine(env)
        val source = Track(id = "s2", title = "In the End", artists = listOf("Linkin Park"), album = "Hybrid Theory", durationMs = 216_000)
        val file = Track(id = "j3", title = "06 In the End", artists = listOf("Linkin Park"), album = "Hybrid Theory", durationMs = 216_500)
        dst.catalogue += file
        assertTrue(engine.matchPolicy(job).fileNames)
        val hit = engine.searchOnTarget(job, "Linkin Park - In the End", source).hits.single()
        assertEquals(1.0, hit.score, 0.001)
        assertTrue(MatchExplain.explain(source, file, engine.matchPolicy(job)).matched)
        // Another target than a server: the sync's own policy, as before.
        assertEquals(job.policy, engine.matchPolicy(job.copy(target = PlaylistRef("msrc", "x", "x"))))
    }

    /** A title in spaced letters is the same as its letters joined, and the search asks that form too. */
    @Test fun spacedLettersAreOneWord() {
        assertEquals("parad0x1c", Matcher.spacedLetters("p a r a d 0 x 1 c"))
        assertEquals("parad0x1c", Matcher.spacedLetters("P.A.R.A.D.0.X.1.C"))
        assertNull(Matcher.spacedLetters("A B C"))
        assertNull(Matcher.spacedLetters("Paradox"))
        assertNull(Matcher.spacedLetters("X Gon' Give It to Ya"))
        assertEquals("parad0x1c", Matcher.titleTerms("p a r a d 0 x 1 c").last())
        val lib = Track(id = "j", title = "PARAD0X1C", artists = listOf("Starset"), album = "Horizons", durationMs = 245_000)
        assertTrue(Matcher.score(paradox, lib) >= Matcher.REVIEW_THRESHOLD)
        assertEquals(1.0, MatchExplain.explain(paradox, lib).title, 0.0)
        // Spaced letters do not make another title the same.
        assertTrue(Matcher.score(paradox, lib.copy(title = "Paradise")) < Matcher.DEFAULT_THRESHOLD)
    }
}
