package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

/** "Ask the AI" in the review and in To fix: the person's own AI, asked only when they say so. */
class AskAiWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    private lateinit var ai: HttpServer
    private val asked = CopyOnWriteArrayList<String>()
    @Volatile private var answer = ""
    private val song = Track("spotifyA", "Lantern Street", listOf("Marrowbrook"), "Thin Weather", 200_000)

    @Before fun start() {
        f = PhoneFixture(tmp.newFolder("data")).settled()
        runBlocking {
            Providers.byId("spotify")!!.addTracks(f.env, "Road songs", listOf(song))
            Providers.byId("deezer")!!.addTracks(f.env, "New this week", listOf(
                Track("deezerLive", "Lantern Street", listOf("Marrowbrook"), "On Stage", 260_000), Track("deezerOther", "Copper Rain", listOf("Marrowbrook"), "Thin Weather", 210_000)))
        }
        f.env.store.update { d -> d.copy(reports = d.reports.map { if (it.id == "r1") it.copy(unmatchedTracks = it.unmatchedTracks + song) else it }) }
        ai = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                asked += x.requestBody.readBytes().decodeToString()
                val b = """{"choices":[{"message":{"role":"assistant","content":${JsonPrimitive(answer)}}}]}""".toByteArray()
                x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) }
            }
            start()
        }
    }
    @After fun stop() { f.close(); ai.stop(0) }

    private fun setUp() = AiClient.save(f.env, AiClient.Config(AiClient.Vendor.CUSTOM, "", "test-model", "http://127.0.0.1:${ai.address.port}/v1"))
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private val words = enc("Marrowbrook - Lantern Street")

    @Test fun nothingOfItWithoutAnAi() {
        assertFalse("ask-ai" in f.get("/syncs/road/review/r1/search?track=spotifyA&mode=resolve&q=$words").body())
        assertTrue("Set up your AI" in f.post("/syncs/road/review/r1/ask-ai", "track=spotifyA&mode=resolve&q=$words").body())
    }

    @Test fun askedInTheReview() {
        setUp()
        val at = "/syncs/road/review/r1/search?track=spotifyA&mode=resolve&q=$words"
        assertTrue("formaction=\"/syncs/road/review/r1/ask-ai\"" in f.get(at).body())
        assertEquals("opening the page asks nobody", 0, asked.size)
        answer = """{"match": 1, "queries": ["Copper Rain"], "note": "The <b>stage</b> one."}"""
        val page = f.post("/syncs/road/review/r1/ask-ai", "track=spotifyA&mode=resolve&q=$words").body()
        assertEquals(1, asked.size)
        assertTrue(asked[0], "Lantern Street" in asked[0] && "On Stage" in asked[0])
        assertTrue("its words are text", "The &lt;b&gt;stage&lt;/b&gt; one." in page)
        assertTrue(page, "<span class=\"badge\">AI</span> " in page.substringAfter("On Stage"))
        assertEquals("nothing was chosen for them", listOf("spotifyA"), f.env.store.report("r1")!!.unmatchedTracks.map { it.id }.filter { it == "spotifyA" })
    }

    @Test fun askedInToFix() {
        setUp()
        val rows = f.get("/tofix").body()
        val key = Regex("find=([^\"&]*spotifyA[^\"&]*)").find(rows)!!.groupValues[1]
        assertTrue("value=\"ask-ai\"" in f.get("/tofix?find=$key&song=$words").body())
        answer = """{"match": null, "queries": [], "note": ""}"""
        val page = f.post("/tofix", "action=ask-ai&find=$key&song=$words").body()
        assertEquals(1, asked.size)
        assertTrue(page, "The AI has no better idea for this one." in page && "On Stage" in page)
    }

    @Test fun whatTheAiCannotAnswerLeavesTheResults() {
        setUp(); answer = "I cannot say."
        val page = f.post("/syncs/road/review/r1/ask-ai", "track=spotifyA&mode=resolve&q=$words").body()
        assertTrue(page, "The AI did not answer in a form" in page && "On Stage" in page)
    }
}
