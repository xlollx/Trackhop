package com.xlollx.songport.ui.hopback

import java.text.Normalizer

/**
 * The cassette's rules, pure, so they are tested (its drawing is [HopbackCassette]'s): its styles, which lines Caveat
 * can write, how a song's line is fitted, and how far the reels turn in the video. The site's hopback-cards.js has
 * the same (TAPES, CAVEAT, handwritten, fitSong, reelAngles), with the same numbers.
 */
internal object Tape {
    /** The cassette's styles, by the key kept in the settings: a clear cassette with a printed label, an open case with a card written by hand, a portable player. */
    enum class Style(val key: String) {
        CASSETTE("cassette"), CASE("case"), PLAYER("player");

        companion object {
            /** The style kept as [key]; the clear cassette for anything else (nothing kept yet). */
            fun of(key: String?): Style = entries.firstOrNull { it.key == key } ?: CASSETTE
        }
    }

    // ------------------------------------------------------------------ the video's reels

    /** The reels' turns over the video ([VideoPlan.SECONDS]): the left one 1⅓, the right one 2 (it holds less tape). */
    const val LEFT_TURNS = 4f / 3f
    const val RIGHT_TURNS = 2f

    /** The spokes of a hub: nothing else on it shows a turn, so a turn of a multiple of 60° looks the same. */
    const val SPOKES = 6

    /**
     * The reels' turn on frame [i] of the video, in degrees, clockwise: left and right. Each reel turns a whole number of
     * spokes over the video (480° and 720°: multiples of 60°), so the last frame runs into the first without a jump.
     */
    fun reels(i: Int): Pair<Float, Float> {
        val n = VideoPlan.FRAMES
        val f = (((i % n) + n) % n).toFloat() / n
        return 360f * LEFT_TURNS * f to 360f * RIGHT_TURNS * f
    }

    /** The reels on screen, [ms] after the card came: the video's speeds (80° and 120° a second). */
    fun reelsAt(ms: Long): Pair<Float, Float> {
        val s = ms / 1000f
        val l = 360f * LEFT_TURNS / VideoPlan.SECONDS * s
        val r = 360f * RIGHT_TURNS / VideoPlan.SECONDS * s
        val spoke = 360f / SPOKES
        return l % spoke to r % spoke
    }

    // ------------------------------------------------------------------ the hand

    /**
     * The characters of res/font/caveat_semibold.ttf (Caveat SemiBold), as ranges of code points: a hand-written line
     * with any other (Chinese, Japanese, Korean, Greek...) is written in Outfit. The site's CAVEAT, the same.
     */
    const val CAVEAT = "20-7E A0-17E 18F 192 1C4-1CC 1D4 1E5 1E7 1E9-1EB 1EF 1F1-1F5 1FA-21B 21F 237 259 292 2BC 2C6-2C7 2C9 2D8-2DD 300-304 306-308 30A-30C 30F 311 323 326-328 335 3BC " +
        "400-45F 462-463 46A-46B 472-475 48A-4A5 4A8-4FF 510-513 51A-51D 524-529 52E-52F 1E0C-1E0D 1E24-1E25 1E44-1E45 1E5A-1E5B 1E62-1E63 1E6C-1E6D 1E80-1E85 1E92-1E93 1EB8-1EB9 1EBC-1EBD " +
        "1ECA-1ECD 1EE4-1EE5 1EF2-1EF3 1EF8-1EF9 2010 2013-2014 2018-201A 201C-201E 2020-2022 2026 2030 2032-2033 2039-203A 2044 2052 2070 2074-2079 2080-2089 20A1 20A3-20A4 20A6 20A9 20AC 20AE " +
        "20B4 20B8-20BA 20BD 2116 2120 2122 2153-2154 215B-215E 2212 2215 2219 2248 2260 2264-2265 27E8-27E9 FB00-FB04"

    private val ranges: List<IntRange> = CAVEAT.split(' ').map { r ->
        val p = r.split('-').map { it.toInt(16) }
        p[0]..(p.getOrNull(1) ?: p[0])
    }

    /** Whether Caveat writes all of [text] (composed first, so a letter and its accent are one character where they can be). */
    fun handwritten(text: String): Boolean {
        val t = Normalizer.normalize(text, Normalizer.Form.NFC)
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            if (ranges.none { cp in it }) return false
            i += Character.charCount(cp)
        }
        return true
    }

    // ------------------------------------------------------------------ fitting

    /** A song's line as it is printed: its title and artist (perhaps cut, "" for none) and its size. */
    data class Fitted(val title: String, val artist: String, val size: Float)

    /** [t] shortened to [fits] with an ellipsis, by whole characters; never less than one character. */
    private fun ellipsize(t: String, fits: (String) -> Boolean): String {
        val n = t.codePointCount(0, t.length)
        var keep = n
        fun cut(k: Int) = t.substring(0, t.offsetByCodePoints(0, k)).trimEnd() + "…"
        while (keep > 1 && !fits(cut(keep))) keep--
        return cut(keep)
    }

    /**
     * A song's line on a cassette: [width] (title, artist, size) gives its width ("" for no artist). Set at [max], made
     * smaller down to [min] while too wide for [room]; still too wide, the artist is cut with an ellipsis while three of
     * its letters stay, else left out and the title cut. The site's fitSong, the same.
     */
    fun fitSong(title: String, artist: String, room: Float, max: Float, min: Float, step: Float = 0.5f, width: (String, String, Float) -> Float): Fitted {
        var size = max
        while (width(title, artist, size) > room && size > min) size = (size - step).coerceAtLeast(min)
        if (width(title, artist, size) <= room) return Fitted(title, artist, size)
        if (artist.isNotEmpty()) {
            val a = ellipsize(artist) { width(title, it, size) <= room }
            if (a.codePointCount(0, a.length) >= 4 && width(title, a, size) <= room) return Fitted(title, a, size)
        }
        if (width(title, "", size) <= room) return Fitted(title, "", size)
        return Fitted(ellipsize(title) { width(it, "", size) <= room }, "", size)
    }

    /** A single text at [max] down to [min], then cut: the cassette's other lines (a side's name, a heading). */
    fun fitText(text: String, room: Float, max: Float, min: Float, step: Float = 0.5f, width: (String, Float) -> Float): Pair<String, Float> =
        fitSong(text, "", room, max, min, step) { t, _, s -> width(t, s) }.let { it.title to it.size }
}
