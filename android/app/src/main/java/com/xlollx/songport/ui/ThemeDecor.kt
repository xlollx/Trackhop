package com.xlollx.songport.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The materials of the styles, drawn in Compose: brushed aluminium, a record's grooves, walnut and
 * a champagne face. Every texture is painted once on the CPU into a small tile (or, for the
 * grooves, once per page size at half resolution) and kept here; surfaces draw it as a plain image
 * or a repeating bitmap shader, so scrolling never paints one again. No gradient is dithered and
 * nothing is blended on the GPU (Screen blends and dithered gradients through the GPU took test emulators down).
 */
internal object ThemeTextures {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    private val brushes = java.util.concurrent.ConcurrentHashMap<String, ShaderBrush>()

    /** How many tiles have been painted: a scroll paints none (for the UI tests). */
    @Volatile var paints = 0

    /** Steps across one band of wood ([wood]): finer than the colours themselves. */
    private const val SHADES = 1024

    private fun tile(key: String, make: () -> android.graphics.Bitmap): ImageBitmap =
        cache.getOrPut(key) { paints++; make().asImageBitmap() }

    fun brush(key: String, make: () -> android.graphics.Bitmap): ShaderBrush =
        brushes.getOrPut(key) { ShaderBrush(ImageShader(tile(key, make), TileMode.Repeated, TileMode.Repeated)) }

    /**
     * Brushed metal on a clear tile: a light line and a shade every 3dp ([Tokens.lineHi], [Tokens.lineLo]),
     * a softer shade every 6dp ([Tokens.lineLo2]), and fine streaks of every length at random, so the
     * grain does not read as ruled paper. Seamless both ways.
     */
    fun brushed(t: Tokens, density: Float): ShaderBrush = brush("brushed:${t.lineHi.toArgb()}:${t.lineLo.toArgb()}:$density") {
        val period = maxOf(2, Math.round(3f * density))
        val line = maxOf(1, Math.round(density))
        val w = 256
        val h = period * 16
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint()
        for (row in 0 until 16) {
            val y = row * period
            p.color = t.lineHi.toArgb(); c.drawRect(0f, y.toFloat(), w.toFloat(), (y + line).toFloat(), p)
            p.color = t.lineLo.toArgb(); c.drawRect(0f, (y + line).toFloat(), w.toFloat(), (y + 2 * line).toFloat(), p)
            if (row % 2 == 0) { p.color = t.lineLo2.toArgb(); c.drawRect(0f, (y + 2 * line).toFloat(), w.toFloat(), (y + 2 * line + 1).toFloat(), p) }
        }
        val rnd = java.util.Random(7)
        repeat(140) { i ->
            val y = rnd.nextInt(h).toFloat()
            val x = rnd.nextInt(w).toFloat()
            val len = 16f + rnd.nextInt(120)
            val base = if (i % 2 == 0) t.lineHi else t.lineLo
            p.color = base.copy(alpha = base.alpha * (0.4f + rnd.nextFloat() * 0.6f)).toArgb()
            // Wrapped at the tile's edge, so the streak goes on in the next tile.
            c.drawRect(x, y, x + len, y + 1f, p)
            if (x + len > w) c.drawRect(x - w, y, x + len - w, y + 1f, p)
        }
        bmp
    }

    /**
     * Walnut: bands of the three woods with a dark grain line on each, wavering along the board,
     * fine pores, a little light in between. Seamless both ways; [vertical] runs the grain down the
     * tile (a card's ends) rather than across (the bars).
     */
    fun wood(wood: Wood, density: Float, vertical: Boolean): ShaderBrush = brush("wood:${wood.a.toArgb()}:$density:$vertical") {
        val long = Math.round(220f * density).coerceIn(64, 720)
        val short = Math.round(96f * density).coerceIn(32, 320)
        val w = if (vertical) short else long
        val h = if (vertical) long else short
        val px = IntArray(w * h)
        val bands = 7
        val woods = listOf(wood.a, wood.b, wood.c)
        val grainD = wood.grainD.copy(alpha = 1f); val grainL = wood.grainL.copy(alpha = 1f)
        // The colour at [f] (0..1) across a band of the wood [band], with a [pore]'s darkness.
        fun colour(band: Int, f: Float, pore: Float): Int {
            // A dark line where a band begins, a softer one in its middle, a faint light between.
            val dark = exp(-(f / 0.05f) * (f / 0.05f)) * wood.grainD.alpha + exp(-((f - 0.55f) / 0.04f) * ((f - 0.55f) / 0.04f)) * wood.grainD2.alpha
            val light = exp(-((f - 0.3f) / 0.08f) * ((f - 0.3f) / 0.08f)) * wood.grainL.alpha
            val base = lerp(woods[band], woods[(band + 1) % 3], f)
            return lerp(lerp(base, grainD, (dark + pore).coerceIn(0f, 1f)), grainL, light.coerceIn(0f, 1f)).toArgb()
        }
        // Mixing colours is slow (seconds for a tile on an old phone, the screen still): once per shade, and again only for the pores.
        val shades = Array(3) { band -> IntArray(SHADES) { colour(band, it / SHADES.toFloat(), 0f) } }
        for (y in 0 until h) for (x in 0 until w) {
            // Along the grain (u, 0..1 over the long side) and across it (v, 0..1 over the short side).
            val u = (if (vertical) y else x) / long.toFloat()
            val v = (if (vertical) x else y) / short.toFloat()
            val wave = 0.035f * sin(2 * PI * (u * 2 + v)).toFloat() + 0.015f * sin(2 * PI * (u * 5 + v * 3 + 0.3)).toFloat()
            val s = (v + wave) * bands
            val f = s - kotlin.math.floor(s)
            val band = kotlin.math.floor(s).toInt().mod(bands) % 3
            // Pores: a fixed hash, short along the grain.
            val ux = ((if (vertical) y else x) / 9)
            val vy = (if (vertical) x else y)
            val hsh = ((ux * 73856093) xor (vy * 19349663)).let { (it ushr 7) and 0xFF } / 255f
            px[y * w + x] = if (hsh > 0.93f) colour(band, f, (hsh - 0.93f) * 3f * wood.grainD2.alpha) else shades[band][(f * SHADES).toInt().coerceAtMost(SHADES - 1)]
        }
        android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /**
     * A record's page: fine concentric grooves round a centre past the top end corner and two soft
     * reflections across them, at half the page's size (the grooves are a few percent of light).
     */
    /** Kept by size and colours: the tab pages and a rotation back draw the same picture again. */
    /**
     * Vinyl's page, as the site's (docs/assets/site.css, "A vinyl in the background"): a large faint record
     * off the top end corner, its grooves every 7dp and a still two-lobed sheen on a soft grey disc (light),
     * open in the middle for the printed label (vinyl-label-*.svg), all fading out well before the content.
     * [w]×[h] at [density] (half the page's), painted once per size and mode.
     */
    fun vinylPage(w: Int, h: Int, density: Float, dark: Boolean, label: Color? = null): ImageBitmap =
        tile("vinyl:$w:$h:$density:$dark:${label?.toArgb()}") { paintVinyl(w, h, density, dark, label) }

    /** [label]: the wallpaper's accent the record's label is printed in ([ThemeLook.wallpaper]); null for its own grey or red. */
    private fun paintVinyl(w: Int, h: Int, density: Float, dark: Boolean, label: Color?): android.graphics.Bitmap {
        val px = IntArray(w * h)
        val cx = w.toFloat(); val cy = maxOf(480f * density, h * 0.6f)
        val r0 = 110f * density; val r1 = 300f * density; val r2 = 560f * density
        val period = 7f * density; val line = maxOf(1f, density)
        val groove = if (dark) 0.035f else 0.05f
        val gc = if (dark) 1f else 21f / 255f
        val sheen = if (dark) 0.05f else 0.55f
        val disc = if (dark) 0f else 0.1f
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - cx; val dy = y - cy
            val r = sqrt(dx * dx + dy * dy)
            if (r < r0 || r > r2) continue
            val m = if (r <= r1) 1f else 1f - (r - r1) / (r2 - r1)
            // The sheen's two lobes, as the site's conic gradient from 25°: at 6-19% and 50-69% of the turn.
            val turn = (((Math.toDegrees(kotlin.math.atan2(dx.toDouble(), -dy.toDouble())) - 25 + 720) % 360) / 360).toFloat()
            fun lobe(a: Float, peak: Float, b: Float) = if (turn in a..b) (if (turn < peak) (turn - a) / (peak - a) else (b - turn) / (b - peak)) else 0f
            val sh = sheen * maxOf(lobe(0.06f, 0.12f, 0.19f), lobe(0.50f, 0.62f, 0.69f))
            val g = if (r % period < line) groove else 0f
            // Over each other: the grey disc, the groove, the sheen's white.
            var al = disc; var c = 126f / 255f
            fun over(alpha: Float, col: Float) { val na = alpha + al * (1 - alpha); if (na > 0f) c = (col * alpha + c * al * (1 - alpha)) / na; al = na }
            over(g, gc); over(sh, 1f)
            val a = (al * m * 255).toInt().coerceIn(0, 255)
            if (a == 0) continue
            val v = (c * 255).toInt().coerceIn(0, 255)
            px[y * w + x] = (a shl 24) or (v shl 16) or (v shl 8) or v
        }
        val bmp = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        paintLabel(android.graphics.Canvas(bmp), cx, cy, 100f * density / 100f, dark, label)
        return bmp
    }

    /** The record's printed label (vinyl-label-light.svg / -dark.svg), drawn in its 200-unit box at [u] pixels a unit. */
    private fun paintLabel(c: android.graphics.Canvas, cx: Float, cy: Float, u: Float, dark: Boolean, label: Color?) {
        c.save(); c.translate(cx - 100 * u, cy - 100 * u); c.scale(u, u)
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = label?.copy(alpha = if (dark) 0.34f else 0.38f)?.toArgb() ?: if (dark) 0x57A3263F else 0x619AA0A9.toInt()
        }
        c.drawCircle(100f, 100f, 100f, fill)
        val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; color = if (dark) 0x6BF3DDE1 else 0x9E6B717B.toInt()
        }
        ring.strokeWidth = 1.2f; c.drawCircle(100f, 100f, 97f, ring)
        ring.strokeWidth = 0.8f; c.drawCircle(100f, 100f, 28f, ring)
        val ink = if (dark) 0x6BF3DDE1 else 0x9E454B54.toInt()
        fun text(size: Float, bold: Boolean = false, italic: Boolean = false, spacing: Float = 0f) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = size; textAlign = android.graphics.Paint.Align.CENTER; letterSpacing = spacing / size
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, when { bold -> android.graphics.Typeface.BOLD; italic -> android.graphics.Typeface.ITALIC; else -> android.graphics.Typeface.NORMAL })
        }
        val top = android.graphics.Path().apply { addArc(24f, 24f, 176f, 176f, 180f, 180f) }
        val bottom = android.graphics.Path().apply { addArc(16f, 16f, 184f, 184f, 180f, -180f) }
        fun onPath(path: android.graphics.Path, t: String, p: android.graphics.Paint, baselineOut: Float) {
            val len = android.graphics.PathMeasure(path, false).length
            p.textAlign = android.graphics.Paint.Align.LEFT
            c.drawTextOnPath(t, path, (len - p.measureText(t)) / 2, baselineOut, p)
        }
        onPath(top, "TRACKHOP RECORDS", text(12.5f, bold = true, spacing = 3.2f), 0f)
        onPath(bottom, "℗ 2026 TRACKHOP · FREE AND OPEN SOURCE · AGPL-3.0", text(6.4f, spacing = 1.4f), 4f)
        c.drawText("SIDE", 48f, 96f, text(7f, bold = true, spacing = 1f)); c.drawText("A", 48f, 112f, text(15f, bold = true))
        c.drawText("33⅓", 152f, 96f, text(7f, bold = true, spacing = 1f)); c.drawText("RPM", 152f, 108f, text(7f, spacing = 1f))
        c.drawText("STEREO", 100f, 62f, text(6.5f, spacing = 2f))
        c.drawText("Playlist sync, free", 100f, 144f, text(10f, italic = true))
        c.drawText("TH-230 · LP", 100f, 158f, text(6f, spacing = 1.6f))
        c.restore()
    }
}

/**
 * The page behind a screen in the current style: brushed aluminium, a record's grooves or the
 * champagne face; nothing for the flat styles (and with "Material texture" off), whose page is
 * the scheme's background. Drawn once per size. [sub]: a page opened from a tab, where the record
 * is faint so it stays out of the way of its buttons and headings.
 */
@Composable
fun Modifier.themePage(sub: Boolean = false): Modifier {
    val look = LocalThemeLook.current
    val bg = MaterialTheme.colorScheme.background
    val t = look.tokens
    return when (look.material) {
        Material.NONE -> this
        Material.BRUSHED, Material.WALNUT -> this.then(remember(look, bg) {
            Modifier.drawWithCache {
                val base = Brush.verticalGradient(listOf(t.pageTop ?: bg, t.pageBottom ?: bg))
                val lines = ThemeTextures.brushed(t, density)
                val sheen = Brush.linearGradient(
                    0f to Color.Transparent, 0.45f to t.sheen, 0.6f to Color.Transparent,
                    start = Offset(0f, 0f), end = Offset(size.width, size.height * 0.6f),
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(lines)
                    if (look.material == Material.BRUSHED) drawRect(sheen)
                }
            }
        })
        Material.VINYL -> this.then(remember(look, bg, sub) {
            Modifier.drawWithCache {
                val w = (size.width / 2).toInt().coerceAtLeast(1)
                val h = (size.height / 2).toInt().coerceAtLeast(1)
                val img = ThemeTextures.vinylPage(w, h, density / 2, look.dark, look.wallpaper)
                val dst = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
                onDrawBehind {
                    drawRect(bg)
                    drawImage(img, dstSize = dst, filterQuality = FilterQuality.Low, alpha = if (sub) 0.18f else 1f)
                }
            }
        })
    }
}

/**
 * A card or grouped section in the current style's material: the brushed panel with its machined
 * edge (Satin), the sleeve (Vinyl), the champagne face (Walnut), with walnut [woodEnds] on a sync
 * card. [fill]: the sync's colour washed over it when cards are filled. Nothing for the flat
 * styles, whose Card colour does it all.
 */
@Composable
fun Modifier.themeCard(shape: Shape, fill: Color? = null, woodEnds: Boolean = false, plate: Boolean = false): Modifier {
    val look = LocalThemeLook.current
    val t = look.tokens
    if (look.spec.material == Material.NONE) return this
    val flat = look.material == Material.NONE
    return this.then(remember(look, shape, fill, woodEnds, plate) {
        Modifier.drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            val base = Brush.verticalGradient(listOf(t.cardTop, t.card))
            val lines = if (!flat && look.spec.material != Material.VINYL) ThemeTextures.brushed(t, density) else null
            val wood = t.wood?.let { if (flat) null else ThemeTextures.wood(it, density, vertical = true) }
            val brushed = look.spec.material == Material.BRUSHED && !flat
            // Satin: a soft specular band across the plate; the others a wide glow.
            val sheen = if (brushed) Brush.linearGradient(
                0f to Color.Transparent, 0.38f to Color.Transparent, 0.5f to t.sheen.copy(alpha = minOf(1f, t.sheen.alpha * 1.8f)), 0.62f to Color.Transparent, 1f to Color.Transparent,
                start = Offset(0f, 0f), end = Offset(size.width, size.height * 1.4f),
            ) else Brush.linearGradient(0f to Color.Transparent, 0.5f to t.sheen, 1f to Color.Transparent, start = Offset.Zero, end = Offset(size.width, size.height))
            val shade = Color.Black.copy(alpha = if (look.dark) 0.45f else 0.16f)
            val one = 1.dp.toPx()
            val ends = 6.dp.toPx()
            onDrawBehind {
                // Satin: a crisp short shadow under the plate, as if milled from a block.
                if (brushed) translate(top = 1.5.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = if (look.dark) 0.5f else 0.14f)) }
                clipPath(path) {
                    if (flat) drawRect(t.card) else drawRect(base)
                    if (fill != null) drawRect(fill)
                    lines?.let { drawRect(it) }
                    if (look.spec.material == Material.BRUSHED && !flat) drawRect(sheen)
                    if (woodEnds && t.wood != null) {
                        for (x in listOf(0f, size.width - ends)) {
                            if (wood != null) { translate(left = x) { drawRect(wood, size = Size(ends, size.height)) } }
                            else drawRect(t.wood.b, Offset(x, 0f), Size(ends, size.height))
                        }
                        // The joint between the wood and the face: a fine shade, not a frame.
                        drawRect(t.wood.grainD2, Offset(ends, 0f), Size(one, size.height))
                        drawRect(t.wood.grainD2, Offset(size.width - ends - one, 0f), Size(one, size.height))
                    }
                    // The machined edge: a light line along the top, a shade along the bottom; Satin's chamfer on all four sides.
                    drawRect(t.rim, Offset(0f, 0f), Size(size.width, one))
                    drawRect(t.chamfer, Offset(0f, size.height - one), Size(size.width, one))
                    if (brushed) {
                        drawRect(t.rim.copy(alpha = t.rim.alpha * 0.7f), Offset(0f, 0f), Size(one, size.height))
                        drawRect(shade, Offset(0f, size.height - one), Size(size.width, one))
                        drawRect(shade, Offset(size.width - one, 0f), Size(one, size.height))
                    }
                    if (brushed && plate) drawPlate(t, shade, look.dark)
                }
                drawOutline(outline, t.edge, style = Stroke(one))
            }
        }
    })
}

/** A [themeCard] whose shape is the theme's large one (the sync cards, the grouped sections). */
@Composable
fun Modifier.themeCard(fill: Color? = null, woodEnds: Boolean = false): Modifier = themeCard(MaterialTheme.shapes.large, fill, woodEnds)

/** Walnut's bars and header: the wood (flat walnut with "Material texture" off); null for the other styles. */
@Composable
fun themeWoodBrush(): Brush? {
    val look = LocalThemeLook.current
    val wood = look.tokens.wood ?: return null
    if (!look.spec.woodBars) return null
    if (look.material == Material.NONE) return Brush.linearGradient(listOf(wood.b, wood.b))
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    return remember(wood, density) { ThemeTextures.wood(wood, density, vertical = false) }
}

/** What reads on Walnut's wood: its light ink, or null off the wood. */
@Composable
fun onWood(): Color? = if (LocalThemeLook.current.spec.woodBars) LocalThemeLook.current.tokens.wood?.on else null

/** The switch in the current style: Classic's green, Satin's turntable, Vinyl's black or gold, Walnut's knob. */
@Composable
fun themedSwitchColors(): SwitchColors {
    val t = LocalThemeLook.current.tokens
    val track = t.switchTrack ?: MaterialTheme.colorScheme.primary
    val thumb = t.switchThumb ?: return SwitchDefaults.colors()
    return SwitchDefaults.colors(checkedTrackColor = track, checkedThumbColor = thumb, checkedBorderColor = track)
}

/**
 * A selection in the current style: a graphite or aluminium knob (Satin), the label's paper or the
 * record's black (Vinyl), champagne (Walnut); null where the style keeps Material's tonal fill.
 */
@Composable
fun themeKnob(): Pair<Brush, Color>? {
    val t = LocalThemeLook.current.tokens
    return t.knob?.let { k -> k to (t.onKnob ?: MaterialTheme.colorScheme.onSecondaryContainer) }
}

/**
 * A record of [size]: the disc with its grooves and sheen, the label printed in [label] with its
 * ring and hole, and [progress] (0..1) as a ring on its edge in the same colour.
 */
@Composable
fun RecordDisc(
    label: Color, progress: Float?, modifier: Modifier = Modifier, size: Dp = 52.dp,
    /** Paused: the ring greyed, its light still (with [running]: it is a run's progress all the same). */
    dim: Boolean = false,
    /** At work: the ring is the run's progress, solid, with a light going round it; at rest it is the coverage, in ticks. */
    running: Boolean = false,
    /** A multi sync's targets: a stack on the lower edge in place of the one [target]. */
    targets: List<com.xlollx.songport.providers.MusicProvider?> = emptyList(),
    /** The source service: its logo is the record's printed label; [target]'s logo sits on the corner, as on the other styles. */
    source: com.xlollx.songport.providers.MusicProvider? = null, target: com.xlollx.songport.providers.MusicProvider? = null,
) {
    if (source == null && target == null && targets.size < 2) return RecordDiscOnly(label, progress, modifier, size, dim, running = running)
    androidx.compose.foundation.layout.Box(modifier.size(size + 4.dp)) {
        RecordDiscOnly(label, progress, Modifier, size, dim, logoLabel = source != null, running = running)
        if (source != null) androidx.compose.foundation.layout.Box(Modifier.size(size).wrapContentSize(androidx.compose.ui.Alignment.Center)) { ServiceLogo(source, size * 0.42f) }
        if (targets.size > 1) TargetStack(targets, size * 0.32f, Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(start = size * 0.3f))
        else if (target != null) androidx.compose.foundation.layout.Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).border(2.dp, MaterialTheme.colorScheme.surface, androidx.compose.foundation.shape.CircleShape)) {
            ServiceLogo(target, size * 0.36f)
        }
    }
}

@Composable
private fun RecordDiscOnly(label: Color, progress: Float?, modifier: Modifier, size: Dp, dim: Boolean, logoLabel: Boolean = false, running: Boolean = false) {
    val t = LocalThemeLook.current.tokens
    val turn = if (running && !dim && richMotion()) androidx.compose.animation.core.rememberInfiniteTransition(label = "disc").animateFloat(
        0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)), label = "turn",
    ) else null
    val dark = LocalAppDark.current
    val track = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        val ring = 3.dp.toPx()
        val disc = r - ring - 1.dp.toPx()
        drawCircle(t.disc, disc, c)
        // Grooves: thin rings from the label out.
        var gr = disc * 0.42f
        while (gr < disc - 1f) { drawCircle(t.discGroove, gr, c, style = Stroke(0.6f)); gr += 2.2f }
        // The light caught by the grooves: two opposite wedges.
        drawCircle(Brush.sweepGradient(
            0f to Color.Transparent, 0.08f to t.discSheen.copy(alpha = t.discSheen.alpha * 0.6f), 0.16f to Color.Transparent,
            0.5f to Color.Transparent, 0.58f to t.discSheen.copy(alpha = t.discSheen.alpha * 0.6f), 0.66f to Color.Transparent, 1f to Color.Transparent,
            center = c,
        ), disc, c)
        drawCircle(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.10f), disc, c, style = Stroke(1f))
        // The label, its printed ring and the hole.
        val lr = disc * (if (logoLabel) 0.5f else 0.38f)
        drawCircle(label, lr, c)
        if (!logoLabel) {
            drawCircle(t.labelRing, lr * 0.72f, c, style = Stroke(1.dp.toPx() * 0.8f))
            drawCircle(t.disc, lr * 0.16f, c)
        }
        // The progress on the edge.
        val rr = r - ring / 2
        drawCircle(track.copy(alpha = 0.5f), rr, c, style = Stroke(ring))
        val p = (progress ?: 1f).coerceIn(0f, 1f)
        val ink = if (dim) label.copy(alpha = 0.45f) else label
        val box = Offset(c.x - rr, c.y - rr) to Size(rr * 2, rr * 2)
        if (running) {
            if (p > 0f) drawArc(ink, -90f, 360f * p, false, box.first, box.second, style = Stroke(ring, cap = StrokeCap.Round))
            turn?.let { a -> drawArc(Color.White.copy(alpha = 0.7f), a.value - 90f, 28f, false, box.first, box.second, style = Stroke(ring, cap = StrokeCap.Round)) }
        } else if (p > 0f) {
            // At rest: a static meter in ticks, unlike a run's solid ring.
            val dash = (2 * Math.PI.toFloat() * rr) / 48f
            drawArc(ink, -90f, 360f * p, false, box.first, box.second, style = Stroke(ring, cap = StrokeCap.Butt, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash * 0.62f, dash * 0.38f))))
        }
    }
}

/** Walnut's pilot lamp: a small lit dot in the sync's colour with its glow. */
@Composable
fun PilotLamp(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(12.dp)) {
        drawCircle(color.copy(alpha = 0.25f), size.minDimension / 2)
        drawCircle(color, size.minDimension / 2 - 2.dp.toPx())
        drawCircle(Color.White.copy(alpha = 0.55f), 1.2.dp.toPx(), center - Offset(1.dp.toPx(), 1.dp.toPx()))
    }
}

/**
 * Progress in the current style ([ThemeSpec.progress]) for a known share, while a sync runs: the
 * style's own bar ([SyncBar]). True: drawn.
 */
@Composable
internal fun ThemedProgress(progress: () -> Float, color: Color, modifier: Modifier = Modifier): Boolean {
    SyncBar(progress(), color, modifier, moving = true)
    return true
}

/**
 * A sync's bar as the previews draw it, at rest or at work: a thin rounded bar (Classic),
 * Satin's 6dp groove, Walnut's tuner scale (ticks every 8dp, the line in the sync's colour, an
 * orange needle). [paused]: the fill greyed. Read out as progress.
 */
@Composable
fun SyncBar(fraction: Float, color: Color, modifier: Modifier = Modifier, paused: Boolean = false, moving: Boolean = false) {
    // At work: stripes run along the filled part, so a run never reads as a meter at rest.
    val phase = if (moving && !paused && richMotion()) androidx.compose.animation.core.rememberInfiniteTransition(label = "bar").animateFloat(
        0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "stripes",
    ) else null
    val look = LocalThemeLook.current
    val t = look.tokens
    val style = look.spec.progress
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val fill = if (paused) color.copy(alpha = 0.45f) else color
    val h = when (style) { ProgressStyle.TUNER -> 12.dp; ProgressStyle.GROOVE -> 6.dp; ProgressStyle.BAR -> 4.dp; else -> 6.dp }
    val p = fraction.coerceIn(0f, 1f)
    Canvas(modifier.height(h).semantics { progressBarRangeInfo = ProgressBarRangeInfo(p, 0f..1f) }) {
        val w = size.width
        fun x(f: Float) = if (rtl) w - f * w else f * w
        val r = CornerRadius(size.height / 2)
        val fw = p * w
        when (style) {
            ProgressStyle.GROOVE -> {
                drawRoundRect(t.groove, cornerRadius = r)
                drawRoundRect(Color.Black.copy(alpha = 0.18f), size = Size(w, 1.dp.toPx()), cornerRadius = r)
                if (fw > 0f) {
                    drawRoundRect(fill, topLeft = Offset(if (rtl) w - fw else 0f, 0f), size = Size(fw, size.height), cornerRadius = r)
                    drawRoundRect(Color.White.copy(alpha = 0.3f), topLeft = Offset(if (rtl) w - fw else 0f, 0f), size = Size(fw, 1.dp.toPx()), cornerRadius = r)
                }
            }
            ProgressStyle.TUNER -> {
                drawRoundRect(t.groove, cornerRadius = CornerRadius(3.dp.toPx()))
                drawRoundRect(t.edge, cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(1f))
                val step = 8.dp.toPx()
                var tx = step / 2
                while (tx < w) { drawLine(t.tick, Offset(tx, size.height - 5.dp.toPx()), Offset(tx, size.height), 1f); tx += step }
                val y = 3.dp.toPx() + 1.5.dp.toPx()
                drawLine(fill, Offset(x(0f), y), Offset(x(p), y), 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(t.needle.copy(alpha = 0.25f), Offset(x(p), -3f), Offset(x(p), size.height + 3f), 6.dp.toPx())
                drawLine(t.needle, Offset(x(p), -3f), Offset(x(p), size.height + 3f), 2.dp.toPx())
            }
            else -> {
                drawRoundRect(track, cornerRadius = r)
                if (fw > 0f) drawRoundRect(fill, topLeft = Offset(if (rtl) w - fw else 0f, 0f), size = Size(fw, size.height), cornerRadius = r)
            }
        }
        if (phase != null && fw > 0f) {
            val gap = 10.dp.toPx()
            val left = if (rtl) w - fw else 0f
            clipRect(left, 0f, left + fw, size.height) {
                var sx = left - gap + phase.value * gap * (if (rtl) -1 else 1)
                while (sx < left + fw + gap) {
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(sx, size.height), Offset(sx + size.height, 0f), gap * 0.4f)
                    sx += gap
                }
            }
        }
    }
}

/**
 * What the target holds of the source, at rest: a static meter in segments (no rounded fill, no
 * motion), the matched part in the sync's colour, so it never reads as a run. Named by [label].
 */
@Composable
fun CoverageMeter(fraction: Float, color: Color, label: String, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val p = fraction.coerceIn(0f, 1f)
    Canvas(modifier.height(6.dp).semantics { contentDescription = label }) {
        val gap = 2.dp.toPx()
        val n = ((size.width + gap) / (6.dp.toPx() + gap)).toInt().coerceIn(4, 40)
        val seg = (size.width - gap * (n - 1)) / n
        val filled = p * n
        for (i in 0 until n) {
            val x = if (rtl) size.width - (i + 1) * seg - i * gap else i * (seg + gap)
            drawRect(track, Offset(x, 0f), Size(seg, size.height))
            val part = (filled - i).coerceIn(0f, 1f)
            if (part > 0f) drawRect(color, Offset(if (rtl) x + seg * (1 - part) else x, 0f), Size(seg * part, size.height))
        }
    }
}

/** A small square of the style beside its name in a picker: its page, a card, its accent. Decorative. */
@Composable
fun StyleSwatch(spec: ThemeSpec, dark: Boolean, modifier: Modifier = Modifier) {
    val s = spec.scheme(dark)
    val t = spec.tokens(dark)
    val wood = t.wood?.takeIf { spec.woodBars }
    Canvas(modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))) {
        drawRect(t.pageTop ?: s.background)
        if (wood != null) drawRect(wood.b, size = Size(size.width, size.height * 0.28f))
        val pad = 5.dp.toPx()
        val cardH = size.height * 0.24f
        for (i in 0..1) {
            val y = size.height * (0.36f + i * 0.3f)
            drawRoundRect(t.card, Offset(pad, y), Size(size.width - 2 * pad, cardH), CornerRadius(3.dp.toPx()))
            drawCircle(if (i == 0) s.primary else s.tertiary, 2.dp.toPx(), Offset(pad + 5.dp.toPx(), y + cardH / 2))
        }
        drawRoundRect(t.action ?: Brush.linearGradient(listOf(s.primary, s.primary)), Offset(size.width * 0.45f, size.height - 6.dp.toPx()), Size(size.width * 0.45f, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
        // An edge, so a pale page stands off a pale dialog.
        drawRoundRect(s.outline.copy(alpha = 0.6f), cornerRadius = CornerRadius(10.dp.toPx()), style = Stroke(1.dp.toPx()))
    }
}


/**
 * A sync card's surface in the current style: its material, the sync's colour washed over it when
 * cards are filled ("Fill cards with sync colour"), and Walnut's wood ends.
 */
@Composable
fun Modifier.syncSurface(color: String?, plate: Boolean = false): Modifier {
    val look = LocalThemeLook.current
    val accent = jobAccent(color)
    val fill = accent?.takeIf { look.fillCards }?.copy(alpha = look.tokens.fillTint)
    return themeCard(MaterialTheme.shapes.large, fill = fill, woodEnds = look.spec.cardDeco == CardDeco.WOOD, plate = plate)
}

/**
 * A multi sync's targets on the corner of its record or square: up to three logos overlapping,
 * then "+N", so it never reads as a sync to one service.
 */
@Composable
fun TargetStack(targets: List<com.xlollx.songport.providers.MusicProvider?>, logo: Dp, modifier: Modifier = Modifier) {
    val ring = MaterialTheme.colorScheme.surface
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        targets.take(3).forEachIndexed { i, p ->
            androidx.compose.foundation.layout.Box(
                (if (i > 0) Modifier.offset(x = -logo * 0.35f * i) else Modifier).border(1.5.dp, ring, androidx.compose.foundation.shape.CircleShape),
            ) { ServiceLogo(p, logo) }
        }
        if (targets.size > 3) androidx.compose.foundation.layout.Box(
            Modifier.offset(x = -logo * 0.35f * 3).size(logo).background(MaterialTheme.colorScheme.secondaryContainer, androidx.compose.foundation.shape.CircleShape)
                .border(1.5.dp, ring, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            androidx.compose.material3.Text("+${targets.size - 3}", color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (logo.value * 0.42f).sp), maxLines = 1)
        }
    }
}

/**
 * Classic's sync cards and tiles off its grey page: in light a soft, low shadow (as iOS lifts a
 * grouped card), in dark a faint lighter edge instead. Nothing for the other styles.
 */
@Composable
fun Modifier.classicLift(shape: Shape): Modifier {
    if (LocalThemeLook.current.spec.cardDeco != CardDeco.TILE) return this
    return if (LocalAppDark.current) this.border(Dp.Hairline, Color.White.copy(alpha = 0.12f), shape)
    else this.shadow(4.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.14f))
}

/**
 * Classic's icon square: the sync's colour (a badge tone that keeps a white glyph at 3.2:1, the
 * primary for a sync with none) with the target service's logo on its corner.
 */
@Composable
fun IconTile(
    color: String?, target: com.xlollx.songport.providers.MusicProvider?, size: Dp, modifier: Modifier = Modifier, multi: Boolean = false,
    /** The source service: its own logo inside the square (a glyph without one). */
    source: com.xlollx.songport.providers.MusicProvider? = null,
    /** A multi sync's targets: a stack on the lower edge in place of the one [target]. */
    targets: List<com.xlollx.songport.providers.MusicProvider?> = emptyList(),
) {
    val rule = LocalThemeLook.current.tokens.rule
    val base = jobBaseColor(color)
    val bg = base?.let { remember(it, rule) { rule.badgeTone(it) } } ?: MaterialTheme.colorScheme.primary
    androidx.compose.foundation.layout.Box(modifier.size(size + 6.dp)) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(size).clip(androidx.compose.foundation.shape.RoundedCornerShape(size * 0.23f)).background(bg),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            if (source != null) ServiceLogo(source, size * 0.72f)
            else androidx.compose.material3.Icon(if (multi) androidx.compose.material.icons.Icons.Filled.Layers else androidx.compose.material.icons.Icons.Filled.MusicNote, null, Modifier.size(size * 0.6f), tint = Color.White)
        }
        if (targets.size > 1) TargetStack(targets, size * 0.42f, Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(start = size * 0.3f))
        else if (target != null) androidx.compose.foundation.layout.Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd)) { ServiceLogo(target, size * 0.45f) }
    }
}

/** Classic's grouped rows: a hairline above the row, in from the leading edge by [inset] (the text's start). */
@Composable
fun Modifier.groupedHairline(inset: Dp): Modifier {
    val c = LocalThemeLook.current.tokens.hairline
    if (c == Color.Transparent) return this
    return this.drawBehind {
        val x = inset.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        drawRect(c, Offset(if (rtl) 0f else x, 0f), Size(size.width - x, maxOf(1f, 0.5.dp.toPx())))
    }
}

/** A card's own fill: [default] for the flat styles; clear where [themeCard] draws the style's material under it. */
@Composable
fun themedContainer(default: Color): Color = if (LocalThemeLook.current.spec.material != Material.NONE) Color.Transparent else default

/**
 * Classic's grouped list made of separate items: the row's card colour carried over half of the
 * [gap] above and below, so the rows read as one rounded group, with a hairline in from 60dp between
 * them. Drawn behind the row, outside its bounds; nothing is laid out differently.
 */
@Composable
fun Modifier.groupedListRow(first: Boolean, last: Boolean, gap: Dp): Modifier {
    val t = LocalThemeLook.current.tokens
    val card = t.card
    val line = t.hairline
    return this.drawBehind {
        val half = gap.toPx() / 2
        val r = 12.dp.toPx()
        val top = if (first) 0f else -half
        val bottom = if (last) size.height else size.height + half
        drawRoundRect(card, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(if (first || last) r else 0f))
        // Square the inner corners of the end rows.
        if (first && !last) drawRect(card, Offset(0f, size.height - r), Size(size.width, r + half))
        if (last && !first) drawRect(card, Offset(0f, -half), Size(size.width, r + half))
        if (!first) {
            val x = 60.dp.toPx()
            val rtl = layoutDirection == LayoutDirection.Rtl
            drawRect(line, Offset(if (rtl) 0f else x, -half), Size(size.width - x, maxOf(1f, 0.5.dp.toPx())))
        }
    }
}

/**
 * What sits on Walnut's wood (a bar's actions, its back arrow): the wood's light ink for the
 * accent and the icons, so an orange "Edit" or a grey "?" does not sink into the brown. [ink]
 * null: nothing changes.
 */
@Composable
fun OnWoodColors(ink: Color?, content: @Composable () -> Unit) {
    if (ink == null) return content()
    val cs = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = cs.copy(primary = ink, onSurfaceVariant = ink, onSurface = ink)) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides ink, content = content)
    }
}

/**
 * Satin's bolted plate: a recessed groove inside the edge and four countersunk slotted screws, each
 * turned its own way; smaller on a compact card or a tile, in its corners clear of the text and logos.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlate(t: Tokens, shade: Color, dark: Boolean) {
    val compact = size.height < 110.dp.toPx()
    val inset = (if (compact) 4 else 6).dp.toPx()
    val r = CornerRadius((if (compact) 20 else 18).dp.toPx())
    drawRoundRect(shade, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), r, style = Stroke(1f))
    drawRoundRect(t.rim.copy(alpha = t.rim.alpha * 0.8f), Offset(inset + 1f, inset + 1f), Size(size.width - 2 * inset, size.height - 2 * inset), r, style = Stroke(1f))
    val screw = (if (compact) 2.4 else 3.5).dp.toPx()
    val at = (if (compact) 9 else 12).dp.toPx()
    val angles = listOf(35f, -20f, 70f, 5f)
    listOf(Offset(at, at), Offset(size.width - at, at), Offset(at, size.height - at), Offset(size.width - at, size.height - at)).forEachIndexed { i, c ->
        drawCircle(shade, screw + 1.dp.toPx(), c)
        drawCircle(if (dark) Color(0xFF8B9199) else Color(0xFFD3D7DC), screw, c)
        drawCircle(t.rim.copy(alpha = 0.6f), screw * 0.5f, c - Offset(screw * 0.3f, screw * 0.3f))
        val a = Math.toRadians(angles[i].toDouble())
        val d = Offset((cos(a) * screw * 0.8f).toFloat(), (sin(a) * screw * 0.8f).toFloat())
        drawLine(Color.Black.copy(alpha = if (dark) 0.7f else 0.45f), c - d, c + d, 1.2.dp.toPx())
    }
}
