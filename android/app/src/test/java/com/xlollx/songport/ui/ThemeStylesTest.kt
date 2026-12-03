package com.xlollx.songport.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeStylesTest {
    private fun hex(c: Color) = CustomColor.key(c)

    /** The rule gives the colours of the approved tables (temi-token.md): Classic light, teal and yellow. */
    @Test fun theRuleMatchesTheTables() {
        val rule = ThemeStyle.Classic.lightTokens.rule
        rule.translate(JobColor.TEAL.light, Color.White).let { assertEquals("#12A694", hex(it.accent)); assertEquals("#087D6F", hex(it.ink)) }
        rule.translate(JobColor.YELLOW.light, Color.White).let { assertEquals("#B3880F", hex(it.accent)); assertEquals("#946F05", hex(it.ink)) }
        ThemeStyle.Satin.lightTokens.rule.translate(JobColor.TEAL.light, Color(0xFFE6E9EC)).let { assertEquals("#259386", hex(it.accent)); assertEquals("#176E64", hex(it.ink)) }
    }

    /** Every ready colour, in every style and mode, filled or not: marks at 3:1 and text at 4.5:1 on the card they sit on. */
    @Test fun everyColourHoldsItsContrastEverywhere() {
        for (spec in ThemeStyle.all) for (dark in listOf(false, true)) for (fill in listOf(false, true)) {
            val look = ThemeLook(spec, dark, texture = true, fillCards = fill)
            val card = spec.tokens(dark).card
            for (c in JobColor.entries) {
                val t = jobTones(look, c.light, card)
                val where = "${spec.key} dark=$dark fill=$fill ${c.key}"
                assertTrue("$where accent", contrast(t.accent, t.fill) >= 3f)
                assertTrue("$where ink", contrast(t.ink, t.fill) >= 4.5f)
            }
        }
    }

    /** The default's status text no longer falls below AA (yellow was 3.77:1, teal 4.49:1). */
    @Test fun theDefaultFixesItsStatusText() {
        val look = ThemeLook(ThemeStyle.Default, dark = false, texture = true, fillCards = true)
        for (c in listOf(JobColor.YELLOW, JobColor.TEAL)) {
            val t = jobTones(look, c.light, ThemeStyle.Default.lightTokens.card)
            assertTrue(c.key, contrast(t.ink, t.fill) >= 4.5f)
        }
    }

    @Test fun anUnknownKeyIsTheDefault() {
        assertEquals(ThemeStyle.Default, ThemeStyle.of("no-such-style"))
        assertEquals(ThemeStyle.Walnut, ThemeStyle.of("walnut"))
        assertEquals(5, ThemeStyle.all.map { it.key }.toSet().size)
    }
}
