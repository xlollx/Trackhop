package java.awt.image

class BufferedImage internal constructor(val width: Int, val height: Int, internal val canvas: java.awt.Canvas) {
    constructor(w: Int, h: Int, kind: Int) : this(w, h, com.xlollx.songport.ios.canvas(w, h, kind == TYPE_INT_RGB))
    fun createGraphics() = java.awt.Graphics2D(canvas)
    fun getRGB(x: Int, y: Int, w: Int, h: Int, into: IntArray?, at: Int, scan: Int): IntArray = canvas.pixels(x, y, w, h)
    companion object { const val TYPE_INT_RGB = 1; const val TYPE_INT_ARGB = 2 }
}
