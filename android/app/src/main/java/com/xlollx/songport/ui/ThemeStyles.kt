package com.xlollx.songport.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xlollx.songport.R

/** How a sync card wears its theme (drawn by [themeCard] and the card's leading picture). */
enum class CardDeco {
    /** The card tinted with the sync's colour, its logos as they are (Default). */
    TINT,
    /** A plain grouped card; the colour fills the icon square (Classic). */
    TILE,
    /** Brushed aluminium with an anodised strip in the sync's colour (Satin). */
    SATIN,
    /** A record in a sleeve: the label printed in the sync's colour, the progress a ring (Vinyl). */
    RECORD,
    /** A champagne face between walnut ends, a pilot lamp in the sync's colour (Walnut). */
    WOOD,
}

/** How a sync's progress is drawn. */
enum class ProgressStyle { WAVE, BAR, GROOVE, RING, TUNER }

/** The texture a theme paints on its surfaces ([themeSurface]); [NONE] for the flat themes. */
enum class Material { NONE, BRUSHED, VINYL, WALNUT }

/**
 * How a theme wears the user's colour: the hue stays, saturation and lightness follow the theme.
 * [translate] lifts or deepens it until it holds 3:1 (strip, lamp, label, bar) and 4.5:1 (status
 * text) against the card. Generalises [CustomColor.tone].
 */
data class AccentRule(val satScale: Float, val satMax: Float, val stripeL: Float, val dark: Boolean) {
    fun translate(user: Color, card: Color): JobTones {
        val (h, s0, _) = CustomColor.hsl(user)
        val grey = maxOf(user.red, user.green, user.blue) - minOf(user.red, user.green, user.blue) < 0.08f
        val s = if (grey) 0f else minOf(s0 * satScale, satMax)
        val step = if (dark) 0.02f else -0.02f
        fun walk(sat: Float, min: Float): Color {
            var l = stripeL
            var c = CustomColor.fromHsl(h, sat, l)
            while (contrast(c, card) < min && l in 0f..1f) { l += step; c = CustomColor.fromHsl(h, sat, l.coerceIn(0f, 1f)) }
            return c
        }
        return JobTones(walk(s, 3f), walk(minOf(1f, s * 1.1f), 4.5f), card)
    }

    /** A badge behind a white glyph (a service logo, Classic's icon tile): the same hue, white keeps 3.2:1. */
    fun badgeTone(c: Color): Color {
        val (h, s0, l0) = CustomColor.hsl(c)
        val grey = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 0.08f
        val s = if (grey) 0f else minOf(s0 * satScale, satMax + 0.05f)
        var l = minOf(l0, if (dark) 0.5f else 0.46f)
        var out = CustomColor.fromHsl(h, s, l)
        while (contrast(Color.White, out) < 3.2f && l > 0f) { l -= 0.02f; out = CustomColor.fromHsl(h, s, l.coerceAtLeast(0f)) }
        return out
    }
}

/** A sync colour as a theme wears it: [accent] for marks (3:1), [ink] for its text (4.5:1), on [fill]. */
data class JobTones(val accent: Color, val ink: Color, val fill: Color)

fun contrast(a: Color, b: Color): Float {
    val x = CustomColor.luminance(a); val y = CustomColor.luminance(b)
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** Walnut's wood, in one mode. */
class Wood(val a: Color, val b: Color, val c: Color, val grainD: Color, val grainD2: Color, val grainL: Color, val on: Color, val on2: Color)

/**
 * A theme's own colours beyond Material's, in one mode: its card's stops, its switch, its main
 * action and selections (knobs), and the material's fine lines. Transparent where unused.
 */
class Tokens(
    /** The card: its top stop and [card], the stop the colour rule checks against. */
    val cardTop: Color,
    val card: Color,
    val rule: AccentRule,
    /** The colour of the user's colour in "Fill cards": how much of it the card takes. */
    val fillTint: Float,
    val switchTrack: Color? = null,
    val switchThumb: Color? = null,
    /** The main action (Sync all, Sync now, Continue): a fill and its text. */
    val action: Brush? = null,
    val onAction: Color? = null,
    /** Selections, row icons, the active tab: a knob and what is on it. */
    val knob: Brush? = null,
    val onKnob: Color? = null,
    val lineHi: Color = Color.Transparent,
    val lineLo: Color = Color.Transparent,
    val lineLo2: Color = Color.Transparent,
    val sheen: Color = Color.Transparent,
    val edge: Color = Color.Transparent,
    val rim: Color = Color.Transparent,
    val chamfer: Color = Color.Transparent,
    /** Progress: its groove or scale, the ticks and the needle. */
    val groove: Color = Color.Transparent,
    val tick: Color = Color.Transparent,
    val needle: Color = Color.Transparent,
    val wood: Wood? = null,
    /** Vinyl: the record, its grooves, its sheen, the label's ring. */
    val disc: Color = Color.Transparent,
    val discGroove: Color = Color.Transparent,
    val discSheen: Color = Color.Transparent,
    val labelRing: Color = Color.Transparent,
    /** The page behind everything when the material is on (Satin's aluminium, Walnut's face). */
    val pageTop: Color? = null,
    val pageBottom: Color? = null,
    /** Hairlines between rows (Classic). */
    val hairline: Color = Color.Transparent,
)

/**
 * A look for the whole app: a light and a dark [ColorScheme] with their [Tokens], shapes, type,
 * the material its surfaces are drawn in and how sync cards and progress wear it. Light/dark/system
 * still applies on top. To add one: define a [ThemeSpec] below, list it in [ThemeStyle.all], add its
 * name and description strings in all locales.
 */
class ThemeSpec(
    val key: String,
    @StringRes val label: Int,
    @StringRes val description: Int,
    val light: ColorScheme,
    val dark: ColorScheme,
    val lightTokens: Tokens,
    val darkTokens: Tokens,
    val shapes: Shapes,
    val typography: Typography,
    val material: Material = Material.NONE,
    val cardDeco: CardDeco = CardDeco.TINT,
    val progress: ProgressStyle = ProgressStyle.WAVE,
    /** The tab bar: floating pill (true) or full width along the bottom (Classic). */
    val floatingBar: Boolean = true,
    /** A sync's colour washes its card unless the user says otherwise ("Fill cards with sync colour"). */
    val fillCardsByDefault: Boolean = false,
    /** Walnut: the header and the bars in wood. */
    val woodBars: Boolean = false,
) {
    fun scheme(dark: Boolean) = if (dark) this.dark else light
    fun tokens(dark: Boolean) = if (dark) darkTokens else lightTokens
}

/** What the app is drawn in right now: the style, the mode and the two Appearance switches. */
class ThemeLook(
    val spec: ThemeSpec, val dark: Boolean, val texture: Boolean, val fillCards: Boolean,
    /** Satin's variant B: large cards as bolted plates (screws, a recessed groove). */
    val plates: Boolean = false,
) {
    val tokens: Tokens get() = spec.tokens(dark)
    /** The material, or none where "Material texture" is off. */
    val material: Material get() = if (texture) spec.material else Material.NONE
    val isDefault: Boolean get() = spec === ThemeStyle.Default
}

val LocalThemeLook = staticCompositionLocalOf { ThemeLook(ThemeStyle.Default, dark = false, texture = true, fillCards = true) }

/** The style being drawn (Default included). */
val LocalThemeStyle: ThemeSpec @Composable @ReadOnlyComposable get() = LocalThemeLook.current.spec

object ThemeStyle {
    const val DEFAULT = "default"

    /** Every style, in the order the picker shows them. */
    val all: List<ThemeSpec> by lazy { listOf(Default, Classic, Satin, Vinyl, Walnut) }

    /** The style for a stored key; Default for any key this version does not know. */
    fun of(key: String?): ThemeSpec = all.firstOrNull { it.key == key } ?: Default

    val Default: ThemeSpec by lazy {
        ThemeSpec(
            DEFAULT, R.string.settings_theme_style_default, R.string.theme_style_default_desc,
            LightScheme, DarkScheme,
            Tokens(cardTop = Color(0xFFF6F2FC), card = Color(0xFFF6F2FC), rule = AccentRule(1f, 0.85f, 0.45f, false), fillTint = 0.12f),
            Tokens(cardTop = Color(0xFF1D1B20), card = Color(0xFF1D1B20), rule = AccentRule(1f, 0.85f, 0.68f, true), fillTint = 0.18f),
            AppShapes, AppTypography,
            fillCardsByDefault = true,
        )
    }

    val Classic: ThemeSpec by lazy {
        ThemeSpec(
            "classic", R.string.settings_theme_style_classic, R.string.theme_style_classic_desc,
            ClassicLight, ClassicDark,
            Tokens(
                cardTop = Color.White, card = Color.White, rule = AccentRule(1f, 0.85f, 0.5f, false), fillTint = 0.10f,
                switchTrack = Color(0xFF248A3D), switchThumb = Color.White, hairline = Color(0xFFC6C6C8),
            ),
            Tokens(
                cardTop = Color(0xFF1C1C1E), card = Color(0xFF1C1C1E), rule = AccentRule(1f, 0.85f, 0.62f, true), fillTint = 0.16f,
                switchTrack = Color(0xFF30D158), switchThumb = Color.White, hairline = Color(0xFF38383A),
            ),
            ClassicShapes, typography(AppTypography, titleSize = 34),
            cardDeco = CardDeco.TILE, progress = ProgressStyle.BAR,
        )
    }

    val Satin: ThemeSpec by lazy {
        ThemeSpec(
            "satin", R.string.settings_theme_style_satin, R.string.theme_style_satin_desc,
            SatinLight, SatinDark,
            Tokens(
                cardTop = Color(0xFFF4F5F7), card = Color(0xFFE6E9EC), rule = AccentRule(0.8f, 0.6f, 0.46f, false), fillTint = 0.10f,
                switchTrack = Color(0xFF1F2125), switchThumb = Color(0xFFE6E8EB),
                action = Brush.linearGradient(listOf(Color(0xFF2F63B3), Color(0xFF1D2240), Color(0xFFA82C46))), onAction = Color.White,
                knob = Brush.verticalGradient(listOf(Color(0xFF4A4E56), Color(0xFF1F2125))), onKnob = Color(0xFFEEF0F3),
                lineHi = Color.White.copy(alpha = 0.42f), lineLo = Color(0xFF3C424C).copy(alpha = 0.055f), lineLo2 = Color(0xFF3C424C).copy(alpha = 0.035f),
                sheen = Color.White.copy(alpha = 0.30f), edge = Color(0xFF3C424C).copy(alpha = 0.20f), rim = Color.White.copy(alpha = 0.92f),
                chamfer = Color(0xFF3C424C).copy(alpha = 0.08f), groove = Color(0xFFC9CED5), tick = Color(0xFFAEB4BC),
                pageTop = Color(0xFFE6E8EB), pageBottom = Color(0xFFD3D7DC),
            ),
            Tokens(
                cardTop = Color(0xFF2E3136), card = Color(0xFF26292D), rule = AccentRule(0.75f, 0.55f, 0.62f, true), fillTint = 0.16f,
                switchTrack = Color(0xFFA9C5F5), switchThumb = Color(0xFF1A1C20),
                action = Brush.linearGradient(listOf(Color(0xFF3466B5), Color(0xFF202542), Color(0xFFA82C46))), onAction = Color.White,
                knob = Brush.verticalGradient(listOf(Color(0xFFF4F5F7), Color(0xFFBCC1C8))), onKnob = Color(0xFF1A1C20),
                lineHi = Color.White.copy(alpha = 0.045f), lineLo = Color.Black.copy(alpha = 0.22f), lineLo2 = Color.Black.copy(alpha = 0.14f),
                sheen = Color.White.copy(alpha = 0.04f), edge = Color.White.copy(alpha = 0.08f), rim = Color.White.copy(alpha = 0.09f),
                chamfer = Color.Black.copy(alpha = 0.4f), groove = Color(0xFF141619), tick = Color(0xFF555A62),
                pageTop = Color(0xFF222529), pageBottom = Color(0xFF181A1D),
            ),
            SoftShapes, typography(AppTypography, titleSize = 34),
            material = Material.BRUSHED, cardDeco = CardDeco.SATIN, progress = ProgressStyle.GROOVE,
        )
    }

    val Vinyl: ThemeSpec by lazy {
        ThemeSpec(
            "vinyl", R.string.settings_theme_style_vinyl, R.string.theme_style_vinyl_desc,
            VinylLight, VinylDark,
            Tokens(
                cardTop = Color(0xFFFCFBF8), card = Color(0xFFFCFBF8), rule = AccentRule(0.9f, 0.72f, 0.45f, false), fillTint = 0.10f,
                switchTrack = Color(0xFF141416), switchThumb = Color.White,
                action = Brush.linearGradient(listOf(Color(0xFF141416), Color(0xFF141416))), onAction = Color(0xFFE9C27A),
                knob = Brush.linearGradient(listOf(Color(0xFF141416), Color(0xFF141416))), onKnob = Color(0xFFF2EFEA),
                disc = Color(0xFFF3F3F1), discGroove = Color(0xFFDCDCD7), discSheen = Color.White.copy(alpha = 0.95f), labelRing = Color.White.copy(alpha = 0.6f),
                lineLo = Color.Black.copy(alpha = 0.022f), sheen = Color.White.copy(alpha = 0.6f), edge = Color(0xFF141416).copy(alpha = 0.07f), rim = Color.White,
            ),
            Tokens(
                cardTop = Color(0xFF151517), card = Color(0xFF151517), rule = AccentRule(0.9f, 0.72f, 0.58f, true), fillTint = 0.16f,
                switchTrack = Color(0xFFE9C27A), switchThumb = Color(0xFF0A0A0B),
                knob = Brush.linearGradient(listOf(Color(0xFFEEEBE5), Color(0xFFEEEBE5))), onKnob = Color(0xFF0A0A0B),
                disc = Color(0xFF0A0A0B), discGroove = Color(0xFF1C1C20), discSheen = Color.White.copy(alpha = 0.14f), labelRing = Color.White.copy(alpha = 0.5f),
                lineLo = Color.White.copy(alpha = 0.022f), sheen = Color.White.copy(alpha = 0.035f), edge = Color.White.copy(alpha = 0.06f), rim = Color.White.copy(alpha = 0.05f),
            ),
            RecordShapes, typography(AppTypography, titleSize = 34),
            material = Material.VINYL, cardDeco = CardDeco.RECORD, progress = ProgressStyle.RING,
        )
    }

    val Walnut: ThemeSpec by lazy {
        ThemeSpec(
            "walnut", R.string.settings_theme_style_walnut, R.string.theme_style_walnut_desc,
            WalnutLight, WalnutDark,
            Tokens(
                cardTop = Color(0xFFF9F4EA), card = Color(0xFFEEE6D7), rule = AccentRule(0.55f, 0.45f, 0.45f, false), fillTint = 0.10f,
                switchThumb = Color(0xFFF3ECE0),
                knob = Brush.verticalGradient(listOf(Color(0xFFF3ECE0), Color(0xFFCBBDA6))), onKnob = Color(0xFF2A190C),
                lineLo = Color(0xFF786046).copy(alpha = 0.045f), edge = Color(0xFF5A3C1E).copy(alpha = 0.16f), rim = Color.White.copy(alpha = 0.75f),
                groove = Color(0xFFE6DCCB), tick = Color(0xFF9C8B78), needle = Color(0xFFC4561E),
                wood = Wood(Color(0xFF5E3B21), Color(0xFF704729), Color(0xFF6A4226), Color(0xFF190C04).copy(alpha = 0.26f), Color(0xFF190C04).copy(alpha = 0.14f), Color(0xFFFFD6AA).copy(alpha = 0.07f), Color(0xFFF6EBDC), Color(0xFFE0CDB6)),
                pageTop = Color(0xFFEEE8DC), pageBottom = Color(0xFFE3DBCC),
            ),
            Tokens(
                cardTop = Color(0xFF2B241E), card = Color(0xFF221C17), rule = AccentRule(0.6f, 0.5f, 0.6f, true), fillTint = 0.16f,
                switchThumb = Color(0xFFE6DBC9),
                knob = Brush.verticalGradient(listOf(Color(0xFFE6DBC9), Color(0xFFB9AA92))), onKnob = Color(0xFF2A190C),
                lineLo = Color(0xFFFFE6C8).copy(alpha = 0.022f), edge = Color(0xFFFFDCB4).copy(alpha = 0.08f), rim = Color(0xFFFFE6C8).copy(alpha = 0.06f),
                groove = Color(0xFF17120E), tick = Color(0xFF6E6052), needle = Color(0xFFF2A866),
                wood = Wood(Color(0xFF3E2615), Color(0xFF4C2F1A), Color(0xFF462B18), Color(0xFF0A0501).copy(alpha = 0.34f), Color(0xFF0A0501).copy(alpha = 0.18f), Color(0xFFFFD6AA).copy(alpha = 0.05f), Color(0xFFEFE2CF), Color(0xFFCDB9A2)),
                pageTop = Color(0xFF1A1511), pageBottom = Color(0xFF120F0C),
            ),
            SoftShapes, typography(AppTypography, titleSize = 32, serif = true),
            material = Material.WALNUT, cardDeco = CardDeco.WOOD, progress = ProgressStyle.TUNER, woodBars = true,
        )
    }
}

/** The theme's title sizes on top of the app's type: large page titles, serif for Walnut. */
private fun typography(base: Typography, titleSize: Int, serif: Boolean = false): Typography {
    val family = if (serif) FontFamily.Serif else null
    fun TextStyle.f() = if (family != null) copy(fontFamily = family) else this
    return base.copy(
        displaySmall = base.displaySmall.f(),
        headlineLarge = base.headlineLarge.copy(fontSize = titleSize.sp, lineHeight = (titleSize + 6).sp, fontWeight = if (serif) FontWeight.SemiBold else FontWeight.Bold).f(),
        headlineMedium = base.headlineMedium.f(),
        headlineSmall = base.headlineSmall.f(),
    )
}

/** The main action's fill and text in the current look (the primary colour where the theme has none of its own). */
@Composable
@ReadOnlyComposable
fun themeActionBrush(): Brush? = LocalThemeLook.current.tokens.action

// ---------------------------------------------------------------- Shapes

/** Satin and Walnut: rounder cards (24dp), pill chips. */
private val SoftShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** Vinyl: the sleeves a little rounder still (26dp). */
private val RecordShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** Classic shapes: grouped sections and cards at 12dp, alerts at 14. */
private val ClassicShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

// ---------------------------------------------------------------- Colour schemes (temi-token.md, v3)

private fun c(v: Long) = Color(v)

/** "Classic": grouped lists on a pale grey page, white cards, a deeper system blue that holds AA. */
private val ClassicLight = lightColorScheme(
    primary = c(0xFF0062CC), onPrimary = Color.White, primaryContainer = c(0xFFDCEBFF), onPrimaryContainer = c(0xFF001D3D),
    secondary = c(0xFF636366), onSecondary = Color.White, secondaryContainer = c(0xFFE5E5EA), onSecondaryContainer = c(0xFF1C1C1E),
    tertiary = c(0xFF1F7A35), onTertiary = Color.White, tertiaryContainer = c(0xFFD7F2DE), onTertiaryContainer = c(0xFF0B2E14),
    background = c(0xFFF2F2F7), onBackground = Color.Black, surface = Color.White, onSurface = Color.Black,
    surfaceVariant = c(0xFFE5E5EA), onSurfaceVariant = c(0xFF636366), surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = c(0xFFF2F2F7),
    surfaceContainerHigh = c(0xFFE5E5EA), surfaceContainerHighest = c(0xFFD1D1D6),
    outline = c(0xFF8A8A8E), outlineVariant = c(0xFFC6C6C8), error = c(0xFFD70015), onError = Color.White,
    inverseSurface = c(0xFF1C1C1E), inverseOnSurface = Color.White, inversePrimary = c(0xFF409CFF),
)

private val ClassicDark = darkColorScheme(
    primary = c(0xFF0A84FF), onPrimary = c(0xFF00142E), primaryContainer = c(0xFF0B3A75), onPrimaryContainer = c(0xFFD6E8FF),
    secondary = c(0xFFAEAEB2), onSecondary = c(0xFF1C1C1E), secondaryContainer = c(0xFF3A3A3C), onSecondaryContainer = c(0xFFF2F2F7),
    tertiary = c(0xFF30D158), onTertiary = c(0xFF002A0C), tertiaryContainer = c(0xFF0F4F22), onTertiaryContainer = c(0xFFC9F5D4),
    background = Color.Black, onBackground = Color.White, surface = c(0xFF1C1C1E), onSurface = Color.White,
    surfaceVariant = c(0xFF3A3A3C), onSurfaceVariant = c(0xFFAEAEB2), surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = c(0xFF1C1C1E), surfaceContainer = c(0xFF1C1C1E),
    surfaceContainerHigh = c(0xFF2C2C2E), surfaceContainerHighest = c(0xFF3A3A3C),
    outline = c(0xFF8E8E93), outlineVariant = c(0xFF38383A), error = c(0xFFFF6961), onError = c(0xFF3A0004),
    inverseSurface = c(0xFFE5E5EA), inverseOnSurface = Color.Black, inversePrimary = c(0xFF0062CC),
)

/** "Satin aluminium": brushed metal and graphite, a blue to red label on the main action. */
private val SatinLight = lightColorScheme(
    primary = c(0xFF2A5BA8), onPrimary = Color.White, primaryContainer = c(0xFFD7E3F6), onPrimaryContainer = c(0xFF0B2350),
    secondary = c(0xFF2A2C31), onSecondary = c(0xFFEEF0F3), secondaryContainer = c(0xFFC9CED6), onSecondaryContainer = c(0xFF1A1C20),
    tertiary = c(0xFFA3263F), onTertiary = Color.White, tertiaryContainer = c(0xFFF5D8DE), onTertiaryContainer = c(0xFF3E0614),
    background = c(0xFFDFE2E6), onBackground = c(0xFF15171B), surface = c(0xFFEEF0F3), onSurface = c(0xFF15171B),
    surfaceVariant = c(0xFFD3D7DD), onSurfaceVariant = c(0xFF454A52), surfaceTint = Color.Transparent,
    surfaceContainerLowest = c(0xFFF6F7F9), surfaceContainerLow = c(0xFFE8EBEE), surfaceContainer = c(0xFFE1E4E8),
    surfaceContainerHigh = c(0xFFD8DCE1), surfaceContainerHighest = c(0xFFCDD2D8),
    outline = c(0xFF6F757E), outlineVariant = c(0xFFB4BAC2), error = c(0xFFB3261E), onError = Color.White,
    inverseSurface = c(0xFF1F2125), inverseOnSurface = c(0xFFEEF0F3), inversePrimary = c(0xFFA9C5F5),
)

private val SatinDark = darkColorScheme(
    primary = c(0xFFA9C5F5), onPrimary = c(0xFF0B2350), primaryContainer = c(0xFF23477F), onPrimaryContainer = c(0xFFD7E3F6),
    secondary = c(0xFFD3D7DD), onSecondary = c(0xFF1A1C20), secondaryContainer = c(0xFF3A3E45), onSecondaryContainer = c(0xFFE1E4E8),
    tertiary = c(0xFFF3A9B7), onTertiary = c(0xFF4A0C1B), tertiaryContainer = c(0xFF7F1D32), onTertiaryContainer = c(0xFFF5D8DE),
    background = c(0xFF17191C), onBackground = c(0xFFE5E7EA), surface = c(0xFF26292D), onSurface = c(0xFFE5E7EA),
    surfaceVariant = c(0xFF3A3E45), onSurfaceVariant = c(0xFFAEB3BA), surfaceTint = Color.Transparent,
    surfaceContainerLowest = c(0xFF111315), surfaceContainerLow = c(0xFF1E2124), surfaceContainer = c(0xFF24272B),
    surfaceContainerHigh = c(0xFF2C2F34), surfaceContainerHighest = c(0xFF363A40),
    outline = c(0xFF8B9199), outlineVariant = c(0xFF41454C), error = c(0xFFF2B8B5), onError = c(0xFF601410),
    inverseSurface = c(0xFFE5E7EA), inverseOnSurface = c(0xFF17191C), inversePrimary = c(0xFF2A5BA8),
)

/** "Vinyl": white vinyl in a clear sleeve (light), glossy black with gold lettering (dark). */
private val VinylLight = lightColorScheme(
    primary = c(0xFF141416), onPrimary = c(0xFFF2EFEA), primaryContainer = c(0xFFEDE6D6), onPrimaryContainer = c(0xFF2A1D05),
    secondary = c(0xFF141416), onSecondary = c(0xFFEEEBE5), secondaryContainer = c(0xFFE8E4DC), onSecondaryContainer = c(0xFF1A1A1C),
    tertiary = c(0xFFA3263F), onTertiary = Color.White, tertiaryContainer = c(0xFFF5D8DE), onTertiaryContainer = c(0xFF3E0614),
    background = c(0xFFF1EFEA), onBackground = c(0xFF141416), surface = c(0xFFFCFBF8), onSurface = c(0xFF141416),
    surfaceVariant = c(0xFFE6E3DC), onSurfaceVariant = c(0xFF55524C), surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White, surfaceContainerLow = c(0xFFF8F7F3), surfaceContainer = c(0xFFF1EFEA),
    surfaceContainerHigh = c(0xFFE9E6DF), surfaceContainerHighest = c(0xFFE0DCD4),
    outline = c(0xFF7E7A73), outlineVariant = c(0xFFD9D5CD), error = c(0xFFB3261E), onError = Color.White,
    inverseSurface = c(0xFF141416), inverseOnSurface = c(0xFFEEEBE5), inversePrimary = c(0xFFE9C27A),
)

private val VinylDark = darkColorScheme(
    primary = c(0xFFE9C27A), onPrimary = c(0xFF241904), primaryContainer = c(0xFF3D2F12), onPrimaryContainer = c(0xFFF6E2B8),
    secondary = c(0xFFEEEBE5), onSecondary = c(0xFF0A0A0B), secondaryContainer = c(0xFF26262A), onSecondaryContainer = c(0xFFEEEBE5),
    tertiary = c(0xFFF08DA0), onTertiary = c(0xFF4B0716), tertiaryContainer = c(0xFF6E1A2C), onTertiaryContainer = c(0xFFFFD9E0),
    background = c(0xFF09090A), onBackground = c(0xFFEEEBE5), surface = c(0xFF151517), onSurface = c(0xFFEEEBE5),
    surfaceVariant = c(0xFF2A2A2E), onSurfaceVariant = c(0xFFA6A39D), surfaceTint = Color.Transparent,
    surfaceContainerLowest = c(0xFF050506), surfaceContainerLow = c(0xFF111113), surfaceContainer = c(0xFF151517),
    surfaceContainerHigh = c(0xFF1D1D20), surfaceContainerHighest = c(0xFF27272B),
    outline = c(0xFF807D78), outlineVariant = c(0xFF2A2A2E), error = c(0xFFFFB4AB), onError = c(0xFF690005),
    inverseSurface = c(0xFFEEEBE5), inverseOnSurface = c(0xFF0A0A0B), inversePrimary = c(0xFF7A5A14),
)

/** "Walnut": a 70s receiver, walnut bars and a champagne face (light) or dark bronze (dark). */
private val WalnutLight = lightColorScheme(
    primary = c(0xFFA4461A), onPrimary = Color.White, primaryContainer = c(0xFFF7DCCB), onPrimaryContainer = c(0xFF3A1203),
    secondary = c(0xFF5C3A22), onSecondary = c(0xFFF7EDE0), secondaryContainer = c(0xFFE6DACA), onSecondaryContainer = c(0xFF2A190C),
    tertiary = c(0xFF4E6B3A), onTertiary = Color.White, tertiaryContainer = c(0xFFDDE8CF), onTertiaryContainer = c(0xFF15240A),
    background = c(0xFFEAE3D6), onBackground = c(0xFF231A12), surface = c(0xFFF5EFE3), onSurface = c(0xFF231A12),
    surfaceVariant = c(0xFFDED4C5), onSurfaceVariant = c(0xFF574A3D), surfaceTint = Color.Transparent,
    surfaceContainerLowest = c(0xFFFBF8F2), surfaceContainerLow = c(0xFFF2ECE1), surfaceContainer = c(0xFFEAE3D6),
    surfaceContainerHigh = c(0xFFE2DACB), surfaceContainerHighest = c(0xFFD9D0C0),
    outline = c(0xFF83756A), outlineVariant = c(0xFFCFC3B2), error = c(0xFFB3261E), onError = Color.White,
    inverseSurface = c(0xFF3A2414), inverseOnSurface = c(0xFFF6EBDC), inversePrimary = c(0xFFF2A866),
)

private val WalnutDark = darkColorScheme(
    primary = c(0xFFF2A866), onPrimary = c(0xFF3D1B02), primaryContainer = c(0xFF6B3410), onPrimaryContainer = c(0xFFFFDCC4),
    secondary = c(0xFFD9C3A8), onSecondary = c(0xFF2A1B0E), secondaryContainer = c(0xFF3E2F22), onSecondaryContainer = c(0xFFEFE1CE),
    tertiary = c(0xFFB8CF9E), onTertiary = c(0xFF1E3010), tertiaryContainer = c(0xFF36492A), onTertiaryContainer = c(0xFFDDE8CF),
    background = c(0xFF14100C), onBackground = c(0xFFEEE4D6), surface = c(0xFF241E18), onSurface = c(0xFFEEE4D6),
    surfaceVariant = c(0xFF3A3028), onSurfaceVariant = c(0xFFBBAE9E), surfaceTint = Color.Transparent,
    surfaceContainerLowest = c(0xFF0F0C09), surfaceContainerLow = c(0xFF1C1712), surfaceContainer = c(0xFF211B16),
    surfaceContainerHigh = c(0xFF2B241D), surfaceContainerHighest = c(0xFF352D25),
    outline = c(0xFF8F8274), outlineVariant = c(0xFF40362D), error = c(0xFFFFB4AB), onError = c(0xFF690005),
    inverseSurface = c(0xFFEFE2CF), inverseOnSurface = c(0xFF2A190C), inversePrimary = c(0xFF8A3A12),
)

/** The card colour for a sync in [look]: its fill when cards are filled, else the theme's card. */
fun jobTones(look: ThemeLook, user: Color, card: Color): JobTones {
    val rule = look.tokens.rule
    val first = rule.translate(user, card)
    if (!look.fillCards) return first
    val fill = lerp(card, first.accent, look.tokens.fillTint)
    return rule.translate(user, fill).copy(fill = fill)
}
