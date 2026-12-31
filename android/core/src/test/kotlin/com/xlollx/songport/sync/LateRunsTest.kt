package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LateRunsTest {
    private val h = 3_600_000L
    private val start = 1_750_000_000_000L
    private fun job(id: String = "j", every: Int = 360, last: Long = start) = SyncJob(
        id = id, name = id, source = PlaylistRef("a", "1", "One"), target = PlaylistRef("b", "2", "Two"), everyMinutes = every, lastRunEpoch = last,
    )
    private fun data(vararg j: SyncJob, server: Set<String> = emptySet()) = StoreData(jobs = j.toList()).let { d -> if (server.isEmpty()) d else d.copy(handedOver = server.associateWith { HandedOver("s", 1) }) }
    private fun line(d: StoreData, now: Long, seen: LateRuns.Late? = null, running: Set<String> = emptySet(), boot: Long = 0, armedAt: Long = start) =
        LateRuns.line(d, seen, LateRuns.armed(emptyMap(), d, armedAt), running, boot, now)

    @Test fun aSyncHeldBackIsSaidWithItsTime() {
        val d = data(job())
        assertNull("due at 6 h, 11 h late", line(d, start + 17 * h))
        assertEquals(LateRuns.Late("j", start + 6 * h), line(d, start + 18 * h))
        assertNull("running now", line(d, start + 18 * h, running = setOf("j")))
    }

    @Test fun oneEveryFewDaysMaySlipByItsInterval() {
        val d = data(job(every = 2880))
        assertNull(line(d, start + 95 * h))
        assertEquals(start + 48 * h, line(d, start + 96 * h)!!.due)
    }

    @Test fun neverWhereThePersonChoseIt() {
        val now = start + 40 * h
        listOf(
            data(job().copy(enabled = false)), data(job(every = 0)), data(job().copy(wifiOnly = true)), data(job(), server = setOf("j")),
        ).forEach { assertNull(line(it, now)) }
    }

    @Test fun neverForTheTimeThePhoneWasOffOrTheSyncWasPaused() {
        val now = start + 40 * h
        assertNull("on since 5 h", line(data(job()), now, boot = now - 5 * h))
        val off = data(job().copy(enabled = false)); val on = data(job())
        val armed = LateRuns.armed(LateRuns.armed(emptyMap(), off, start), on, now - h)
        assertNull("turned on an hour ago, its last run long before", LateRuns.line(on, null, armed, emptySet(), 0, now))
        assertEquals("the count goes on with the same schedule", armed, LateRuns.armed(armed, on, now))
        assertNull("a schedule not seen before counts from now", LateRuns.line(on, null, emptyMap(), emptySet(), 0, now))
    }

    @Test fun aLateStartIsNewsForAWeek() {
        val began = start + 30 * h
        val seen = LateRuns.Late("j", start + 6 * h, began)
        val d = data(job(last = began + 5 * 24 * h))
        assertEquals(seen, line(d, began + 5 * 24 * h, seen, armedAt = start))
        assertNull(line(data(job(last = began + 8 * 24 * h)), began + 8 * 24 * h, seen))
        assertNull("its sync is off now", line(data(job().copy(enabled = false)), began + h, seen))
        assertTrue(LateRuns.late(job(), start, start + 12 * h)); assertFalse(LateRuns.late(job(), start, start + 12 * h - 1))
    }
}
