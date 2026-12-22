package com.xlollx.songport.ui.hopback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * The label's 9:16 cut as a short MP4 ([VideoPlan]): H.264 from the platform's own encoder (MediaCodec, YUV frames
 * through its input images, each with its own time), muxed by MediaMuxer, no sound. Each frame is the cut drawn once
 * without its label ([HopbackLabel.drawStory]) and the label drawn on it, turned ([HopbackLabel.drawStoryLabel]): one
 * picture and one set of planes, reused frame after frame. Run off the main thread; cancellable between frames.
 */
internal object HopbackVideo {
    /** No encoder here takes the video, or it failed on the way. */
    class Failed(message: String, cause: Throwable? = null) : Exception(message, cause)

    private const val AVC = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val FLEXIBLE = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    private const val WAIT_US = 10_000L

    /** An encoder of H.264 that takes flexible YUV frames, and the size it takes. */
    private fun encoder(): Pair<MediaCodecInfo, Pair<Int, Int>>? {
        val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(AVC, ignoreCase = true) } }
            .mapNotNull { info -> runCatching { info to info.getCapabilitiesForType(AVC) }.getOrNull() }
            .filter { (_, caps) -> FLEXIBLE in caps.colorFormats }
        for ((w, h) in VideoPlan.SIZES) {
            all.firstOrNull { (_, caps) -> caps.videoCapabilities?.isSizeSupported(w, h) == true }?.let { return it.first to (w to h) }
        }
        return null
    }

    /**
     * Writes the video of [k] in [look] to [out], telling [progress] (0..1) after each frame. Throws [Failed]. The record:
     * its ground once, its label turned on each frame; the cassette ([HopbackLabel.Look.tape]): drawn whole on each
     * frame, its reels turned ([Tape.reels]).
     */
    suspend fun make(ctx: Context, k: HopbackLabel.Content, look: HopbackLabel.Look, out: File, progress: (Float) -> Unit) {
        val tape = look.tape(k)
        if (tape != null) make(out, progress, still = null) { c, f -> HopbackCassette.drawStory(ctx, c, k, tape, look, Tape.reels(f)) }
        else make(out, progress, still = { c -> HopbackLabel.drawStory(ctx, c, k, 0f, look, withLabel = false) }) { c, f -> HopbackLabel.drawStoryLabel(ctx, c, k, VideoPlan.angle(f), look) }
    }

    /**
     * Writes a video of the 9:16 sheet to [out]: each frame [still] (drawn once, on the sheet's units) and [moving]
     * for that frame drawn over it (without [still], [moving] draws the whole frame).
     */
    private suspend fun make(out: File, progress: (Float) -> Unit, still: ((Canvas) -> Unit)?, moving: (Canvas, Int) -> Unit) {
        val (info, size) = encoder() ?: throw Failed("no H.264 encoder")
        val (w, h) = size
        val format = MediaFormat.createVideoFormat(AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, FLEXIBLE)
            setInteger(MediaFormat.KEY_BIT_RATE, VideoPlan.bitrate(w))
            setInteger(MediaFormat.KEY_FRAME_RATE, VideoPlan.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // The frames' colour, as Yuv makes it: BT.709, limited range.
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        // What does not move, once; then each frame: that, and what moves.
        val scale = w / HopbackLabel.STORY_W
        val ground = still?.let { draw -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { scale(scale, scale); draw(this) } } }
        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        val px = IntArray(w * h)
        val y = ByteArray(w * h)
        val u = ByteArray(w * h / 4)
        val v = ByteArray(w * h / 4)
        val codec = runCatching { MediaCodec.createByCodecName(info.name) }.getOrElse { throw Failed("encoder", it) }
        var muxer: MediaMuxer? = null
        var track = -1
        var written = 0
        val meta = MediaCodec.BufferInfo()
        /** Takes what the encoder has made into the file; with [end], until its end. */
        fun drain(end: Boolean) {
            var idle = 0
            while (true) {
                val o = codec.dequeueOutputBuffer(meta, if (end) WAIT_US else 0)
                when {
                    o == MediaCodec.INFO_TRY_AGAIN_LATER -> { if (!end || ++idle > 300) return }
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val m = muxer ?: throw Failed("no muxer")
                        if (track >= 0) throw Failed("format changed twice")
                        track = m.addTrack(codec.outputFormat); m.start()
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)
                        val config = meta.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buf != null && !config && meta.size > 0 && track >= 0) {
                            buf.position(meta.offset); buf.limit(meta.offset + meta.size)
                            muxer!!.writeSampleData(track, buf, meta); written++
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (meta.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }
        /** An input buffer of the encoder, taking what it has made while it has none free. */
        fun input(): Int {
            repeat(500) {
                val i = codec.dequeueInputBuffer(WAIT_US)
                if (i >= 0) return i
                drain(false)
            }
            throw Failed("encoder stalled")
        }
        try {
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } catch (e: Exception) { throw Failed("encoder setup", e) }
            for (f in 0 until VideoPlan.FRAMES) {
                currentCoroutineContext().ensureActive()
                if (ground != null) canvas.drawBitmap(ground, 0f, 0f, null)
                canvas.save(); canvas.scale(scale, scale)
                moving(canvas, f)
                canvas.restore()
                frame.getPixels(px, 0, w, 0, 0, w, h)
                Yuv.convert(px, w, h, y, u, v)
                val i = input()
                // The size handed back is the whole buffer: with padded rows a frame takes more than w × h × 1.5.
                val capacity = codec.getInputBuffer(i)?.capacity() ?: (w * h * 3 / 2)
                val image = codec.getInputImage(i) ?: throw Failed("no input image")
                val planes = image.planes
                Yuv.writePlane(planes[0].buffer, planes[0].rowStride, planes[0].pixelStride, y, w, h)
                Yuv.writePlane(planes[1].buffer, planes[1].rowStride, planes[1].pixelStride, u, w / 2, h / 2)
                Yuv.writePlane(planes[2].buffer, planes[2].rowStride, planes[2].pixelStride, v, w / 2, h / 2)
                codec.queueInputBuffer(i, 0, capacity, VideoPlan.ptsUs(f), 0)
                drain(false)
                progress((f + 1f) / VideoPlan.FRAMES)
            }
            codec.queueInputBuffer(input(), 0, 0, VideoPlan.ptsUs(VideoPlan.FRAMES), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            if (track < 0 || written == 0) throw Failed("nothing encoded")
            muxer!!.stop()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Failed) {
            throw e
        } catch (e: Exception) {
            // MediaCodec.CodecException, a muxer refusing a sample: a phone's encoder can fail on its own.
            throw Failed("encoder", e)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { muxer?.release() }
            ground?.recycle(); frame.recycle()
        }
    }
}
