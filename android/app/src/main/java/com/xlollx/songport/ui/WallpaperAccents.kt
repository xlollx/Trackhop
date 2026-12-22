package com.xlollx.songport.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Settings › Appearance › "Accents from your wallpaper" (Android 12+): the phone's Material You colours
 * on a style's accents only. What changes, in every style: the primary and its container (buttons, the
 * main action, links, text fields' underline and focus, radio buttons, progress drawn in the primary),
 * the tonal selections (secondary container), the style's own main action and selection knobs, the
 * switches' track; on Vinyl also the record's label printed behind the page ([ThemeLook.wallpaper]).
 * What stays the style's: its page, surfaces, cards, text colours, material (vinyl, brushed metal, wood)
 * and the syncs' own colours. A wallpaper colour too close to the page is lifted or deepened until it
 * reads (4.5:1 as text), and what goes on it is the wallpaper's own ink when it reads, else white or black.
 */
object WallpaperAccents {
    class Result(val scheme: ColorScheme, val tokens: Tokens)

    /** [scheme] and [tokens] (a style's, in one mode) with [wallpaper]'s accents. */
    fun apply(scheme: ColorScheme, tokens: Tokens, wallpaper: ColorScheme, dark: Boolean): Result {
        val grounds = listOf(scheme.background, scheme.surface, scheme.surfaceContainerLow, tokens.card, tokens.cardTop)
        val primary = readable(wallpaper.primary, grounds, 4.5f, dark)
        val onPrimary = inkOn(primary, wallpaper.onPrimary)
        val container = wallpaper.primaryContainer
        val selection = wallpaper.secondaryContainer
        val out = scheme.copy(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = container, onPrimaryContainer = inkOn(container, wallpaper.onPrimaryContainer),
            secondaryContainer = selection, onSecondaryContainer = inkOn(selection, wallpaper.onSecondaryContainer),
            inversePrimary = wallpaper.inversePrimary,
        )
        // The style's own accents: a fill of the colour, a touch of light on top where the style had a gradient.
        val deep = lerp(primary, if (dark) Color.White else Color.Black, 0.18f)
        val t = tokens.copy(
            action = tokens.action?.let { Brush.linearGradient(listOf(primary, deep)) },
            onAction = tokens.action?.let { inkOn(primary, onPrimary, also = deep) } ?: tokens.onAction,
            knob = tokens.knob?.let { Brush.verticalGradient(listOf(primary, primary)) },
            onKnob = tokens.knob?.let { onPrimary } ?: tokens.onKnob,
            switchTrack = primary,
            switchThumb = tokens.switchThumb?.let { onPrimary },
        )
        return Result(out, t)
    }

    /** [c] with its lightness walked (up in [dark], down in light) until it holds [min] against every one of [grounds]. */
    fun readable(c: Color, grounds: List<Color>, min: Float, dark: Boolean): Color {
        val (h, s, l0) = CustomColor.hsl(c)
        var l = l0
        var out = c
        val step = if (dark) 0.02f else -0.02f
        while (grounds.any { contrast(out, it) < min } && l in 0f..1f) { l += step; out = CustomColor.fromHsl(h, s, l.coerceIn(0f, 1f)) }
        return out
    }

    /** What reads on [bg]: [preferred] at 4.5:1 (on [also] too, when given), else white or black, whichever reads better. */
    fun inkOn(bg: Color, preferred: Color, also: Color? = null): Color {
        fun worst(ink: Color) = minOf(contrast(ink, bg), also?.let { contrast(ink, it) } ?: Float.MAX_VALUE)
        if (worst(preferred) >= 4.5f) return preferred
        return if (worst(Color.White) >= worst(Color.Black)) Color.White else Color.Black
    }
}
