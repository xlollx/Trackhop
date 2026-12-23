package com.xlollx.songport.widget

import com.xlollx.songport.ui.CardAccent
import com.xlollx.songport.ui.JobColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A widget wears its sync's card: the card's colour for light and dark, and the card's style. */
class CardLookTest {
    @Test fun aSyncWithNoColourKeepsThePhonesColours() {
        assertNull(CardLook.of(null, null, "classic"))
        assertNull(CardLook.of("no-such-colour", "pill", "classic"))
    }

    @Test fun aReadyColourShowsAsOnTheCardInLightAndDark() {
        val look = CardLook.of("teal", null, "classic")!!
        // The default style's rule (Vinyl's, temi-token.md): teal a little deeper in light mode, lifted in dark.
        assertEquals("#1AA293", com.xlollx.songport.ui.CustomColor.key(look.light))
        assertTrue(look.dark.green > look.light.green)
        // The card's own tint: 12% of the colour in light mode, 18% in dark.
        assertEquals(0.12f, look.tintLight.alpha, 0.01f)
        assertEquals(0.18f, look.tintDark.alpha, 0.01f)
        // The controls' ink is deeper than the colour in light mode, lighter in dark.
        assertTrue(look.inkLight.green < look.light.green)
        assertTrue(look.inkDark.green >= look.dark.green)
        // The app's style moves it too.
        assertEquals("#12A694", com.xlollx.songport.ui.CustomColor.key(CardLook.of("teal", null, "classic", style = "classic")!!.light))
    }

    @Test fun aColourOfOneSOwnShowsToo() {
        val look = CardLook.of("#000460", null, null)
        assertNotNull(look)
        assertTrue("still blue", look!!.light.blue > look.light.red + 0.2f)
    }

    @Test fun theStyleIsTheSyncsOwnElseTheOneInSettings() {
        assertEquals(CardAccent.PILL, CardLook.of("red", "pill", "outline")!!.style)
        assertEquals(CardAccent.OUTLINE, CardLook.of("red", null, "outline")!!.style)
        assertEquals(CardAccent.CLASSIC, CardLook.of("red", null, null)!!.style)
    }

    @Test fun eachStyleHasItsShapeOnAWidget() {
        fun look(style: String) = CardLook.of("red", style, null)!!
        // A band as tall as the card, along its edge.
        for (s in listOf("classic", "fade", "crescent")) look(s).mark!!.let { assertFalse(s, it.short); assertEquals(s, 0f, it.insetDp); assertTrue(s, it.widthDp in 3f..6f) }
        // The pill: a short bar, in from the edge.
        look("pill").mark!!.let { assertTrue(it.short); assertTrue(it.insetDp > 0f) }
        // The outline goes all round; the wash is the tint alone.
        assertNull(look("outline").mark); assertTrue(look("outline").outlined)
        assertNull(look("wash").mark); assertFalse(look("wash").outlined)
    }
}
