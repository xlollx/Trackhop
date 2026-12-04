package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRecognitionHostsTest {
    @Test fun tiktokCdnsAreRead() {
        assertTrue(AudioRecognition.allowed("https://sf16-ies-music-va.tiktokcdn.com/obj/ies-music/123.mp3"))
        assertTrue(AudioRecognition.allowed("https://v16m.tiktokcdn-us.com/a/b.mp3"))
        assertTrue(AudioRecognition.allowed("https://sf77-ies-music.ibytedtos.com/x.mp3"))
    }

    @Test fun anythingElseIsRefused() {
        assertFalse(AudioRecognition.allowed("http://sf16-ies-music-va.tiktokcdn.com/x.mp3"))
        assertFalse(AudioRecognition.allowed("https://example.com/x.mp3"))
        assertFalse(AudioRecognition.allowed("https://tiktokcdn.com.evil.example/x.mp3"))
        assertFalse(AudioRecognition.allowed("https://eviltiktokcdn.com/x.mp3"))
        assertFalse(AudioRecognition.allowed("https://192.168.1.1/x.mp3"))
        assertFalse(AudioRecognition.allowed("https://user@example.com\\@tiktokcdn.com/x"))
    }

    @Test fun aSoundWithoutALengthStillStopsAtTheLimit() {
        val out = java.io.ByteArrayOutputStream()
        assertEquals(1000L, AudioRecognition.copyAtMost(java.io.ByteArrayInputStream(ByteArray(1000)), out, 1000))
        assertEquals(1000, out.size())
        // A "chunked" answer has no length to check first: the copy itself stops.
        val endless = object : java.io.InputStream() { override fun read() = 0; override fun read(b: ByteArray, off: Int, len: Int) = len }
        try {
            AudioRecognition.copyAtMost(endless, java.io.OutputStream.nullOutputStream(), 1_000_000)
            throw AssertionError("expected too large")
        } catch (e: BridgeException) {
            assertTrue(e.message!!.contains("too large"))
        }
    }
}
