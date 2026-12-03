package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The copy of the destination before a big change (roadmap 2.3): a run with many songs to add takes
 * it first and says so; a small one does not; a copy that cannot be made stops a run by hand before
 * any write until the person says to go ahead, while a scheduled run goes ahead and says so; a restore puts every list back as it was, in its order,
 * and never removes anything.
 */
class DestinationCopiesTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: Destination
    private lateinit var engine: SyncEngine

    /** A destination with liked songs, whose playlist list can be made to fail or slow. */
    class Destination : MemoryService("mdst") {
        var listFailure: Exception? = null
        var listDelayMs = 0L
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override suspend fun playlists(ctx: Env): List<Playlist> {
            listFailure?.let { throw it }
            if (listDelayMs > 0) kotlinx.coroutines.delay(listDelayMs)
            return super.playlists(ctx).filter { !MusicProvider.isLibrary(it.id) }
        }
    }

    private val words = listOf("Amber", "Bridge", "Cobalt", "Desert", "Ember", "Falcon", "Glacier", "Harbor", "Indigo", "Jungle",
        "Kettle", "Lantern", "Meadow", "Nebula", "Orchid", "Pepper", "Quartz", "Raven")
    /** Song [n] (0-based), with a title nothing else shares. */
    private fun t(prefix: String, n: Int) = Track(id = "$prefix$n", title = "${words[n / words.size]} ${words[n % words.size]}",
        artists = listOf("Artist ${words[n % words.size]}"), album = "Album", durationMs = 120_000L + n * 1_000L)

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = Destination()
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
        dst.lists["t"] = ArrayList()
        dst.lists["other"] = mutableListOf(t("o", 1), t("o", 2), t("o", 3))
        dst.lists[MusicProvider.LIKED_ID] = mutableListOf(t("l", 4), t("l", 5))
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(songs: Int, target: String = "t", source: String = "p"): SyncJob {
        src.lists[source] = (0 until songs).map { t("s", it) }.toMutableList()
        (0 until songs).map { t("d", it) }.forEach { if (dst.catalogue.none { c -> c.id == it.id }) dst.catalogue += it }
        dst.lists.getOrPut(target) { ArrayList() }
        return SyncJob(id = "job-" + System.nanoTime(), name = "Big one", source = PlaylistRef("msrc", source, source), target = PlaylistRef("mdst", target, target))
            .also { env.store.upsertJob(it) }
    }

    @Test fun aBigSyncCopiesTheDestinationFirstAndSaysSo() = runBlocking {
        val r = engine.run(job(DestinationCopies.BIG_CHANGES + 20))
        assertNull(r.error)
        assertEquals(120, r.added)
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_destination_copy(mdst,") })
        val copies = DestinationCopies.list(env)
        assertEquals(1, copies.size)
        assertEquals("mdst", copies[0].provider)
        assertEquals("Big one", copies[0].reason)
        val copy = DestinationCopies.load(env, copies[0].id)!!
        // As the destination was before the run: the target still empty, the other lists whole and in order.
        assertEquals(emptyList<String>(), copy.parts.first { it.id == "t" }.tracks.map { it.id })
        assertEquals(listOf("o1", "o2", "o3"), copy.parts.first { it.id == "other" }.tracks.map { it.id })
        assertEquals(listOf("l4", "l5"), copy.parts.first { it.id == MusicProvider.LIKED_ID }.tracks.map { it.id })
    }

    @Test fun aSmallSyncMakesNoCopy() = runBlocking {
        val r = engine.run(job(3))
        assertNull(r.error)
        assertEquals(3, r.added)
        assertTrue(DestinationCopies.list(env).isEmpty())
        assertFalse(r.notes.toString(), r.notes.any { it.startsWith("note_destination_copy") })
    }

    @Test fun copiesTurnedOffMakeNone() = runBlocking {
        env.store.updateSettings { it.copy(destinationCopies = 0) }
        assertNull(engine.run(job(120)).error)
        assertTrue(DestinationCopies.list(env).isEmpty())
    }

    @Test fun severalNewSyncsToOneServiceAreCopiedOnceEvenWhenSmall() = runBlocking {
        // A transfer of three playlists: three syncs made together, none run yet.
        val a = job(3, target = "t", source = "p")
        val b = job(4, target = "t2", source = "p2")
        job(2, target = "t3", source = "p3")
        assertNull(engine.run(a).error)
        assertEquals(1, DestinationCopies.list(env).size)
        // The batch's next sync: the copy made before the batch stands for it.
        val rb = engine.run(b)
        assertNull(rb.error)
        assertEquals(1, DestinationCopies.list(env).size)
        assertTrue(rb.notes.toString(), rb.notes.any { it.startsWith("note_destination_copy(mdst,") })
    }

    @Test fun severalNewSyncsToOneServiceRunTogetherShareOneCopy() = runBlocking {
        // Three syncs of a batch started at once (three workers): each needs the copy, and reading the
        // destination takes a while, so they overlap. The first copies; the others wait and take it.
        val jobs = listOf(job(3, target = "t", source = "p"), job(4, target = "t2", source = "p2"), job(2, target = "t3", source = "p3"))
        dst.listDelayMs = 300
        val reports = jobs.map { j -> async(kotlinx.coroutines.Dispatchers.Default) { SyncEngine(env).run(j) } }.awaitAll()
        reports.forEach { r ->
            assertNull(r.error)
            assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_destination_copy(mdst,") })
        }
        assertEquals(1, DestinationCopies.list(env).size)
    }

    @Test fun aFailedCopyStopsARunByHandBeforeAnyWriteUntilThePersonSaysGoAhead() = runBlocking {
        val j = job(120)
        dst.listFailure = ProviderException("mdst: 503")
        val r = engine.run(j)
        assertTrue(r.copyFailed)
        assertNull(r.copyWarning)
        assertTrue(r.error, r.error!!.startsWith("error_destination_copy(mdst,mdst: 503)"))
        assertEquals(0, r.added)
        assertTrue(dst.lists["t"]!!.isEmpty())
        // "Go ahead without a copy": the next run by hand takes it.
        DestinationCopies.confirmWithoutCopy(env, j.id)
        val go = engine.run(j)
        assertNull(go.error)
        assertFalse(go.copyFailed)
        assertNull(go.copyWarning)
        assertEquals(120, go.added)
        assertTrue(env.logs.toString(), env.logs.any { "going ahead without it, as confirmed" in it })
        // Used once.
        assertFalse(DestinationCopies.takeConfirmation(env, j.id))
    }

    @Test fun aFailedCopyOnAScheduledRunGoesAheadAndSaysSo() = runBlocking {
        val j = job(120)
        dst.listFailure = ProviderException("mdst: 503")
        // A "go ahead" waiting for a run by hand is left to it: a scheduled run needs none.
        DestinationCopies.confirmWithoutCopy(env, j.id)
        val r = engine.run(j, unattended = true)
        assertNull(r.error)
        assertFalse(r.copyFailed)
        assertEquals(120, r.added)
        assertEquals(120, dst.lists["t"]!!.size)
        val line = r.copyWarning!!
        assertTrue(line, line.startsWith("note_destination_copy_missed(mdst,mdst: 503)"))
        // A line of the run's report, and what the bell and the channels are told.
        assertTrue(r.notes.toString(), line in r.notes)
        assertTrue(env.store.report(r.id)!!.copyWarning == line)
        assertTrue(com.xlollx.songport.notify.Notify.Event.NO_COPY in com.xlollx.songport.notify.Notify.events(r))
        assertEquals("notice", com.xlollx.songport.notify.Notify.runKind(r))
        val m = com.xlollx.songport.notify.Notify.message(j.name, r, setOf(com.xlollx.songport.notify.Notify.Event.NO_COPY))!!
        assertTrue(m.text, "note_destination_copy_missed" in m.text)
        assertNull(com.xlollx.songport.notify.Notify.message(j.name, r, setOf(com.xlollx.songport.notify.Notify.Event.REVIEW)))
        assertTrue(DestinationCopies.list(env).isEmpty())
        assertTrue(env.logs.toString(), env.logs.any { "scheduled run, going ahead without it" in it })
        assertTrue(DestinationCopies.takeConfirmation(env, j.id))
    }

    @Test fun aRestorePutsBackTheExactListsInTheirOrderAndRemovesNothing() = runBlocking {
        dst.lists["keep"] = mutableListOf(t("k", 1), t("k", 2), t("k", 3), t("k", 4))
        dst.lists["gone"] = mutableListOf(t("g", 5), t("g", 6))
        val summary = DestinationCopies.take(env, dst, "Big one")
        // Since then: a song out of "keep" and one in, "gone" deleted, a like taken away, "other" as it was.
        dst.lists["keep"] = mutableListOf(t("k", 1), t("k", 3), t("k", 4), t("x", 9))
        dst.lists.remove("gone")
        dst.lists[MusicProvider.LIKED_ID]!!.removeAll { it.id == "l4" }
        val copy = DestinationCopies.load(env, summary.id)!!
        val preview = DestinationCopies.preview(env, dst, copy).associateBy { it.id }
        assertEquals(DestinationCopies.Action.COPY, preview["keep"]!!.action)
        assertEquals(DestinationCopies.Action.RECREATE, preview["gone"]!!.action)
        assertEquals(DestinationCopies.Action.SAME, preview["other"]!!.action)
        assertEquals(DestinationCopies.Action.ADD_MISSING, preview[MusicProvider.LIKED_ID]!!.action)
        assertEquals(1, preview[MusicProvider.LIKED_ID]!!.count)
        assertNull("an empty list has nothing to give back", preview["t"])

        val done = DestinationCopies.restore(env, dst, copy, preview.values.toList(), preview.keys)
        assertEquals(emptyList<String>(), done.failed)
        assertEquals(3, done.lists)
        val copyName = DestinationCopies.copyName("keep", summary.takenAt)
        assertEquals(listOf("k1", "k2", "k3", "k4"), dst.lists[copyName]!!.map { it.id })
        assertEquals(listOf("g5", "g6"), dst.lists["gone"]!!.map { it.id })
        assertEquals(listOf("k1", "k3", "k4", "x9"), dst.lists["keep"]!!.map { it.id })
        assertEquals(setOf("l4", "l5"), dst.lists[MusicProvider.LIKED_ID]!!.map { it.id }.toSet())
        assertEquals(listOf("o1", "o2", "o3"), dst.lists["other"]!!.map { it.id })
    }

    @Test fun onlyTheChosenListsAreRestored() = runBlocking {
        dst.lists["gone"] = mutableListOf(t("g", 5))
        dst.lists["gone2"] = mutableListOf(t("g", 6))
        val summary = DestinationCopies.take(env, dst, "Big one")
        dst.lists.remove("gone"); dst.lists.remove("gone2")
        val copy = DestinationCopies.load(env, summary.id)!!
        val preview = DestinationCopies.preview(env, dst, copy)
        DestinationCopies.restore(env, dst, copy, preview, setOf("gone2"))
        assertNull(dst.lists["gone"])
        assertEquals(listOf("g6"), dst.lists["gone2"]!!.map { it.id })
    }

    @Test fun theNewestCopiesOfEachServiceAreKept() = runBlocking {
        env.store.updateSettings { it.copy(destinationCopies = 3) }
        repeat(5) { DestinationCopies.take(env, dst, "run $it", now = 1_000_000L + it * 60_000L) }
        val left = DestinationCopies.list(env)
        assertEquals(listOf("run 4", "run 3", "run 2"), left.map { it.reason })
        assertTrue(DestinationCopies.delete(env, left[0].id))
        assertEquals(2, DestinationCopies.list(env).size)
    }
}
