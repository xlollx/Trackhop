package com.xlollx.songport.ytmbridge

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
}
