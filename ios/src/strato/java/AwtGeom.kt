package java.awt.geom

class Point2D private constructor() { class Float(val x: kotlin.Float, val y: kotlin.Float) }
class Path2D private constructor() {
    /** Each step: how many points it has (0 closes, 1 moves, 2 is a line…) then its numbers; the inside is told by even-odd. */
    class Float(rule: Int = WIND_EVEN_ODD) {
        internal val steps = ArrayList<FloatArray>()
        fun moveTo(x: kotlin.Float, y: kotlin.Float) { steps += floatArrayOf(1f, x, y) }
        fun lineTo(x: kotlin.Float, y: kotlin.Float) { steps += floatArrayOf(2f, x, y) }
        fun quadTo(a: kotlin.Float, b: kotlin.Float, x: kotlin.Float, y: kotlin.Float) { steps += floatArrayOf(3f, a, b, x, y) }
        fun curveTo(a: kotlin.Float, b: kotlin.Float, c: kotlin.Float, d: kotlin.Float, x: kotlin.Float, y: kotlin.Float) { steps += floatArrayOf(4f, a, b, c, d, x, y) }
        fun closePath() { steps += floatArrayOf(0f) }
    }
    companion object { const val WIND_EVEN_ODD = 0; const val WIND_NON_ZERO = 1 }
}
class AffineTransform(private val m00: Float, private val m10: Float, private val m01: Float, private val m11: Float, private val m02: Float, private val m12: Float) {
    fun createTransformedShape(p: Path2D.Float): Path2D.Float = Path2D.Float().also { o ->
        for (s in p.steps) o.steps += FloatArray(s.size) { i -> if (i == 0) s[0] else if (i % 2 == 1) m00 * s[i] + m01 * s[i + 1] + m02 else m10 * s[i - 1] + m11 * s[i] + m12 }
    }
}
