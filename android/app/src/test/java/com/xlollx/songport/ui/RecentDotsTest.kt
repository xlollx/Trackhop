package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dots under the chooser's "Recent" row: as many pages as whole tiles fit, the lit one following the scroll steadily. */
class RecentDotsTest {
    // A 390 dp phone's row: 12 tiles 152 wide, 10 apart, 16 of padding at each end, a 390-wide viewport.
    private fun dots(scrolled: Float) = recentDots(total = 12, tile = 152f, gap = 10f, viewport = 390f, padding = 32f, scrolled = scrolled)

    @Test fun thePagesDoNotChangeWhileTheRowScrolls() {
        val range = 12 * 152f + 11 * 10f + 32f - 390f
        val seen = (0..200).map { dots(range * it / 200f) }
        // Two whole tiles a page: six pages, the same number at every step of the swipe.
        assertTrue(seen.all { it.first == 6 })
        assertEquals(0, seen.first().second)
        assertEquals(5, seen.last().second)
        // The lit dot only goes forward as the row does: no flicker back and forth.
        seen.zipWithNext().forEach { (a, b) -> assertTrue(b.second >= a.second && b.second - a.second <= 1) }
    }

    @Test fun aRowThatFitsHasNoDots() {
        assertEquals(1 to 0, recentDots(total = 2, tile = 152f, gap = 10f, viewport = 390f, padding = 32f, scrolled = 0f))
        assertEquals(1 to 0, recentDots(total = 0, tile = 0f, gap = 10f, viewport = 390f, padding = 32f, scrolled = 0f))
        // Many tiles: at most eight dots.
        assertEquals(8, recentDots(total = 40, tile = 152f, gap = 10f, viewport = 390f, padding = 32f, scrolled = 0f).first)
    }
}
