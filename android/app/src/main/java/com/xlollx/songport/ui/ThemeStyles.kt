package com.xlollx.songport.ui

import androidx.annotation.StringRes
import com.xlollx.songport.R
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * An optional look on top of the app's default Material theme (the default stays the brand theme,
 * [ThemeStyle.DEFAULT]). A style is one small object: a light and a dark [ColorScheme], shapes,
 * type, a [decorate] hook for surface texture (brushed metal, wood, grooves) and how the user's own
 * sync colours are worn ([fillCards], [accentFor]). Light/dark/system still applies on top.
 * To add one: define a [ThemeSpec] below, give it a key, list it in [ThemeStyle.all], add its name
 * string (settings_theme_style_<key>) in all locales.
 */
class ThemeSpec(
    val key: String,
    @StringRes val label: Int,
    val light: ColorScheme,
    val dark: ColorScheme,
    val shapes: Shapes,
    val typography: Typography,
    /** Paints a texture behind a surface (page or card); the default draws nothing. */
    val decorate: (Modifier, Boolean) -> Modifier = { m, _ -> m },
    /** True when a user-chosen sync colour may wash a whole card; false: border, label or stripe only. */
    val fillCards: Boolean = true,
    /** Minimum contrast of an accent against the surface (4.5 = AA for text). */
    val minAccentContrast: Float = 4.5f,
) {
    /**
     * The rule for a user's colour in this theme: the hue stays, saturation and lightness move to
     * what suits the theme's surfaces (muted on pale paper, lifted on black), nudged until it holds
     * [minAccentContrast] against [surface]. Used as an accent, never a fill, where [fillCards] is false.
     */
    fun accentFor(c: Color, dark: Boolean, surface: Color): Color {
        var out = CustomColor.tone(c, dark)
        repeat(12) {
            if (contrast(out, surface) >= minAccentContrast) return out
            out = lerpTo(out, if (dark) Color.White else Color.Black, 0.08f)
        }
        return out
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = CustomColor.luminance(a); val lb = CustomColor.luminance(b)
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun lerpTo(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)
}

object ThemeStyle {
    const val DEFAULT = "default"

    /** The named styles, in the order the picker shows them after Default. */
    val all: List<ThemeSpec> get() = listOf(Classic)

    /** The style for a stored key; null for Default and for any key this version does not know. */
    fun of(key: String?): ThemeSpec? = all.firstOrNull { it.key == key }

    val Classic = ThemeSpec(
        key = "classic",
        label = R.string.settings_theme_style_classic,
        light = ClassicLightScheme,
        dark = ClassicDarkScheme,
        shapes = ClassicShapes,
        typography = ClassicTypography,
        fillCards = false,
    )
}

/** The style being drawn, null for the default theme. */
val LocalThemeStyle = staticCompositionLocalOf<ThemeSpec?> { null }

/**
 * "Classic": grouped lists on a pale grey page, white cards, system-blue accent, hairline
 * separators and no tonal tint, in the manner of classic phone UIs. Plain colours of its own,
 * nothing taken from anyone else's assets or fonts.
 */
private val ClassicLightScheme = lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E8FF), onPrimaryContainer = Color(0xFF002A5C),
    secondary = Color(0xFF5E5CE6), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA), onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFF34C759), onTertiary = Color.Black,
    tertiaryContainer = Color(0xFFDDF5E3), onTertiaryContainer = Color(0xFF0F5132),
    error = Color(0xFFFF3B30),
    background = Color(0xFFF2F2F7), onBackground = Color.Black,
    surface = Color(0xFFF2F2F7), onSurface = Color.Black,
    surfaceVariant = Color(0xFFE5E5EA), onSurfaceVariant = Color(0xFF6C6C70),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0xFF8E8E93), outlineVariant = Color(0xFFC6C6C8),
)

private val ClassicDarkScheme = darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White,
    primaryContainer = Color(0xFF0A3A6E), onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF7D7AFF), onSecondary = Color.White,
    secondaryContainer = Color(0xFF2C2C2E), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF30D158), onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF1F4D2E), onTertiaryContainer = Color(0xFFB9EDC6),
    error = Color(0xFFFF453A),
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFF98989D),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E), surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    outline = Color(0xFF8E8E93), outlineVariant = Color(0xFF38383A),
)

/** Classic shapes: grouped sections and cards at about 12dp, small things a little tighter. */
private val ClassicShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

/** Classic type: large bold titles, regular weight elsewhere (the system font, nothing bundled). */
private val ClassicTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(lineHeight = 22.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium),
    )
}

