package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** "A new playlist every week": one a week, with its date, and the ones of before left as they are. */
class WeeklyCopiesTest {
    private val env = ContractEnv()
    private val src = MemoryService("wsrc")
    private val dst = MemoryService("wdst")
    private var now = 0L

    private fun t(prefix: String, n: Int) = Track(id = "$prefix$n", title = "Song number $n", artists = listOf("Band"), album = "Album", durationMs = 200_000)
    private fun day(d: String) { now = LocalDate.parse(d).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    private fun run(): SyncJob = runBlocking {
        val r = SyncEngine(env, { now }).run(env.store.job("w")!!)
        assertTrue(r.error, r.ok)
        env.store.job("w")!!
    }
    private fun titles(id: String?) = dst.lists.getValue(id!!).map { it.title.substringAfterLast(' ').toInt() }

    @Before fun setUp() {
        Providers.testDoubles = listOf(src, dst)
        src.catalogue += (1..9).map { t("s", it) }; dst.catalogue += (1..9).map { t("d", it) }
        src.lists["p"] = (1..3).mapTo(ArrayList()) { t("s", it) }; src.names["p"] = "Weekly finds"
        dst.lists["mine"] = mutableListOf(t("d", 9)); dst.names["mine"] = "Kept"
        env.store.upsertJob(SyncJob(id = "w", name = "Weekly", source = PlaylistRef("wsrc", "p", "Weekly finds"), target = PlaylistRef("wdst", "mine", "Kept"), mirrorRemovals = true, weeklyCopies = true))
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun oneAWeekAndTheOldOnesStay() {
        day("2026-12-28") // a Monday
        val first = run()
        assertEquals("Kept 2026-12-28", first.target.playlistName)
        assertEquals("the playlist it wrote to before is left alone", listOf(9), titles("mine"))
        assertEquals(listOf(1, 2, 3), titles(first.target.playlistId))
        // The same week, over the end of the year: the same playlist follows the source.
        src.lists["p"] = (2..4).mapTo(ArrayList()) { t("s", it) }
        day("2027-01-03")
        assertEquals(first.target.playlistId, run().target.playlistId)
        assertEquals(setOf(2, 3, 4), titles(first.target.playlistId).toSet())
        // The next one, with the source as it was: a new playlist all the same.
        day("2027-01-05")
        val second = run()
        assertEquals("Kept 2027-01-05", second.target.playlistName)
        assertEquals(setOf(2, 3, 4), titles(second.target.playlistId).toSet())
        assertEquals("the old one stays", setOf(2, 3, 4), titles(first.target.playlistId).toSet())
        assertEquals(3, dst.lists.size)
    }

    @Test fun aRunThatFailsMakesNoSecondOne() {
        day("2026-12-28")
        src.failure = com.xlollx.songport.model.ProviderException("no network")
        runBlocking { assertFalse(SyncEngine(env, { now }).run(env.store.job("w")!!).ok) }
        assertEquals(setOf("mine"), dst.lists.keys)
        src.failure = null
        day("2026-12-29"); run(); day("2026-12-30"); run()
        assertEquals(2, dst.lists.size)
    }

    @Test fun offIsAsItWas() {
        env.store.changeJob("w") { it.copy(weeklyCopies = false) }
        day("2026-12-28"); run(); day("2027-01-05")
        val j = run()
        assertEquals("mine", j.target.playlistId); assertEquals("Kept", j.target.playlistName); assertEquals(0, j.weeklyCopyAt); assertNull(j.weeklyCopyId)
        assertEquals(setOf("mine"), dst.lists.keys)
    }

    @Test fun aSyncThatCameFromAnotherDeviceKeepsThisWeeksCopy() {
        dst.lists["w1"] = ArrayList(); dst.names["w1"] = "Kept 2026-12-28"
        env.store.changeJob("w") { it.copy(target = it.target.copy(playlistId = "w1", playlistName = "Kept 2026-12-28")) }
        day("2026-12-31")
        assertEquals("w1", run().target.playlistId)
        day("2027-01-04")
        assertEquals("Kept 2027-01-04", run().target.playlistName)
    }

    @Test fun namesAndWhereItCanBe() {
        val d = LocalDate.parse("2026-12-28")
        assertEquals("Mix 2026-12-28", WeeklyCopies.name("Mix 2026-12-21", d))
        assertEquals("Best of 2026 2026-12-28", WeeklyCopies.name("Best of 2026", d))
        assertEquals("2026-12-28", WeeklyCopies.name("2026-12-21", d))
        val j = env.store.job("w")!!
        assertTrue(WeeklyCopies.offered(j))
        val liked = j.copy(target = PlaylistRef("wdst", MusicProvider.LIKED_ID, "Liked"))
        val two = j.copy(linkedJobId = "x")
        for (no in listOf(liked, two)) {
            assertFalse(WeeklyCopies.offered(no))
            assertThrows(IllegalArgumentException::class.java) { WeeklyCopies.chosen(no, true) }
            assertFalse("not said: off where it cannot be", WeeklyCopies.chosen(no, null).weeklyCopies)
        }
    }
}
