package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/** A batch's totals (the end of a multi sync's run): what skipped syncs add is left out. */
class SyncLogTotalsTest {
    private fun batch(vararg o: Pair<String, SyncState.JobResult>) = SyncState.Batch("b", "g", o.map { it.first }, outcomes = o.toMap())

    @Test fun addsUpWhatRan() {
        val t = SyncLog.totals(batch("a" to SyncState.JobResult(added = 2, removed = 1, notFound = 3), "b" to SyncState.JobResult(added = 1), "c" to SyncState.JobResult(skipped = "off", added = 9)))
        assertEquals(SyncLog.Totals(2, 0, 3, 1, 3), t)
        assertEquals(true, t.ok)
    }

    @Test fun aFailureOrNothingRunIsNotOk() {
        assertEquals(false, SyncLog.totals(batch("a" to SyncState.JobResult(ok = false, error = "x"))).ok)
        assertEquals(false, SyncLog.totals(batch("a" to SyncState.JobResult(skipped = "off"))).ok)
    }
}
