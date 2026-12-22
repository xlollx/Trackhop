package com.xlollx.songport.ui

import com.xlollx.songport.ui.hopback.VideoPlan
import com.xlollx.songport.ui.hopback.Yuv
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** The label's video, its pure parts: the frames' schedule (a seamless loop), its size and name, the YUV frames. */
class HopbackVideoTest {
    @Test fun theRecordTurnsWholeTurnsSoTheVideoLoops() {
        assertEquals(180, VideoPlan.FRAMES)
        assertEquals(0f, VideoPlan.angle(0))
        // The frame after the last is the first again: no jump when the video starts over.
        assertEquals(VideoPlan.angle(0), VideoPlan.angle(VideoPlan.FRAMES))
        val step = 360f * VideoPlan.TURNS / VideoPlan.FRAMES
        assertEquals(360f * VideoPlan.TURNS - step, VideoPlan.angle(VideoPlan.FRAMES - 1), 0.001f)
        // An even turn, frame after frame.
        for (i in 1 until VideoPlan.FRAMES) assertEquals(step, VideoPlan.angle(i) - VideoPlan.angle(i - 1), 0.001f)
        // Each frame its own time, 30 a second, six seconds.
        assertEquals(0L, VideoPlan.ptsUs(0))
        assertEquals(33_333L, VideoPlan.ptsUs(1))
        assertEquals(1_000_000L, VideoPlan.ptsUs(30))
        assertEquals(6_000_000L, VideoPlan.ptsUs(VideoPlan.FRAMES))
    }

    @Test fun theSizeIsTheFirstAnEncoderTakes() {
        assertEquals(1080 to 1920, VideoPlan.size { _, _ -> true })
        assertEquals(720 to 1280, VideoPlan.size { w, _ -> w <= 720 })
        assertNull(VideoPlan.size { _, _ -> false })
        assertTrue(VideoPlan.bitrate(1080) > VideoPlan.bitrate(720))
        assertEquals("trackhop-hopback-label-2026.mp4", VideoPlan.fileName(2026))
        assertEquals("video/mp4", VideoPlan.MIME)
    }

    @Test fun colourBecomesLimitedRangeYuv() {
        // BT.601, limited range: black 16, white 235, grey's chroma in the middle.
        assertEquals(16, Yuv.luma(0, 0, 0))
        assertEquals(235, Yuv.luma(255, 255, 255))
        assertEquals(128, Yuv.cb(128, 128, 128))
        assertEquals(128, Yuv.cr(128, 128, 128))
        assertEquals(240, Yuv.cr(255, 0, 0))
        assertEquals(240, Yuv.cb(0, 0, 255))
        // A 4 × 2 frame: white on the left half, red on the right; chroma is the mean of each 2 × 2.
        val w = 0xFFFFFFFF.toInt(); val r = 0xFFFF0000.toInt()
        val px = intArrayOf(w, w, r, r, w, w, r, r)
        val y = ByteArray(8); val u = ByteArray(2); val v = ByteArray(2)
        Yuv.convert(px, 4, 2, y, u, v)
        assertEquals(235, y[0].toInt() and 255)
        assertEquals(Yuv.luma(255, 0, 0), y[2].toInt() and 255)
        assertEquals(128, v[0].toInt() and 255)
        assertEquals(240, v[1].toInt() and 255)
    }

    @Test fun planesFollowTheirStrides() {
        // A planar plane with padded rows.
        val src = byteArrayOf(1, 2, 3, 4, 5, 6)
        val planar = ByteBuffer.allocate(4 * 2)
        Yuv.writePlane(planar, 4, 1, src, 3, 2)
        assertArrayEquals(byteArrayOf(1, 2, 3, 0, 4, 5, 6, 0), planar.array())
        // U and V interleaved in one buffer (NV12): each plane writes every other byte, leaving the other's alone.
        val nv = ByteBuffer.allocate(8)
        val uPlane = nv.duplicate()
        val vPlane = nv.duplicate().apply { position(1) }.slice()
        Yuv.writePlane(uPlane, 4, 2, byteArrayOf(10, 11, 12, 13), 2, 2)
        Yuv.writePlane(vPlane, 4, 2, byteArrayOf(20, 21, 22, 23), 2, 2)
        assertArrayEquals(byteArrayOf(10, 20, 11, 21, 12, 22, 13, 23), nv.array())
    }
}
