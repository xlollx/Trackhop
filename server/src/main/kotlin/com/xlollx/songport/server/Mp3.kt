package com.xlollx.songport.server

import com.xlollx.songport.ytmbridge.Resample
import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import java.io.ByteArrayInputStream

/** An MP3 read with JLayer: plain Java, nothing to install. The iPhone has iOS's own reader instead (ios/server). */
object Mp3 {
    /** [seconds] of an MP3 around its middle, as 16 kHz mono: the frames before it are skipped, not decoded. */
    fun decodeMiddle(mp3: ByteArray, seconds: Int): ShortArray {
        val stream = Bitstream(ByteArrayInputStream(mp3))
        val decoder = Decoder()
        try {
            val first = stream.readFrame() ?: return ShortArray(0)
            val totalMs = first.total_ms(mp3.size)
            val startMs = (totalMs / 2 - seconds * 500f).coerceAtLeast(0f)
            var at = 0f
            var header = first
            var rate = 0
            val out = ArrayList<Short>(seconds * 48_000)
            while (true) {
                if (at + header.ms_per_frame() >= startMs) {
                    val buf = decoder.decodeFrame(header, stream) as SampleBuffer
                    rate = buf.sampleFrequency
                    val ch = buf.channelCount
                    val s = buf.buffer
                    var k = 0
                    while (k + ch <= buf.bufferLength) { var sum = 0; for (c in 0 until ch) sum += s[k + c]; out += (sum / ch).toShort(); k += ch }
                    if (rate > 0 && out.size >= seconds * rate) break
                }
                at += header.ms_per_frame()
                stream.closeFrame()
                header = stream.readFrame() ?: break
            }
            return if (rate == 0) ShortArray(0) else Resample.to16k(out.toShortArray(), rate)
        } finally {
            runCatching { stream.close() }
        }
    }
}
