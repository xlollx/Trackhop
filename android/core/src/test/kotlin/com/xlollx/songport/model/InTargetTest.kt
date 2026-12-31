package com.xlollx.songport.model

import com.xlollx.songport.shared.NwayChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The songs a sync's card says are in the target after a run. */
class InTargetTest {
    private fun run(source: Int, target: Int = 0, added: Int = 0, removed: Int = 0, notFound: Int = 0, targetId: String? = "t") = SyncReport(
        "r", "j", "", 0, 0, sourceCount = source, targetCount = target, targetId = targetId, added = added, removed = removed,
        unmatched = List(notFound) { "Paper Owls - Tall Grass $it" },
    )

    @Test fun whatItHeldAndWhatTheRunChanged() {
        assertEquals(93, run(50, target = 50, added = 43).inTarget)
        assertEquals(30, run(40, added = 30, notFound = 10).inTarget)
        assertEquals(0, run(0, target = 3, removed = 3).inTarget)
    }

    /** It read an empty playlist and found nothing for it: "120 of 120" stood beside "120 not found". */
    @Test fun nothingFoundForAnEmptyPlaylistIsNothing() {
        assertEquals(0, run(120, notFound = 120).inTarget)
        // Not all were asked for yet (a limit of the day), or were found and refused: still nothing there.
        assertEquals(0, run(120, notFound = 7).inTarget)
        assertEquals(0, NwayChanges.targetSize(run(120, notFound = 120)))
    }

    /** A report that does not say what the target held (an older version's, a run still at work, stars alone): the source's songs it did not miss. */
    @Test fun aRunThatDidNotCountTheTarget() {
        assertEquals(120, run(120, targetId = null).inTarget)
        assertEquals(113, run(120, notFound = 7, targetId = null).inTarget)
        assertEquals(0, run(120, notFound = 120, targetId = null).inTarget)
        assertNull(NwayChanges.targetSize(run(120, targetId = null)))
        assertNull("it failed before it wrote", NwayChanges.targetSize(run(120).copy(error = "x")))
        assertNull("a playlist only read, its size not known", NwayChanges.targetSize(run(0)))
    }

    @Test fun theShareIsOfTheSource() {
        val c = run(50, target = 40, added = 9, notFound = 1).coverage!!
        assertEquals(listOf(49, 98), listOf(c.held, c.percent))
        assertEquals(100, run(50, target = 50).coverage!!.percent)
        // Stopped by a limit of the day: what is there, not what was found.
        assertEquals(60, run(50, target = 30, notFound = 2).coverage!!.percent)
        assertEquals(0, run(120, notFound = 120).coverage!!.percent)
        assertNull(run(0, target = 9).coverage)
    }

    /** "100% matched, 281 of 50" of a sync that keeps every song, with one not found. */
    @Test fun moreInTheTargetThanInTheSource() {
        val c = run(50, target = 277, added = 4, notFound = 1).coverage!!
        assertEquals(281, c.inTarget)
        assertEquals(true, c.holdsMore)
        assertEquals(98, c.percent)
        assertEquals(false, run(50, target = 50).coverage!!.holdsMore)
    }

    /** Found, and refused by the service when added: only in the list of the songs. */
    @Test fun aSongRefusedIsMissingToo() {
        val r = run(10, target = 9, notFound = 0).copy(unmatchedTracks = listOf(Track("a", "A")), rejected = mapOf("a" to "no"))
        assertEquals(90, r.coverage!!.percent)
    }

    @Test fun neverWholeWhileASongIsMissing() {
        assertEquals(99, run(1151, target = 1150, notFound = 1).coverage!!.percent)
    }
}
