package com.xlollx.songport.model

import com.xlollx.songport.sync.Setlists
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The songs a service refused when added, told apart from the not found (SyncReport.rejected). */
class RefusedTracksTest {
    private val a = Track("a", "Alpha", listOf("One"))
    private val b = Track("b", "Beta", listOf("Two"))
    private val c = Track("c", "Gamma", listOf("Three"))

    private fun report(tracks: List<Track>, rejected: Map<String, String> = emptyMap()) = SyncReport(
        id = "r1", jobId = "j1", jobName = "Mix", startedEpoch = 1L, durationMs = 1L,
        unmatched = tracks.filter { it.id !in rejected }.map { it.toString() }, unmatchedTracks = tracks, rejected = rejected,
    )

    @Test fun theRefusedAreApartFromTheNotFound() {
        val r = report(listOf(a, b, c), mapOf("b" to "Item not found in library"))
        assertEquals(listOf(b), r.refusedTracks)
        assertEquals(listOf(a, c), r.notFoundTracks)
        // Together they are still every song to fix by hand, in the report's order.
        assertEquals(r.unmatchedTracks.size, r.refusedTracks.size + r.notFoundTracks.size)
    }

    @Test fun aReportWithNoRefusedIsAllNotFound() {
        // Older reports, and every run whose service took what it was given.
        val r = report(listOf(a, b))
        assertTrue(r.refusedTracks.isEmpty())
        assertEquals(listOf(a, b), r.notFoundTracks)
    }

    @Test fun onlyRefusedLeavesNoneNotFound() {
        val r = report(listOf(a), mapOf("a" to "no reason given"))
        assertEquals(listOf(a), r.refusedTracks)
        assertTrue(r.notFoundTracks.isEmpty())
    }

    @Test fun aRefusedIdNoLongerListedIsNoSong() {
        // Fixed meanwhile (taken out of unmatchedTracks), its answer left behind: nothing to show.
        val r = report(listOf(a), mapOf("gone" to "refused"))
        assertTrue(r.refusedTracks.isEmpty())
        assertEquals(listOf(a), r.notFoundTracks)
    }

    @Test fun aTransferSummaryCountsTheRefusedApartNotAsAlreadyThere() {
        // Five songs: one added, one not found, one found and refused when added, two already there.
        val r = report(listOf(a, b), mapOf("b" to "Item not found in library")).copy(sourceCount = 5, added = 1)
        assertEquals(Setlists.Summary(added = 1, alreadyThere = 2, notFound = 1, refused = 1), Setlists.summary(r))
        // Fixed in the review (another version, taken out of the list): there, like a song not found once fixed.
        assertEquals(Setlists.Summary(added = 1, alreadyThere = 3, notFound = 1, refused = 0), Setlists.summary(r.copy(unmatchedTracks = listOf(a))))
    }

    @Test fun theTwoListsAreNotSaved() {
        val json = Json { encodeDefaults = true }
        val saved = json.encodeToString(SyncReport.serializer(), report(listOf(a, b), mapOf("b" to "refused"))).let { Json.parseToJsonElement(it).jsonObject }
        assertFalse("refusedTracks" in saved)
        assertFalse("notFoundTracks" in saved)
        assertTrue("rejected" in saved)
    }
}
