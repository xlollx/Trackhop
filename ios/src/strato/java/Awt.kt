// The drawing of the JDK (Java 2D), as far as the covers and Hopback's card use it. What really draws is a [Canvas]:
// Core Graphics on an iPhone (src/ios/Canvas.kt), nothing in the trial on Linux.
package java.awt

/** The system's own drawing, on a picture of [w] by [h]; colours are ARGB, y grows downwards. */
interface Canvas {
    fun rect(x: Float, y: Float, w: Float, h: Float, paint: Paint)
    fun oval(x: Float, y: Float, w: Float, h: Float, paint: Paint)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, paint: Paint)
    fun path(steps: List<FloatArray>, paint: Paint)
    fun text(s: String, x: Float, y: Float, font: Font, paint: Paint)
    /** The part [from] (x, y, w, h) of [picture] over [to]. */
    fun picture(picture: Canvas, from: FloatArray, to: FloatArray)
    fun pixels(x: Int, y: Int, w: Int, h: Int): IntArray
    /** "png" or "jpeg" with its [quality] (0 to 1). */
    fun written(format: String, quality: Float): ByteArray?
}

/** No screen that a program draws windows on by itself. */
object GraphicsEnvironment { fun isHeadless(): Boolean = true }

interface Paint
class Color(val red: Int, val green: Int, val blue: Int, val alpha: Int = 255) : Paint {
    constructor(rgb: Int) : this((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
    val rGB: Int get() = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    companion object {
        val WHITE = Color(255, 255, 255); val BLACK = Color(0, 0, 0)
        /** The JDK's own sum, so that a playlist without a picture has the colours it has on Android. */
        fun HSBtoRGB(hue: Float, saturation: Float, brightness: Float): Int {
            fun part(f: Float) = (f * 255.0f + 0.5f).toInt()
            val v = part(brightness)
            if (saturation == 0f) return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            val h = (hue - kotlin.math.floor(hue)) * 6.0f; val f = h - kotlin.math.floor(h)
            val p = part(brightness * (1.0f - saturation)); val q = part(brightness * (1.0f - saturation * f)); val t = part(brightness * (1.0f - saturation * (1.0f - f)))
            val (r, g, b) = when (h.toInt()) { 0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t); 3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q) }
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
class GradientPaint(val x1: Float, val y1: Float, val from: Color, val x2: Float, val y2: Float, val to: Color) : Paint
class MultipleGradientPaint private constructor() { enum class CycleMethod { NO_CYCLE } }
class RadialGradientPaint(val center: java.awt.geom.Point2D.Float, val radius: Float, val stops: FloatArray, val colors: Array<Color>, cycle: MultipleGradientPaint.CycleMethod) : Paint
class BasicStroke(val width: Float)
class RenderingHints private constructor() {
    companion object {
        const val KEY_ANTIALIASING = 1; const val VALUE_ANTIALIAS_ON = 1; const val KEY_TEXT_ANTIALIASING = 2; const val VALUE_TEXT_ANTIALIAS_ON = 1
        const val KEY_INTERPOLATION = 3; const val VALUE_INTERPOLATION_BILINEAR = 1; const val VALUE_INTERPOLATION_BICUBIC = 2; const val KEY_RENDERING = 4; const val VALUE_RENDER_QUALITY = 1
    }
}
class Font(val name: String, val style: Int, val size2D: Float) {
    constructor(name: String, style: Int, size: Int) : this(name, style, size.toFloat())
    val isBold: Boolean get() = style and BOLD != 0
    fun deriveFont(size: Float) = Font(name, style, size)
    /** Every letter: what a font has not, iOS takes from another. */
    fun canDisplayUpTo(s: String): Int = -1
    companion object { const val PLAIN = 0; const val BOLD = 1; const val ITALIC = 2; const val SANS_SERIF = "SansSerif"; const val SERIF = "Serif" }
}
class FontMetrics internal constructor(private val f: Font) {
    private val size = com.xlollx.songport.ios.fontSizes(f)
    val ascent: Int get() = kotlin.math.round(size[0]).toInt()
    val descent: Int get() = kotlin.math.round(size[1]).toInt()
    val height: Int get() = kotlin.math.round(size[0] + size[1] + size[2]).toInt()
    fun stringWidth(s: String): Int = kotlin.math.round(com.xlollx.songport.ios.textWidth(s, f)).toInt()
}
class Graphics2D internal constructor(private val on: Canvas) {
    var paint: Paint = Color.BLACK
    var color: Color get() = paint as? Color ?: Color.BLACK; set(c) { paint = c }
    var font: Font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
    var stroke: BasicStroke = BasicStroke(1f)
    val fontMetrics: FontMetrics get() = FontMetrics(font)
    fun getFontMetrics(f: Font) = FontMetrics(f)
    fun setRenderingHint(k: Int, v: Int) = Unit
    fun fillRect(x: Int, y: Int, w: Int, h: Int) = on.rect(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), paint)
    fun fillOval(x: Int, y: Int, w: Int, h: Int) = on.oval(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), paint)
    fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) = on.line(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), stroke.width, paint)
    fun drawString(s: String, x: Float, y: Float) = on.text(s, x, y, font, paint)
    fun drawString(s: String, x: Int, y: Int) = drawString(s, x.toFloat(), y.toFloat())
    fun fill(p: java.awt.geom.Path2D.Float) = on.path(p.steps, paint)
    fun drawImage(i: java.awt.image.BufferedImage, x: Int, y: Int, w: Int, h: Int, watching: Any?): Boolean { on.picture(i.canvas, floatArrayOf(0f, 0f, i.width.toFloat(), i.height.toFloat()), floatArrayOf(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())); return true }
    /** From the corners s1, s2 of [i] to the corners d1, d2 here. */
    fun drawImage(i: java.awt.image.BufferedImage, dx1: Int, dy1: Int, dx2: Int, dy2: Int, sx1: Int, sy1: Int, sx2: Int, sy2: Int, watching: Any?): Boolean {
        on.picture(i.canvas, floatArrayOf(sx1.toFloat(), sy1.toFloat(), (sx2 - sx1).toFloat(), (sy2 - sy1).toFloat()), floatArrayOf(dx1.toFloat(), dy1.toFloat(), (dx2 - dx1).toFloat(), (dy2 - dy1).toFloat())); return true
    }
    fun dispose() = Unit
}
