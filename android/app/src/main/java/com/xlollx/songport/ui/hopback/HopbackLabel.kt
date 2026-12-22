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
 * "The label": the Hopback printed as a record label, the picture that is shared. The 9:16 cut has the label
 * with the top five as its tracklist, the 1:1 cut the tracklist beside the record. Its [Look] is the user's:
 * light (cream paper, white vinyl) or dark (black vinyl), and the label's colour, one of [INKS]. Drawn with android.graphics on a sheet of [STORY_W] × [STORY_H]
 * (or [SQUARE] × [SQUARE]) units, so the same drawing makes the story card on screen (its record turning)
 * and the PNG ([story], [square]: 1080 px wide, still). The 9:16 cut keeps its content between 90 and 515
 * units, clear of a story app's own bars (the top 13 % and the bottom 18 %).
 */
internal object HopbackLabel {
    const val STORY_W = 360f
    const val STORY_H = 640f
    const val SQUARE = 360f
    private const val PX = 3f

    /** A label's colour: [key] is what is kept (the site's story uses the same keys and colours). */
    class Ink(val key: String, val color: Int)

    /** The label's colours: each keeps the cream print at 4.5:1 or better. The first is the press's own crimson. */
    val INKS = listOf(
        Ink("crimson", 0xFFA3263F.toInt()), Ink("cobalt", 0xFF2E4FA0.toInt()), Ink("teal", 0xFF146B66.toInt()),
        Ink("forest", 0xFF2F6A3F.toInt()), Ink("plum", 0xFF6A3486.toInt()), Ink("amber", 0xFF9A4A12.toInt()),
    )

    /**
     * How the label is printed: on a dark ground or a light one, in [ink]'s colour. With [songs], the top songs as a
     * cassette in [tape]'s style ([Tape.Style]) in place of the record, when the Hopback has enough of them ([tape]).
     */
    data class Look(val dark: Boolean = false, val ink: String = INKS.first().key, val songs: Boolean = false, val tape: String = Tape.Style.CASSETTE.key) {
        val color: Int get() = (INKS.firstOrNull { it.key == ink } ?: INKS.first()).color

        /** The cassette's style shown for [k], or null: the record (not chosen, or too few songs). */
        fun tape(k: Content): Tape.Style? = if (songs && k.songs.size >= HopbackDeck.TAPE_MIN) Tape.Style.of(tape) else null
    }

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
        /** The cassette's songs (title, artist), up to five. */
        val songs: List<Pair<String, String>> = emptyList(),
        /** "Side A", the cassette's heading written by hand. */
        val sideA: String = "Side A",
        /** "Most played songs", under the cassette's title. */
        val songsTitle: String = "",
        /** "TYPE I", after C60 on the clear cassette. */
        val tapeType: String = "TYPE I",
        /** Where the year goes: the year, or "All time" ([HopbackLabel.span]). */
        val span: String = year.toString(),
        /** What a Hopback of libraries was made from ("From Spotify (4 playlists) and YouTube Music"); "" for one of listening. */
        val from: String = "",
    ) {
        fun describe(ctx: Context): String = listOf(heading, artists.joinToString(", "), stats, detail, from).filter { it.isNotBlank() }.joinToString(". ")

        /** The cassette as words: the heading, then "1 Title – Artist" for each song, the figures, what it was made from. */
        fun describeTape(): String = listOf(
            heading,
            songs.mapIndexed { i, (t, a) -> "${i + 1} $t" + if (a.isNotBlank()) " – $a" else "" }.joinToString(", "),
            stats, detail, from,
        ).filter { it.isNotBlank() }.joinToString(". ")
    }

    /** What the label prints where the year goes: [allTime] for a Hopback of all time, else its year. */
    fun span(w: Wrapped.Saved, allTime: String): String = if (HopbackDeck.allTime(w)) allTime else w.year.toString()

    /** The line beside the wordmark: "Year Rewind · 2026", or [allTime] alone, which is no year rewound. */
    fun heading(w: Wrapped.Saved, subtitle: String, allTime: String): String = if (HopbackDeck.allTime(w)) allTime else subtitle + " · " + w.year

    fun content(ctx: Context, w: Wrapped.Saved, locale: Locale = ctx.resources.configuration.locales[0]): Content {
        val res = ctx.resources
        val nf = NumberFormat.getIntegerInstance(locale)
        val stats = buildList {
            if (w.plays > 0) add(res.getQuantityString(R.plurals.hopback_card_n_plays, w.plays, nf.format(w.plays)))
            // The different songs and artists only when counted, never a ranking's length (HopbackDeck.countsReal).
            val counted = HopbackDeck.countsReal(w)
            if (counted && w.trackCount > 0) add(res.getQuantityString(R.plurals.hopback_card_n_songs, w.trackCount, nf.format(w.trackCount)))
            if (counted && w.artistCount > 0) add(res.getQuantityString(R.plurals.hopback_card_n_artists, w.artistCount, nf.format(w.artistCount)))
        }.joinToString(" · ")
        val detail = listOfNotNull(
            w.age?.let { ctx.getString(R.string.hopback_card_speed_age, it) },
            w.decades.firstOrNull()?.let { ctx.getString(R.string.hopback_card_label_decade, ctx.getString(R.string.discover_wrapped_decade_label, it.decade)) },
        ).joinToString(" · ")
        val allTime = ctx.getString(R.string.discover_wrapped_period_all)
        return Content(
            year = w.year,
            heading = heading(w, ctx.getString(R.string.hopback_subtitle), allTime),
            span = span(w, allTime),
            artists = w.topArtists.take(Wrapped.TOP_ARTISTS).map { it.name },
            stats = stats, detail = detail,
            speed = w.age?.let { HopbackDeck.speed(it).label }.orEmpty(),
            side = ctx.getString(R.string.hopback_card_label_side).uppercase(locale),
            rpm = ctx.getString(R.string.hopback_card_speed_rpm).uppercase(locale),
            name = ctx.getString(R.string.hopback_name).uppercase(locale),
            site = HOPBACK_SITE,
            songs = HopbackDeck.tapeSongs(w).map { it.title to it.artist },
            sideA = ctx.getString(R.string.hopback_card_sides_a),
            songsTitle = ctx.getString(R.string.hopback_card_top_songs_title),
            tapeType = ctx.getString(R.string.hopback_card_tape_type).uppercase(locale),
            from = com.xlollx.songport.ui.hopbackLabelLine(ctx, w).orEmpty(),
        )
    }

    // ------------------------------------------------------------------ type

    private val faces = HashMap<Int, Typeface>()

    internal fun face(ctx: Context, font: Int): Typeface = synchronized(faces) {
        faces.getOrPut(font) { runCatching { ResourcesCompat.getFont(ctx, font) }.getOrNull() ?: Typeface.DEFAULT_BOLD }
    }

    internal fun paint(ctx: Context, color: Int, size: Float, font: Int = R.font.outfit_semibold, spacing: Float = 0f, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; typeface = face(ctx, font); letterSpacing = spacing; textAlign = align }

    internal fun bodyPaint(color: Int, size: Float, align: Paint.Align = Paint.Align.CENTER) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size; typeface = Typeface.DEFAULT; textAlign = align }

    internal fun cut(text: String, p: TextPaint, width: Float): String = TextUtils.ellipsize(text, p, width, TextUtils.TruncateAt.END).toString()

    private val crimson = Vinyl.crimson.toArgb()
    private val cream = Vinyl.cream.toArgb()

    // ------------------------------------------------------------------ pieces

    /** The "hopback" wordmark, [h] tall, its left edge at [x], its top at [top]. */
    internal fun wordmark(c: Canvas, x: Float, top: Float, h: Float, color: Int, onDark: Boolean) {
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

    /** The icon, rounded, as a picture of [ICON_PX] pixels: drawn once, sharp at any size the label is drawn at. */
    private var iconPicture: Bitmap? = null
    private const val ICON_PX = 288

    private fun iconBitmap(ctx: Context): Bitmap? = synchronized(faces) {
        iconPicture ?: icon(ctx)?.let { d ->
            Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val side = ICON_PX.toFloat()
                c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, side, side), side * 0.27f, side * 0.27f, Path.Direction.CW) })
                // An adaptive icon's layers reach past its mask: drawn a little larger, as the launcher shows it.
                val m = (side * 0.18f).toInt()
                d.setBounds(-m, -m, ICON_PX + m, ICON_PX + m)
                d.draw(c)
                iconPicture = b
            }
        }
    }

    /**
     * The app's icon, [side] units wide, at ([x], [y]). Drawn from [iconBitmap], not from the drawable itself: a
     * drawable draws at its bounds' size in units, then the sheet's scale blows it up (a blurry icon).
     */
    internal fun appIcon(ctx: Context, c: Canvas, x: Float, y: Float, side: Float) {
        val b = iconBitmap(ctx) ?: return
        c.drawBitmap(b, null, RectF(x, y, x + side, y + side), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    /** Text along the label's rim, centred at its top ([top]) or its bottom. */
    /** [head] and the site in capitals for a record's rim: trackhop.org/hopback where it fits in [room], else trackhop.org. */
    internal fun rimPrint(head: String, p: TextPaint, room: Float): String {
        val long = head + HOPBACK_SITE.uppercase(Locale.ROOT)
        return if (p.measureText(long) <= room) long else head + HOPBACK_SITE_SHORT.uppercase(Locale.ROOT)
    }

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

    /** The label in [ink], [lr] around the centre, turned by [rotation]: the press's name on the rim, the year, side and speed, the tracklist. */
    private fun label(ctx: Context, c: Canvas, k: Content, cx: Float, cy: Float, lr: Float, rotation: Float, tracklist: Boolean, ink: Int = crimson) {
        c.save()
        c.rotate(rotation, cx, cy)
        c.drawCircle(cx, cy, lr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink })
        c.drawCircle(cx, cy, lr * 0.93f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = lr * 0.008f; color = (cream and 0x00FFFFFF) or 0x80000000.toInt() })
        rim(c, "TRACKHOP RECORDS", cx, cy, lr * 0.80f, paint(ctx, cream, lr * 0.11f, spacing = 0.2f), top = true)
        val center = Paint.Align.CENTER
        // The year (or "All time") in the middle, smaller where it is wider than the label's safe circle there.
        fun span(size: Float, y: Float) {
            fun type(s: Float) = paint(ctx, cream, s, R.font.outfit_bold, align = center)
            val (text, s) = Tape.fitText(k.span, lr * 1.18f, size, size / 2, lr * 0.004f) { t, s -> type(s).measureText(t) }
            c.drawText(text, cx, y, type(s))
        }
        if (tracklist) {
            c.drawText(k.name, cx, cy - lr * 0.48f, paint(ctx, cream, lr * 0.075f, spacing = 0.24f, align = center))
            span(lr * 0.20f, cy - lr * 0.22f)
            c.drawText(k.side, cx - lr * 0.64f, cy - lr * 0.04f, paint(ctx, cream, lr * 0.066f, spacing = 0.18f, align = center))
            c.drawText("A", cx - lr * 0.64f, cy + lr * 0.14f, paint(ctx, cream, lr * 0.13f, R.font.outfit_bold, align = center))
            if (k.speed.isNotEmpty()) {
                c.drawText(k.speed, cx + lr * 0.64f, cy - lr * 0.04f, paint(ctx, cream, lr * 0.075f, align = center))
                c.drawText(k.rpm, cx + lr * 0.64f, cy + lr * 0.11f, paint(ctx, cream, lr * 0.066f, spacing = 0.18f, align = center))
            }
            // The tracklist: each line centred, inside the label's safe circle at its height (clear of the rim's
            // print), its type made smaller down to a floor, then cut: the same wherever the label has turned.
            val num = paint(ctx, cream, lr * 0.088f)
            val name = paint(ctx, cream, lr * 0.088f, R.font.outfit_medium)
            for (line in trackLines(k.artists, lr) { text, size -> name.textSize = size; num.textSize = size; num.measureText(text.substringBefore(' ')) + name.measureText(" " + text.substringAfter(' ')) }) {
                name.textSize = line.size; num.textSize = line.size
                val n = line.text.substringBefore(' ')
                val rest = " " + line.text.substringAfter(' ')
                val w = num.measureText(n) + name.measureText(rest)
                val x = cx - w / 2
                c.drawText(n, x, cy + line.y, num)
                c.drawText(rest, x + num.measureText(n), cy + line.y, name)
            }
            val print = paint(ctx, cream, lr * 0.07f, spacing = 0.16f)
            rim(c, rimPrint("℗ ${k.year} · ", print, (PI * lr * 0.88f * 0.62f).toFloat()), cx, cy, lr * 0.88f, print, top = false)
        } else {
            span(lr * 0.26f, cy + lr * 0.42f)
            c.drawText(listOf("${k.side} A", k.speed).filter { it.isNotBlank() }.joinToString(" · "), cx, cy + lr * 0.64f, paint(ctx, cream, lr * 0.10f, spacing = 0.14f, align = center))
        }
        c.restore()
        // The spindle hole.
        c.drawCircle(cx, cy, lr * 0.035f + 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0A0B.toInt() })
        c.drawCircle(cx, cy, lr * 0.035f + 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = cream })
    }

    /** A line of the label's tracklist: its text ("1 Name", cut to fit), its baseline below the centre, its type size. */
    class TrackLine(val text: String, val y: Float, val size: Float)

    /**
     * The label's tracklist for a label [lr] round: up to five lines from 0.27 to 0.66 of the radius below the centre
     * (the year, side and speed above it; the rim's print, from 0.8, below it), each no wider than the chord of a
     * circle of 0.74 of the radius at its height. A line too wide is set smaller, down to 0.068 of the radius, then cut
     * with an ellipsis. [measure] gives a line's width at a type size. Pure, so its bounds are tested.
     */
    fun trackLines(names: List<String>, lr: Float, measure: (String, Float) -> Float): List<TrackLine> {
        val lines = names.take(5)
        val step = lr * 0.098f
        val top = lr * 0.27f
        return lines.mapIndexed { i, a ->
            val y = top + i * step
            // The line's top and bottom, both inside the safe circle: the narrower of the two chords.
            val far = (y + lr * 0.02f) / lr
            val half = kotlin.math.sqrt((0.74f * 0.74f - far * far).coerceAtLeast(0f)) * lr
            val room = 2 * half
            var size = lr * 0.088f
            var text = "${i + 1} $a"
            while (measure(text, size) > room && size > lr * 0.068f) size = (size - lr * 0.004f).coerceAtLeast(lr * 0.068f)
            if (measure(text, size) > room) {
                var keep = a.length
                while (keep > 1 && measure("${i + 1} ${a.take(keep).trimEnd()}…", size) > room) keep--
                text = "${i + 1} ${a.take(keep).trimEnd()}…"
            }
            TrackLine(text, y, size)
        }
    }

    // ------------------------------------------------------------------ the two cuts

    /** The ground of a cut: the paper (light) or the night (dark), with its soft light from above. */
    internal fun ground(c: Canvas, w: Float, h: Float, dark: Boolean, glowX: Float, glowY: Float, glowR: Float) {
        if (dark) {
            c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFF151517.toInt(), 0xFF09090A.toInt(), Shader.TileMode.CLAMP) })
            c.drawRect(0f, 0f, w, h, Paint().apply {
                shader = RadialGradient(glowX, glowY, glowR, intArrayOf(0xFF1D1B1C.toInt(), 0x001D1B1C), floatArrayOf(0f, 0.7f), Shader.TileMode.CLAMP)
            })
        } else {
            c.drawRect(0f, 0f, w, h, Paint().apply { color = Vinyl.paper.toArgb() })
            c.drawRect(0f, 0f, w, h, Paint().apply {
                shader = RadialGradient(glowX, glowY, glowR, intArrayOf(0xFFFBF8F2.toInt(), 0x00FBF8F2), floatArrayOf(0f, 0.7f), Shader.TileMode.CLAMP)
            })
        }
    }

    /** The record's centre and radius on the 9:16 cut. */
    private const val STORY_CX = 32f + 148f
    private const val STORY_CY = 134f + 148f
    private const val STORY_R = 148f

    /**
     * The 9:16 label on a sheet of [STORY_W] × [STORY_H] units; [rotation]: the record's turn (0 on the picture). Without
     * [withLabel], the cut with its record bare: the ground the video's frames draw [drawStoryLabel] on.
     */
    fun drawStory(ctx: Context, c: Canvas, k: Content, rotation: Float = 0f, look: Look = Look(), withLabel: Boolean = true) {
        storyHead(ctx, c, k, look)
        disc(c, STORY_CX, STORY_CY, STORY_R, white = !look.dark)
        if (withLabel) drawStoryLabel(ctx, c, k, rotation, look)
        storyFoot(ctx, c, k, look)
    }

    /** The 9:16 cut's ground, wordmark and heading (the label's and the cassette's). */
    internal fun storyHead(ctx: Context, c: Canvas, k: Content, look: Look) {
        val ink = (if (look.dark) Vinyl.ink else Vinyl.paperInk).toArgb()
        val muted = (if (look.dark) Vinyl.muted else Vinyl.paperMuted).toArgb()
        ground(c, STORY_W, STORY_H, look.dark, STORY_W / 2, 0f, STORY_W * 1.1f)
        wordmark(c, 24f, 103f - 13f, 26f, ink, onDark = look.dark)
        c.drawText(k.heading, STORY_W - 24f, 108f, paint(ctx, muted, 15f, align = Paint.Align.RIGHT))
    }

    /** The 9:16 cut's foot: the figures, the age and decade, the icon and trackhop.org/hopback (the label's and the cassette's). */
    internal fun storyFoot(ctx: Context, c: Canvas, k: Content, look: Look) {
        val ink = (if (look.dark) Vinyl.ink else Vinyl.paperInk).toArgb()
        val muted = (if (look.dark) Vinyl.muted else Vinyl.paperMuted).toArgb()
        var y = 460f
        if (k.stats.isNotEmpty()) { c.drawText(cut(k.stats, paint(ctx, ink, 15.5f), STORY_W - 40f), STORY_W / 2, y, paint(ctx, ink, 15.5f, align = Paint.Align.CENTER)); y += 22f }
        if (k.detail.isNotEmpty()) { c.drawText(cut(k.detail, bodyPaint(muted, 13.5f), STORY_W - 40f), STORY_W / 2, y, bodyPaint(muted, 13.5f)); y += 14f }
        if (k.from.isNotEmpty()) {
            val from = paint(ctx, if (look.dark) Vinyl.gold.toArgb() else look.color, 13f, align = Paint.Align.CENTER)
            c.drawText(cut(k.from, from, STORY_W - 40f), STORY_W / 2, y + 6f, from); y += 18f
        }
        val site = paint(ctx, ink, 13f)
        val rowW = 22f + 8f + site.measureText(k.site)
        val x = (STORY_W - rowW) / 2
        appIcon(ctx, c, x, y + 4f, 22f)
        c.drawText(k.site, x + 30f, y + 20f, site)
    }

    /** The 9:16 cut's label alone, turned by [rotation], where [drawStory] puts it. */
    fun drawStoryLabel(ctx: Context, c: Canvas, k: Content, rotation: Float, look: Look = Look()) =
        label(ctx, c, k, STORY_CX, STORY_CY, STORY_R * 0.72f, rotation, tracklist = true, ink = look.color)

    /** The 1:1 label on a sheet of [SQUARE] units: the record on the left, the tracklist beside it. */
    fun drawSquare(ctx: Context, c: Canvas, k: Content, rotation: Float = 0f, look: Look = Look()) {
        val ink = (if (look.dark) Vinyl.ink else Vinyl.paperInk).toArgb()
        squareHead(ctx, c, k, look)
        val cx = 16f + 98f
        val cy = 70f + 98f
        disc(c, cx, cy, 98f, white = !look.dark)
        label(ctx, c, k, cx, cy, 98f * 0.52f, rotation, tracklist = false, ink = look.color)
        val left = 226f
        val width = SQUARE - 18f - left
        val num = paint(ctx, (if (look.dark) Vinyl.gold.toArgb() else look.color), 13.5f)
        val name = paint(ctx, ink, 13.5f, R.font.outfit_medium)
        val rule = Paint().apply { color = if (look.dark) 0x1AF5F2EC else 0x1A17161A; strokeWidth = 0.8f }
        k.artists.take(5).forEachIndexed { i, a ->
            val top = 84f + i * 26f
            val n = "${i + 1}"
            c.drawText(n, left, top + 17f, num)
            val nx = left + num.measureText(n) + 7f
            c.drawText(cut(a, name, left + width - nx), nx, top + 17f, name)
            if (i < min(5, k.artists.size) - 1) c.drawLine(left, top + 25.5f, left + width, top + 25.5f, rule)
        }
        squareFoot(ctx, c, k, look)
    }

    /** The 1:1 cut's ground, wordmark and heading (the label's and the cassette's). */
    internal fun squareHead(ctx: Context, c: Canvas, k: Content, look: Look) {
        val ink = (if (look.dark) Vinyl.ink else Vinyl.paperInk).toArgb()
        val muted = (if (look.dark) Vinyl.muted else Vinyl.paperMuted).toArgb()
        ground(c, SQUARE, SQUARE, look.dark, SQUARE * 0.2f, SQUARE * 0.3f, SQUARE * 0.85f)
        wordmark(c, 22f, 20f, 20f, ink, onDark = look.dark)
        c.drawText(k.heading, SQUARE - 22f, 35f, paint(ctx, muted, 13f, align = Paint.Align.RIGHT))
    }

    /** The 1:1 cut's foot: the figures, the age and decade, the icon (the label's and the cassette's). */
    internal fun squareFoot(ctx: Context, c: Canvas, k: Content, look: Look) {
        val ink = (if (look.dark) Vinyl.ink else Vinyl.paperInk).toArgb()
        val muted = (if (look.dark) Vinyl.muted else Vinyl.paperMuted).toArgb()
        val bottom = SQUARE - 20f
        appIcon(ctx, c, SQUARE - 22f - 30f, bottom - 30f, 30f)
        val textW = SQUARE - 44f - 40f
        if (k.from.isNotEmpty()) {
            val from = paint(ctx, if (look.dark) Vinyl.gold.toArgb() else look.color, 12f)
            c.drawText(cut(k.from, from, textW), 22f, bottom - (if (k.stats.isNotEmpty()) 36f else 18f), from)
        }
        if (k.stats.isNotEmpty()) c.drawText(cut(k.stats, paint(ctx, ink, 13.5f), textW), 22f, bottom - 18f, paint(ctx, ink, 13.5f))
        if (k.detail.isNotEmpty()) c.drawText(cut(k.detail, bodyPaint(muted, 12f, Paint.Align.LEFT), textW), 22f, bottom - 2f, bodyPaint(muted, 12f, Paint.Align.LEFT))
    }

    /** The 9:16 picture, 1080 × 1920: the record, or the cassette the [look] chose ([Look.tape]). */
    fun story(ctx: Context, k: Content, look: Look = Look()): Bitmap =
        Bitmap.createBitmap((STORY_W * PX).toInt(), (STORY_H * PX).toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); c.scale(PX, PX)
            val tape = look.tape(k)
            if (tape != null) HopbackCassette.drawStory(ctx, c, k, tape, look) else drawStory(ctx, c, k, look = look)
        }

    /** The 1:1 picture, 1080 × 1080: the record, or the cassette the [look] chose. */
    fun square(ctx: Context, k: Content, look: Look = Look()): Bitmap =
        Bitmap.createBitmap((SQUARE * PX).toInt(), (SQUARE * PX).toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); c.scale(PX, PX)
            val tape = look.tape(k)
            if (tape != null) HopbackCassette.drawSquare(ctx, c, k, tape, look) else drawSquare(ctx, c, k, look = look)
        }
}
