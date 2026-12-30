package com.xlollx.songport.server

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The page's style, next to its light/dark [Theme]: Vinyl (the default), Classic, Satin aluminium or
 * Walnut, the same as the app. Kept like the theme (keyValues "ui"), applied as data attributes on
 * <html>: data-style, data-material="off" (flat colours, no textures), data-fill="on|off" (sync cards
 * filled with the sync's colour). The old default style ("default"), gone, and any key this version
 * does not know read as Vinyl, here and in the API.
 */
internal object Look {
    const val DEFAULT = "vinyl"
    /** The old default style's key: still taken, as Vinyl, from older clients and scripts. */
    const val OLD_DEFAULT = "default"
    val STYLES get() = listOf(DEFAULT to tx("web_vinyl_default"), "classic" to tx("card_layout_classic"), "satin" to tx("settings_theme_style_satin"), "walnut" to tx("settings_theme_style_walnut"))

    /** The attributes of a page drawn before anyone's look is known (sign-in, invitations): the default style's. */
    const val DEFAULT_ATTRS = " data-style=\"$DEFAULT\""

    /** The style of the request being answered, for [Html.jobStyle] (the page is built on the request's thread). */
    val current = ThreadLocal<String>()

    /** The style a stored or sent key means: itself if known, else Vinyl. */
    fun key(s: String?): String = s?.takeIf { k -> STYLES.any { it.first == k } } ?: DEFAULT
    /** Whether the API takes [s] as a style: one of [STYLES], or the old default's key. */
    fun accepts(s: String): Boolean = s == OLD_DEFAULT || STYLES.any { it.first == s }

    fun style(env: ServerEnv): String = key(env.keyValues("ui")["style"])
    fun texture(env: ServerEnv): Boolean = env.keyValues("ui")["texture"] != "off"
    /** Filled cards: off unless turned on; the styles keep their material and show the colour as an accent. */
    fun fill(env: ServerEnv): Boolean = env.keyValues("ui")["fill"] == "on"

    fun set(env: ServerEnv, style: String, texture: Boolean, fill: Boolean) {
        if (!accepts(style)) return
        val ui = env.keyValues("ui")
        ui["style"] = key(style); ui["texture"] = if (texture) "on" else "off"; ui["fill"] = if (fill) "on" else "off"
    }

    /** The attributes for the <html> tag, with a leading space. */
    fun attrs(env: ServerEnv): String {
        val sb = StringBuilder(" data-style=\"${style(env)}\"")
        if (!texture(env)) sb.append(" data-material=\"off\"")
        sb.append(" data-fill=\"${if (fill(env)) "on" else "off"}\"")
        return sb.toString()
    }
}

/**
 * How a style wears the user's colour (the app's AccentRule): the hue stays, saturation and lightness follow
 * the style. The accent (stripe, lamp, label, progress) keeps 3:1 against the card, the ink (text) 4.5:1,
 * checked on the card even when it is filled with the colour.
 */
internal object Tones {
    private class Rule(val satScale: Double, val satMax: Double, val stripeL: Double, val card: Int, val dark: Boolean)

    private fun rule(style: String, dark: Boolean): Rule = when (style) {
        "classic" -> if (dark) Rule(1.0, .85, .62, 0x1C1C1E, true) else Rule(1.0, .85, .50, 0xFFFFFF, false)
        "satin" -> if (dark) Rule(.75, .55, .62, 0x2E3136, true) else Rule(.80, .60, .46, 0xE6E9EC, false)
        "walnut" -> if (dark) Rule(.60, .50, .60, 0x2B241E, true) else Rule(.55, .45, .45, 0xEEE6D7, false)
        // Vinyl, the default.
        else -> if (dark) Rule(.90, .72, .58, 0x151517, true) else Rule(.90, .72, .45, 0xFCFBF8, false)
    }

    private fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun lum(rgb: Int) = 0.2126 * lin(rgb shr 16 and 255) + 0.7152 * lin(rgb shr 8 and 255) + 0.0722 * lin(rgb and 255)
    fun contrast(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    private fun hsl(rgb: Int): Triple<Double, Double, Double> {
        val r = (rgb shr 16 and 255) / 255.0; val g = (rgb shr 8 and 255) / 255.0; val b = (rgb and 255) / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val l = (mx + mn) / 2; val d = mx - mn
        if (d == 0.0) return Triple(0.0, 0.0, l)
        val s = d / (1 - abs(2 * l - 1))
        val h = when (mx) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
        return Triple((h + 360) % 360, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Int {
        val c = (1 - abs(2 * l - 1)) * s; val x = c * (1 - abs((h / 60) % 2 - 1)); val m = l - c / 2
        val (r, g, b) = when { h < 60 -> Triple(c, x, 0.0); h < 120 -> Triple(x, c, 0.0); h < 180 -> Triple(0.0, c, x); h < 240 -> Triple(0.0, x, c); h < 300 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x) }
        fun ch(v: Double) = ((v + m).coerceIn(0.0, 1.0) * 255).toInt()
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    private fun mix(a: Int, b: Int, t: Double): Int {
        fun ch(sh: Int) = ((a shr sh and 255) * (1 - t) + (b shr sh and 255) * t).toInt()
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The accent and the ink for [user] ("#RRGGBB") on a [style] card, in the light or the dark page. */
    fun translate(user: String, style: String, dark: Boolean): Pair<String, String> {
        val rgb = user.substring(1).toInt(16)
        val r = rule(style, dark)
        val (h, s0, _) = hsl(rgb)
        val grey = max(rgb shr 16 and 255, max(rgb shr 8 and 255, rgb and 255)) - min(rgb shr 16 and 255, min(rgb shr 8 and 255, rgb and 255)) < 20
        val s = if (grey) 0.0 else min(s0 * r.satScale, r.satMax)
        val step = if (dark) 0.02 else -0.02
        fun walk(sat: Double, bg: Int, need: Double): Int {
            var l = r.stripeL; var c = fromHsl(h, sat, l); var n = 0
            while (contrast(c, bg) < need && n++ < 60 && l + step in 0.0..1.0) { l += step; c = fromHsl(h, sat, l) }
            return c
        }
        val accent = walk(s, r.card, 3.0)
        val filled = mix(r.card, accent, if (dark) 0.16 else 0.10)
        // Both checked on the filled card: the harder of the two backgrounds.
        val a = walk(s, filled, 3.0)
        val ink = walk(min(1.0, s * 1.1), filled, 4.5)
        return "#%06X".format(a) to "#%06X".format(ink)
    }
}
