package com.xlollx.songport.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Accents from your wallpaper": the wallpaper's colours on a style's accents only, always readable. */
class WallpaperAccentsTest {
    /** Wallpapers as Material You hands them out, including the hard ones: pale on light, deep on dark, grey. */
    private val wallpapers = listOf(
        lightColorScheme(primary = Color(0xFF6750A4), onPrimary = Color.White, primaryContainer = Color(0xFFEADDFF), onPrimaryContainer = Color(0xFF21005D)) to
            darkColorScheme(primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72), primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF)),
        lightColorScheme(primary = Color(0xFFF2E6A0), onPrimary = Color(0xFFFFFFF0), secondaryContainer = Color(0xFFFFF8D0), onSecondaryContainer = Color(0xFFFFF0A0)) to
            darkColorScheme(primary = Color(0xFF1A2440), onPrimary = Color(0xFF101830), secondaryContainer = Color(0xFF202020), onSecondaryContainer = Color(0xFF303030)),
        lightColorScheme(primary = Color(0xFF2E7D32), onPrimary = Color.White) to darkColorScheme(primary = Color(0xFF81C784), onPrimary = Color(0xFF00390A)),
        lightColorScheme(primary = Color(0xFF808080), onPrimary = Color(0xFF909090)) to darkColorScheme(primary = Color(0xFF7A7A7A), onPrimary = Color(0xFF888888)),
    )

    @Test fun onlyTheAccentsChangeAndTheyRead() {
        for (spec in ThemeStyle.all) for (dark in listOf(false, true)) for ((i, pair) in wallpapers.withIndex()) {
            val wall = if (dark) pair.second else pair.first
            val base = spec.scheme(dark); val tokens = spec.tokens(dark)
            val r = WallpaperAccents.apply(base, tokens, wall, dark)
            val s = r.scheme; val t = r.tokens
            val where = "${spec.key} dark=$dark wallpaper=$i"
            // The style keeps its page, surfaces, text, error colours and tertiary.
            assertEquals(where, base.background, s.background)
            assertEquals(where, base.surface, s.surface)
            assertEquals(where, base.surfaceContainer, s.surfaceContainer)
            assertEquals(where, base.onSurface, s.onSurface)
            assertEquals(where, base.onSurfaceVariant, s.onSurfaceVariant)
            assertEquals(where, base.outline, s.outline)
            assertEquals(where, base.error, s.error)
            assertEquals(where, base.tertiary, s.tertiary)
            assertEquals(where, base.secondary, s.secondary)
            // The card, the colour rule, the material.
            assertEquals(where, tokens.card, t.card)
            assertEquals(where, tokens.cardTop, t.cardTop)
            assertEquals(where, tokens.rule, t.rule)
            assertEquals(where, tokens.wood, t.wood)
            assertEquals(where, tokens.disc, t.disc)
            assertEquals(where, tokens.pageTop, t.pageTop)
            assertEquals(where, tokens.needle, t.needle)
            // The accent reads as text on the page, the surfaces and the card; what goes on it reads too.
            for (g in listOf(s.background, s.surface, s.surfaceContainerLow, t.card)) assertTrue("$where primary ${contrast(s.primary, g)}", contrast(s.primary, g) >= 4.5f)
            assertTrue("$where onPrimary", contrast(s.onPrimary, s.primary) >= 4.5f)
            assertTrue("$where onPrimaryContainer", contrast(s.onPrimaryContainer, s.primaryContainer) >= 4.5f)
            assertTrue("$where onSecondaryContainer", contrast(s.onSecondaryContainer, s.secondaryContainer) >= 4.5f)
            // The style's own accents follow it, where the style has them.
            assertEquals(where, s.primary, t.switchTrack)
            assertEquals(where, tokens.action == null, t.action == null)
            assertEquals(where, tokens.knob == null, t.knob == null)
            if (tokens.action != null) assertTrue("$where onAction", contrast(t.onAction!!, s.primary) >= 4.5f)
            if (tokens.knob != null) assertEquals(where, s.onPrimary, t.onKnob)
            if (tokens.switchThumb != null) assertNotNull(where, t.switchThumb) else assertNull(where, t.switchThumb)
        }
    }

    /** A wallpaper colour that already reads is used as it is; one that does not keeps its hue. */
    @Test fun theHueStays() {
        val vinyl = ThemeStyle.Vinyl
        val purple = wallpapers[0].first
        assertEquals(purple.primary, WallpaperAccents.apply(vinyl.light, vinyl.lightTokens, purple, false).scheme.primary)
        val pale = wallpapers[1].first.primary
        val lifted = WallpaperAccents.apply(vinyl.light, vinyl.lightTokens, wallpapers[1].first, false).scheme.primary
        assertTrue(lifted != pale)
        assertEquals(CustomColor.hsl(pale).first, CustomColor.hsl(lifted).first, 2f)
    }

    /** Off, or below Android 12: the style exactly as it is (the look built without accents). */
    @Test fun withoutTheWallpaperTheStyleIsItsOwn() {
        val look = ThemeLook(ThemeStyle.Satin, dark = true, texture = true, fillCards = false)
        assertEquals(ThemeStyle.Satin.dark, look.scheme)
        assertEquals(ThemeStyle.Satin.darkTokens, look.tokens)
        assertNull(look.wallpaper)
    }
}
