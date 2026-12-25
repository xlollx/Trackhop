package com.xlollx.songport.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app lock asks again after a time away, never while a page of the app shows. */
class AwayTimerTest {
    private val t = AwayTimer(awayMs = 100)

    @Test fun `asks again only after the time away`() {
        assertFalse("the first opening has its own question", t.shown(0))
        t.hidden(1_000)
        assertFalse("a file picker, a browser sign-in", t.shown(1_099))
        t.hidden(2_000)
        assertTrue(t.shown(2_100))
        t.hidden(2_150)
        assertFalse("counted from the last time it was left", t.shown(2_200))
    }

    @Test fun `another page of the app is not away`() {
        t.shown(0)
        // The next activity starts before the one under it stops, whatever the time spent there.
        t.shown(10); t.hidden(20)
        assertFalse(t.shown(5_000)); t.hidden(5_010)
        t.hidden(6_000)
        assertTrue(t.shown(7_000))
    }
}
