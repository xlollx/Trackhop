package com.xlollx.songport.shared

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The hourly look for new songs of a shared playlist: one read of the channel, a run only for additions. */
class GroupNewsTest {
    private var now = 1_800_000_000_000L
    private val ntfy = FakeNtfy({ now })
    private val server = MockWebServer().apply { dispatcher = ntfy; start() }
    private val address = server.url("/").toString()
    private val ana = ContractEnv()
    private val ben = ContractEnv()
    private lateinit var a: SharedGroup
    private lateinit var b: SharedGroup

    private fun song(n: Int) = Track("t$n", "Song $n", listOf("Band"), "Album", 200_000, isrc = "QZABC26" + "$n".padStart(5, '0'))
    private fun local(n: String) = PlaylistRef("mtidal", n, n)
    private fun edit(f: (SyncJob) -> SyncJob) = ben.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == b.jobId) f(it) else it }) }

    /** Ben's sync brought in what the group holds now. */
    private fun benRan() { SharedGroups.refresh(ben, b); edit { it.copy(lastRunEpoch = now) }; now += 1000 }
    private fun due() = GroupNews.due(ben).map { it.id }

    @Before fun setUp() {
        SigCache.clear()
        SharedGroups.clock = { now }
        a = SharedGroups.create(ana, "Road trip", address, "ntfy", "Ana", "TIDAL", local("ana"), transport = Invite.NTFY)
        SharedGroups.add(ana, a, listOf(song(1), song(2), song(3)))
        b = SharedGroups.join(ben, Invite.parse(SharedTransports.invite(ana, a).link())!!, "", "", "Ben", "Spotify", local("ben")).first
        benRan()
    }

    @After fun tearDown() {
        SharedGroups.clock = { System.currentTimeMillis() }
        server.shutdown()
    }

    @Test fun aSongAddedByAnotherRunsTheSyncThatBringsItInAndOnlyThatOne() {
        SharedGroups.add(ana, a, listOf(song(4)))
        assertEquals(listOf(b.jobId), due())
        // Until it has run: a run that did not come (no network) is asked for again.
        now += 3_600_000
        assertEquals(listOf(b.jobId), due())
        benRan()
        assertEquals(emptyList<String>(), due())
    }

    @Test fun lookingCostsOneRequestAndSendsNothing() {
        val asked = server.requestCount; val sent = ntfy.published
        repeat(5) { now += 3_600_000; assertEquals(emptyList<String>(), due()) }
        assertEquals(asked + 5, server.requestCount)
        assertEquals(sent, ntfy.published)
    }

    @Test fun openingTheGroupsPageDoesNotHideTheNews() {
        SharedGroups.add(ana, a, listOf(song(4)))
        SharedGroups.refresh(ben, b)
        assertEquals(listOf(b.jobId), due())
    }

    @Test fun removalsWaitForTheUsualRunAlsoTogetherWithAdditions() {
        SharedGroups.remove(ana, a, listOf(song(1)))
        assertEquals(emptyList<String>(), due())
        SharedGroups.add(ana, a, listOf(song(4)))
        assertEquals(emptyList<String>(), due())
    }

    @Test fun oneselfsOwnSongsAreNoNews() {
        SharedGroups.add(ana, a, listOf(song(4)))
        val job = ana.store.job(a.jobId)!!.copy(lastRunEpoch = now - 10_000)
        assertFalse(GroupNews.look(ana, a, job))
    }

    @Test fun onlyAnIntervalOverAnHourAndUpToSix() {
        fun wanted(f: (SyncJob) -> SyncJob): Boolean { edit(f); return GroupNews.wanted(ben.store.data).isNotEmpty() }
        assertTrue(wanted { it })
        assertFalse("off", wanted { it.copy(enabled = false) })
        assertFalse("every hour already", wanted { it.copy(enabled = true, everyMinutes = 60) })
        assertTrue(wanted { it.copy(everyMinutes = 180) })
        assertFalse("once a day was chosen", wanted { it.copy(everyMinutes = null, schedule = Schedule.DAILY) })
        assertFalse("by hand", wanted { it.copy(schedule = Schedule.MANUAL) })
        assertFalse("never ran", wanted { it.copy(schedule = Schedule.EVERY_6H, lastRunEpoch = 0) })
        edit { it.copy(lastRunEpoch = now) }
        ben.store.update { d -> d.copy(groups = d.groups.map { it.copy(transport = Invite.FOLDER) }) }
        assertTrue("a shared folder is read by its usual runs only", GroupNews.wanted(ben.store.data).isEmpty())
    }

    /** Its scheduled runs wait (PluginNeeds): new songs do not make it fail once an hour, and the channel is not asked. */
    @Test fun aRestoredSyncWithoutItsPluginWaitsForThatNotForNews() {
        SharedGroups.add(ana, a, listOf(song(4)))
        ben.store.update { it.copy(pluginWaits = setOf(b.jobId)) }
        val asked = server.requestCount
        assertEquals(emptyList<String>(), due())
        assertEquals(asked, server.requestCount)
        ben.store.update { it.copy(pluginWaits = emptySet()) }
        assertEquals(listOf(b.jobId), due())
    }

    @Test fun aChannelOutOfReachIsLeftForTheUsualRun() {
        SharedGroups.add(ana, a, listOf(song(4)))
        ntfy.signIns = setOf("Bearer tk_other")
        assertEquals(emptyList<String>(), due())
    }
}
