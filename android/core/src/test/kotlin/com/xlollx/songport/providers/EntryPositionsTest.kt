package com.xlollx.songport.providers

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

/** Removal by position on a playlist that changed since the run read it: the wanted songs, never their neighbours. */
class EntryPositionsTest {
    private fun t(id: String, at: Int) = Track(id = id, title = id, itemId = "$at")

    @Test fun aSongStillWhereItWasIsTakenThere() {
        assertEquals(listOf(0, 2), EntryPositions.now(listOf("a", "b", "c"), listOf(t("a", 0), t("c", 2))))
    }

    @Test fun aSongThatMovedIsTakenWhereItIsNow() {
        // "x" added at the top on another device: everything moved down by one.
        assertEquals(listOf(2, 4), EntryPositions.now(listOf("x", "a", "b", "c", "d"), listOf(t("b", 1), t("d", 3))))
    }

    @Test fun aSongNoLongerThereTakesNothing() {
        assertEquals(emptyList<Int>(), EntryPositions.now(listOf("b", "c"), listOf(t("a", 0))))
    }

    @Test fun twoCopiesAreTakenOnceEach() {
        // The second copy of "a" (a duplicate) moved up by one: the nearest copy, never the same twice.
        assertEquals(listOf(3), EntryPositions.now(listOf("a", "b", "c", "a"), listOf(t("a", 4))))
        assertEquals(listOf(0, 3), EntryPositions.now(listOf("a", "b", "c", "a"), listOf(t("a", 0), t("a", 0))))
    }

    @Test fun idsByPositionLeaveAGapWhereNothingWasRead() {
        assertEquals(listOf("a", "", "c"), EntryPositions.ids(listOf(t("a", 0), t("c", 2))))
    }
}
