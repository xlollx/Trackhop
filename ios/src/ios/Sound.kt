@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.xlollx.songport.ios

import kotlinx.cinterop.ShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.AudioToolbox.ExtAudioFileDispose
import platform.AudioToolbox.ExtAudioFileGetProperty
import platform.AudioToolbox.ExtAudioFileOpenURL
import platform.AudioToolbox.ExtAudioFileRead
import platform.AudioToolbox.ExtAudioFileRefVar
import platform.AudioToolbox.ExtAudioFileSeek
import platform.AudioToolbox.ExtAudioFileSetProperty
import platform.AudioToolbox.kExtAudioFileProperty_ClientDataFormat
import platform.AudioToolbox.kExtAudioFileProperty_FileDataFormat
import platform.AudioToolbox.kExtAudioFileProperty_FileLengthFrames
import platform.CoreAudioTypes.AudioBufferList
import platform.CoreAudioTypes.AudioStreamBasicDescription
import platform.CoreAudioTypes.kAudioFormatFlagIsPacked
import platform.CoreAudioTypes.kAudioFormatFlagIsSignedInteger
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.writeToURL
import platform.darwin.SInt64Var
import platform.darwin.UInt32Var

private const val RATE = 16_000
private const val STEP = 4_096

/** [seconds] of a sound file around its middle, as 16 kHz mono, by iOS's own reader: every kind of file the phone can play. */
fun middleOf(sound: ByteArray, seconds: Int): ShortArray {
    val at = NSURL.fileURLWithPath(NSTemporaryDirectory()).URLByAppendingPathComponent(NSUUID().UUIDString + ".mp3")!!
    if (!sound.toData().writeToURL(at, true)) throw java.io.IOException("no room to read the sound")
    @Suppress("UNCHECKED_CAST") val url = CFBridgingRetain(at) as CFURLRef
    try { return memScoped {
        val file = alloc<ExtAudioFileRefVar>()
        ok(ExtAudioFileOpenURL(url, file.ptr), "opened")
        try {
            val size = alloc<UInt32Var>()
            val own = alloc<AudioStreamBasicDescription>(); size.value = sizeOf<AudioStreamBasicDescription>().convert()
            ok(ExtAudioFileGetProperty(file.value, kExtAudioFileProperty_FileDataFormat, size.ptr, own.ptr), "described")
            val length = alloc<SInt64Var>(); size.value = sizeOf<SInt64Var>().convert()
            ok(ExtAudioFileGetProperty(file.value, kExtAudioFileProperty_FileLengthFrames, size.ptr, length.ptr), "measured")
            // Both channels as they are, and the two put together here: iOS would keep the left one alone.
            val channels = own.mChannelsPerFrame.toInt().coerceIn(1, 2)
            val wanted = alloc<AudioStreamBasicDescription>()
            wanted.mSampleRate = RATE.toDouble(); wanted.mFormatID = kAudioFormatLinearPCM
            wanted.mFormatFlags = (kAudioFormatFlagIsSignedInteger or kAudioFormatFlagIsPacked).convert()
            wanted.mBitsPerChannel = 16u; wanted.mChannelsPerFrame = channels.convert()
            wanted.mBytesPerFrame = (2 * channels).convert(); wanted.mFramesPerPacket = 1u; wanted.mBytesPerPacket = (2 * channels).convert(); wanted.mReserved = 0u
            ok(ExtAudioFileSetProperty(file.value, kExtAudioFileProperty_ClientDataFormat, sizeOf<AudioStreamBasicDescription>().convert(), wanted.ptr), "converted")
            val from = (length.value / 2 - (seconds * own.mSampleRate / 2).toLong()).coerceAtLeast(0)
            if (from > 0) ok(ExtAudioFileSeek(file.value, from), "moved to its middle")
            val most = seconds * RATE; val out = ShortArray(most); var got = 0
            val raw = ShortArray(STEP * channels)
            raw.usePinned { pin ->
                while (got < most) {
                    val list = alloc<AudioBufferList>(); list.mNumberBuffers = 1u
                    list.mBuffers[0].mNumberChannels = channels.convert(); list.mBuffers[0].mDataByteSize = (raw.size * 2).convert(); list.mBuffers[0].mData = pin.addressOf(0).reinterpret<ShortVar>()
                    val frames = alloc<UInt32Var>(); frames.value = STEP.convert()
                    ok(ExtAudioFileRead(file.value, frames.ptr, list.ptr), "read")
                    val n = frames.value.toInt(); if (n == 0) break
                    for (k in 0 until minOf(n, most - got)) { var sum = 0; for (c in 0 until channels) sum += raw[k * channels + c]; out[got++] = (sum / channels).toShort() }
                }
            }
            out.copyOf(got)
        } finally { ExtAudioFileDispose(file.value) }
    } } finally { CFRelease(url); NSFileManager.defaultManager.removeItemAtURL(at, null) }
}
private fun ok(status: Int, what: String) { if (status != 0) throw java.io.IOException("the sound could not be $what by iOS ($status)") }
