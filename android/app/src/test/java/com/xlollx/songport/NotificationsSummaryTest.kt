package com.xlollx.songport

import com.xlollx.songport.model.SyncReport
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a finished run's notification says (Notifications.summary), by its parts. */
class NotificationsSummaryTest {
    private fun report(added: Int = 0, notAdded: Int = 0, notFound: Int = 0) =
        SyncReport("r", "j", "Liked songs", 0, 0, added = added, notAdded = (1..notAdded).map { "Song $it" }, unmatched = (1..notFound).map { "Lost $it" })

    @Test fun nothingLeftIsUpToDate() {
        assertEquals(listOf(R.string.result_ok to emptyList<Int>()), Notifications.summaryParts(report()))
    }

    /** 2.1.4: Deezer limited every like of the run; it is not "Up to date". */
    @Test fun songsLeftByALimitAreSaidNeverUpToDate() {
        assertEquals(listOf(R.string.result_not_added to listOf(1776)), Notifications.summaryParts(report(notAdded = 1776)))
        assertEquals(
            listOf(R.string.result_added_removed to listOf(321, 0), R.string.result_not_added to listOf(1776), R.string.result_unmatched to listOf(17)),
            Notifications.summaryParts(report(added = 321, notAdded = 1776, notFound = 17)),
        )
    }

    /** Songs the target found and refused when added (SyncReport.rejected): said apart, never "not found", never "Up to date". */
    @Test fun songsRefusedWhenAddedAreSaidApart() {
        val a = com.xlollx.songport.model.Track("a", "Alpha", listOf("One"))
        val b = com.xlollx.songport.model.Track("b", "Beta", listOf("Two"))
        val both = SyncReport("r", "j", "Mix", 0, 0, unmatched = listOf(a.toString()), unmatchedTracks = listOf(a, b), rejected = mapOf("b" to "Item not found in library"))
        assertEquals(listOf(R.string.result_unmatched to listOf(1), R.string.result_refused to listOf(1)), Notifications.summaryParts(both))
        val only = SyncReport("r", "j", "Mix", 0, 0, unmatchedTracks = listOf(b), rejected = mapOf("b" to "Item not found in library"))
        assertEquals(listOf(R.string.result_refused to listOf(1)), Notifications.summaryParts(only))
    }

    private fun job(playlist: String, name: String, mirror: Boolean = true, follows: Boolean = false) = com.xlollx.songport.model.SyncJob(
        id = "j", name = name, source = com.xlollx.songport.model.PlaylistRef("spotify", playlist, name), target = com.xlollx.songport.model.PlaylistRef("tidal", "t", "t"),
        mirrorRemovals = mirror, followsChanges = follows,
    )

    /** #94: "Removals waiting" on a Blend or a daylist carries the one-tap "source renews itself"; nowhere else. */
    @Test fun heldRemovalsOfASourceThatRenewsItselfOfferTheSwitch() {
        val held = SyncReport("r", "j", "Blend", 0, 0, heldBack = 12)
        assertEquals(true, Notifications.offersFollows(job("37i9dQZF1E39abc", "Blend"), held))
        assertEquals(true, Notifications.offersFollows(job("x", "daylist • calm tuesday"), held))
        // Nothing waits, already on, not mirroring, an ordinary playlist, no sync: no button.
        assertEquals(false, Notifications.offersFollows(job("37i9dQZF1E39abc", "Blend"), held.copy(heldBack = 0)))
        assertEquals(false, Notifications.offersFollows(job("37i9dQZF1E39abc", "Blend", follows = true), held))
        assertEquals(false, Notifications.offersFollows(job("37i9dQZF1E39abc", "Blend", mirror = false), held))
        assertEquals(false, Notifications.offersFollows(job("abc", "Road trip"), held))
        assertEquals(false, Notifications.offersFollows(null, held))
    }
}
