package com.xlollx.songport.ui.hopback

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.xlollx.songport.R
import com.xlollx.songport.sync.CoverArt
import com.xlollx.songport.sync.PosterPalette
import com.xlollx.songport.ui.GeneratedCovers

/**
 * Outfit (SIL OFL 1.1, assets/licenses/OFL-Outfit.txt), bundled as static TTF files: the Hopback cards'
 * titles and numbers, as the wordmark's letters. No downloaded font: the F-Droid build stays
 * reproducible. A glyph Outfit lacks (Cyrillic, CJK) falls back to the system font. The cassette's card written by
 * hand is in Caveat SemiBold (SIL OFL 1.1, assets/licenses/OFL-Caveat.txt, res/font/caveat_semibold.ttf; [HopbackCassette]).
 */
internal val Outfit = FontFamily(
    Font(R.font.outfit_medium, FontWeight.Medium),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold),
)

/** The record's colours, the same on every card: the label's crimson, its cream print, the gold of the lit keys. */
internal object Vinyl {
    val crimson = Color(0xFFA3263F)
    val cream = Color(0xFFF6E3E7)
    val gold = Color(0xFFE9C27A)
    val ink = Color(0xFFF5F2EC)
    val muted = Color(0xC2F5F2EC)
    val faint = Color(0x52F5F2EC)
    val groove = Color(0xFF0B0B0D)
    val grooveLight = Color(0xFF17171A)
    val paper = Color(0xFFF3EFE7)
    val paperInk = Color(0xFF17161A)
    val paperMuted = Color(0xFF55524C)
    val night = Color(0xFF151517)
    val nightEnd = Color(0xFF09090A)
}

/**
 * A card's colours from a cover ([PosterPalette.tones], the classic print): a ground of the cover's hue
 * (at most 42 % saturated, 17 % light down to 7 %), white ink and an accent pushed to 4.5:1 on it.
 * From the [name]'s own palette when there is no cover.
 */
internal class CardTones(val top: Color, val bottom: Color, val ink: Color, val accent: Color) {
    val muted: Color get() = ink.copy(alpha = 0.76f)
    val ground: Brush get() = Brush.verticalGradient(listOf(top, bottom))

    companion object {
        fun of(cover: Bitmap?, name: String): CardTones = of(if (cover != null) GeneratedCovers.sampled(listOf(cover)) else IntArray(0), name)

        fun of(sampled: IntArray, name: String): CardTones {
            val t = PosterPalette.tones(sampled, name, PosterPalette.Layout.CLASSIC)
            return CardTones(Color(t.ground), Color(t.groundEnd), Color(t.ink), Color(t.accent))
        }

        /** The neutral vinyl-dark ground, for the guess (a cover's colour would give the answer away). */
        val neutral = CardTones(Vinyl.night, Vinyl.nightEnd, Vinyl.ink, Vinyl.gold)

        /** Light text on [c] reads at 4.5:1 or better (else the ground is pushed darker by [PosterPalette.standOut]). */
        fun readable(c: Color, on: Color): Color = Color(PosterPalette.standOut(c.toArgbInt(), on.toArgbInt(), 4.5))

        private fun Color.toArgbInt(): Int = CoverArt.argb((red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(), (alpha * 255).toInt())
    }
}

/** The system's animations are off (developer options, or accessibility's "remove animations"): every card shows its last frame. */
@Composable
internal fun reducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * The time of the card on show, in milliseconds since it came: every animation of a card is a function
 * of it, so a long press stops them all at once ([paused]) and they start over when the card comes
 * back. With [motion] off it stands at [END]: every card shows its last frame, and nothing spins.
 */
internal class CardClock(val ms: State<Long>, val motion: Boolean, private val ended: State<Boolean>? = null) {
    /** Held at [END] for a moment (the card being shared): every animation shows its last frame. */
    val forced: Boolean get() = ended?.value == true
    val now: Long get() = if (forced) END else ms.value

    /** 0 → 1 between [start] and [start] + [duration] ms. */
    fun progress(start: Long, duration: Long): Float = ((now - start).toFloat() / duration).coerceIn(0f, 1f)

    /** The angle of something turning [rpm] times a minute since [start] (0 without motion). */
    fun turn(rpm: Float, start: Long = 0): Float = if (!motion) 0f else (((now - start).coerceAtLeast(0) * rpm * 360f / 60_000f) % 360f)

    companion object {
        const val END = 3_600_000L
    }
}

@Composable
internal fun rememberCardClock(active: Boolean, paused: Boolean, motion: Boolean, ended: State<Boolean>? = null): CardClock {
    val ms = remember { mutableLongStateOf(if (motion) 0L else CardClock.END) }
    LaunchedEffect(active, paused, motion) {
        if (!motion) { ms.longValue = CardClock.END; return@LaunchedEffect }
        if (!active) { ms.longValue = 0L; return@LaunchedEffect }
        if (paused) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val f = withFrameMillis { it }
            ms.longValue += (f - last).coerceIn(0, 100)
            last = f
        }
    }
    return remember(motion, ended) { CardClock(ms, motion, ended) }
}

internal val LocalCardClock = staticCompositionLocalOf<CardClock?> { null }
