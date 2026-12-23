package com.xlollx.songport.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

    /** Vinyl, the default, keeps its status text at AA on a filled card (yellow and teal were the hard ones). */
    @Test fun theDefaultKeepsItsStatusText() {
        val look = ThemeLook(ThemeStyle.Vinyl, dark = false, texture = true, fillCards = true)
        for (c in listOf(JobColor.YELLOW, JobColor.TEAL)) {
            val t = jobTones(look, c.light, ThemeStyle.Vinyl.lightTokens.card)
            assertTrue(c.key, contrast(t.ink, t.fill) >= 4.5f)
        }
    }

    /** Vinyl is the default: first in the picker, and what the old default's key, an empty or an unknown one mean. */
    @Test fun vinylIsTheDefault() {
        assertSame(ThemeStyle.Vinyl, ThemeStyle.default)
        assertSame(ThemeStyle.Vinyl, ThemeStyle.all.first())
        for (old in listOf("default", "", null, "no-such-style", "Default")) assertSame("$old", ThemeStyle.Vinyl, ThemeStyle.of(old))
        assertSame(ThemeStyle.Vinyl, ThemeStyle.of("vinyl"))
        assertSame(ThemeStyle.Classic, ThemeStyle.of("classic"))
        assertSame(ThemeStyle.Satin, ThemeStyle.of("satin"))
        assertSame(ThemeStyle.Walnut, ThemeStyle.of("walnut"))
        assertEquals(listOf("vinyl", "classic", "satin", "walnut"), ThemeStyle.all.map { it.key })
        // The store's keys (core Looks) are the app's styles.
        assertEquals(com.xlollx.songport.data.Looks.KEYS, ThemeStyle.all.map { it.key })
    }
}
