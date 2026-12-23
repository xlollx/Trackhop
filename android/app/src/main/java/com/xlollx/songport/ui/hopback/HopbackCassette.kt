package com.xlollx.songport.ui.hopback

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import com.xlollx.songport.R
import java.util.Locale

/**
 * The last card's other picture: the top songs as a cassette, in one of three [Tape.Style]s, in the place of the record
 * ([HopbackLabel]): a clear cassette with its label printed in the ink, an open case with a card written by hand
 * (Caveat) and a black cassette in front, a portable player with the cassette through its door and the songs under it.
 * Drawn with android.graphics on the label's sheet (360 × 640, or 360 × 360), with the label's head and foot, in the
 * user's [HopbackLabel.Look]: the same drawing on screen, in the pictures and in the video (its reels turned). The
 * site's hopback-story.js draws the same, with the same numbers. A cassette is 1004 units wide (its own drawing's).
 */
internal object HopbackCassette {
    private const val CREAM = 0xFFF6E3E7.toInt()
    private val HUBS = floatArrayOf(289f, 715f)
    private const val R_MIN = 80f
    private const val R_MAX = 199.5f

    // ------------------------------------------------------------------ type

    /** A text paint: Outfit in [weight] (500 and under: medium), or ([hand]) Caveat; [em] of letter spacing. */
    private fun type(ctx: Context, size: Float, weight: Int, color: Int, align: Paint.Align = Paint.Align.LEFT, em: Float = 0f, hand: Boolean = false, alpha: Float = 1f): TextPaint {
        val font = when {
            hand -> R.font.caveat_semibold
            weight >= 700 -> R.font.outfit_bold
            weight >= 600 -> R.font.outfit_semibold
            else -> R.font.outfit_medium
        }
        return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; typeface = HopbackLabel.face(ctx, font); letterSpacing = em; textAlign = align
            this.alpha = (android.graphics.Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
        }
    }

    private fun text(ctx: Context, c: Canvas, t: String, x: Float, y: Float, size: Float, weight: Int, color: Int, align: Paint.Align = Paint.Align.LEFT, em: Float = 0f, hand: Boolean = false, alpha: Float = 1f) =
        c.drawText(t, x, y, type(ctx, size, weight, color, align, em, hand, alpha))

    private fun width(ctx: Context, t: String, size: Float, weight: Int, em: Float = 0f, hand: Boolean = false): Float = type(ctx, size, weight, 0, em = em, hand = hand).measureText(t)

    /** One line at [size] down to [min], then cut to [room]; in Caveat ([hand]) where it writes all of it, else Outfit at [outfit] of the size. */
    private fun fitLine(ctx: Context, c: Canvas, t: String, x: Float, y: Float, room: Float, size: Float, min: Float, weight: Int, color: Int, align: Paint.Align = Paint.Align.LEFT, em: Float = 0f, hand: Boolean = false, alpha: Float = 1f, outfit: Float = 1f) {
        val h = hand && Tape.handwritten(t)
        val k = if (h) 1f else outfit
        val (line, s) = Tape.fitText(t, room, size * k, min * k, 0.25f) { x2, sz -> width(ctx, x2, sz, weight, em, h) }
        text(ctx, c, line, x, y, s, weight, color, align, em, h, alpha)
    }

    /** How a song's line is set: sizes of its number, title and artist, the gap, colours, Caveat or not. */
    private class Line(
        val n: Float, val t: Float, val a: Float, val gap: Float, val cn: Int, val ct: Int, val ca: Int,
        val aa: Float = 1f, val min: Float = 0.82f, val hand: Boolean = false, val outfit: Float = 1f, val dot: String = "", val dash: String = "",
    )

    /** Song [i]'s line from ([x], [y]), no wider than [room] ([Tape.fitSong]); a line Caveat cannot write is in Outfit. */
    private fun songLine(ctx: Context, c: Canvas, i: Int, song: Pair<String, String>, x: Float, y: Float, room: Float, s: Line) {
        val (title, artist) = song
        val hand = s.hand && Tape.handwritten("${i + 1} $title $artist")
        val k0 = if (hand) 1f else s.outfit
        val num = "${i + 1}${s.dot}"
        val f = Tape.fitSong(title, artist, room, k0, k0 * s.min, 0.02f) { t, a, k ->
            width(ctx, num, s.n * k, 700, hand = hand) + s.gap * k + width(ctx, t, s.t * k, 600, hand = hand) +
                (if (a.isNotEmpty()) s.gap * k + width(ctx, s.dash + a, s.a * k, 400, hand = hand) else 0f)
        }
        var at = x
        text(ctx, c, num, at, y, s.n * f.size, 700, s.cn, hand = hand); at += width(ctx, num, s.n * f.size, 700, hand = hand) + s.gap * f.size
        text(ctx, c, f.title, at, y, s.t * f.size, 600, s.ct, hand = hand); at += width(ctx, f.title, s.t * f.size, 600, hand = hand) + s.gap * f.size
        if (f.artist.isNotEmpty()) text(ctx, c, s.dash + f.artist, at, y, s.a * f.size, 400, s.ca, hand = hand, alpha = s.aa)
    }

    // ------------------------------------------------------------------ shapes

    private fun fill(color: Int, alpha: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.alpha = (android.graphics.Color.alpha(color) * alpha).toInt() }
    private fun stroke(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = w }
    private fun rr(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, p: Paint) = c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, p)
    private fun rrPath(x: Float, y: Float, w: Float, h: Float, top: Float, bottom: Float) = Path().apply {
        addRoundRect(RectF(x, y, x + w, y + h), floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom), Path.Direction.CW)
    }

    /** A soft shadow under a rounded box, as rings of ink (the site draws the same: no blur needed). */
    private fun shadowBox(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, blur: Float, dy: Float, color: Int, alpha: Float) {
        val p = fill(color, alpha / 6f)
        for (i in 6 downTo 1) {
            val g = blur * i / 6f
            rr(c, x - g / 2, y + dy - g / 2, w + g, h + g, r + g / 2, p)
        }
    }

    /** The tape's packs for [p] (0: all on the left reel, 1: all on the right), the tape's area kept. */
    private fun packs(p: Float): Pair<Float, Float> {
        val total = R_MAX * R_MAX + R_MIN * R_MIN
        val r = kotlin.math.sqrt(R_MIN * R_MIN + p * (R_MAX * R_MAX - R_MIN * R_MIN))
        return kotlin.math.sqrt(total - r * r) to r
    }

    /** A reel's hub turned by [ang]: a cream ring and six spokes, nothing else that shows the turn ([Tape.reels]). */
    private fun hub(c: Canvas, cx: Float, cy: Float, ang: Float) {
        c.drawCircle(cx, cy, 70f, fill(0xFFECE7DD.toInt()))
        c.drawCircle(cx, cy, 70f, stroke(0x40000000, 2f))
        c.drawCircle(cx, cy, 47f, fill(0xFF19191C.toInt()))
        val spoke = fill(0xFFECE7DD.toInt())
        for (k in 0 until Tape.SPOKES) {
            c.save(); c.rotate(ang + k * 60f, cx, cy)
            rr(c, cx - 7f, cy - 47f, 14f, 19f, 2f, spoke)
            c.restore()
        }
    }

    private fun pack(c: Canvas, cx: Float, cy: Float, r: Float) {
        c.drawCircle(cx, cy, r, fill(0xFF5A3E30.toInt()))
        val ring = stroke(0x12FFE2BE, 2f)
        var q = 78f
        while (q < r - 4f) { c.drawCircle(cx, cy, q, ring); q += 14f }
        c.drawCircle(cx, cy, r, stroke(0x38FFE2BE, 3f))
    }

    /** The cassette's options: its height, shell ('smoke': clear; else black), on a light ground, label colour, what is printed on it. */
    private class Shell(val h: Float, val clear: Boolean, val light: Boolean, val fill: Int, val p: Float, val inner: (Canvas, Float) -> Unit)

    private fun holes(hubY: Float) = Path().apply {
        addCircle(HUBS[0], hubY, 78f, Path.Direction.CW)
        addRoundRect(RectF(380f, hubY - 52f, 624f, hubY + 52f), 10f, 10f, Path.Direction.CW)
        addCircle(HUBS[1], hubY, 78f, Path.Direction.CW)
    }

    private fun sheen(h: Float) = LinearGradient(0f, 0f, 1004f, h, intArrayOf(0x29FFFFFF, 0x05FFFFFF, 0x14FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)

    /** A cassette [w] wide at ([x], [y]): its shell, inside it the packs, tape and hubs turned by [reels], its label with the holes cut out. */
    private fun cassette(c: Canvas, x: Float, y: Float, w: Float, o: Shell, reels: Pair<Float, Float>) {
        val h = o.h
        val hubY = h - 243f
        val lb = hubY + 100f
        val (rL, rR) = packs(o.p)
        val shellFill = if (o.clear) (if (o.light) 0x1217161A else 0x12FFFFFF) else 0xFF1C1B1F.toInt()
        val shellStroke = if (o.clear) (if (o.light) 0x5217161A else 0x52FFFFFF) else 0xFF000000.toInt()
        c.save(); c.translate(x, y); c.scale(w / 1004f, w / 1004f)
        rr(c, 0f, 0f, 1004f, h, 36f, fill(shellFill))
        rr(c, 0f, 0f, 1004f, h, 36f, stroke(shellStroke, 4f))
        if (!o.clear) rr(c, 14f, 14f, 976f, h - 28f, 26f, stroke(0x0FFFFFFF, 3f))
        // Inside: through the clear shell, or through the label's holes.
        c.save()
        if (o.clear) c.clipPath(rrPath(6f, 6f, 992f, h - 12f, 30f, 30f)) else { c.clipPath(holes(hubY)); c.drawRect(0f, 0f, 1004f, h, fill(0xFF0E0E10.toInt())) }
        pack(c, HUBS[0], hubY, rL); pack(c, HUBS[1], hubY, rR)
        c.drawPath(Path().apply {
            moveTo(HUBS[0] - rL * 0.8f, hubY + rL * 0.6f); lineTo(118f, h - 66f); lineTo(886f, h - 66f); lineTo(HUBS[1] + rR * 0.8f, hubY + rR * 0.6f)
        }, stroke(0xFF3B2A22.toInt(), 5f))
        for (gx in floatArrayOf(118f, 886f)) c.drawCircle(gx, h - 66f, 16f, fill(0xFFD8D2C6.toInt()))
        hub(c, HUBS[0], hubY, reels.first); hub(c, HUBS[1], hubY, reels.second)
        c.restore()
        if (o.clear) rr(c, 0f, 0f, 1004f, h, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheen(h) })
        // The label, the holes cut out, and what is printed on it.
        val label = rrPath(50f, 26f, 904f, lb - 26f, 26f, 20f).apply { addPath(holes(hubY)); fillType = Path.FillType.EVEN_ODD }
        c.drawPath(label, fill(o.fill))
        c.save(); o.inner(c, hubY); c.restore()
        c.drawPath(holes(hubY), stroke(0x59000000, 4f))
        rr(c, 380f, hubY - 52f, 244f, 104f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheen(h); alpha = 178 })
        // The bottom: the head's opening, its holes, the screws.
        val top = h - 150f
        val mouth = Path().apply { moveTo(206f, h - 2f); lineTo(258f, top); lineTo(746f, top); lineTo(798f, h - 2f) }
        c.drawPath(mouth, fill(if (o.clear) (if (o.light) 0x0F17161A else 0x14FFFFFF) else 0xFF232227.toInt()))
        c.drawPath(mouth, stroke(shellStroke, 3f))
        val dark = fill(if (o.clear) 0x59000000 else 0xFF0C0C0E.toInt())
        for ((hx, hw) in listOf(300f to 46f, 420f to 56f, 528f to 56f, 658f to 46f)) rr(c, hx, h - 30f, hw, 26f, 4f, dark)
        for (hx in floatArrayOf(348f, 656f)) c.drawCircle(hx, h - 88f, 15f, dark)
        for ((sx, sy) in listOf(36f to h - 36f, 968f to h - 36f, 502f to h - 120f)) {
            c.drawCircle(sx, sy, 13f, fill(0xFF3A3940.toInt())); c.drawCircle(sx, sy, 13f, stroke(0x66000000, 2f))
            val cross = stroke(0x8C000000.toInt(), 2.5f)
            c.drawLine(sx - 7f, sy, sx + 7f, sy, cross); c.drawLine(sx, sy - 7f, sx, sy + 7f, cross)
        }
        c.restore()
    }

    // ------------------------------------------------------------------ the three labels

    private fun hop(k: HopbackLabel.Content) = if (k.span == k.year.toString()) "hopback ${k.year}" else "hopback · ${k.span}"
    private fun side(k: HopbackLabel.Content) = k.side

    /** A: the clear cassette's label, printed in cream: the brand, side A, HOPBACK and the year, the songs. */
    private fun printed(ctx: Context, k: HopbackLabel.Content): (Canvas, Float) -> Unit = { c, hubY ->
        text(ctx, c, "TRACKHOP TAPES", 92f, 78f, 25f, 600, CREAM, em = 0.24f)
        fitLine(ctx, c, "C60 · ${k.tapeType}", 912f, 78f, 330f, 25f, 18f, 600, CREAM, Paint.Align.RIGHT, 0.16f)
        c.drawRect(92f, 94f, 912f, 97f, fill(CREAM, 0.55f))
        rr(c, 92f, 114f, 82f, 82f, 14f, stroke(CREAM, 4f))
        fitLine(ctx, c, side(k), 133f, 136f, 70f, 16f, 9f, 600, CREAM, Paint.Align.CENTER, 0.12f)
        text(ctx, c, "A", 133f, 184f, 46f, 700, CREAM, Paint.Align.CENTER)
        text(ctx, c, k.name, 198f, 140f, 24f, 600, CREAM, em = 0.29f)
        text(ctx, c, k.span, 196f, 192f, 56f, 700, CREAM)
        val top = 252f
        val step = 45f
        k.songs.forEachIndexed { i, s ->
            songLine(ctx, c, i, s, 92f, top + i * step, 820f, Line(34f, 34f, 34f, 14f, CREAM, CREAM, CREAM, aa = 0.72f))
            if (i < k.songs.size - 1) c.drawRect(92f, top + i * step + 13f, 912f, top + i * step + 14.5f, fill(CREAM, 0.18f))
        }
        val print = "© ${k.year} · "
        val site = if (width(ctx, print + HOPBACK_SITE.uppercase(Locale.ROOT), 18f, 600, 0.22f) <= 560f) HOPBACK_SITE else HOPBACK_SITE_SHORT
        text(ctx, c, print + site.uppercase(Locale.ROOT), 502f, hubY + 86f, 18f, 600, CREAM, Paint.Align.CENTER, 0.22f, alpha = 0.8f)
    }

    /** B: the black cassette's paper label, written by hand under an ink band. */
    private fun handLabel(ctx: Context, k: HopbackLabel.Content, ink: Int): (Canvas, Float) -> Unit = { c, hubY ->
        c.drawPath(rrPath(50f, 26f, 904f, 70f, 26f, 0f), fill(ink))
        text(ctx, c, "TRACKHOP TAPES", 92f, 74f, 26f, 600, CREAM, em = 0.23f)
        text(ctx, c, "C60", 912f, 74f, 26f, 600, CREAM, Paint.Align.RIGHT, 0.15f)
        val rule = fill(ink, 0.22f)
        var y = 176f
        while (y < hubY - 70f) { c.drawRect(92f, y, 912f, y + 2f, rule); y += 62f }
        fitLine(ctx, c, hop(k), 100f, 166f, 690f, 82f, 48f, 600, 0xFF1F2A4A.toInt(), hand = true, outfit = 0.72f)
        fitLine(ctx, c, k.songsTitle, 100f, 230f, 800f, 50f, 34f, 500, 0xFF1F2A4A.toInt(), hand = true, alpha = 0.8f, outfit = 0.66f)
        text(ctx, c, "A", 842f, 170f, 88f, 700, ink, Paint.Align.CENTER, hand = true)
        c.drawPath(Path().apply {
            moveTo(806f, 120f); cubicTo(790f, 150f, 800f, 196f, 846f, 198f); cubicTo(892f, 200f, 900f, 150f, 876f, 126f); cubicTo(860f, 110f, 826f, 108f, 812f, 122f)
        }, stroke(ink, 5f).apply { strokeCap = Paint.Cap.ROUND })
    }

    /** C: the cassette in the player: a short label (the songs are under the player). */
    private fun playerLabel(ctx: Context, k: HopbackLabel.Content, ink: Int): (Canvas, Float) -> Unit = { c, _ ->
        c.drawPath(rrPath(50f, 26f, 904f, 78f, 26f, 0f), fill(ink))
        text(ctx, c, "TRACKHOP TAPES", 92f, 78f, 27f, 600, CREAM, em = 0.22f)
        text(ctx, c, "C60", 912f, 78f, 27f, 600, CREAM, Paint.Align.RIGHT, 0.15f)
        fitLine(ctx, c, hop(k), 92f, 192f, 590f, 64f, 40f, 700, 0xFF17161A.toInt())
        text(ctx, c, "A", 912f, 192f, 64f, 700, ink, Paint.Align.RIGHT)
        fitLine(ctx, c, side(k), 852f, 192f, 150f, 22f, 14f, 600, ink, Paint.Align.RIGHT, 0.18f)
        fitLine(ctx, c, k.songsTitle, 92f, 250f, 820f, 30f, 22f, 500, 0xFF55524C.toInt())
    }

    /** B's J-card, 300 × 180: "Side A" and the songs written by hand on its lines, its spine in the ink. */
    private fun jcard(ctx: Context, c: Canvas, k: HopbackLabel.Content, ink: Int) {
        val w = 300f
        val h = 180f
        rr(c, 0f, 0f, w, h, 3f, fill(0xFFFBF8F1.toInt()))
        c.drawRect(0f, h - 22f, w, h, fill(ink))
        text(ctx, c, "${k.name} · ${k.span}", 14f, h - 7f, 9.5f, 600, CREAM, em = 0.21f)
        c.drawRect(0f, h - 24f, w, h - 23f, fill(0x2E000000))
        fitLine(ctx, c, k.sideA, 16f, 32f, 150f, 27f, 18f, 700, ink, hand = true, outfit = 0.72f)
        text(ctx, c, "TRACKHOP TAPES", w - 16f, 31f, 9f, 600, ink, Paint.Align.RIGHT, 0.27f)
        c.drawRect(16f, 40f, w - 16f, 41.4f, fill(ink, 0.7f))
        val rule = fill(ink, 0.22f)
        k.songs.forEachIndexed { i, s ->
            val y = 62f + i * 23f
            c.drawRect(16f, y + 5f, w - 16f, y + 5.8f, rule)
            songLine(ctx, c, i, s, 16f, y, w - 32f, Line(20f, 20f, 20f, 5f, ink, 0xFF1C2440.toInt(), 0xFF5A6078.toInt(), min = 0.75f, hand = true, outfit = 0.68f, dot = ".", dash = "– "))
        }
    }

    /** C's player, 300 × 200 (its keys above, from -20): the body in the ink, the cassette through its door. */
    private fun player(ctx: Context, c: Canvas, k: HopbackLabel.Content, ink: Int, reels: Pair<Float, Float>, dark: Boolean) {
        fun key(x: Float, icon: Path) {
            c.save(); c.translate(x, 0f)
            rr(c, 0f, -18f, 38f, 24f, 4f, fill(0xFFE2DDD3.toInt())); rr(c, 0f, -18f, 38f, 24f, 4f, stroke(0x40000000, 1f))
            c.translate(11.5f, -14f)
            c.drawPath(icon, stroke(0xFF55524C.toInt(), 1.5f).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND })
            c.restore()
        }
        fun tri(vararg p: Float) = Path().apply { moveTo(p[0], p[1]); lineTo(p[2], p[3]); lineTo(p[4], p[5]); close() }
        key(40f, tri(8f, 1f, 2f, 5f, 8f, 9f).apply { addPath(tri(15f, 1f, 9f, 5f, 15f, 9f)) })
        key(84f, tri(4f, 0.5f, 13f, 5f, 4f, 9.5f))
        key(128f, tri(1f, 1f, 7f, 5f, 1f, 9f).apply { addPath(tri(8f, 1f, 14f, 5f, 8f, 9f)) })
        key(172f, Path().apply { addRoundRect(RectF(3f, 1f, 12f, 10f), 1f, 1f, Path.Direction.CW) })
        rr(c, 0f, 0f, 300f, 200f, 16f, fill(ink))
        rr(c, 0.5f, 0.5f, 299f, 199f, 15.5f, stroke(0x38FFFFFF, 1f))
        rr(c, 2f, 2f, 296f, 40f, 14f, fill(0x12FFFFFF))
        // The volume wheel on its right side.
        rr(c, 299f, 58f, 8f, 64f, 3f, fill(0xFF2A2A2E.toInt()))
        var y = 62f
        val ridge = fill(0xFF55545A.toInt())
        while (y < 120f) { c.drawRect(300f, y, 307f, y + 1.6f, ridge); y += 5f }
        text(ctx, c, "VOL", 304f, 136f, 6.5f, 600, if (dark) CREAM else 0xFF55524C.toInt(), Paint.Align.CENTER, alpha = 0.7f)
        // The door, the cassette behind its glass.
        rr(c, 14f, 30f, 272f, 148f, 10f, fill(0x47000000)); rr(c, 14f, 30f, 272f, 148f, 10f, stroke(0x59000000, 1f))
        rr(c, 22f, 38f, 256f, 132f, 7f, fill(0xFF0C0C0E.toInt()))
        c.save()
        c.clipPath(rrPath(22f, 38f, 256f, 132f, 7f, 7f))
        cassette(c, 10f, 26f, 280f, Shell(638f, clear = false, light = false, fill = 0xFFF1EADB.toInt(), p = 0.45f, inner = playerLabel(ctx, k, ink)), reels)
        c.drawRect(22f, 38f, 278f, 170f, Paint().apply {
            shader = LinearGradient(22f, 38f, 278f, 170f, intArrayOf(0x2EFFFFFF, 0x08FFFFFF, 0x00FFFFFF, 0x0FFFFFFF), floatArrayOf(0f, 0.35f, 0.36f, 1f), Shader.TileMode.CLAMP)
        })
        c.restore()
        rr(c, 22f, 38f, 256f, 132f, 7f, stroke(0x2EFFFFFF, 1f))
        text(ctx, c, "TRACKHOP", 18f, 22f, 8f, 600, CREAM, em = 0.3f)
        text(ctx, c, "STEREO", 282f, 22f, 7f, 600, CREAM, Paint.Align.RIGHT, 0.23f, alpha = 0.8f)
        fitLine(ctx, c, "${side(k)} A", 18f, 192f, 110f, 7f, 5f, 600, CREAM, em = 0.26f, alpha = 0.8f)
        c.drawCircle(276f, 189f, 6f, fill(0x40FFB25E))
        c.drawCircle(276f, 189f, 3f, fill(0xFFFFB25E.toInt()))
        text(ctx, c, "PLAY", 266f, 192f, 7f, 600, CREAM, Paint.Align.RIGHT, 0.23f, alpha = 0.8f)
    }

    /** C's list under the player: the number, the title, the artist lighter, a line between. */
    private fun playerList(ctx: Context, c: Canvas, k: HopbackLabel.Content, x: Float, top: Float, w: Float, row: Float, s: Float, dark: Boolean, ink: Int) {
        val text = if (dark) 0xFFF5F2EC.toInt() else 0xFF17161A.toInt()
        val muted = if (dark) 0x9EF5F2EC.toInt() else 0xFF6A665F.toInt()
        val rule = fill(if (dark) 0x1AF5F2EC else 0x1A17161A)
        k.songs.forEachIndexed { i, song ->
            val y = top + i * row
            songLine(ctx, c, i, song, x, y + row * 0.72f, w, Line(13f * s, 13.5f * s, 12f * s, 9f * s, if (dark) Vinyl.gold.toArgb() else ink, text, muted, min = 0.86f))
            if (i < k.songs.size - 1) c.drawRect(x, y + row - 0.5f, x + w, y + row + 0.5f, rule)
        }
    }

    // ------------------------------------------------------------------ the two cuts

    /** The cassette's art for [style] on the sheet, between the head and the foot ([square]: the 1:1 cut). */
    private fun art(ctx: Context, c: Canvas, k: HopbackLabel.Content, style: Tape.Style, look: HopbackLabel.Look, reels: Pair<Float, Float>, square: Boolean) {
        val dark = look.dark
        val ink = look.color
        val shadow = if (dark) 0xFF000000.toInt() else 0xFF3C2814.toInt()
        val sa = if (dark) 0.5f else 0.2f
        when (style) {
            Tape.Style.CASSETTE -> {
                val w = if (square) 280f else 340f
                val x = (360f - w) / 2
                val y = if (square) 64f else 150f
                shadowBox(c, x, y, w, w * 770f / 1004f, 12f, 22f, 12f, shadow, sa)
                cassette(c, x, y, w, Shell(770f, clear = true, light = !dark, fill = ink, p = 0.5f, inner = printed(ctx, k)), reels)
            }
            Tape.Style.CASE -> {
                // The open case: a clear box, the J-card in it, the cassette laid in front.
                val s = if (square) 0.95f else 1f
                c.save(); c.translate(if (square) 12f else 20f, if (square) 48f else 120f); c.scale(s, s)
                shadowBox(c, 0f, 0f, 320f, 186f, 8f, 20f, 10f, shadow, sa * 0.8f)
                val g = if (dark) intArrayOf(0x38FFFFFF, 0x0FFFFFFF, 0x1FFFFFFF) else intArrayOf(0xC7FFFFFF.toInt(), 0x47FFFFFF, 0x7AFFFFFF)
                rr(c, 0f, 0f, 320f, 186f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 320f, 186f, g, floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP) })
                rr(c, 0f, 0f, 320f, 186f, 8f, stroke(if (dark) 0x2EFFFFFF else 0x1F000000, 1f))
                c.save(); c.translate(160f, 93f); c.rotate(-1.2f); c.translate(-150f, -89f)
                shadowBox(c, 0f, 0f, 300f, 180f, 3f, 6f, 2f, 0xFF000000.toInt(), 0.14f)
                jcard(ctx, c, k, ink)
                c.restore(); c.restore()
                val cw = if (square) 130f else 200f
                val ch = cw * 638f / 1004f
                val cx = if (square) 290f - cw / 2 + 4f else 184f
                val cy = if (square) 200f + ch / 2 else 300f + ch / 2
                c.save(); c.translate(cx, cy); c.rotate(-4f); c.translate(-cw / 2, -ch / 2)
                shadowBox(c, 0f, 0f, cw, ch, 8f, 16f, 10f, if (dark) 0xFF000000.toInt() else 0xFF1E1400.toInt(), if (dark) 0.5f else 0.3f)
                cassette(c, 0f, 0f, cw, Shell(638f, clear = false, light = !dark, fill = 0xFFF4EEDF.toInt(), p = 0.3f, inner = handLabel(ctx, k, ink)), reels)
                c.restore()
            }
            Tape.Style.PLAYER -> {
                val pw = if (square) 196f else 264f
                val s = pw / 300f
                val px = (360f - pw) / 2 - 4f * s
                val py = if (square) 62f else 146f
                c.save(); c.translate(px, py); c.scale(s, s)
                shadowBox(c, 0f, 0f, 300f, 200f, 16f, 20f, 14f, shadow, if (dark) 0.6f else 0.22f)
                player(ctx, c, k, ink, reels, dark)
                c.restore()
                val top = py + 200f * s + if (square) 8f else 12f
                playerList(ctx, c, k, if (square) 26f else 30f, top, if (square) 308f else 300f, if (square) 17.5f else 20f, if (square) 0.92f else 1f, dark, ink)
            }
        }
    }

    /** The 9:16 cut on the label's sheet ([HopbackLabel.STORY_W] × [HopbackLabel.STORY_H]), its reels turned by [reels]. */
    fun drawStory(ctx: Context, c: Canvas, k: HopbackLabel.Content, style: Tape.Style, look: HopbackLabel.Look, reels: Pair<Float, Float> = 0f to 0f) {
        HopbackLabel.storyHead(ctx, c, k, look)
        art(ctx, c, k, style, look, reels, square = false)
        HopbackLabel.storyFoot(ctx, c, k, look)
    }

    /** The 1:1 cut on a sheet of [HopbackLabel.SQUARE]. */
    fun drawSquare(ctx: Context, c: Canvas, k: HopbackLabel.Content, style: Tape.Style, look: HopbackLabel.Look) {
        HopbackLabel.squareHead(ctx, c, k, look)
        art(ctx, c, k, style, look, 0f to 0f, square = true)
        HopbackLabel.squareFoot(ctx, c, k, look)
    }
}
