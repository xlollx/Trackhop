package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a large card's Preview and Run now share their row: whole words, today's equal halves wherever they fit. */
class CardButtonsTest {
    private fun of(width: Float, first: Float, vararg runs: Float, group: Boolean = false) = CardButtons.of(width, first, firstIcon = !group, runs.toList())

    @Test fun shortWordsKeepTheEqualHalves() {
        assertEquals(CardButtons.HALVES to 0, of(276f, 52f, 56f))
        // Exactly half each.
        assertEquals(CardButtons.HALVES to 0, of(276f, 66f, 66f))
    }

    @Test fun aLongLabelTakesTheRoomTheOtherLeaves() {
        assertEquals(CardButtons.OWN_WIDTHS to 0, of(276f, 50f, 80f))
        assertEquals(CardButtons.SNUG to 0, of(276f, 60f, 108f))
        assertEquals(CardButtons.WORDS to 0, of(224f, 60f, 108f))
        assertEquals(CardButtons.FIRST_AS_ICON to 0, of(224f, 100f, 95f))
        assertEquals(CardButtons.FIRST_AS_ICON_WORDS to 0, of(224f, 100f, 140f))
    }

    @Test fun aGroupTakesItsShorterWordsInTheHalvesFirst() {
        assertEquals(CardButtons.HALVES to 1, of(276f, 80f, 90f, 60f, group = true))
        assertEquals(CardButtons.OWN_WIDTHS to 0, of(276f, 50f, 100f, 90f, group = true))
        // The longer words fit nowhere, the shorter do.
        assertEquals(CardButtons.FIRST_AS_ICON_WORDS to 1, of(224f, 110f, 170f, 130f, group = true))
    }

    @Test fun whateverIsChosenFits() {
        for (width in 150..400 step 10) for (first in 20..200 step 10) for (run in 20..200 step 10) {
            val (shape, i) = of(width.toFloat(), first.toFloat(), run.toFloat())
            // Too long for all of them: the last one, on two lines.
            assertTrue("$width: $first and $run in $shape", shape.fits(width.toFloat(), first.toFloat(), true, run.toFloat()) || CardButtons.entries.none { it.fits(width.toFloat(), first.toFloat(), true, run.toFloat()) } && shape == CardButtons.FIRST_AS_ICON_WORDS)
            assertEquals(0, i)
        }
    }
}
