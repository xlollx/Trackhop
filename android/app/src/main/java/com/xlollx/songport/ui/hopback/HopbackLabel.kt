package com.xlollx.songport.ui.hopback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.xlollx.songport.R
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.Wrapped
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min

/**
 * "The label": the Hopback printed as a record label, the picture that is shared. The 9:16 cut is light
 * (cream paper, white vinyl, the crimson label with the top five as its tracklist), the 1:1 cut dark
 * (black vinyl, the tracklist beside it). Drawn with android.graphics on a sheet of [STORY_W] × [STORY_H]
 * (or [SQUARE] × [SQUARE]) units, so the same drawing makes the story card on screen (its record turning)
 * and the PNG ([story], [square]: 1080 px wide, still). The 9:16 cut keeps its content between 90 and 515
 * units, clear of a story app's own bars (the top 13 % and the bottom 18 %).
 */
internal object HopbackLabel {
    const val STORY_W = 360f
    const val STORY_H = 640f
    const val SQUARE = 360f
    private const val PX = 3f

    /** What the label prints, in the phone's language. */
    class Content(
        val year: Int,
        val heading: String,
        val artists: List<String>,
        val stats: String,
        val detail: String,
        val speed: String,
        val side: String,
        val rpm: String,
        val name: String,
        val site: String,
    ) {
        fun describe(ctx: Context): String = listOf(heading, artists.joinToString(", "), stats, detail).filter { it.isNotBlank() }.joinToString(". ")
    }

    fun content(ctx: Context, w: Wrapped.Saved, locale: Locale = ctx.resources.configuration.locales[0]): Content {
        val res = ctx.resources
        val nf = NumberFormat.getIntegerInstance(locale)
        val stats = buildList {
            if (w.plays > 0) add(res.getQuantityString(R.plurals.hopback_card_n_plays, w.plays, nf.format(w.plays)))
            if (w.trackCount > 0) add(res.getQuantityString(R.plurals.hopback_card_n_songs, w.trackCount, nf.format(w.trackCount)))
            if (w.artistCount > 0) add(res.getQuantityString(R.plurals.hopback_card_n_artists, w.artistCount, nf.format(w.artistCount)))
        }.joinToString(" · ")
        val detail = listOfNotNull(
            w.age?.let { ctx.getString(R.string.hopback_card_speed_age, it) },
            w.decades.firstOrNull()?.let { ctx.getString(R.string.hopback_card_label_decade, ctx.getString(R.string.discover_wrapped_decade_label, it.decade)) },
        ).joinToString(" · ")
        return Content(
            year = w.year,
            heading = ctx.getString(R.string.hopback_subtitle) + " · " + w.year,
            artists = w.topArtists.take(Wrapped.TOP_ARTISTS).map { it.name },
            stats = stats, detail = detail,
            speed = w.age?.let { HopbackDeck.speed(it).label }.orEmpty(),
            side = ctx.getString(R.string.hopback_card_label_side).uppercase(locale),
            rpm = ctx.getString(R.string.hopback_card_speed_rpm).uppercase(locale),
            name = ctx.getString(R.string.hopback_name).uppercase(locale),
            site = "trackhop.org",
        )
    }

    // ------------------------------------------------------------------ type

    private val faces = HashMap<Int, Typeface>()

    private fun face(ctx: Context, font: Int): Typeface = synchronized(faces) {
        faces.getOrPut(font) { runCatching { ResourcesCompat.getFont(ctx, font) }.getOrNull() ?: Typeface.DEFAULT_BOLD }
    }

    private fun paint(ctx: Context, color: Int, size: Float, font: Int = R.font.outfit_semibold, spacing: Float = 0f, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; typeface = face(ctx, font); letterSpacing = spacing; textAlign = align }

    private fun bodyPaint(color: Int, size: Float, align: Paint.Align = Paint.Align.CENTER) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; typeface = Typeface.DEFAULT; textAlign = align }

    private fun cut(text: String, p: TextPaint, width: Float): String = TextUtils.ellipsize(text, p, width, TextUtils.TruncateAt.END).toString()

    private val crimson = Vinyl.crimson.toArgb()
    private val cream = Vinyl.cream.toArgb()

    // ------------------------------------------------------------------ pieces

    /** The "hopback" wordmark, [h] tall, its left edge at [x], its top at [top]. */
    private fun wordmark(c: Canvas, x: Float, top: Float, h: Float, color: Int, onDark: Boolean) {
        val paths = if (onDark) HopPaths.onDark else HopPaths.onLight
        val k = h / HopbackLetters.HEIGHT
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        c.save()
        c.translate(x, top); c.scale(k, k); c.translate(-HopbackLetters.LEFT, -HopbackLetters.TOP)
        for (path in listOf(paths.h, paths.o, paths.p, paths.back)) c.drawPath(path.asAndroidPath(), p)
        c.restore()
    }

    /** The app's icon, [side] wide, rounded, at ([x], [y]). */
    private var icon: android.graphics.drawable.Drawable? = null

    /** The app's icon, read once (the label on screen is drawn every frame while its record turns). */
    private fun icon(ctx: Context): android.graphics.drawable.Drawable? = synchronized(faces) {
        icon ?: runCatching { ctx.applicationContext.packageManager.getApplicationIcon(ctx.applicationInfo) }.getOrNull()?.also { icon = it }
    }

    private fun appIcon(ctx: Context, c: Canvas, x: Float, y: Float, side: Float) {
        val d = icon(ctx) ?: return
        c.save()
        val r = RectF(x, y, x + side, y + side)
        c.clipPath(Path().apply { addRoundRect(r, side * 0.27f, side * 0.27f, Path.Direction.CW) })
        // An adaptive icon's layers reach past its mask: drawn a little larger, as the launcher shows it.
        val m = side * 0.18f
        d.setBounds((x - m).toInt(), (y - m).toInt(), (x + side + m).toInt(), (y + side + m).toInt())
        d.draw(c)
        c.restore()
    }

    /** Text along the label's rim, centred at its top ([top]) or its bottom. */
    private fun rim(c: Canvas, text: String, cx: Float, cy: Float, r: Float, p: TextPaint, top: Boolean) {
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        val path = Path().apply { if (top) addArc(oval, 180f, 180f) else addArc(oval, 180f, -180f) }
        val w = p.measureText(text)
        val hOffset = ((PI * r).toFloat() - w) / 2
        p.textAlign = Paint.Align.LEFT
        c.drawTextOnPath(text, path, hOffset, 0f, p)
    }

    /** A record [r] around ([cx], [cy]): white vinyl or black, grooves, the light's sheen. */
    private fun disc(c: Canvas, cx: Float, cy: Float, r: Float, white: Boolean) {
        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (white) 0xFFF3F3F1.toInt() else 0xFF0B0B0D.toInt() }
        // The shadow under it.
        c.drawCircle(cx, cy + r * 0.05f, r * 1.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy + r * 0.05f, r * 1.12f, intArrayOf(if (white) 0x2E3C2814 else 0x80000000.toInt(), 0x003C2814), floatArrayOf(0.85f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(cx, cy, r, base)
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = if (white) 0xFFE3E2DD.toInt() else 0xFF17171A.toInt() }
        val step = r / 60f
        groove.strokeWidth = step * 0.52f
        var g = r - step
        while (g > r * 0.34f) { c.drawCircle(cx, cy, g, groove); g -= step }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f; color = if (white) 0x14141416 else 0x12FFFFFF }
        c.drawCircle(cx, cy, r, edge); c.drawCircle(cx, cy, r * 0.965f, edge)
        val a = if (white) 0xD9 else 0x21
        val sheen = SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x00FFFFFF, (a shl 24) or 0xFFFFFF, 0x00FFFFFF, 0x00FFFFFF, ((a * 0.7f).toInt() shl 24) or 0xFFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.07f, 0.147f, 0.24f, 0.57f, 0.647f, 0.74f, 1f))
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sheen })
    }

    /** The crimson label, [lr] around the centre, turned by [rotation]: the press's name on the rim, the year, side and speed, the tracklist. */
    private fun label(ctx: Context, c: Canvas, k: Content, cx: Float, cy: Float, lr: Float, rotation: Float, tracklist: Boolean) {
        c.save()
        c.rotate(rotation, cx, cy)
        c.drawCircle(cx, cy, lr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = crimson })
        c.drawCircle(cx, cy, lr * 0.93f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = lr * 0.008f; color = (cream and 0x00FFFFFF) or 0x80000000.toInt() })
        rim(c, "TRACKHOP RECORDS", cx, cy, lr * 0.80f, paint(ctx, cream, lr * 0.11f, spacing = 0.2f), top = true)
        val center = Paint.Align.CENTER
        if (tracklist) {
            c.drawText(k.name, cx, cy - lr * 0.48f, paint(ctx, cream, lr * 0.075f, spacing = 0.24f, align = center))
            c.drawText(k.year.toString(), cx, cy - lr * 0.22f, paint(ctx, cream, lr * 0.20f, R.font.outfit_bold, align = center))
            c.drawText(k.side, cx - lr * 0.64f, cy - lr * 0.04f, paint(ctx, cream, lr * 0.066f, spacing = 0.18f, align = center))
            c.drawText("A", cx - lr * 0.64f, cy + lr * 0.14f, paint(ctx, cream, lr * 0.13f, R.font.outfit_bold, align = center))
            if (k.speed.isNotEmpty()) {
                c.drawText(k.speed, cx + lr * 0.64f, cy - lr * 0.04f, paint(ctx, cream, lr * 0.075f, align = center))
                c.drawText(k.rpm, cx + lr * 0.64f, cy + lr * 0.11f, paint(ctx, cream, lr * 0.066f, spacing = 0.18f, align = center))
            }
            val num = paint(ctx, cream, lr * 0.095f, align = Paint.Align.RIGHT)
            val name = paint(ctx, cream, lr * 0.095f, R.font.outfit_medium)
            val lines = k.artists.take(5)
            val widest = lines.maxOfOrNull { name.measureText(cut(it, name, lr * 1.0f)) } ?: 0f
            val left = cx - (widest + lr * 0.12f) / 2
            lines.forEachIndexed { i, a ->
                val y = cy + lr * 0.30f + i * lr * 0.118f
                c.drawText("${i + 1}", left + lr * 0.06f, y, num)
                c.drawText(cut(a, name, lr * 1.0f), left + lr * 0.12f, y, name)
            }
            rim(c, "℗ ${k.year} · TRACKHOP.ORG", cx, cy, lr * 0.88f, paint(ctx, cream, lr * 0.07f, spacing = 0.16f), top = false)
        } else {
            c.drawText(k.year.toString(), cx, cy + lr * 0.42f, paint(ctx, cream, lr * 0.26f, R.font.outfit_bold, align = center))
            c.drawText(listOf("${k.side} A", k.speed).filter { it.isNotBlank() }.joinToString(" · "), cx, cy + lr * 0.64f, paint(ctx, cream, lr * 0.10f, spacing = 0.14f, align = center))
        }
        c.restore()
        // The spindle hole.
        c.drawCircle(cx, cy, lr * 0.035f + 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0A0B.toInt() })
        c.drawCircle(cx, cy, lr * 0.035f + 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = cream })
    }

    // ------------------------------------------------------------------ the two cuts

    /** The 9:16 label on a sheet of [STORY_W] × [STORY_H] units; [rotation]: the record's turn (0 on the picture). */
    fun drawStory(ctx: Context, c: Canvas, k: Content, rotation: Float = 0f) {
        val ink = Vinyl.paperInk.toArgb()
        val muted = Vinyl.paperMuted.toArgb()
        c.drawRect(0f, 0f, STORY_W, STORY_H, Paint().apply { color = Vinyl.paper.toArgb() })
        c.drawRect(0f, 0f, STORY_W, STORY_H, Paint().apply {
            shader = RadialGradient(STORY_W / 2, 0f, STORY_W * 1.1f, intArrayOf(0xFFFBF8F2.toInt(), 0x00FBF8F2), floatArrayOf(0f, 0.7f), Shader.TileMode.CLAMP)
        })
        wordmark(c, 24f, 103f - 13f, 26f, ink, onDark = false)
        c.drawText(k.heading, STORY_W - 24f, 108f, paint(ctx, muted, 15f, align = Paint.Align.RIGHT))
        val cx = 32f + 148f
        val cy = 134f + 148f
        disc(c, cx, cy, 148f, white = true)
        label(ctx, c, k, cx, cy, 148f * 0.72f, rotation, tracklist = true)
        var y = 460f
        if (k.stats.isNotEmpty()) { c.drawText(cut(k.stats, paint(ctx, ink, 15.5f), STORY_W - 40f), STORY_W / 2, y, paint(ctx, ink, 15.5f, align = Paint.Align.CENTER)); y += 22f }
        if (k.detail.isNotEmpty()) { c.drawText(cut(k.detail, bodyPaint(muted, 13.5f), STORY_W - 40f), STORY_W / 2, y, bodyPaint(muted, 13.5f)); y += 14f }
        val site = paint(ctx, ink, 13f)
        val rowW = 22f + 8f + site.measureText(k.site)
        val x = (STORY_W - rowW) / 2
        appIcon(ctx, c, x, y + 4f, 22f)
        c.drawText(k.site, x + 30f, y + 20f, site)
    }

    /** The 1:1 label on a sheet of [SQUARE] units: dark, the record on the left, the tracklist beside it. */
    fun drawSquare(ctx: Context, c: Canvas, k: Content, rotation: Float = 0f) {
        val ink = Vinyl.ink.toArgb()
        val muted = Vinyl.muted.toArgb()
        c.drawRect(0f, 0f, SQUARE, SQUARE, Paint().apply { shader = LinearGradient(0f, 0f, 0f, SQUARE, 0xFF151517.toInt(), 0xFF09090A.toInt(), Shader.TileMode.CLAMP) })
        c.drawRect(0f, 0f, SQUARE, SQUARE, Paint().apply {
            shader = RadialGradient(SQUARE * 0.2f, SQUARE * 0.3f, SQUARE * 0.85f, intArrayOf(0xFF1D1B1C.toInt(), 0x001D1B1C), floatArrayOf(0f, 0.7f), Shader.TileMode.CLAMP)
        })
        wordmark(c, 22f, 20f, 20f, ink, onDark = true)
        c.drawText(k.heading, SQUARE - 22f, 35f, paint(ctx, muted, 13f, align = Paint.Align.RIGHT))
        val cx = 16f + 98f
        val cy = 70f + 98f
        disc(c, cx, cy, 98f, white = false)
        label(ctx, c, k, cx, cy, 98f * 0.52f, rotation, tracklist = false)
        val left = 226f
        val width = SQUARE - 18f - left
        val num = paint(ctx, Vinyl.gold.toArgb(), 13.5f)
        val name = paint(ctx, ink, 13.5f, R.font.outfit_medium)
        val rule = Paint().apply { color = 0x1AF5F2EC; strokeWidth = 0.8f }
        k.artists.take(5).forEachIndexed { i, a ->
            val top = 84f + i * 26f
            val n = "${i + 1}"
            c.drawText(n, left, top + 17f, num)
            val nx = left + num.measureText(n) + 7f
            c.drawText(cut(a, name, left + width - nx), nx, top + 17f, name)
            if (i < min(5, k.artists.size) - 1) c.drawLine(left, top + 25.5f, left + width, top + 25.5f, rule)
        }
        val bottom = SQUARE - 20f
        appIcon(ctx, c, SQUARE - 22f - 30f, bottom - 30f, 30f)
        val textW = SQUARE - 44f - 40f
        if (k.stats.isNotEmpty()) c.drawText(cut(k.stats, paint(ctx, ink, 13.5f), textW), 22f, bottom - 18f, paint(ctx, ink, 13.5f))
        if (k.detail.isNotEmpty()) c.drawText(cut(k.detail, bodyPaint(muted, 12f, Paint.Align.LEFT), textW), 22f, bottom - 2f, bodyPaint(muted, 12f, Paint.Align.LEFT))
    }

    /** The 9:16 picture, 1080 × 1920. */
    fun story(ctx: Context, k: Content): Bitmap =
        Bitmap.createBitmap((STORY_W * PX).toInt(), (STORY_H * PX).toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); c.scale(PX, PX); drawStory(ctx, c, k)
        }

    /** The 1:1 picture, 1080 × 1080. */
    fun square(ctx: Context, k: Content): Bitmap =
        Bitmap.createBitmap((SQUARE * PX).toInt(), (SQUARE * PX).toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); c.scale(PX, PX); drawSquare(ctx, c, k)
        }
}
