package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Put it all back as it was" where the order is written as the whole list: a listing late or in part never takes a song off the playlist. */
class TimeMachineOrderTest {
    private class Shop : MemoryService("shop") {
        var wrote = false
        var after = 0
        /** What the [after]-th listing once something was added gives. */
        var shows: (Int, List<Track>) -> List<Track> = { _, all -> all }
        var cutAt = 0
        var orders = 0
        override val canReorder = true
        override val reorderWritesWhole = true
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { super.addTracks(ctx, playlistId, tracks); wrote = true }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).let { if (wrote) shows(++after, it) else it }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
            orders++
            if (cutAt > 0) { lists[playlistId] = ordered.take(cutAt).toMutableList(); throw PlaylistCut(cutAt, ordered.size, "only $cutAt of ${ordered.size} are there") }
            lists[playlistId] = ordered.toMutableList()
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var svc: Shop
    private val pause = shrinkRereadMs
    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"), durationMs = 200_000)
    private fun ids() = svc.lists["p"]!!.map { it.id }

    /** A playlist of 100 songs; the first five left, and one came since. */
    @Before fun setUp() {
        shrinkRereadMs = 0
        env = ContractEnv(); svc = Shop()
        Providers.testDoubles = listOf(svc)
        PlaylistHistory.record(env, svc, "p", "Mine", (1..100).map { t(it) }, 1_800_000_000_000L)
        svc.lists["p"] = ((6..100).map { t(it) } + t(500)).toMutableList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = pause }

    private fun back(): TimeMachine.Result = runBlocking {
        val m = TimeMachine.moments(env, svc, "p", "Mine").first { it.count == 100 }
        TimeMachine.restore(env, svc, TimeMachine.plan(env, svc, "p", "Mine", m), TimeMachine.How.EXACT)
    }
    private val was = (1..100).map { "s$it" }
    private val short = listOf<Pair<String, (List<Track>) -> List<Track>>>(
        "the five just added are not listed yet" to { l -> l.filter { it.id !in setOf("s1", "s2", "s3", "s4", "s5") } },
        "two of them are not" to { l -> l.filter { it.id !in setOf("s2", "s4") } },
        "two of the others" to { l -> l.filter { it.id !in setOf("s40", "s70") } },
        "half" to { l -> l.take(l.size / 2) },
    )

    /** The song that came since is not listed any more, so it cannot be taken out: it is named, not passed over. */
    @Test fun aSongThatIsNotListedIsNamedAsLeft() {
        svc.shows = { _, all -> all.filter { it.id != "s500" } }
        val r = back()
        assertEquals(0, r.removed)
        assertTrue(r.failed.toString(), r.failed.any { "Song number 500" in it })
        assertTrue(ids().containsAll(was + "s500"))
    }

    @Test fun shortForGoodTheOrderIsLeftAndThatIsSaid() {
        for ((what, part) in short) {
            setUp()
            svc.shows = { _, all -> part(all) }
            val r = back()
            assertTrue("$what: ${ids().size}", ids().containsAll(was))
            assertEquals(what, 0, svc.orders)
            assertTrue("$what: ${r.failed}", r.failed.any { it.startsWith("time_machine_order_off") })
        }
    }

    @Test fun shortOnceItIsReadAgain() {
        for ((what, part) in short) for (which in 1..2) {
            setUp()
            svc.shows = { n, all -> if (n == which) part(all) else all }
            val r = back()
            assertEquals("$what, listing $which: ${r.failed}", was.toSet(), ids().filter { it != "s500" }.toSet())
            if (r.failed.isEmpty()) assertEquals(what, was, ids())
        }
    }

    @Test fun aWriteThatStopsHalfWayIsSaidInItsOwnWords() {
        svc.cutAt = 50
        val e = back().failed
        assertTrue(e.toString(), e.any { it == "only 50 of 100 are there" })
    }
}
