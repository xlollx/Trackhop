package com.xlollx.songport.ui.hopback

import java.nio.ByteBuffer

/**
 * The label as a short video (for a story): [SECONDS] seconds at [FPS], the record turning [TURNS] times, so the last
 * frame runs into the first and the video loops without a jump. One turn in six seconds is the 10 rpm of the label on
 * screen ([LabelCard]): not a real record's speed, a calm one. Pure, so the schedule is tested; the encoding is
 * [HopbackVideo]'s.
 */
internal object VideoPlan {
    const val FPS = 30
    const val SECONDS = 6
    const val TURNS = 1
    const val FRAMES = FPS * SECONDS
    const val MIME = "video/mp4"

    /** The record's turn on frame [i], in degrees: whole turns over the video, so frame [FRAMES] is frame 0 again. */
    fun angle(i: Int): Float = 360f * TURNS * (i % FRAMES) / FRAMES

    /** When frame [i] is shown, in microseconds. */
    fun ptsUs(i: Int): Long = i * 1_000_000L / FPS

    /** The sizes tried, the first an encoder takes: 1080 × 1920 (as the picture), else 720 × 1280. */
    val SIZES = listOf(1080 to 1920, 720 to 1280)

    fun size(supported: (Int, Int) -> Boolean): Pair<Int, Int>? = SIZES.firstOrNull { (w, h) -> supported(w, h) }

    /** Bits a second: plenty for a picture that hardly changes but for the label turning. */
    fun bitrate(width: Int): Int = if (width >= 1080) 8_000_000 else 5_000_000

    /** The video's file name, as the pictures' ("trackhop-hopback-label-2026.mp4"; the cassette's: "-tape-"). */
    fun fileName(year: Int, tape: Boolean = false): String = "trackhop-hopback-${if (tape) "tape" else "label"}-$year.mp4"
}

/**
 * ARGB pixels to YUV 4:2:0, BT.709 in limited range: what players take an HD video to be (the encoder is told so too),
 * so the label's inks keep their colour. Pure, so it is tested.
 */
internal object Yuv {
    fun luma(r: Int, g: Int, b: Int): Int = ((47 * r + 157 * g + 16 * b + 128) shr 8) + 16
    fun cb(r: Int, g: Int, b: Int): Int = ((-26 * r - 87 * g + 112 * b + 128) shr 8) + 128
    fun cr(r: Int, g: Int, b: Int): Int = ((112 * r - 102 * g - 10 * b + 128) shr 8) + 128

    /**
     * [px] ([w] × [h], even sizes) as three planes: [y] of w × h, [u] and [v] of w/2 × h/2, each chroma sample the mean
     * of its 2 × 2 pixels (sharper text than taking one).
     */
    fun convert(px: IntArray, w: Int, h: Int, y: ByteArray, u: ByteArray, v: ByteArray) {
        for (i in 0 until w * h) {
            val c = px[i]
            y[i] = luma(c shr 16 and 255, c shr 8 and 255, c and 255).toByte()
        }
        val cw = w / 2
        for (j in 0 until h / 2) {
            val top = 2 * j * w
            for (i in 0 until cw) {
                val a = px[top + 2 * i]; val b = px[top + 2 * i + 1]; val c = px[top + w + 2 * i]; val d = px[top + w + 2 * i + 1]
                val r = ((a shr 16 and 255) + (b shr 16 and 255) + (c shr 16 and 255) + (d shr 16 and 255) + 2) shr 2
                val g = ((a shr 8 and 255) + (b shr 8 and 255) + (c shr 8 and 255) + (d shr 8 and 255) + 2) shr 2
                val bl = ((a and 255) + (b and 255) + (c and 255) + (d and 255) + 2) shr 2
                u[j * cw + i] = cb(r, g, bl).toByte()
                v[j * cw + i] = cr(r, g, bl).toByte()
            }
        }
    }

    /**
     * [src] ([w] × [h] samples) into an image plane's [dst] laid out with [rowStride] and [pixelStride] (an encoder's
     * input image: planar, or U and V interleaved in one buffer, each plane then writing every other byte only).
     */
    fun writePlane(dst: ByteBuffer, rowStride: Int, pixelStride: Int, src: ByteArray, w: Int, h: Int) {
        val start = dst.position()
        for (row in 0 until h) {
            val base = start + row * rowStride
            if (pixelStride == 1) {
                val d = dst.duplicate(); d.position(base); d.put(src, row * w, w)
            } else {
                for (x in 0 until w) dst.put(base + x * pixelStride, src[row * w + x])
            }
        }
    }
}
