package com.xlollx.songport.ui

import com.xlollx.songport.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** The songs a target refused when added are said apart from the not found ("Refused by Jellyfin: 2"). */
class RefusedTextTest {
    @Test fun notFoundOnlyIsSaidAsBefore() {
        assertEquals(listOf(R.string.pill_not_found to listOf<Any>(3)), toFixParts(3, 0, "Jellyfin"))
    }

    @Test fun refusedOnlyIsNeverNotFound() {
        assertEquals(listOf(R.string.pill_refused to listOf<Any>("Jellyfin", 2)), toFixParts(2, 2, "Jellyfin"))
    }

    @Test fun bothAreSaidEachApart() {
        assertEquals(
            listOf(R.string.pill_not_found to listOf<Any>(1), R.string.pill_refused to listOf<Any>("Jellyfin", 2)),
            toFixParts(3, 2, "Jellyfin"),
        )
    }

    @Test fun refusedBySeveralServicesIsSaidWithoutAName() {
        assertEquals(listOf(R.string.pill_not_found to listOf<Any>(4), R.string.pill_refused_count to listOf<Any>(1)), toFixParts(5, 1, null))
    }

    @Test fun aRefusedCountAboveTheTotalIsKeptToIt() {
        // Never "Not found: -1".
        assertEquals(listOf(R.string.pill_refused to listOf<Any>("Jellyfin", 2)), toFixParts(2, 5, "Jellyfin"))
    }
}
