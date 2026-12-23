package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one rule the web clients tell a listing cut short by ([ListingEnd]): a count a little above
 * what comes is a whole list (refused, it would never be read again); a page that did not come is not.
 */
class ListingEndTest {
    @Test fun allOfThemIsWhole() {
        assertFalse(ListingEnd.cut(0, 0))
        assertFalse(ListingEnd.cut(100, 100))
        // More than counted (a count that lags behind): whole too.
        assertFalse(ListingEnd.cut(100, 103))
    }

    /** Every page came and the count is a couple of entries, or 2%, above them: entries the service counts and never sends. */
    @Test fun aCountALittleAboveWhatCameIsWhole() {
        assertEquals(2, ListingEnd.tolerated(10)); assertEquals(2, ListingEnd.tolerated(149)); assertEquals(20, ListingEnd.tolerated(1000))
        assertFalse(ListingEnd.cut(10, 8))
        assertTrue(ListingEnd.cut(10, 7))
        assertFalse(ListingEnd.cut(1000, 980))
        assertTrue(ListingEnd.cut(1000, 979))
    }

    /** A page that came back empty: the end when a couple of entries at most were still counted after it, a lost page otherwise. */
    @Test fun anEmptyPageIsTheEndOnlyWithACoupleStillToCome() {
        assertFalse(ListingEnd.cut(102, 100, emptyAt = 100))
        assertTrue(ListingEnd.cut(103, 100, emptyAt = 100))
        assertFalse(ListingEnd.cut(0, 0, emptyAt = 0))
    }

    /** The last page of a hundred lost from a list of ten thousand is 1% of it: under the 2%, and a lost page all the same. */
    @Test fun aLostPageOfALongListIsCutEvenUnderTwoPercent() {
        assertFalse("by the gap alone it would pass", ListingEnd.short(10_000, 9_900))
        assertTrue(ListingEnd.cut(10_000, 9_900, emptyAt = 9_900))
        // A page lost in the middle, the pages after it read: the offset says it, whatever the gap.
        assertTrue(ListingEnd.cut(10_000, 9_900, emptyAt = 5_000))
    }

    /** At the upper stop of a reading: the little that is left is read, so that a list cut there is always short by more than a count is off by. */
    @Test fun atTheStopTheLittleThatIsLeftIsRead() {
        assertTrue(ListingEnd.nearlyAll(10_100, 10_000))
        assertFalse(ListingEnd.nearlyAll(12_000, 10_000))
        assertFalse("no count", ListingEnd.nearlyAll(null, 10_000))
        assertFalse("nothing is left", ListingEnd.nearlyAll(10_000, 10_000))
        assertFalse("a count under what came says nothing of the rest", ListingEnd.nearlyAll(9_000, 10_000))
    }
}
