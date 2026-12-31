package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.KeptOut
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The preview names the songs behind "N ignored" and "N are the same song as another one", and each can be taken back. */
class PreviewNamesTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private lateinit var engine: SyncEngine

    private fun song(id: String, title: String, isrc: String? = null, album: String = "") = Track(id, title, listOf("Paper Lanterns"), album = album, isrc = isrc, durationMs = 200_000)
    private val one = song("s1", "Glass Harbour", "QZAAA2600001", "First")
    private val again = song("s2", "Glass Harbour", "QZAAA2600001", "Best Of")
    private val other = song("s3", "Quiet Engines", "QZAAA2600003")

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc"); dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        src.lists["p"] = mutableListOf(one, again, other)
        dst.lists["t"] = mutableListOf()
        dst.catalogue += listOf(song("d1", "Glass Harbour", "QZAAA2600001"), song("d3", "Quiet Engines", "QZAAA2600003"))
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(target: String? = "t", ignored: List<String> = emptyList()) =
        SyncJob("j", "Evening", PlaylistRef("msrc", "p", "p"), PlaylistRef("mdst", target, "t"), ignoredSourceIds = ignored).also { env.store.upsertJob(it) }
    private suspend fun preview(j: SyncJob) = engine.plan(env.store.job(j.id)!!, createTarget = false, interactive = true)

    @Test fun theSongsThatAreOneSongThereAreNamed() = runBlocking {
        val j = job()
        val p = preview(j)
        val shared = p.sharing.single()
        assertEquals("d1", shared.target.id)
        assertEquals("Glass Harbour", shared.target.title)
        assertEquals(listOf("s1", "s2"), shared.sources.map { it.id })
        // As many as the note counts.
        assertEquals(1, p.sharing.sumOf { it.sources.size - 1 })
        assertTrue(p.notes.any { "note_shared_songs" in it || "same song" in it })
        // There already: named from the playlist.
        engine.run(j)
        assertEquals(listOf("s1", "s2"), preview(j).sharing.single().sources.map { it.id })
        assertEquals("Glass Harbour", preview(j).sharing.single().target.title)
    }

    @Test fun saidNotTheSameSongItIsLookedForOnItsOwn() = runBlocking {
        val j = job()
        val shared = preview(j).sharing.single()
        dst.catalogue += song("d2", "Glass Harbour", "QZAAA2600001", "Best Of")
        engine.twoSongs(j, listOf(MatchReview(shared.sources[1], shared.target, 0.0)))
        assertTrue(env.store.areTwoSongs("msrc", "s2", "mdst", "d1"))
        val p = preview(j)
        assertTrue(p.sharing.isEmpty())
        assertEquals(setOf("d1", "d2", "d3"), p.toAdd.map { it.id }.toSet())
        engine.run(j)
        assertEquals(setOf("d1", "d2", "d3"), dst.lists["t"]!!.map { it.id }.toSet())
    }

    @Test fun theIgnoredSongsAreNamedAndLetInAgain() = runBlocking {
        val j = job(ignored = listOf("s3"))
        val p = preview(j)
        assertEquals(1, p.ignored)
        assertEquals(listOf("Quiet Engines"), p.keptOut.map { it.track.title })
        assertEquals(setOf("s3"), KeptOut.still(env, j, listOf("s1", "s3")))
        assertTrue(KeptOut.letIn(env, j, "s3"))
        assertFalse(KeptOut.letIn(env, j, "s3"))
        assertEquals(emptySet<String>(), KeptOut.still(env, j, listOf("s3")))
        val after = preview(j)
        assertEquals(0, after.ignored)
        assertTrue(after.toAdd.any { it.id == "d3" })
    }

    /** Ignored for the service by another sync, and a destination still to make. */
    @Test fun ignoredForTheServiceAndANewDestination() = runBlocking {
        val j = job(target = null)
        env.store.putIgnored("msrc", "s3", FileStore.matchTarget("mdst", null))
        val p = preview(j)
        assertEquals(1, p.ignored)
        assertEquals(listOf("s3"), p.keptOut.map { it.track.id })
        assertTrue(KeptOut.letIn(env, j, "s3"))
        assertEquals(0, preview(j).ignored)
    }
}
