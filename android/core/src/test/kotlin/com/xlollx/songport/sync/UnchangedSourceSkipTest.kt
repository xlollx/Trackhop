package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A scheduled run skips a source that did not change (its snapshot or modification date, one light
 * call) instead of reading it whole (2.2): also towards a target without a version when the sync
 * only adds, never under another matching, and never for more than a day.
 */
class UnchangedSourceSkipTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private lateinit var engine: SyncEngine
    private var reads = 0
    private var onRead: () -> Unit = {}

    @Before fun setUp() {
        env = ContractEnv()
        src = object : MemoryService("msrc") {
            override suspend fun tracks(ctx: com.xlollx.songport.platform.Env, playlistId: String): List<Track> { reads++; onRead(); return super.tracks(ctx, playlistId) }
        }
        dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        src.lists["p"] = mutableListOf(Track("a", "Alpha", listOf("Artist"), "", 200_000))
        src.versions["p"] = "snap-1"
        dst.catalogue += Track("da", "Alpha", listOf("Artist"), "", 200_000)
        dst.lists["t"] = mutableListOf()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(mirror: Boolean = false) = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = mirror)

    private fun skipped(r: com.xlollx.songport.model.SyncReport) = r.notes.any { "note_unchanged" in it }

    @Test fun anUnchangedSourceIsNotReadAgainByAnAddOnlySync() = runBlocking {
        env.store.upsertJob(job())
        assertEquals(1, engine.run(job()).added)
        assertEquals(1, reads)
        val saved = env.store.job("j")!!
        assertEquals("snap-1", saved.sourceVersion)
        assertEquals(engine.runKey(saved), saved.versionsKey)
        assertTrue(saved.fullRunEpoch > 0)
        // No version on the target: the sync only adds, and the source is as it was.
        assertTrue(skipped(engine.run(saved, unattended = true)))
        assertEquals(1, reads)
        // Run by hand, it always reads.
        assertFalse(skipped(engine.run(env.store.job("j")!!)))
        assertEquals(2, reads)
        // The source changed: read.
        src.versions["p"] = "snap-2"
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(3, reads)
    }

    /** A list that came in part has songs left for the next run, the same version or not; the note says so. */
    @Test fun aSourceThatCameInPartIsReadAgain() = runBlocking {
        var left = 5
        src = object : MemoryService("msrc") {
            override val givesInParts = true
            override fun leftOut(playlistId: String) = left
            override suspend fun tracks(ctx: com.xlollx.songport.platform.Env, playlistId: String): List<Track> { reads++; return super.tracks(ctx, playlistId) }
        }
        src.lists["p"] = mutableListOf(Track("a", "Alpha", listOf("Artist"), "", 200_000))
        src.versions["p"] = "snap-1"
        Providers.testDoubles = listOf(src, dst)
        env.store.upsertJob(job())
        engine.run(job())
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(2, reads)
        left = 0
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertTrue("whole at last", skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(3, reads)
        // In part again when run by hand: what an earlier run certified no longer holds.
        left = 2
        engine.run(env.store.job("j")!!)
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
    }

    @Test fun aSkippedRunKeepsTheTracksToFixAndToSearchAgain() = runBlocking {
        // Two songs the target does not have: "To fix" lists them after the whole run.
        src.lists["p"]!! += Track("b", "Beta", listOf("Artist"), "", 200_000)
        src.lists["p"]!! += Track("c", "Gamma", listOf("Artist"), "", 200_000)
        env.store.upsertJob(job())
        engine.run(job())
        val listed = ToFix.items(env.store.data).map { it.track.id }.sorted()
        assertEquals(listOf("b", "c"), listed)
        // Unchanged, skipped (several times): still listed, and "Search again" still finds them.
        repeat(3) { assertTrue(skipped(engine.run(env.store.job("j")!!, unattended = true))) }
        assertEquals(listed, ToFix.items(env.store.data).map { it.track.id }.sorted())
        assertEquals(listed, env.store.lastNotFound(env.store.job("j")!!).sorted())
        // "Later" sets one aside, skipped runs or not.
        ToFix.later(env.store, ToFix.items(env.store.data).first { it.track.id == "b" })
        assertEquals(listOf("c"), ToFix.items(env.store.data).map { it.track.id })
        // The skipped runs take each other's place in the history: one, not three.
        assertEquals(2, env.store.data.reports.count { it.jobId == "j" })
    }

    @Test fun aMirrorWithoutATargetVersionAlwaysReads() = runBlocking {
        env.store.upsertJob(job(mirror = true))
        engine.run(job(mirror = true))
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(2, reads)
        // With both versions unchanged it skips, as before.
        dst.versions["t"] = "t-1"
        engine.run(env.store.job("j")!!)
        assertTrue(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(3, reads)
    }

    @Test fun anotherMatchingOrADayLaterReadsTheSourceWhole() = runBlocking {
        env.store.upsertJob(job())
        engine.run(job())
        val saved = env.store.job("j")!!
        // Saved under another matching (an update since): read once, then skipped again.
        env.store.upsertJob(saved.copy(versionsKey = saved.versionsKey + 1))
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertTrue(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        // A rule of the sync changed (artist names can differ, now): read.
        env.store.upsertJob(env.store.job("j")!!.let { it.copy(policy = it.policy.copy(artistsMayDiffer = true)) })
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertTrue(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        // The last whole read more than a day ago.
        env.store.upsertJob(env.store.job("j")!!.let { it.copy(fullRunEpoch = it.fullRunEpoch - 25L * 3_600_000) })
        assertFalse(skipped(engine.run(env.store.job("j")!!, unattended = true)))
        assertEquals(4, reads)
    }

    @Test fun rulesChangedWhileARunReadsAreNotCertifiedByIt() = runBlocking {
        env.store.upsertJob(job())
        // The matching rules are changed while the run reads the source: it went by the old ones.
        onRead = { onRead = {}; env.store.upsertJob(env.store.job("j")!!.let { it.copy(policy = it.policy.copy(artistsMayDiffer = true)) }) }
        engine.run(job())
        val saved = env.store.job("j")!!
        assertTrue(saved.policy.artistsMayDiffer)
        assertTrue(saved.versionsKey != engine.runKey(saved))
        assertFalse(skipped(engine.run(saved, unattended = true)))
    }

    @Test fun aTargetChangedWhileARunReadsIsNotCertifiedByIt() = runBlocking {
        dst.lists["t2"] = mutableListOf()
        env.store.upsertJob(job())
        // The target is changed to another playlist while the run reads the source: it synced the old one.
        onRead = { onRead = {}; env.store.upsertJob(env.store.job("j")!!.let { it.copy(target = PlaylistRef("mdst", "t2", "t2")) }) }
        engine.run(job())
        val saved = env.store.job("j")!!
        assertEquals("t2", saved.target.playlistId)
        assertTrue(saved.versionsKey != engine.runKey(saved))
        assertFalse(skipped(engine.run(saved, unattended = true)))
    }

    @Test fun aTargetMadeByTheRunIsCertifiedByIt() = runBlocking {
        val made = job().copy(target = PlaylistRef("mdst", null, "New"))
        env.store.upsertJob(made)
        engine.run(made)
        val saved = env.store.job("j")!!
        assertTrue(saved.target.playlistId != null)
        assertEquals(engine.runKey(saved), saved.versionsKey)
    }

    @Test fun anotherIgnoredSongOfTheSameCountIsAnotherKey() {
        val one = job().copy(ignoredSourceIds = listOf("a"))
        assertTrue(engine.runKey(one) != engine.runKey(one.copy(ignoredSourceIds = listOf("b"))))
        assertEquals(engine.runKey(one), engine.runKey(one.copy(ignoredSourceIds = listOf("a", "a"))))
        // None ignored: the key it had before.
        assertEquals(engine.runKey(job()), engine.runKey(job().copy(ignoredSourceIds = emptyList())))
    }
}
