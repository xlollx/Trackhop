package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.DailyLimit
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
import java.time.Instant
import java.time.ZoneId

/**
 * YouTube's quota of the day used up in the middle of a sync: no waits (nothing changes before the quota
 * renews), and the note says when the search goes on instead of "in a few minutes".
 */
class DailyLimitTest {
    private lateinit var env: ContractEnv

    /** Answers [allowed] searches, then refuses as YouTube does; its adds may be refused too. */
    private inner class Quota(val allowed: Int, val addsToo: Boolean = false) : MemoryService("mdst") {
        var searches = 0
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            if (++searches > allowed) throw ProviderException("yt_used_up", DailyLimit("09:00"), 403)
            return super.search(ctx, track)
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            if (addsToo) throw ProviderException("yt_used_up", DailyLimit("09:00"), 403)
            super.addTracks(ctx, playlistId, tracks)
        }
    }

    @Before fun setUp() { env = ContractEnv() }
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private val songs = (1..20).map { Track(id = "s$it", title = "Song $it", artists = listOf("Band"), durationMs = 200_000) }

    private fun job(dst: MemoryService, targetId: String? = "t"): SyncJob {
        val src = MemoryService("msrc")
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = songs.toMutableList()
        dst.catalogue += songs.map { it.copy(id = "d${it.id}") }
        if (targetId != null) dst.lists[targetId] = ArrayList()
        return SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", targetId, "t")).also { env.store.upsertJob(it) }
    }

    @Test fun theNoteSaysWhenTheSearchGoesOn() = runBlocking {
        val dst = Quota(5)
        val r = withTimeout(8_000) { SyncEngine(env).run(job(dst)) }
        assertEquals(null, r.error)
        assertTrue(r.notes.toString(), r.notes.any { it == "note_search_daily(5,20,09:00)" })
        assertFalse(r.notes.toString(), r.notes.any { it.startsWith("note_search_interrupted") })
        assertTrue(r.searchInterrupted)
        assertEquals(5, dst.lists["t"]!!.size)
        assertEquals("not searched is not \"not found\"", 0, r.unmatched.size)
        assertFalse(env.logs.toString(), env.logs.any { it.contains("is throttling") })
    }

    @Test fun addsRefusedForTheDayWaitForTheNextRun() = runBlocking {
        val dst = Quota(20, addsToo = true)
        val job = job(dst)
        env.store.putMatches(songs.associate { FileStore.cacheKey("msrc", it.id, "mdst") to "d${it.id}" })
        val r = SyncEngine(env).run(job)
        assertEquals(null, r.error)
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_not_added_limited(20") })
    }

    private suspend fun preview(job: SyncJob) = SyncEngine(env).plan(job, createTarget = false, interactive = true)

    @Test fun thePreviewOfANewPlaylistSaysItToo() = runBlocking {
        val plan = withTimeout(8_000) { preview(job(Quota(5), targetId = null)) }
        assertEquals(5, plan.toAdd.size)
        assertTrue(plan.notes.toString(), "yt_used_up" in plan.notes)
    }

    @Test fun aPreviewThatCouldLookUpNothingIsThatAnswer() = runBlocking {
        val said = withTimeout(8_000) { runCatching { preview(job(Quota(0), targetId = null)) } }.exceptionOrNull()?.message
        assertEquals("yt_used_up", said)
    }

    @Test fun theQuotaRenewsAtMidnightPacificInTheUsersOwnTime() {
        val winter = Instant.parse("2026-12-22T15:00:00Z")
        assertEquals("09:00", QuotaMeter.renewsAt(winter, ZoneId.of("Europe/Rome")))
        assertEquals("00:00", QuotaMeter.renewsAt(winter, ZoneId.of("America/Los_Angeles")))
        assertEquals("13:30", QuotaMeter.renewsAt(winter, ZoneId.of("Asia/Kolkata")))
        // Europe changes its clocks two weeks after America: 08:00 there in between.
        assertEquals("08:00", QuotaMeter.renewsAt(Instant.parse("2026-03-20T15:00:00Z"), ZoneId.of("Europe/Rome")))
    }
}
