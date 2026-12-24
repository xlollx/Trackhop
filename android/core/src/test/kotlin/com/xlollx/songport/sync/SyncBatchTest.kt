package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.shared.SharedProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The record of several syncs run by one worker ([SyncState.Batch]), and how the log names them ([SyncLog]). */
class SyncBatchTest {
    private val hub = PlaylistRef(SharedProvider.ID, "0123456789abcdef", "Metal & More")
    private val up = SyncJob("u1", "Metal & More · Spotify ↔", PlaylistRef("spotify", "p1", "Metal & More"), hub)
    private val down = SyncJob("d1", "Metal & More · TIDAL", hub, PlaylistRef("tidal", "p2", "Metal & More"))
    private val plain = SyncJob("12345678-aaaa", "Brani preferiti", PlaylistRef("spotify", "p3", "Brani preferiti"), PlaylistRef("ytmusic", "p4", "Brani preferiti"))

    @Test fun theRecordKeepsTheOrderWhatFinishedAndEachOutcome() {
        SyncState.batchStart("b1", "g", listOf("u1", "d1", "d2"))
        assertEquals(listOf("u1", "d1", "d2"), SyncState.batchOf("g")!!.left)
        SyncState.batchDone("b1", "u1", SyncState.JobResult(added = 2))
        SyncState.batchDone("b1", "d1", SyncState.JobResult(ok = false, error = "Signed out"))
        // Not one of its syncs: nothing changes.
        SyncState.batchDone("b1", "zz", SyncState.JobResult())
        val b = SyncState.batchOf("g")!!
        assertEquals(listOf("u1", "d1"), b.finished)
        assertEquals(listOf("d2"), b.left)
        assertEquals(3, b.place("d2"))
        assertEquals(0, b.place("zz"))
        assertTrue(b.outcomes["d1"]!!.failed)
        assertFalse(b.outcomes["u1"]!!.failed)
        assertEquals(b, SyncState.batchEnd("b1"))
        assertNull(SyncState.batchOf("g"))
        // Over: a late result makes no record again.
        SyncState.batchDone("b1", "d2", SyncState.JobResult())
        assertTrue(SyncState.batches.value.isEmpty())
    }

    /**
     * Pause on a multi sync while the one at work is at its last step: it ends without ever waiting, and the
     * pause goes to the next one, which starts paused. It was lost, and the run went on.
     */
    @Test fun aPauseOfTheWholeIsNotLostBetweenTwoOfItsSyncs() {
        val ids = listOf("u1", "d1", "d2")
        SyncState.batchStart("p1", "g", ids)
        try {
            assertTrue(SyncState.startInBatch("p1", "u1"))
            SyncState.pauseGroup("g", ids)
            assertEquals(SyncState.Run.PAUSING, SyncState.run("u1"))
            SyncState.finish("u1"); SyncState.batchDone("p1", "u1", SyncState.JobResult())
            assertTrue(SyncState.startInBatch("p1", "d1"))
            assertEquals("the next one starts paused", SyncState.Run.PAUSING, SyncState.run("d1"))
            // Resume is of the whole too.
            SyncState.resumeGroup("g", ids)
            assertEquals(SyncState.Run.RUNNING, SyncState.run("d1"))
            assertTrue(SyncState.startInBatch("p1", "d2"))
            assertEquals(SyncState.Run.RUNNING, SyncState.run("d2"))
            // One of its syncs resumed by itself (the header's "resume all"): the ones after it start as usual.
            SyncState.finish("d2")
            SyncState.pauseGroup("g", ids)
            SyncState.resume("d1")
            assertTrue(SyncState.startInBatch("p1", "d2"))
            assertEquals(SyncState.Run.RUNNING, SyncState.run("d2"))
        } finally {
            ids.forEach { SyncState.finish(it) }; SyncState.batchEnd("p1")
        }
    }

    /** Tapped in the moment between two of its syncs, with none at work. */
    @Test fun aPauseBetweenTwoOfItsSyncsReachesTheNext() {
        val ids = listOf("u1", "d1")
        SyncState.batchStart("p2", "g", ids)
        SyncState.batchStart("p3", "other", listOf("x1"))
        try {
            SyncState.pauseGroup("g", ids)
            assertTrue(SyncState.paused.value.none { it in ids })
            assertTrue(SyncState.startInBatch("p2", "u1"))
            assertEquals(SyncState.Run.PAUSING, SyncState.run("u1"))
            assertTrue(SyncState.startInBatch("p3", "x1"))
            assertEquals("another multi sync goes on", SyncState.Run.RUNNING, SyncState.run("x1"))
        } finally {
            (ids + "x1").forEach { SyncState.finish(it) }; SyncState.batchEnd("p2"); SyncState.batchEnd("p3")
        }
    }

    /** "Pause all" and "Resume all" on the notification: the turns still to come too, those of several plain syncs as well. */
    @Test fun pauseAllReachesTheTurnsStillToCome() {
        SyncState.batchStart("p4", null, listOf("y1", "y2"))
        SyncState.start("z1")
        try {
            SyncState.pauseAll()
            assertEquals(setOf("z1"), SyncState.paused.value)
            assertTrue(SyncState.startInBatch("p4", "y1"))
            assertEquals(setOf("z1", "y1"), SyncState.paused.value)
            SyncState.resumeAll()
            assertTrue(SyncState.paused.value.isEmpty())
            assertTrue(SyncState.startInBatch("p4", "y2"))
            assertTrue(SyncState.paused.value.isEmpty())
        } finally {
            listOf("y1", "y2", "z1").forEach { SyncState.finish(it) }; SyncState.batchEnd("p4")
        }
    }

    /** Paused for long, its worker is stopped by the phone and started again, the same batch: the others do not start meanwhile. */
    @Test fun aBatchStartedAgainIsStillPaused() {
        SyncState.batchStart("p5", null, listOf("y1", "y2"))
        try {
            assertTrue(SyncState.startInBatch("p5", "y1"))
            SyncState.pauseAll()
            SyncState.batchStart("p5", null, listOf("y1", "y2"))
            assertTrue(SyncState.startInBatch("p5", "y2"))
            assertEquals(SyncState.Run.PAUSING, SyncState.run("y2"))
            SyncState.resumeAll()
            assertEquals(SyncState.Run.RUNNING, SyncState.run("y2"))
        } finally {
            listOf("y1", "y2").forEach { SyncState.finish(it) }; SyncState.batchEnd("p5")
        }
    }

    /** "Stop all" on the notification: the turns still to come too, those of several plain syncs as well. */
    @Test fun stopAllReachesTheTurnsStillToCome() {
        SyncState.batchStart("s1", null, listOf("y1", "y2", "y3"))
        SyncState.batchStart("s2", "g", listOf("u1", "d1"))
        // Asked for twice: still one that will not start.
        SyncState.batchStart("s3", null, listOf("y3"))
        SyncState.start("z1")
        try {
            assertTrue(SyncState.startInBatch("s1", "y1"))
            val stop = SyncState.stopAll()
            assertEquals(setOf("z1", "y1"), stop.running.toSet())
            assertEquals(setOf("z1", "y1"), SyncState.stopping.value)
            assertEquals(listOf("d1", "u1", "y2", "y3"), stop.neverStarted.sorted())
            for ((b, id) in listOf("s1" to "y2", "s1" to "y3", "s2" to "u1", "s2" to "d1", "s3" to "y3")) assertFalse("$id of $b", SyncState.startInBatch(b, id))
            assertEquals(SyncState.STOPPED, SyncState.batches.value["s1"]!!.outcomes["y2"]!!.skipped)
            assertEquals(setOf("z1", "y1"), SyncState.running.value.keys)
            // Pressed again: nothing more.
            assertTrue(SyncState.stopAll().neverStarted.isEmpty())
            // What is asked for afterwards starts as usual.
            SyncState.batchStart("s4", null, listOf("y2"))
            assertTrue(SyncState.startInBatch("s4", "y2"))
            assertEquals(SyncState.Run.RUNNING, SyncState.run("y2"))
        } finally {
            listOf("y1", "y2", "y3", "u1", "d1", "z1").forEach { SyncState.finish(it) }; (1..4).forEach { SyncState.batchEnd("s$it") }
        }
    }

    /** One that ends as stopped before it began (the server's waiting ones) counts as skipped in its batch, not as a run that went well. */
    @Test fun aRunThatNeverStartedCountsAsSkipped() {
        assertEquals(SyncState.STOPPED, SyncLog.result(SyncReport("r", "j", "J", 0, 0, stopped = true)).skipped)
        assertNull(SyncLog.result(SyncReport("r", "j", "J", 0, 0, added = 2)).skipped)
    }

    @Test fun noInternetAndASkipAreNotFailures() {
        assertFalse(SyncState.JobResult(ok = false, offline = true, error = "No internet").failed)
        assertFalse(SyncState.JobResult(skipped = "already running").failed)
        assertTrue(SyncState.JobResult(ok = false, error = "HTTP 500").failed)
    }

    @Test fun theBatchLineSaysTheGroupItsNameAndItsServicesInOrder() {
        assertEquals("up:spotify", SyncLog.role(up))
        assertEquals("down:tidal", SyncLog.role(down))
        assertEquals("spotify>ytmusic", SyncLog.role(plain))
        val group = SyncLog.groupOf(listOf(up, down))
        assertEquals("batch start group=0123456789abcdef \"Metal & More\" n=2 (manual) order=up:spotify, down:tidal", SyncLog.batchStart(group, "Metal & More", listOf(up, down), scheduled = false))
        // A batch transfer of several syncs is no group's.
        assertNull(SyncLog.groupOf(listOf(up, plain)))
        assertEquals("batch start n=1 (scheduled) order=spotify>ytmusic", SyncLog.batchStart(null, null, listOf(plain), scheduled = true))
    }

    @Test fun theEndLineSaysWhatWasHeldInterruptedAndTheNetwork() {
        val r = SyncReport("r", "d1", "Metal & More · TIDAL", 0, 0, sourceCount = 10, targetCount = 8, added = 2, removed = 1, heldBack = 3, searchInterrupted = true, netError = "TIMEOUT", error = "Timed out")
        assertEquals("+2 -1 nf=0 src=10 dst=8 held=3 interrupted=true net=TIMEOUT ERR Timed out", SyncLog.end(r))
        assertEquals("+0 -0 nf=0 src=0 dst=0 held=0 interrupted=false net=-", SyncLog.end(SyncReport("r", "d1", "x", 0, 0)))
    }

    @Test fun theSummarySaysHowTheBatchWent() {
        val b = SyncState.Batch(
            "b", "g", listOf("u1", "d1", "d2", "d3"), listOf("u1", "d1", "d2"),
            mapOf("u1" to SyncState.JobResult(added = 2, held = 1), "d1" to SyncState.JobResult(ok = false, error = "x"), "d2" to SyncState.JobResult(skipped = "already running")),
        )
        assertEquals("batch end group=g ran=2/4 ok=1 failed=1 offline=0 skipped=1 left=1 +2 -0 nf=0 held=1", SyncLog.batchEnd(b))
        assertTrue(SyncLog.batchEnd(b, "Mix", stopped = true).startsWith("batch stopped group=g \"Mix\" ran="))
    }
}
