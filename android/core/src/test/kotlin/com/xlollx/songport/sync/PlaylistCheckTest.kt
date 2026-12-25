package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The weekly look: what it finds, and how little it asks for. */
class PlaylistCheckTest {
    private lateinit var env: ContractEnv
    private val day = 24 * 3_600_000L
    private val now = System.currentTimeMillis()

    /** Its listing says what plays, unless [asks]: then it is asked beside it, as Spotify and YouTube are. */
    private class Service : MemoryService("svc") {
        val reads = ArrayList<String>()
        var asks = false
        var quota = false
        var refuseAt = Int.MAX_VALUE
        val counts = HashMap<String, Int>()
        var answers: Map<String, List<UnplayableEntry>> = emptyMap()
        override val category get() = ServiceCatalog.Category.STREAMING
        override val detectsUnplayable = true
        override fun listsUnplayable(playlistId: String) = !asks
        override val movesCostQuota: Boolean get() = quota
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, id, counts[id] ?: t.size) }
        private fun asked(id: String) { reads += id; if (reads.size >= refuseAt) throw ProviderException("Too many requests", code = 429) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { asked(playlistId); return super.tracks(ctx, playlistId) }
        override suspend fun unplayable(ctx: Env, playlistId: String): List<UnplayableEntry> { asked(playlistId); return answers[playlistId].orEmpty() }
    }

    @Before fun setUp() { env = ContractEnv(); PlaylistCheck.pauseMs = 0; shrinkRereadMs = 0; env.store.updateSettings { it.copy(unplayableCheck = true) } }
    @After fun tearDown() { PlaylistCheck.pauseMs = 1_500; shrinkRereadMs = 3_000; Providers.testDoubles = emptyList(); Providers.install(emptyList()); Providers.configure(emptyMap(), connectors = emptyList()) }

    private fun t(n: Int, plays: Boolean = true) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"), durationMs = 200_000L + n * 5_000, available = plays)
    private fun run(s: Service, at: Long = now, all: Boolean = false) = runBlocking { PlaylistCheck.run(env, listOf(s), all, at) }
    private fun gone() = PlaylistNotices.entries(env).filter { it.kind == PlaylistNotices.Kind.GONE }.associate { e -> e.playlistId to e.went.map { it.id } }

    @Test fun whatNoLongerPlaysIsNotedOnceAndLeavesWhenItPlaysAgain() {
        val s = Service().apply { lists["a"] = mutableListOf(t(1), t(2, false), t(3)); lists["b"] = mutableListOf(t(4)) }
        val r = run(s)
        assertEquals(mapOf("a" to listOf("s2")), gone())
        assertEquals(1 to 1, r.gone to r.playlists)
        assertEquals(2, r.services.single().read)
        PlaylistNotices.markTold(env, PlaylistNotices.entries(env).map { it.id })
        run(s, now + 7 * day)
        assertEquals("not told again every week", emptyList<Any>(), PlaylistNotices.untold(env))
        s.lists["a"]!![1] = t(2)
        assertEquals(0, run(s, now + 14 * day).gone)
        assertEquals(emptyMap<String, Any>(), gone())
    }

    @Test fun fineLikeThisStaysQuiet() {
        val s = Service().apply { lists["a"] = mutableListOf(t(1), t(2, false), t(3, false)) }
        run(s)
        SongSwaps.acceptGone(env, "svc", "a", "s2")
        run(s, now + 7 * day)
        assertEquals(mapOf("a" to listOf("s3")), gone())
    }

    @Test fun takenOffTheListAllOfItStaysQuiet() {
        val s = Service().apply { lists["a"] = (1..70).map { t(it, false) }.toMutableList() }
        run(s)
        SongSwaps.acceptAll(env, PlaylistNotices.entries(env).single())
        run(s, now + 7 * day)
        assertEquals("the ones past the first fifty too", emptyMap<String, Any>(), gone())
        s.lists["a"]!! += t(71, false)
        run(s, now + 14 * day)
        assertEquals(mapOf("a" to listOf("s71")), gone())
    }

    @Test fun offeredOnceAfterASyncThatWentWell() {
        env.store.updateSettings { it.copy(unplayableCheck = false) }
        val s = Service()
        Providers.install(listOf(Providers.Factory("svc") { s }))
        env.store.updateSettings { it.copy(connectors = listOf("svc")) }
        assertFalse("no sync yet", PlaylistCheck.offered(env))
        env.store.addReport(SyncReport(id = "r", jobId = "j", jobName = "j", startedEpoch = now, durationMs = 1_000, added = 3))
        assertTrue(PlaylistCheck.offered(env))
        PlaylistCheck.decline(env)
        assertFalse(PlaylistCheck.offered(env))
        PlaylistCheck.set(env, true); PlaylistCheck.set(env, false)
        assertFalse("nor after trying it", PlaylistCheck.offered(env))
    }

    @Test fun aPlaylistReadByASyncIsNotReadAgain() {
        val s = Service().apply { lists["a"] = mutableListOf(t(1), t(2, false)); lists["b"] = mutableListOf(t(4)) }
        PlaylistHistory.record(env, s, "a", "a", s.lists["a"]!!, now - 2 * day, own = true)
        PlaylistHistory.settle()
        assertEquals("the sync's own reading said it", mapOf("a" to listOf("s2")), gone())
        val r = run(s)
        assertEquals(listOf("b"), s.reads)
        assertEquals("and it counts", 1, r.gone)
        run(s, now + 1, all = true)
        assertEquals("unless the person asks", setOf("a", "b"), s.reads.drop(1).toSet())
        s.reads.clear()
        run(s, now + 1, all = true)
        assertEquals("gone on with after a stop, not from the start", emptyList<String>(), s.reads)
    }

    @Test fun offNothingOfItIsNotedByASync() {
        env.store.updateSettings { it.copy(unplayableCheck = false) }
        val s = Service()
        PlaylistHistory.record(env, s, "a", "a", listOf(t(1), t(2, false)), now, own = true)
        PlaylistHistory.settle()
        assertEquals(emptyMap<String, Any>(), gone())
    }

    @Test fun aServiceThatAsksToSlowDownIsLeftAlone() {
        val s = Service().apply { asks = true; refuseAt = 2; (1..6).forEach { lists["p$it"] = mutableListOf(t(it)) } }
        val r = run(s).services.single()
        assertEquals(2, s.reads.size)
        assertEquals(1 to 4, r.read to r.later)
        assertEquals(listOf("Too many requests"), r.failed)
    }

    @Test fun aBigLibraryIsLookedAtInTurns() {
        val s = Service().apply { asks = true; (1..5).forEach { lists["p$it"] = mutableListOf(t(it)); counts["p$it"] = 4_000 } }
        assertEquals(2 to 3, run(s).services.single().let { it.read to it.later })
        run(s, now + 7 * day); run(s, now + 14 * day)
        assertEquals("the longest waiting first", listOf("p1", "p2", "p3", "p4", "p5"), s.reads.take(5))
    }

    @Test fun ofADaysQuotaATenthAtMost() {
        val s = Service().apply { asks = true; quota = true; (1..5).forEach { lists["p$it"] = mutableListOf(t(it)); counts["p$it"] = 1_000 } }
        QuotaMeter.add(env, "svc", QuotaMeter.YOUTUBE_DAILY / 2 - 10)
        assertEquals("half of the day is for the syncs", 0 to 5, run(s).services.single().let { it.read to it.later })
        assertEquals(emptyList<String>(), s.reads)
    }

    @Test fun whatTheServicePlaysInsteadIsASwapOnlyIfItIsAnotherRecording() {
        val s = Service().apply { asks = true; lists["a"] = (1..4).map { t(it) }.toMutableList() }
        s.answers = mapOf("a" to listOf(
            UnplayableEntry(t(1), 0, relinked = t(1).copy(id = "r1", album = "Another edition")),
            UnplayableEntry(t(2), 1, relinked = t(2).copy(id = "r2", title = "Song number 2 (Live)", durationMs = 260_000)),
            UnplayableEntry(t(3), 2, relinked = t(8), named = false),
            UnplayableEntry(t(4), 3),
        ))
        val r = run(s)
        assertEquals(listOf("s2" to "r2"), PlaylistNotices.entries(env).flatMap { it.pairs }.map { it.was.id to it.now.id })
        assertEquals(mapOf("a" to listOf("s4")), gone())
        assertEquals(1 to 1, r.gone to r.swapped)
        s.answers = emptyMap()
        assertEquals(0 to 0, run(s, now + 7 * day).let { it.gone to it.swapped })
    }

    @Test fun aDeletedVideoIsNamedFromTheHistory() {
        val s = Service().apply { asks = true; lists["a"] = mutableListOf(t(1), t(2)) }
        PlaylistHistory.record(env, s, "a", "a", s.lists["a"]!!.map { it.copy(available = null) }, now - 9 * day, own = true)
        s.answers = mapOf("a" to listOf(UnplayableEntry(Track("s2", "Deleted video"), 1, named = false)))
        run(s)
        assertEquals(listOf("Song number 2"), PlaylistNotices.entries(env).single().went.map { it.title })
    }

    @Test fun aPlaylistThatIsNoLongerThereHasNothingLeftToSay() {
        val s = Service().apply { lists["a"] = mutableListOf(t(1), t(2, false)); lists["b"] = mutableListOf(t(4)) }
        run(s)
        s.lists.remove("a")
        run(s, now + 7 * day)
        assertEquals(emptyMap<String, Any>(), gone())
    }

    @Test fun noNetworkIsToldApart() {
        val s = Service().apply { lists["a"] = mutableListOf(t(1)); failure = ProviderException("timeout") }
        assertTrue(run(s).nothingRead)
    }
}
