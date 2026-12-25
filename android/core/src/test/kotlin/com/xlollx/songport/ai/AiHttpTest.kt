package com.xlollx.songport.ai

import com.xlollx.songport.ai.AiClient.Vendor
import com.xlollx.songport.model.ProviderException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What goes to the AI's own address and what comes back: where the key is, redirects, answers cut by the model's length limit. */
class AiHttpTest {
    private lateinit var ai: MockWebServer
    private lateinit var elsewhere: MockWebServer

    @Before fun start() { ai = MockWebServer().apply { start() }; elsewhere = MockWebServer().apply { start() } }
    @After fun stop() { ai.shutdown(); elsewhere.shutdown() }

    private fun config(v: Vendor) = AiClient.Config(v, "SECRET-KEY", "m", ai.url("/v1").toString())

    /** An answer of [v] with this [text], and why it stopped. */
    private fun answer(v: Vendor, text: String, cut: Boolean): MockResponse {
        val t = kotlinx.serialization.json.JsonPrimitive(text)
        return MockResponse().setBody(
            when (v) {
                Vendor.ANTHROPIC -> """{"content":[{"type":"text","text":$t}],"stop_reason":"${if (cut) "max_tokens" else "end_turn"}"}"""
                Vendor.GEMINI -> """{"candidates":[{"content":{"parts":[{"text":$t}]},"finishReason":"${if (cut) "MAX_TOKENS" else "STOP"}"}]}"""
                else -> """{"choices":[{"message":{"content":$t},"finish_reason":"${if (cut) "length" else "stop"}"}]}"""
            },
        )
    }

    private fun songs(range: IntRange) = range.joinToString(",", "[") { """{"artist":"Artist $it","title":"Song $it"}""" }

    @Test fun googleGetsItsKeyInAHeaderNeverInTheAddress() = runBlocking {
        val c = config(Vendor.GEMINI)
        ai.enqueue(MockResponse().setBody("""{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}]}"""))
        ai.enqueue(answer(Vendor.GEMINI, "OK", cut = false))
        ai.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"inlineData":{"data":"AQID"}}]}}]}"""))
        assertEquals(listOf("gemini-2.5-flash"), AiClient.models(c))
        assertEquals("OK", AiClient.complete(c, "s", "u"))
        assertEquals(3, AiClient.generateImage(c, "a cover").size)
        repeat(3) {
            val r = ai.takeRequest()
            assertEquals("SECRET-KEY", r.getHeader("x-goog-api-key"))
            assertFalse(r.path, "SECRET" in r.path.orEmpty())
        }
    }

    @Test fun aRedirectElsewhereNeverCarriesTheKey() = runBlocking {
        for (v in listOf(Vendor.ANTHROPIC, Vendor.GEMINI, Vendor.OPENAI)) {
            ai.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/models")))
            elsewhere.enqueue(MockResponse().setBody("{}"))
            AiClient.models(config(v))
            val r = elsewhere.takeRequest()
            assertFalse("$v", (r.headers.values("x-api-key") + r.headers.values("x-goog-api-key") + r.headers.values("Authorization")).any())
            // What the person wrote doesn't follow either: the request stops there.
            ai.enqueue(MockResponse().setResponseCode(307).setHeader("Location", elsewhere.url("/chat")))
            assertTrue("$v", runCatching { AiClient.complete(config(v), "s", "u") }.exceptionOrNull() is ProviderException)
        }
        assertEquals(3, elsewhere.requestCount)
    }

    @Test fun anAnswerThatEndsBeforeItStartsSaysWhy() = runBlocking {
        for (v in Vendor.entries) {
            ai.enqueue(answer(v, "", cut = true))
            val e = runCatching { AiClient.generate(config(v), AiClient.Prompt("rain", 20)) }.exceptionOrNull()
            assertTrue("$v: $e", e is ProviderException && "longest answer" in e.message.orEmpty())
        }
    }

    @Test fun aPlaylistCutInTheMiddleIsFinishedWithAnotherRequest() = runBlocking {
        for (v in Vendor.entries) {
            val before = ai.requestCount
            ai.enqueue(answer(v, songs(1..12) + ",{\"artist\":\"Arti", cut = true))
            ai.enqueue(answer(v, songs(13..20) + "]", cut = false))
            assertEquals("$v", (1..20).map { "Song $it" }, AiClient.generateAll(config(v), AiClient.Prompt("rain", 20)).map { it.title })
            assertEquals("$v", 2, ai.requestCount - before)
        }
    }

    @Test fun oneOrTwoSongsShortIsNotWorthAnotherRequest() = runBlocking {
        ai.enqueue(answer(Vendor.OPENAI, songs(1..19) + "]", cut = false))
        assertEquals(19, AiClient.generateAll(config(Vendor.OPENAI), AiClient.Prompt("rain", 20)).size)
        assertEquals(1, ai.requestCount)
    }
}
