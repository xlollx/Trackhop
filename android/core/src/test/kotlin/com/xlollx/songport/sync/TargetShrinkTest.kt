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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The target's size check: a target listed far smaller than the last run left it is read again, and
 * still that small the run stops before writing (a listing read in part would add everything again,
 * thousands of writes). The preview goes on and says so; its confirmation lets one run through.
 */
class TargetShrinkTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private lateinit var engine: SyncEngine

    // Forty songs that look nothing alike: distinct words, artists and lengths.
    private val words = listOf("Amber", "Bridge", "Cobalt", "Desert", "Ember", "Falcon", "Glacier", "Harbor", "Indigo", "Jungle",
        "Kettle", "Lantern", "Meadow", "Nebula", "Orchid", "Pepper", "Quartz", "Raven", "Saffron", "Thunder",
        "Umbrella", "Velvet", "Willow", "Xenon", "Yonder", "Zephyr", "Anchor", "Blossom", "Canyon", "Dynamo",
        "Eclipse", "Fjord", "Granite", "Horizon", "Island", "Jasmine", "Kayak", "Lagoon", "Mirage", "Nectar")
    private fun t(id: String, n: Int) = Track(id = id, title = words[n - 1] + " Song", artists = listOf("Artist ${words[n - 1]}"),
        album = words[n - 1] + " Album", durationMs = 120_000L + n * 9_000L)

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        shrinkRereadMs = 0
        src.lists["p"] = (1..40).map { t("s$it", it) }.toMutableList()
        dst.catalogue += (1..40).map { t("d$it", it) }
        dst.lists["t"] = (1..40).map { t("d$it", it) }.toMutableList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = 3_000L }

    private fun job(): SyncJob =
        SyncJob(id = "job-" + System.nanoTime(), name = "test", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"))
            .also { env.store.upsertJob(it) }

    @Test fun aTargetReadInPartTwiceStopsTheRunBeforeAnyWrite() = runBlocking {
        val j = job()
        assertNull(engine.run(j).error)
        dst.shortReads += listOf(3, 3)
        val r = engine.run(j)
        assertEquals(40, r.targetShrunkFrom)
        assertTrue(r.error, r.error!!.startsWith("error_target_shrunk(mdst,3,40)"))
        assertEquals(0, r.added)
        assertEquals(40, dst.lists["t"]!!.size)
    }

    @Test fun aSecondReadThatIsWholeLetsTheRunGoOn() = runBlocking {
        val j = job()
        engine.run(j)
        dst.shortReads += 3
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(0, r.added)
        assertEquals(0, r.targetShrunkFrom)
    }

    /** A connector that keeps listings (the Bridge, two minutes): the second read is a read, not the short listing served again. */
    @Test fun theSecondReadIsNotTheListingTheConnectorKept() = runBlocking {
        val j = job()
        engine.run(j)
        dst.keepsListings = true
        dst.shortReads += 3
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(0, r.added)
        assertEquals(40, dst.lists["t"]!!.size)
    }

    @Test fun thePreviewSaysItAndItsConfirmationLetsOneRunThrough() = runBlocking {
        val j = job()
        engine.run(j)
        // Really emptied down to 5.
        dst.lists["t"] = dst.lists["t"]!!.take(5).toMutableList()
        val plan = engine.plan(j, createTarget = false, interactive = true)
        assertEquals(40, plan.targetShrunkFrom)
        assertEquals(35, plan.toAdd.size)
        assertTrue(plan.notes.toString(), plan.notes.any { it == "note_target_shrunk(mdst,5,40)" })
        assertEquals(40, engine.run(j).targetShrunkFrom)
        env.store.confirmTargetShrink(j.id)
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(35, r.added)
        // Scheduled runs never use a confirmation.
        env.store.confirmTargetShrink(j.id)
        dst.lists["t"] = dst.lists["t"]!!.take(5).toMutableList()
        assertEquals(40, engine.run(j, unattended = true).targetShrunkFrom)
    }

    /** A personal server whose ids change (Jellyfin after the files moved): the playlist reads empty. */
    @Test fun aServerPlaylistEmptiedByALibraryChangeSaysSoAndIsRebuiltOnlyWhenConfirmed() = runBlocking {
        val server = object : MemoryService("mserver") { override val losesIds: Boolean get() = true }
        server.catalogue += (1..40).map { t("d$it", it) }
        server.lists["t"] = (1..40).map { t("d$it", it) }.toMutableList()
        Providers.testDoubles = listOf(src, server)
        val j = SyncJob(id = "lib", name = "test", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mserver", "t", "t")).also { env.store.upsertJob(it) }
        assertNull(engine.run(j).error)
        server.lists["t"] = mutableListOf()
        val stopped = engine.run(j)
        assertEquals("error_target_library_changed(mserver)", stopped.error)
        assertTrue(stopped.targetEmptied)
        assertEquals(0, server.lists["t"]!!.size)
        val plan = engine.plan(j, createTarget = false, interactive = true)
        assertTrue(plan.targetEmptied)
        assertTrue(plan.notes.toString(), plan.notes.contains("error_target_library_changed(mserver)"))
        // The rebuild is the run anyway the user confirms.
        env.store.confirmTargetShrink(j.id)
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(40, server.lists["t"]!!.size)
    }

    /** A personal server whose ids change, that says when it last scanned its library, and moves entries. */
    private class LibraryServer : MemoryService("mserver") {
        var scan: Long? = null
        override val losesIds: Boolean get() = true
        override suspend fun lastScan(ctx: Env): Long? = scan
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            lists[playlistId] = ordered.toMutableList()
        }
    }

    private fun libraryJob(server: LibraryServer): SyncJob {
        server.catalogue += (1..40).map { t("d$it", it) }
        server.lists["t"] = (1..40).map { t("d$it", it) }.toMutableList()
        Providers.testDoubles = listOf(src, server)
        return SyncJob(id = "lib-" + System.nanoTime(), name = "test", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mserver", "t", "t"))
            .also { env.store.upsertJob(it) }
    }

    /** Files converted on the server (FLAC to MP3), its library scanned after the last run: part of the playlist went. */
    @Test fun aPlaylistEmptiedInPartAfterANewerScanIsALibraryChangeRebuiltInTheSourcesOrder() = runBlocking {
        val server = LibraryServer()
        val j = libraryJob(server)
        assertNull(engine.run(j).error)
        // Only the last five entries are left; the scan came after that run.
        server.lists["t"] = server.lists["t"]!!.takeLast(5).toMutableList()
        server.scan = System.currentTimeMillis() + 1_000
        val stopped = engine.run(j)
        assertEquals("error_target_library_changed_part(mserver,35)", stopped.error)
        assertTrue(stopped.targetEmptied)
        assertEquals(40, stopped.targetShrunkFrom)
        assertEquals(5, server.lists["t"]!!.size)
        val plan = engine.plan(j, createTarget = false, interactive = true)
        assertTrue(plan.targetEmptied)
        assertFalse(plan.rebuild)
        assertTrue(plan.notes.toString(), plan.notes.contains("error_target_library_changed_part(mserver,35)"))
        // Rebuild: the missing songs again, and the whole playlist in the source's order, not after the five left.
        env.store.confirmTargetShrink(j.id)
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(35, r.added)
        assertEquals((1..40).map { "d$it" }, server.lists["t"]!!.map { it.id })
    }

    /** The same short listing without a scan newer than the last run: still a suspect answer, as ever. */
    @Test fun aPlaylistShortWithoutANewerScanKeepsTheIncompleteAnswerGuard() = runBlocking {
        val server = LibraryServer()
        val j = libraryJob(server)
        server.scan = System.currentTimeMillis() - 60_000
        assertNull(engine.run(j).error)
        server.lists["t"] = server.lists["t"]!!.takeLast(5).toMutableList()
        val stopped = engine.run(j)
        assertEquals("error_target_shrunk(mserver,5,40)", stopped.error)
        assertFalse(stopped.targetEmptied)
        // A server that cannot tell: the same.
        server.scan = null
        assertEquals("error_target_shrunk(mserver,5,40)", engine.run(j).error)
        assertTrue(engine.plan(j, createTarget = false, interactive = true).notes.contains("note_target_shrunk(mserver,5,40)"))
        // Run anyway: the missing ones are added after the others, the order left alone (no rebuild).
        env.store.confirmTargetShrink(j.id)
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(((36..40) + (1..35)).map { "d$it" }, server.lists["t"]!!.map { it.id })
    }

    @Test fun smallTargetsAreNotChecked() = runBlocking {
        src.lists["p"] = src.lists["p"]!!.take(10).toMutableList()
        dst.lists["t"] = dst.lists["t"]!!.take(10).toMutableList()
        val j = job()
        engine.run(j)
        dst.lists["t"] = dst.lists["t"]!!.take(1).toMutableList()
        val r = engine.run(j)
        assertNull(r.error)
        assertEquals(9, r.added)
    }
}
