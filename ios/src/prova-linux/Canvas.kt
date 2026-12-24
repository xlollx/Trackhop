package com.xlollx.songport.ios

/** No drawing on Linux: the pages that ask for a picture get an empty one. */
internal class NoCanvas : java.awt.Canvas {
    override fun rect(x: Float, y: Float, w: Float, h: Float, paint: java.awt.Paint) = Unit
    override fun oval(x: Float, y: Float, w: Float, h: Float, paint: java.awt.Paint) = Unit
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, paint: java.awt.Paint) = Unit
    override fun path(steps: List<FloatArray>, paint: java.awt.Paint) = Unit
    override fun text(s: String, x: Float, y: Float, font: java.awt.Font, paint: java.awt.Paint) = Unit
    override fun picture(picture: java.awt.Canvas, from: FloatArray, to: FloatArray) = Unit
    override fun pixels(x: Int, y: Int, w: Int, h: Int) = IntArray(w * h)
    override fun written(format: String, quality: Float): ByteArray? = ByteArray(0)
}
internal fun canvas(w: Int, h: Int, opaque: Boolean): java.awt.Canvas = NoCanvas()
internal fun decoded(b: ByteArray): java.awt.image.BufferedImage? = null
internal fun pictureSize(b: ByteArray): Pair<Int, Int>? = null
internal fun fontSizes(f: java.awt.Font): FloatArray = floatArrayOf(f.size2D * 0.93f, f.size2D * 0.24f, 0f)
internal fun textWidth(s: String, f: java.awt.Font): Float = s.length * f.size2D * 0.55f
