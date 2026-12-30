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
 * A service that answers well (200) with fewer tracks than it counts for the playlist: a page it
 * did not send. A sync that removes would take off the target every track left out. The source is
 * read once more; still short, the run stops before writing anything and says it in plain words
 * ("<service> gave only N of M tracks; nothing was removed, try again later").
 */
class ShortListingTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private val reread = shrinkRereadMs

    private fun t(prefix: String, n: Int) = Track(id = "$prefix$n", title = "Song number $n", artists = listOf("Band"), album = "Album", durationMs = 200_000)

    @Before fun setUp() {
        shrinkRereadMs = 0
        env = ContractEnv()
        src = MemoryService("ssrc")
        dst = MemoryService("sdst")
        Providers.testDoubles = listOf(src, dst)
        src.catalogue += (1..100).map { t("s", it) }
        dst.catalogue += (1..100).map { t("d", it) }
        // Both hold the same hundred songs: a whole run has nothing to do.
        src.lists["p"] = (1..100).map { t("s", it) }.toMutableList()
        dst.lists["t"] = (1..100).map { t("d", it) }.toMutableList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = reread }

    /** [ran]: one that has run before. The gap of a source read for the first time is not known to last ([ListingGapTest]). */
    private fun job(mirror: Boolean = true, ran: Boolean = false) = SyncJob(
        id = "j", name = "mirror", source = PlaylistRef("ssrc", "p", "p"), target = PlaylistRef("sdst", "t", "t"), mirrorRemovals = mirror, lastRunEpoch = if (ran) 1 else 0,
    ).also { env.store.upsertJob(it) }

    @Test fun aSourceShortOfItsOwnCountStopsTheRunBeforeAnyRemoval() = runBlocking {
        // The service counts 100 and sends 90, twice (the run reads it again).
        src.shortReads += listOf(90, 90)
        val r = SyncEngine(env).run(job())
        assertFalse(r.ok)
        assertEquals("error_listed_short(ssrc,90,100)", r.error)
        assertEquals(0, r.removed)
        assertEquals("nothing left the target", 100, dst.lists["t"]!!.size)
        assertTrue(env.logs.toString(), env.logs.any { "gave 90 of the 100 tracks it counts" in it && "nothing written" in it })
        // The next run reads it whole and has nothing to do.
        val next = SyncEngine(env).run(job())
        assertTrue(next.error, next.ok)
        assertEquals(0, next.removed)
        assertEquals(100, dst.lists["t"]!!.size)
    }

    @Test fun aSecondReadThatIsWholeLetsTheRunGoOn() = runBlocking {
        // The person really took ten songs out; one read comes short by more.
        repeat(10) { src.lists["p"]!!.removeAt(src.lists["p"]!!.size - 1) }
        src.shortReads += 60
        val r = SyncEngine(env).run(job())
        assertTrue(r.error, r.ok)
        assertEquals("the ten taken out by the person, not the thirty the short answer left out", 10, r.removed)
        assertEquals(90, dst.lists["t"]!!.size)
    }

    /** A connector that keeps listings (the Bridge, two minutes): the second read is a read, not the short listing served again. */
    @Test fun theSecondReadIsNotTheListingTheConnectorKept() = runBlocking {
        src.keepsListings = true
        src.shortReads += 60
        val r = SyncEngine(env).run(job())
        assertTrue(r.error, r.ok)
        assertEquals(0, r.removed)
        assertEquals(100, dst.lists["t"]!!.size)
    }

    @Test fun aSyncThatOnlyAddsIsNotStopped() = runBlocking {
        src.shortReads += listOf(90, 90)
        val r = SyncEngine(env).run(job(mirror = false))
        assertTrue(r.error, r.ok)
        assertEquals(100, dst.lists["t"]!!.size)
    }

    /**
     * Liked songs read up to the most a connector reads (a list longer than that), handed on with
     * the service's count of them all: [listed] songs of the [counted], the first eighty already on
     * the target, which also holds ten songs from past the stop.
     */
    private fun likesCutAt(listed: Int, counted: Int, mirror: Boolean): SyncJob {
        src = object : MemoryService("ssrc") {
            override suspend fun likedCount(ctx: com.xlollx.songport.platform.Env) = com.xlollx.songport.providers.LikedCount(counted)
        }
        Providers.testDoubles = listOf(src, dst)
        src.catalogue += (1..100).map { t("s", it) }
        src.lists[com.xlollx.songport.providers.MusicProvider.LIKED_ID] = (1..listed).map { t("s", it) }.toMutableList()
        dst.lists["t"] = ((1..80) + (91..100)).map { t("d", it) }.toMutableList()
        return SyncJob(id = "j", name = "likes", source = PlaylistRef("ssrc", com.xlollx.songport.providers.MusicProvider.LIKED_ID, "Liked songs"),
            target = PlaylistRef("sdst", "t", "t"), mirrorRemovals = mirror).also { env.store.upsertJob(it) }
    }

    /** Above the most that are read, a sync that only adds goes on as it did: the songs read are added, nothing else happens. */
    @Test fun likedSongsCutAtTheMostThatAreReadStillAddInASyncThatOnlyAdds() = runBlocking {
        val r = SyncEngine(env).run(likesCutAt(listed = 90, counted = 200, mirror = false))
        assertTrue(r.error, r.ok)
        assertEquals(10, r.added)
        assertEquals(0, r.removed)
        assertEquals(100, dst.lists["t"]!!.size)
    }

    /** The same list in a sync that removes: the songs past the stop are not gone from the likes, so nothing is taken off the target for them. */
    @Test fun likedSongsCutAtTheMostThatAreReadRemoveNothingInAMirror() = runBlocking {
        val r = SyncEngine(env).run(likesCutAt(listed = 90, counted = 200, mirror = true))
        // The count of the likes is new in 2.4.6, and some services count for good a few they never list:
        // the run goes on and only the removals wait.
        assertTrue(r.error, r.ok)
        assertTrue(r.notes.toString(), r.notes.any { it == "error_listed_short(ssrc,90,200)" })
        assertEquals(0, r.removed)
        assertEquals("what is listed and new was added", (1..90).toSet(), dst.lists["t"]!!.map { it.id.removePrefix("d").removePrefix("s").toInt() }.filter { it <= 90 }.toSet())
    }

    /** A count a song or two above the liked songs that come (one the service counts and never sends) holds nothing: the mirror removes as it did. */
    @Test fun likedSongsASongUnderTheServicesCountMirrorAsBefore() = runBlocking {
        val r = SyncEngine(env).run(likesCutAt(listed = 90, counted = 91, mirror = true).copy(lastRunEpoch = 1))
        assertTrue(r.error, r.ok)
        assertEquals(10, r.removed)
        assertEquals(10, r.added)
    }

    @Test fun thePreviewSaysItAndARunConfirmedThereGoesThrough() = runBlocking {
        // The service hides five songs for good (it counts them and never lists them).
        src.shortReads += listOf(95, 95)
        val j = job()
        val seen = SyncEngine(env).plan(j, createTarget = false, interactive = true)
        assertTrue(seen.notes.toString(), seen.notes.any { it == "error_listed_short(ssrc,95,100)" })
        assertTrue(seen.removalsNeedConfirmation)
        assertEquals(5, seen.toRemove.size)
        env.store.confirmRemovals(j.id, seen.toRemove.map { it.id })
        src.shortReads += listOf(95, 95)
        val r = SyncEngine(env).run(j)
        assertTrue(r.error, r.ok)
        assertEquals(5, r.removed)
        // A scheduled run never takes that way.
        src.shortReads += listOf(94, 94)
        val scheduled = SyncEngine(env).run(j, unattended = true)
        assertEquals("error_listed_short(ssrc,94,100)", scheduled.error)
        assertEquals(95, dst.lists["t"]!!.size)
    }

    @Test fun aGapOfOneInAHundredIsANormalPlaylistReadOnce() = runBlocking {
        // A hidden or local track the service counts and never lists: 99 of 100 is not short.
        src.shortReads += listOf(99, 99)
        val r = SyncEngine(env).run(job(ran = true))
        assertTrue(r.error, r.ok)
        assertEquals("read once", 1, src.shortReads.size)
        assertFalse(env.logs.toString(), env.logs.any { "reading it again" in it })
        assertEquals(1, r.removed)
    }

    @Test fun aDeletedVideoDoesNotBlockTheRemovalsThePersonMade() = runBlocking {
        // The service counts a deleted video it never lists; the person took song 50 out.
        src.lists["p"]!!.removeAt(49)
        src.lists["p"]!!.add(t("gone", 1).copy(title = "Deleted video"))
        src.shortReads += 99
        val r = SyncEngine(env).run(job(ran = true))
        assertTrue(r.error, r.ok)
        assertEquals(1, r.removed)
        assertFalse(dst.lists["t"]!!.any { it.id == "d50" })
        assertEquals(99, dst.lists["t"]!!.size)
    }

    @Test fun theToleranceGrowsWithThePlaylist() {
        assertFalse(answeredShort(100, 98))
        assertTrue(answeredShort(100, 97))
        assertFalse(answeredShort(1000, 980))
        assertTrue(answeredShort(1000, 979))
        assertFalse(answeredShort(-1, 0))
    }

    /** A source read from a site's pages (Last.fm without Pro): it gives what it could read and says how many rows it left out. */
    private class Pages(id: String) : MemoryService(id) {
        var unread = 0
        override fun leftOut(playlistId: String): Int = unread
    }

    /** The source's page shows a hundred rows and [unread] of them could not be read: the list holds the others. */
    private fun pages(unread: Int): Pages = Pages("ssrc").also { p ->
        p.lists["p"] = (1..100 - unread).map { t("s", it) }.toMutableList()
        p.unread = unread
        Providers.testDoubles = listOf(p, dst)
    }

    /** One row is within what a count may differ by (2%) and is still a song the source holds: never removed. */
    @Test fun aSingleRowTheSourceCouldNotReadRemovesNothing() = runBlocking {
        pages(1)
        val r = SyncEngine(env).run(job())
        assertTrue(r.error, r.ok)
        assertTrue(r.notes.toString(), r.notes.any { it == "error_listed_short(ssrc,99,100)" })
        assertEquals(0, r.removed)
        assertEquals(100, dst.lists["t"]!!.size)
        // Nor in a sync that follows a source changing by itself, where the cap on large removals does not hold.
        val follows = job().copy(followsChanges = true).also { env.store.upsertJob(it) }
        val alone = SyncEngine(env).run(follows, unattended = true)
        assertTrue(alone.notes.toString(), alone.ok && alone.notes.any { it == "error_listed_short(ssrc,99,100)" })
        assertEquals(100, dst.lists["t"]!!.size)
        // The preview says it and asks, as for any source that answered short.
        val seen = SyncEngine(env).plan(job(), createTarget = false, interactive = true)
        assertTrue(seen.notes.toString(), seen.notes.any { it == "error_listed_short(ssrc,99,100)" })
        assertTrue(seen.removalsNeedConfirmation)
    }

    @Test fun aCopyThatOnlyAddsGoesOnWithTheRowsRead() = runBlocking {
        pages(8)
        dst.lists["t"] = (1..50).map { t("d", it) }.toMutableList()
        val r = SyncEngine(env).run(job(mirror = false))
        assertTrue(r.error, r.ok)
        assertEquals(42, r.added)
        assertEquals(92, dst.lists["t"]!!.size)
    }

    /** A service that gives another part of the list at each reading: the person is told how many of how many came, whatever the sync does, and the next one goes on from there. */
    @Test fun aListThatCameInPartIsSaidToBeOne() = runBlocking {
        val parts = object : MemoryService("ssrc") {
            var unread = 60
            override val givesInParts = true
            override fun leftOut(playlistId: String): Int = unread
        }
        Providers.testDoubles = listOf(parts, dst)
        dst.lists["t"] = mutableListOf()
        for (mirror in listOf(false, true)) {
            // Other songs than before.
            parts.lists["p"] = (if (mirror) 61..100 else 1..40).map { t("s", it) }.toMutableList()
            val r = SyncEngine(env).run(job(mirror = mirror))
            assertTrue(r.error, r.ok)
            assertEquals(40, r.added)
            assertEquals(0, r.removed)
            assertTrue(r.notes.toString(), "note_source_in_part(ssrc,40,100)" in r.notes)
        }
        assertEquals("what the first reading brought stays", 80, dst.lists["t"]!!.size)
        parts.unread = 0
        parts.lists["p"] = (1..100).map { t("s", it) }.toMutableList()
        val whole = SyncEngine(env).run(job())
        assertEquals(20, whole.added)
        assertFalse(whole.notes.toString(), whole.notes.any { "note_source_in_part" in it })
    }

    @Test fun aMirrorWithNothingToRemoveGoesOnToo() = runBlocking {
        pages(8)
        dst.lists["t"] = (1..50).map { t("d", it) }.toMutableList()
        val r = SyncEngine(env).run(job())
        assertTrue(r.error, r.ok)
        assertEquals(42, r.added)
        assertEquals(0, r.removed)
    }

    @Test fun aSourceReadWholeRemovesAsBefore() = runBlocking {
        pages(0).lists["p"]!!.removeAt(99)
        val r = SyncEngine(env).run(job())
        assertTrue(r.error, r.ok)
        assertEquals(1, r.removed)
    }
}
