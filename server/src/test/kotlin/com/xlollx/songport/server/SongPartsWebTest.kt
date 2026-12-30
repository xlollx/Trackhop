package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PartsOffer
import com.xlollx.songport.sync.SongPart
import com.xlollx.songport.sync.SongParts
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** One song that is several tracks on the target, chosen on the server's pages, by the API and by the command line, as in the app. */
class SongPartsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    private lateinit var token: String
    private val whole = Track("spotifyW", "Lantern Street / Copper Rain", listOf("Marrowbrook"), "Thin Weather", 400_000)
    private val parts = listOf(Track("deezerP1", "Lantern Street", listOf("Marrowbrook"), "Thin Weather", 190_000), Track("deezerP2", "Copper Rain", listOf("Marrowbrook"), "Thin Weather", 210_000))
    private val key = "spotify:spotifyW>deezer"

    @Before fun start() {
        f = PhoneFixture(tmp.newFolder("data")).settled()
        token = Api.newToken(f.env)
        runBlocking {
            Providers.byId("spotify")!!.addTracks(f.env, "Road songs", listOf(whole))
            // Deezer has them, on another playlist.
            Providers.byId("deezer")!!.addTracks(f.env, "New this week", parts)
        }
        f.env.store.update { d -> d.copy(reports = d.reports.map { if (it.id == "r1") it.copy(unmatchedTracks = it.unmatchedTracks + whole) else it }) }
    }
    @After fun stop() = f.close()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun part(t: Track) = "part=" + enc(json.encodeToString(Track.serializer(), t))
    private fun onDeezer() = runBlocking { Providers.byId("deezer")!!.tracks(f.env, "Road songs") }.map { it.id }.filter { it.startsWith("deezerP") }
    private fun chosen() = f.env.store.data.reviewDecisions[key]?.tracks?.map { it.id }.orEmpty()
    private fun api(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build().send(
            HttpRequest.newBuilder(URI("${f.base}/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to json.parseToJsonElement(r.body()).jsonObject
    }

    @Test fun tickedInTheReviewsSearch() {
        val page = f.get("/syncs/road/review/r1/search?track=spotifyW&mode=resolve&q=" + enc("Marrowbrook - Lantern Street")).body()
        assertTrue(page, "data-id=\"deezerP1\"" in page && "Tick them in their order" in page && "id=\"parts\"" in page)
        assertTrue(page, "The tracks of this song, in order" in page && "# together (yours is 6:40)" in page && "Tick the next one too" in page)
        val r = f.post("/syncs/road/review/r1/resolve-parts", "track=spotifyW&${part(parts[0])}&${part(parts[1])}")
        assertTrue(r.headers().firstValue("Location").get(), "ok=" in r.headers().firstValue("Location").get())
        assertEquals(listOf("deezerP1", "deezerP2"), onDeezer())
        assertEquals(listOf("deezerP1", "deezerP2"), chosen())
        assertFalse(f.env.store.report("r1")!!.unmatchedTracks.any { it.id == "spotifyW" })
        // See matches and the saved matches show it as the one song it is.
        assertTrue("Lantern Street + Copper Rain" in f.get("/syncs/road/matches").body())
        assertTrue("Lantern Street + Copper Rain" in f.get("/tools/matches?q=lantern").body())
        val rows = f.get("/tools/matches?export=csv").body().lines().filter { "spotifyW" in it }
        assertEquals(listOf("1/2", "2/2"), rows.map { it.trim().substringAfterLast(',').trim('"') })
        assertTrue(rows[1], "Copper Rain" in rows[1])
    }

    @Test fun moreThanASongCanBeIsRefused() {
        val five = (1..5).joinToString("&") { part(parts[0].copy(id = "deezerP$it")) }
        val r = f.post("/syncs/road/review/r1/resolve-parts", "track=spotifyW&$five")
        assertTrue("err=" in r.headers().firstValue("Location").get())
        assertTrue(onDeezer().isEmpty() && chosen().isEmpty())
    }

    @Test fun tickedInSeeMatches() {
        val page = f.get("/syncs/road/matches/change?track=spotifyW&q=" + enc("Marrowbrook - Copper Rain")).body()
        assertTrue("data-id=\"deezerP2\"" in page && "value=\"choose-parts\"" in page)
        f.post("/syncs/road/matches", "action=choose-parts&track=spotifyW&${part(parts[0])}&${part(parts[1])}")
        assertEquals(listOf("deezerP1", "deezerP2"), chosen())
    }

    @Test fun tickedInToFix() {
        val rows = f.get("/tofix").body()
        val at = Regex("href=\"(/tofix\\?find=[^\"]*spotifyW[^\"]*)\"").find(rows)!!.groupValues[1].replace("&amp;", "&")
        val page = f.get(at + "&song=" + enc("Marrowbrook - Lantern Street")).body()
        assertTrue("data-id=\"deezerP1\"" in page)
        val r = f.post("/tofix", "action=pick&key=${enc(key)}&${part(parts[0])}&${part(parts[1])}")
        assertTrue("ok=" in r.headers().firstValue("Location").get())
        assertEquals(listOf("deezerP1", "deezerP2"), onDeezer())
        assertEquals(listOf("deezerP1", "deezerP2"), chosen())
        // One result's own button is the same form with one track.
        assertFalse(key in f.get("/tofix").body())
    }

    @Test fun byTheApi() {
        val (code, r) = api("POST", "runs/r1/review", """{"action": "pick", "tracks": ["spotifyW"], "chosen": ["Marrowbrook - Lantern Street", "Marrowbrook - Copper Rain"]}""")
        assertEquals(r.toString(), 200, code)
        assertEquals("Added Marrowbrook - Lantern Street + Marrowbrook - Copper Rain.", r["done"]!!.jsonPrimitive.content)
        assertEquals(listOf("deezerP1", "deezerP2"), onDeezer())
        assertEquals(400, api("POST", "runs/r1/review", """{"action": "pick", "tracks": ["spotify4"], "chosen": []}""").first)
        // What an app of before 2.6.0 sends is answered as it was: without the songs it could not read.
        fun given(a: JsonObject) = a["decisions"]!!.jsonArray.map { it.jsonObject }.filter { it["source"]!!.jsonPrimitive.content == "spotifyW" }
        assertTrue(given(api("POST", "syncs/road/decisions", """{"decisions": []}""").second).isEmpty())
        val now = given(api("POST", "syncs/road/decisions", """{"decisions": [], "parts": true}""").second).single()
        assertEquals(listOf("deezerP1", "deezerP2"), now["tracks"]!!.jsonArray.map { it.jsonPrimitive.content })
        // And its word, the first track alone, does not undo them.
        api("POST", "syncs/road/decisions", """{"decisions": [{"source": "spotifyW", "kind": "match", "track": "deezerP1", "at": ${System.currentTimeMillis()}}]}""")
        assertEquals(2, chosen().size)
        assertTrue("parts" in api("GET", "status").second["features"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(2, SongParts.of(f.env.store.data, key).size)
    }

    private fun offered() = f.env.store.offerParts(mapOf(key to PartsOffer(SongPart.of(whole), parts.map(SongPart::of), listOf(3, 4), 1)))

    @Test fun aProposalIsTakenInTheReviewAndInToFix() {
        offered()
        val page = f.get("/syncs/road/review/r1").body()
        assertTrue(page, "On Deezer this is 2 tracks" in page && "Thin Weather, tracks 3, 4 · 6:40 together (yours is 6:40)" in page && "Add both" in page && "Not this" in page)
        assertTrue("Add both" in f.get("/tofix").body())
        val r = f.post("/tofix", "action=together&offer=${enc(key)}")
        assertTrue(r.headers().firstValue("Location").get(), "ok=" in r.headers().firstValue("Location").get())
        assertEquals(listOf("deezerP1", "deezerP2"), onDeezer()); assertEquals(listOf("deezerP1", "deezerP2"), chosen())
        assertFalse("Add both" in f.get("/tofix").body())
        assertTrue("err=" in f.post("/syncs/road/review/r1/together", "offer=${enc(key)}").headers().firstValue("Location").get())
    }

    /** One that a run did by itself, its two tracks on Deezer: as [PartsOffers.applied] lists it. */
    private fun own() {
        offered(); f.post("/tofix", "action=together&offer=${enc(key)}")
        assertEquals(listOf("deezerP1", "deezerP2"), onDeezer())
        f.env.store.appliedOffers(mapOf(key to PartsOffer(SongPart.of(whole), parts.map(SongPart::of), listOf(3, 4), 1)), 1_700_000_000_000)
        f.env.store.addedForOffers(f.env.store.data.jobs.first { it.id == "road" }.target.playlistId!!, mapOf(key to listOf("deezerP1", "deezerP2")))
    }

    @Test fun oneDoneByItselfIsListedAndUndone() {
        assertFalse("own-parts" in f.get("/tools/matches").body())
        own()
        val page = f.get("/tools/matches").body()
        assertTrue(page, "Put together by itself" in page && "On Deezer this is 2 tracks" in page && "Undo" in page)
        assertFalse("own-parts" in f.get("/tools/matches?q=lantern").body())
        assertTrue("ok=" in f.post("/tools/matches", "undo-parts=${enc(key)}").headers().firstValue("Location").get())
        assertTrue(onDeezer().isEmpty()); assertTrue(chosen().isEmpty())
        assertFalse("own-parts" in f.get("/tools/matches").body())
        offered(); assertFalse("Add both" in f.get("/tofix").body())
    }

    @Test fun oneDoneByItselfByTheApi() {
        own()
        val o = api("GET", "matches/parts").second["parts"]!!.jsonArray.single().jsonObject
        assertEquals(key, o["key"]!!.jsonPrimitive.content); assertEquals(2, o["tracks"]!!.jsonArray.size)
        assertEquals(404, api("POST", "matches/parts/undo", """{"key": "x"}""").first)
        val (code, r) = api("POST", "matches/parts/undo", """{"key": "$key"}""")
        assertEquals(r.toString(), 200, code); assertEquals("2", r["removed"]!!.jsonPrimitive.content)
        assertTrue(onDeezer().isEmpty()); assertEquals(0, api("GET", "matches/parts").second["parts"]!!.jsonArray.size)
    }

    @Test fun alwaysAskMeIsASettingOnThePageAndInTheApi() {
        assertTrue("always ask me" in f.get("/settings").body())
        assertFalse(f.env.store.data.settings.askParts)
        f.post("/settings", "action=ask-parts&askParts=on"); assertTrue(f.env.store.data.settings.askParts)
        f.post("/settings", "action=ask-parts"); assertFalse(f.env.store.data.settings.askParts)
        assertEquals("true", api("PATCH", "settings", """{"askParts": true}""").second["askParts"]!!.jsonPrimitive.content)
        assertTrue(f.env.store.data.settings.askParts)
    }

    @Test fun notThisPutsItAway() {
        offered()
        f.post("/syncs/road/review/r1/not-together", "offer=${enc(key)}")
        assertFalse("Add both" in f.get("/syncs/road/review/r1").body())
        offered(); assertFalse("Add both" in f.get("/syncs/road/review/r1").body())
        assertTrue(onDeezer().isEmpty())
    }

    @Test fun aProposalByTheApi() {
        offered()
        val o = api("GET", "runs/r1/review").second["together"]!!.jsonArray.single().jsonObject
        assertEquals("false", o["merge"]!!.jsonPrimitive.content); assertEquals(2, o["tracks"]!!.jsonArray.size)
        assertEquals(400, api("POST", "runs/r1/review", """{"action": "together", "key": "x"}""").first)
        val (code, r) = api("POST", "runs/r1/review", """{"action": "together", "key": "${o["key"]!!.jsonPrimitive.content}"}""")
        assertEquals(r.toString(), 200, code); assertEquals(listOf("deezerP1", "deezerP2"), onDeezer())
        assertEquals(0, r["review"]!!.jsonObject["together"]!!.jsonArray.size)
    }
}
