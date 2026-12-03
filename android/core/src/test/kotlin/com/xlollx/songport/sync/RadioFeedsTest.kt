package com.xlollx.songport.sync

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioFeedsTest {
    private val body = """{"next":null,"previous":null,"results":[
        {"airdate":"2026-12-02T23:30:39-08:00","song":"Binary","artist":"Ani DiFranco","album":"Binary","play_type":"trackplay"},
        {"airdate":"2026-12-02T23:29:00-08:00","song":null,"artist":null,"album":null,"play_type":"airbreak"},
        {"airdate":"2026-12-02T23:27:27-08:00","song":"Digital Love","artist":"Daft Punk","album":"Discovery","play_type":"trackplay"}]}"""

    @Test fun airbreaksAreSkipped() {
        val t = RadioFeeds.parseKexp(body)
        assertEquals(listOf("Binary", "Digital Love"), t.map { it.title })
        assertEquals(listOf("Daft Punk"), t[1].artists)
        assertEquals("Discovery", t[1].album)
    }

    @Test fun kexpIsKnownByItsStreamHost() {
        assertTrue(RadioFeeds.isKexp("https://kexp.streamguys1.com/kexp160.aac"))
        assertTrue(RadioFeeds.isKexp("https://kexp-mp3-128.streamguys1.com/kexp128.mp3"))
        assertFalse(RadioFeeds.isKexp("https://example.com/kexp.mp3"))
    }

    @Test fun theFeedIsReadOldestFirst() = runBlocking {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody(body))
            s.start()
            val t = RadioFeeds.kexp(10, s.url("").toString().trimEnd('/'))
            assertEquals(listOf("Digital Love", "Binary"), t.map { it.title })
            assertEquals("/v2/plays/?format=json&limit=10", s.takeRequest().path)
        }
    }
}
