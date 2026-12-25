package com.xlollx.songport.ui

import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which pill a sync card wears: the most important thing the last run left for the user. */
class CardStatusTest {
    private fun report(heldBack: Int = 0, notFound: Int = 0, interrupted: Boolean = false, error: String? = null) = SyncReport(
        id = "r", jobId = "j", jobName = "Liked songs", startedEpoch = 0, durationMs = 0,
        unmatchedTracks = (1..notFound).map { Track(id = "n$it", title = "Song $it") },
        heldBack = heldBack, searchInterrupted = interrupted, error = error,
    )

    @Test fun removalsOnHoldWinOverNotFound() {
        // The owner's Liked songs: one song not found, hundreds of unlikes held back.
        assertEquals(CardStatus.HELD_BACK, cardStatus(isRunning = false, enabled = true, report = report(heldBack = 412, notFound = 1)))
    }

    @Test fun removalsOnHoldWinOverAnIncompleteSearch() {
        assertEquals(CardStatus.HELD_BACK, cardStatus(false, true, report(heldBack = 20, notFound = 3, interrupted = true)))
    }

    @Test fun notFoundWhenNothingIsHeld() {
        assertEquals(CardStatus.NOT_FOUND, cardStatus(false, true, report(notFound = 1)))
        assertEquals(CardStatus.OK, cardStatus(false, true, report()))
    }

    /** Matches to double-check and nothing else: something to fix, as the header counts it; not found says more. */
    @Test fun matchesToCheckAreNotUpToDate() {
        val review = listOf(com.xlollx.songport.model.MatchReview(Track(id = "s", title = "Song"), Track(id = "c", title = "Song"), 0.7))
        assertEquals(CardStatus.TO_CHECK, cardStatus(false, true, report().copy(reviewTracks = review)))
        assertEquals(CardStatus.NOT_FOUND, cardStatus(false, true, report(notFound = 1).copy(reviewTracks = review)))
        assertEquals(CardStatus.HELD_BACK, cardStatus(false, true, report(heldBack = 2).copy(reviewTracks = review)))
    }

    @Test fun runningDisabledNeverAndErrorComeFirst() {
        assertEquals(CardStatus.RUNNING, cardStatus(true, true, report(heldBack = 5)))
        assertEquals(CardStatus.DISABLED, cardStatus(false, false, report(heldBack = 5)))
        assertEquals(CardStatus.NEVER, cardStatus(false, true, null))
        assertEquals(CardStatus.ERROR, cardStatus(false, true, report(heldBack = 5, error = "HTTP 500")))
    }

    /** Stopped by the day's limit: calm while it goes on by itself, incomplete when it does not. */
    @Test fun stoppedByTheDaysLimit() {
        val r = report(interrupted = true, notFound = 2).copy(dailyStop = com.xlollx.songport.model.DailyStop("youtube", 1))
        assertEquals(CardStatus.GOES_ON, cardStatus(false, true, r, goesOn = true))
        assertEquals(CardStatus.INCOMPLETE, cardStatus(false, true, r, goesOn = false))
        assertEquals(CardStatus.HELD_BACK, cardStatus(false, true, r.copy(heldBack = 3), goesOn = true))
        assertEquals(CardStatus.RUNNING, cardStatus(true, true, r, goesOn = true))
        assertEquals("a report from before 2.5, turned on by the person", CardStatus.GOES_ON, cardStatus(false, true, r.copy(dailyStop = null), goesOn = true))
        assertEquals("another failure since", CardStatus.ERROR, cardStatus(false, true, report(error = "HTTP 500"), goesOn = true))
    }

    /** A paused sync never wears "Syncing": "Pausing" while its step ends, "Paused" once it waits. */
    @Test fun pausedSyncsSaySo() {
        assertEquals(CardStatus.RUNNING, cardStatus(true, true, report(), SyncState.Run.RUNNING))
        assertEquals(CardStatus.PAUSING, cardStatus(true, true, report(), SyncState.Run.PAUSING))
        assertEquals(CardStatus.PAUSED, cardStatus(true, true, report(heldBack = 5), SyncState.Run.PAUSED))
        // Being stopped: still running until it ends (the card's text says it is stopping).
        assertEquals(CardStatus.RUNNING, cardStatus(true, true, null, SyncState.Run.STOPPING))
        // Not running: the run state of a finished sync does not matter.
        assertEquals(CardStatus.OK, cardStatus(false, true, report(), SyncState.Run.PAUSED))
    }

    /** The whole chain: the state SyncState reports maps to the pill the card shows. */
    @Test fun engineStateToCardPill() {
        fun pill(asked: Boolean, parked: Boolean) = cardStatus(true, true, null, SyncState.runOf(asked, parked, stopping = false))
        assertEquals(CardStatus.RUNNING, pill(asked = false, parked = false))
        assertEquals(CardStatus.PAUSING, pill(asked = true, parked = false))
        assertEquals(CardStatus.PAUSED, pill(asked = true, parked = true))
    }

    @Test fun anEmptySourceIsSaidUnlessARadioHasNothingNew() {
        val empty = report().copy(sourceEmpty = true)
        assertEquals(CardStatus.EMPTY_SOURCE, cardStatus(false, true, empty))
        assertEquals(CardStatus.OK, cardStatus(false, true, empty, radio = true))
        assertEquals(CardStatus.NOT_FOUND, cardStatus(false, true, report(notFound = 1).copy(sourceEmpty = true)))
    }

    /** Stopped because the internet went away: its own calm pill, not "Needs attention"; any other failure still is. */
    @Test fun aRunStoppedForTheConnectionIsNotAnError() {
        assertEquals(CardStatus.OFFLINE, cardStatus(false, true, report(error = "Stopped: no internet connection.").copy(netError = "OFFLINE")))
        assertEquals(CardStatus.ERROR, cardStatus(false, true, report(error = "The service didn't answer in time.").copy(netError = "TIMEOUT")))
        assertEquals(CardStatus.ERROR, cardStatus(false, true, report(error = "HTTP 500")))
        assertEquals(CardStatus.RUNNING, cardStatus(true, true, report(error = "x").copy(netError = "OFFLINE")))
    }

    /** The target did not list some songs it holds: said, and after all that waits for the user. */
    @Test fun songsThatWaitToBeAddedAgainAreNotUpToDate() {
        assertEquals(CardStatus.ADDS_WAIT, cardStatus(false, true, report().copy(addsWaiting = 5)))
        assertEquals(CardStatus.NOT_FOUND, cardStatus(false, true, report(notFound = 1).copy(addsWaiting = 5)))
        assertEquals(CardStatus.HELD_BACK, cardStatus(false, true, report(heldBack = 2).copy(addsWaiting = 5)))
    }

    /** 2.1.4: Deezer limited the likes; 1776 matched songs left for the next run. Never "Up to date", never "not found". */
    @Test fun songsNotAddedThisTimeAreNotUpToDate() {
        val left = report().copy(notAdded = (1..1776).map { "Band – Song $it" })
        assertEquals(CardStatus.NOT_ADDED, cardStatus(false, true, left))
        // They come before the few not found, which wait for the user anyway.
        assertEquals(CardStatus.NOT_ADDED, cardStatus(false, true, report(notFound = 17).copy(notAdded = listOf("Band – Song"))))
        assertEquals(CardStatus.HELD_BACK, cardStatus(false, true, report(heldBack = 2).copy(notAdded = listOf("Band – Song"))))
    }
}
