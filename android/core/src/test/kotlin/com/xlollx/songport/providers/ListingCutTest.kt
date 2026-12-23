package com.xlollx.songport.providers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule the personal servers' favourites are told cut short by ([listingCut]), the web clients'
 * own (ListingEnd, in the module they share) with the engine's measure: a count a little above what
 * comes is a whole list; a page that did not come is not.
 */
class ListingCutTest {
    @Test fun aCountALittleAboveWhatCameIsWhole() {
        assertFalse(listingCut(100, 100))
        assertFalse(listingCut(10, 8))
        assertTrue(listingCut(10, 7))
        assertFalse(listingCut(1000, 980))
        assertTrue(listingCut(1000, 979))
    }

    @Test fun anEmptyPageIsTheEndOnlyWithACoupleStillToCome() {
        assertFalse(listingCut(102, 100, emptyAt = 100))
        assertTrue(listingCut(103, 100, emptyAt = 100))
    }

    /** The last page of a hundred lost from a list of ten thousand: 1% of it, and a lost page all the same. */
    @Test fun aLostPageOfALongListIsCutEvenUnderTwoPercent() {
        assertFalse(listingCut(10_000, 9_900))
        assertTrue(listingCut(10_000, 9_900, emptyAt = 9_900))
    }

    @Test fun atTheStopTheLittleThatIsLeftIsRead() {
        assertTrue(nearlyAll(10_100, 10_000))
        assertFalse(nearlyAll(12_000, 10_000))
        assertFalse(nearlyAll(null, 10_000))
        assertFalse(nearlyAll(10_000, 10_000))
        assertFalse(nearlyAll(9_000, 10_000))
    }
}
