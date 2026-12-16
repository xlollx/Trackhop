package com.xlollx.songport.ui

import com.xlollx.songport.providers.*
import com.xlollx.songport.data.Looks
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette del brand: indaco/viola e magenta, come l'icona, le grafiche dello store e il sito. */
object Brand {
    val Indigo = Color(0xFF4338CA)
    val Violet = Color(0xFF7C3AED)
    val Magenta = Color(0xFFDB2777)
    /** The end of the hero gradient: deep enough for white text to read at AA (about 6:1). */
    val MagentaDeep = Color(0xFFB0185F)

    /**
     * "The beam", the brand surface of the icon, the store graphics and the site: a near-black
     * base crossed by a luminous band tilted [BeamAngle] degrees. Across the band, in units of the
     * surface's height from its edge, the colour runs through [BeamStops]: black, a deep red glow,
     * a thin violet-blue line on the edge, cyan, then white; along it a red sweep (Screen blend,
     * black on the left to [BeamSweep] on the right) turns the cyan to white towards the right.
     * Painted by [paintBeam], on the CPU.
     * The same numbers are in scripts/store_graphics.sh, res/drawable/ic_launcher_background.xml
     * and docs/assets/site.css. White text belongs on the dark side (below the edge), where the
     * glow stays under 0.7 red and the contrast above 7:1.
     */
    const val BeamAngle = 12f
    val BeamStops: List<Pair<Float, Color>> = listOf(
        -0.45f to Color(0xFF000000), -0.008f to Color(0xFF400000), 0.008f to Color(0xFF421AFF),
        0.08f to Color(0xFF59FFFF), 0.61f to Color(0xFFFFFFFF),
    )
    val BeamSweep = Color(0xFF990000)
}

/**
 * Paints the beam behind the content, with the band's edge through the right border at [edgeY]
 * (a fraction of the height): low enough to cross the top-right corner of a tile in the header,
 * high enough that the text below stays on the dark side.
 */
fun Modifier.brandBeam(edgeY: Float = 0.35f): Modifier = drawWithCache {
    // Painted once per size on the CPU, then drawn as a plain image: the Screen blend of the sweep
    // (and a rounded clip around it) through the GPU took the API 34 test emulators down.
    val scale = BEAM_SCALE
    val w = (size.width * scale).toInt().coerceAtLeast(1)
    val h = (size.height * scale).toInt().coerceAtLeast(1)
    val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    paintBeam(android.graphics.Canvas(bitmap), w, h, edgeY)
    val image = bitmap.asImageBitmap()
    val dst = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
    onDrawBehind { drawImage(image, dstSize = dst, filterQuality = FilterQuality.Low) }
}

/** The beam is all soft gradients: half resolution is indistinguishable, and a quarter of the memory. */
private const val BEAM_SCALE = 0.5f

/**
 * The beam on an [android.graphics.Canvas] of [w]×[h] (a bitmap's, so a software one): the band's
 * edge through the right border at [edgeY] of the height, the stops across it, the red sweep
 * screened along it. One painter for the Compose surfaces and the shareable cards (ui/Cards.kt).
 */
fun paintBeam(c: android.graphics.Canvas, w: Int, h: Int, edgeY: Float) {
    val rad = Math.toRadians(Brand.BeamAngle.toDouble())
    val nx = Math.sin(rad).toFloat(); val ny = -Math.cos(rad).toFloat()
    val ax = w.toFloat(); val ay = h * edgeY
    val first = Brand.BeamStops.first().first
    val span = Brand.BeamStops.last().first - first
    val colors = Brand.BeamStops.map { it.second.toArgb() }.toIntArray()
    val positions = Brand.BeamStops.map { (it.first - first) / span }.toFloatArray()
    val base = android.graphics.Paint().apply {
        shader = android.graphics.LinearGradient(
            ax + nx * first * h, ay + ny * first * h, ax + nx * (first + span) * h, ay + ny * (first + span) * h,
            colors, positions, android.graphics.Shader.TileMode.CLAMP,
        )
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), base)
    val sweep = android.graphics.Paint().apply {
        shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), 0f, android.graphics.Color.BLACK, Brand.BeamSweep.toArgb(), android.graphics.Shader.TileMode.CLAMP)
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sweep)
}

/**
 * Scala tipografica propria, sul font di sistema: titoli e numeri in grassetto e un po' piu'
 * stretti, cosi' si vede subito cosa conta ("3 syncs", "+12") e il resto resta leggibile. Niente
 * font scaricato: la build F-Droid deve restare riproducibile e l'app funzionare senza rete.
 */
private val Display = TextStyle(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
internal val AppTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.merge(Display),
        displayMedium = t.displayMedium.merge(Display),
        displaySmall = t.displaySmall.merge(Display),
        headlineLarge = t.headlineLarge.merge(Display),
        headlineMedium = t.headlineMedium.merge(Display),
        headlineSmall = t.headlineSmall.merge(Display.copy(letterSpacing = (-0.25).sp)),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.15).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(lineHeight = 24.sp),
        bodyMedium = t.bodyMedium.copy(lineHeight = 20.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Numbers that line up in columns (stats, counters): the same digits always take the same width. */
val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

/**
 * Height of the glass navigation bar the main screens scroll under: their lists add it to their
 * bottom padding, so the last card clears the bar while the content still shows through it.
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }

/** Whether the app is drawn dark right now (the chosen theme, not only the system's). */
val LocalAppDark = staticCompositionLocalOf { false }

/** Colori "esito positivo" (Material 3 non ne ha uno): sempre accompagnati da icona e testo. */
object Tones {
    @Composable fun successContainer() = if (LocalAppDark.current) Color(0xFF1F4D2E) else Color(0xFFDDF5E3)
    @Composable fun onSuccessContainer() = if (LocalAppDark.current) Color(0xFFB9EDC6) else Color(0xFF0F5132)
    /** Attention, in every style and mode: amber, never the style's tertiary (Classic's is green). Errors stay red. */
    @Composable fun warning() = if (LocalAppDark.current) Color(0xFFFFB74D) else Color(0xFFB86E00)
    @Composable fun warningContainer() = if (LocalAppDark.current) Color(0xFF4A3100) else Color(0xFFFFE8C2)
    @Composable fun onWarningContainer() = if (LocalAppDark.current) Color(0xFFFFD699) else Color(0xFF6B4100)
}

/** How the app chooses light or dark: the system's choice, or always one of the two. */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;
    companion object { fun of(name: String) = entries.firstOrNull { it.name.equals(name, true) } ?: SYSTEM }
}

/** True on phones that can hand out Material You colours (Android 12 and newer). */
val dynamicColorAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun AppTheme(
    mode: ThemeMode = ThemeMode.SYSTEM, style: String = Looks.VINYL,
    /** Settings › Appearance: the wallpaper's colours on the style's accents (Android 12+), [WallpaperAccents]. */
    wallpaperAccents: Boolean = false,
    /** Settings › Appearance: the style's material drawn, and the sync colour over whole cards (null: the style's way). */
    texture: Boolean = true, fillCards: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val spec = ThemeStyle.of(style)
    // The wallpaper's colours go on the accents only: the style keeps its surfaces, text and material.
    // Remembered: a ColorScheme has no equality of its own, and a new one each time would make a new look
    // (and recompose everything under it) at every recomposition. A new configuration may bring new colours.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val wallpaper = androidx.compose.runtime.remember(wallpaperAccents, dark, config) {
        if (wallpaperAccents && dynamicColorAvailable) (if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) else null
    }
    val look = androidx.compose.runtime.remember(spec, dark, texture, fillCards, wallpaper) {
        val base = ThemeLook(spec, dark, texture, fillCards ?: false)
        if (wallpaper == null) base else WallpaperAccents.apply(base.scheme, base.tokens, wallpaper, dark).let { a ->
            ThemeLook(spec, dark, texture, fillCards ?: false, scheme = a.scheme, tokens = a.tokens, wallpaper = a.scheme.primary)
        }
    }
    CompositionLocalProvider(LocalAppDark provides dark, LocalThemeLook provides look) {
        MaterialTheme(colorScheme = look.scheme, shapes = spec.shapes, typography = spec.typography, content = content)
    }
}
