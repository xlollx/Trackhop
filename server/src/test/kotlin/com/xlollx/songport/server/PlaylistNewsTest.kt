package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaylistNotices.Kind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/** News about the playlists on Desktop and Docker: the page, the day's one message, the API, and whose they are. */
class PlaylistNewsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var base: String
    private lateinit var token: String
    private val mock = MockWebServer()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private fun t(n: Int) = Track("s$n", "Song $n", listOf("Band $n"))

    @Before fun start() {
        installServerConnectors()
        mock.start()
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() { server.stop(0); mock.shutdown() }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonObject {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).jsonObject
    }

    private fun some() {
        env.store.updateSettings { it.copy(unplayableCheck = true) }
        PlaylistNotices.put(env, Kind.WATCHED, "deezer", "w", "Marta's Indie", came = listOf(t(1), t(2), t(3)), went = listOf(t(4)))
        PlaylistNotices.put(env, Kind.SWAPPED, "deezer", "r", "Road <trip>", pairs = listOf(PlaylistNotices.Pair(t(5), t(6), 4, "isrc")))
        PlaylistNotices.put(env, Kind.GONE, "deezer", "g", "Gym", went = (10..80).map { t(it) })
    }

    private fun at(hour: Int, plusDays: Long = 0) = LocalDate.now().plusDays(plusDays).atTime(hour, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun thePageShowsEachKindAndTakesOneOff() {
        assertTrue(page(PlaylistNews.PATH).body().contains("Nothing to tell"))
        some()
        val html = page(PlaylistNews.PATH).also { assertEquals(200, it.statusCode()) }.body()
        for (s in listOf("Playlists you keep an eye on", "Songs your service swapped", "Songs no longer there", "3 new, 1 gone", "<b>Song 5</b><br><b>Band 5</b>", "<b>Song 6</b><br><b>Band 6</b>", "Road &lt;trip&gt;", "and 21 more", "71 songs are no longer there")) assertTrue(s, s in html)
        assertTrue("seen on the page", PlaylistNotices.entries(env).all { it.seen && it.told })
        val gym = PlaylistNotices.entries(env).first { it.name == "Gym" }
        page(PlaylistNews.PATH, mapOf("action" to "remove", "id" to gym.id))
        assertFalse(page(PlaylistNews.PATH).body().contains("Gym"))
        assertTrue(page("/tools").body().contains(PlaylistNews.PATH))
    }

    @Test fun oneMessageADayForAllOfThem() = runBlocking {
        some()
        val c = Notify.build(Notify.newId(), Notify.Kind.GOTIFY, "Home", true, setOf(Notify.Event.PLAYLISTS), mapOf("server" to mock.url("/").toString().trimEnd('/'), "token" to "x"), null).getOrThrow()
        Notify.put(env, c)
        mock.enqueue(MockResponse().setBody("{}"))
        assertFalse("not at night", PlaylistNews.isDue(env, at(3)))
        assertFalse(PlaylistNews.isDue(env, at(23)))
        assertTrue(PlaylistNews.isDue(env, at(11)))
        PlaylistNews.run(env, at(11))
        assertEquals(1, mock.requestCount)
        val sent = mock.takeRequest().body.readUtf8()
        for (s in listOf("Marta's Indie: 3 new, 1 gone", "Road <trip>: 1 song is not the one you chose", "Gym: 71 songs are no longer there", PlaylistNews.PATH)) assertTrue("$s in $sent", s in sent || s.replace("<", "\\u003c") in sent)
        assertFalse(PlaylistNews.isDue(env, at(12)))
        assertTrue(PlaylistNews.isDue(env, at(11, 1)))
        PlaylistNews.run(env, at(11, 1))
        assertEquals("nothing new, nothing sent", 1, mock.requestCount)
        NotifyHistory.of(env).let { it.settle(); assertEquals(listOf(PlaylistNews.PATH), it.entries.value.map { e -> NotifyPages.url(e.target) }) }
    }

    @Test fun withoutAChannelItIsOnTheNotificationsPage() = runBlocking {
        some()
        PlaylistNews.run(env, at(11))
        NotifyHistory.of(env).let { it.settle(); assertEquals("News about your playlists", it.entries.value.single().title) }
        assertEquals("the page still marks it as not seen", 3, PlaylistNotices.entries(env).count { !it.seen })
    }

    @Test fun theApiListsMarksAndDeletes() {
        some()
        val list = api("GET", "playlist-notices")["notices"]!!.jsonArray.map { it.jsonObject }
        assertEquals(setOf("watched", "swapped", "gone"), list.map { it["kind"]!!.jsonPrimitive.content }.toSet())
        val gone = list.first { it["kind"]!!.jsonPrimitive.content == "gone" }
        assertEquals(71, gone["counts"]!!.jsonObject["went"]!!.jsonPrimitive.int)
        assertEquals(PlaylistNotices.MAX_SONGS, gone["went"]!!.jsonArray.size)
        val swap = list.first { it["kind"]!!.jsonPrimitive.content == "swapped" }["swapped"]!!.jsonArray.single().jsonObject
        assertEquals(listOf("Song 5", "Song 6"), listOf("was", "now").map { swap[it]!!.jsonObject["title"]!!.jsonPrimitive.content })
        val id = gone["id"]!!.jsonPrimitive.content
        assertEquals(2, api("POST", "playlist-notices/seen", """{"id":"$id"}""")["unseen"]!!.jsonPrimitive.int)
        assertEquals(0, api("POST", "playlist-notices/seen")["unseen"]!!.jsonPrimitive.int)
        api("DELETE", "playlist-notices/$id")
        api("DELETE", "playlist-notices/$id", code = 404)
        assertEquals(2, api("GET", "playlist-notices")["notices"]!!.jsonArray.size)
        assertTrue("/playlist-notices" in api("GET", "openapi.json").toString())
    }

    @Test fun eachPersonOfASharedServerSeesOnlyTheirOwn() {
        some()
        val other = ServerEnv(tmp.newFolder("other"), Strings.load(null), "http://127.0.0.1")
        assertEquals(0, PlaylistNotices.entries(other).size)
        PlaylistNotices.put(other, Kind.WATCHED, "deezer", "w", "Other", came = listOf(t(1)))
        assertFalse(page(PlaylistNews.PATH).body().contains("Other"))
        assertEquals(3, PlaylistNotices.entries(env).size)
    }
}
