package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pause on a multi sync whose syncs are woken one by one, each by its own work, as on the phone ([NwayPause]). */
class NwayPauseTest {
    private val services = listOf("npa", "npb", "npc", "npd").map { MemoryService(it) }
    private lateinit var env: ContractEnv
    private lateinit var group: SharedGroup
    private lateinit var other: SharedGroup
    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    @Before fun setUp() {
        Features.build = true
        env = ContractEnv()
        services.forEach { it.lists["mix"] = ArrayList(); it.lists["gym"] = ArrayList() }
        Providers.testDoubles = services
        fun make(list: String) = Nway.create(env, list, services.mapIndexed { i, s -> PlaylistRef(s.id, list, list) to (i == 0) })
        group = make("mix")
        other = make("gym")
    }

    @After fun tearDown() {
        NwayPause.resumeAll()
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        Providers.testDoubles = emptyList()
        Features.build = false
    }

    private fun jobs(g: SharedGroup = group) = Nway.jobsOf(env.store.data, g.id)
    /** A wake by the schedule, as the app's worker does it. */
    private fun wake(i: Int, at: Long, g: SharedGroup = group): Boolean {
        val job = jobs(g)[i]
        val paused = NwayPause.holds(env.store.data, job, at)
        SyncState.start(job.id, scheduled = true)
        if (paused) SyncState.pause(job.id)
        return paused
    }

    @Test fun theOnesThatWakeLaterWaitWithTheOthersUntilResume() {
        assertFalse("nothing is paused", wake(0, now))
        NwayPause.pause(env, group.id, now)
        assertTrue(wake(1, now + 10 * minute))
        // Long after: the first still waits, so the run is still paused.
        assertTrue(wake(2, now + 300 * minute))
        assertFalse("another multi sync is not held", wake(0, now + minute, other))
        NwayPause.resume(env, group.id)
        assertTrue(SyncState.paused.value.isEmpty())
        assertFalse("resumed: the next one starts as usual", wake(3, now + 301 * minute))
    }

    /** Paused past its last step, the one at work ends: the next ones of that run wait in its place, those of the next run do not. */
    @Test fun theOneAtWorkCanEndMeanwhile() {
        wake(0, now)
        NwayPause.pause(env, group.id, now)
        SyncState.finish(jobs()[0].id)
        assertTrue(NwayPause.holds(env.store.data, jobs()[1], now + 14 * minute))
        assertFalse(NwayPause.holds(env.store.data, jobs()[1], now + 31 * minute))
        assertTrue(wake(1, now + 14 * minute))
        NwayPause.resume(env, group.id)
        SyncState.finish(jobs()[1].id)
        assertFalse("resumed for all of them", NwayPause.holds(env.store.data, jobs()[2], now + 15 * minute))
    }

    @Test fun oneResumedByItselfOrStoppedHoldsNothing() {
        wake(0, now)
        NwayPause.pause(env, group.id, now)
        SyncState.resume(jobs()[0].id)
        assertFalse(NwayPause.holds(env.store.data, jobs()[1], now + minute))
        NwayPause.pause(env, group.id, now + 2 * minute)
        NwayStop.stop(env, group.id, now + 3 * minute)
        SyncState.finish(jobs()[0].id)
        assertFalse(NwayPause.holds(env.store.data, jobs()[1], now + 4 * minute))
    }

    /** "Pause all" holds the multi syncs at work whole, and none that does nothing now. */
    @Test fun pauseAllHoldsThoseAtWork() {
        wake(0, now)
        NwayPause.pauseAll(env, now)
        assertEquals(setOf(jobs()[0].id), SyncState.paused.value)
        assertTrue(NwayPause.holds(env.store.data, jobs()[1], now + minute))
        assertFalse(NwayPause.holds(env.store.data, jobs(other)[1], now + minute))
        NwayPause.resumeAll()
        assertFalse(NwayPause.holds(env.store.data, jobs()[1], now + 2 * minute))
    }
}
