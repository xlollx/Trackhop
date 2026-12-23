package com.xlollx.songport.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page out of sight stays on last.fm: a main page sent on to another site is not loaded, one whose name only ends like last.fm's among them. */
class LastFmHiddenPageHostTest {
    @Test fun lastFmsOwnHostsStay() {
        assertTrue(LastFmHiddenPage.onLastFm("www.last.fm"))
        assertTrue(LastFmHiddenPage.onLastFm("last.fm"))
        assertTrue(LastFmHiddenPage.onLastFm("secure.last.fm"))
    }

    @Test fun aNameThatOnlyEndsLikeItDoesNot() {
        assertFalse(LastFmHiddenPage.onLastFm("evillast.fm"))
        assertFalse(LastFmHiddenPage.onLastFm("xlast.fm"))
        assertFalse(LastFmHiddenPage.onLastFm("last.fm.example.com"))
        assertFalse(LastFmHiddenPage.onLastFm(null))
    }
}
