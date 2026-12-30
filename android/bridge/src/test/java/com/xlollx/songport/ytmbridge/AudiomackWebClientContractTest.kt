package com.xlollx.songport.ytmbridge

import android.app.Application
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.xlollx.songport.ytmbridge.AudiomackWebClient.OAuth1

/**
 * Audiomack through audiomack.com's API, against a local mock server. The addresses and the shapes
 * of the answers follow the capture of 02/12/2026 (names only) and the site's scripts, with made-up
 * values: no real account, token, secret or song here. The signed calls were never tried against
 * the live service from here, so these tests pin what [AudiomackWebClient] sends (and that the
 * signature is the one OAuth 1.0a defines), not what Audiomack accepts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AudiomackWebClientContractTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var c: AudiomackWebClient
    private val otoken = "tok" + "a1B2".repeat(8)
    private val osecret = "sec" + "c3D4".repeat(8)
    // Invented: the site's real ones are read from its scripts at run time, never kept here.
    private val consumerKey = "test-web"
    private val consumerSecret = "test-consumer-secret-0123456789"

    @Before fun setUp() {
        BridgeMock.start()
        BridgeMock.fixed = { null }
        AudiomackWebClient.forgetAddresses()
        AudiomackWebClient.gapMs = 0
        AudiomackWebClient.retryWaitMs = 1
        app = RuntimeEnvironment.getApplication()
        AudiomackBridge.session.clear(app)
        AudiomackBridge.session.save(app, "otoken=$otoken; osecret=$osecret", "Listener")
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_KEY, consumerKey)
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_SECRET, consumerSecret)
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_AT, System.currentTimeMillis().toString())
        AudiomackBridge.session.put(app, AudiomackWebClient.SLUG, "listener")
        c = AudiomackWebClient(app)
    }

    @After fun tearDown() { BridgeMock.fixed = { null }; BridgeMock.stop(); AudiomackBridge.session.clear(app) }

    private fun call(i: Int): RecordedRequest = BridgeMock.calls[i]
    private fun RecordedRequest.q(name: String) = requestUrl!!.queryParameter(name)
    private fun RecordedRequest.form(): List<Pair<String, String>> = body.clone().readUtf8().split('&').filter { it.isNotEmpty() }
        .map { java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    /** The parameters of a recorded request as the signature covers them: the address's, then the form's. */
    private fun RecordedRequest.signedParams(): List<Pair<String, String>> {
        val u = requestUrl!!
        return u.queryParameterNames.flatMap { n -> u.queryParameterValues(n).map { n to it.orEmpty() } } + form()
    }

    /** What the signature of [r] must be, computed here from the invented secrets and the request as the mock saw it. */
    private fun expectedSignature(r: RecordedRequest): String {
        val u = r.requestUrl!!
        val base = "https://api.audiomack.com" + u.encodedPath
        return OAuth1.sign(r.method!!, base, r.signedParams().filter { it.first != OAuth1.SIGNATURE }, consumerSecret, osecret)
    }

    private fun song(id: Int, title: String, extra: String = "") =
        """{"id":$id,"title":"$title","artist":"Artist $id","featuring":"Guest A, Guest B","album":"Album $id","duration":"200","explicit":"no","released":"1623000000",
            "type":"song","url_slug":"song-$id","uploader":{"url_slug":"artist-$id","name":"Artist $id"}$extra}"""

    private fun playlist(id: Int, slug: String, title: String, count: Int, owner: String = "listener") =
        """{"id":$id,"title":"$title","url_slug":"$slug","track_count":$count,"private":"no","artist":{"id":"1","url_slug":"$owner","name":"Listener"}}"""

    // ---- the signature

    @Test fun theOAuth1SignatureMatchesTheSpecificationsExample() {
        // OAuth Core 1.0 appendix A.5.1 (the example RFC 5849 grew out of): HMAC-SHA1 over a GET with two query parameters.
        val params = listOf("file" to "vacation.jpg", "size" to "original") +
            OAuth1.params("dpf43f3p2l4k3l03", "nnch734d00sl2jdk", "kllo9940pd9333jh", 1191242096)
        assertEquals(
            "GET&http%3A%2F%2Fphotos.example.net%2Fphotos&file%3Dvacation.jpg%26oauth_consumer_key%3Ddpf43f3p2l4k3l03%26oauth_nonce%3Dkllo9940pd9333jh" +
                "%26oauth_signature_method%3DHMAC-SHA1%26oauth_timestamp%3D1191242096%26oauth_token%3Dnnch734d00sl2jdk%26oauth_version%3D1.0%26size%3Doriginal",
            OAuth1.baseString("GET", "http://photos.example.net/photos", params),
        )
        assertEquals("tR3+Ty81lMeYAr/Fid0kMTYa/WM=", OAuth1.sign("GET", "http://photos.example.net/photos", params, "kd94hf93k423kf44", "pfkkdhi9sl3r4s00"))
    }

    @Test fun theBaseStringIsRfc5849sOwnExample() {
        // RFC 5849 section 3.4.1.1: query and form parameters together, encoded, sorted by name then value.
        val params = listOf(
            "b5" to "=%3D", "a3" to "a", "c@" to "", "a2" to "r b",           // the query: b5=%3D%253D&a3=a&c%40=&a2=r%20b
            "c2" to "", "a3" to "2 q",                                           // the form: c2&a3=2+q
            "oauth_consumer_key" to "9djdj82h48djs9d2", "oauth_token" to "kkk9d7dh3k39sjv7",
            "oauth_signature_method" to "HMAC-SHA1", "oauth_timestamp" to "137131201", "oauth_nonce" to "7d8f3e4a",
        )
        assertEquals(
            "POST&http%3A%2F%2Fexample.com%2Frequest&a2%3Dr%2520b%26a3%3D2%2520q%26a3%3Da%26b5%3D%253D%25253D%26c%2540%3D%26c2%3D" +
                "%26oauth_consumer_key%3D9djdj82h48djs9d2%26oauth_nonce%3D7d8f3e4a%26oauth_signature_method%3DHMAC-SHA1%26oauth_timestamp%3D137131201%26oauth_token%3Dkkk9d7dh3k39sjv7",
            OAuth1.baseString("post", "http://example.com/request", params),
        )
    }

    @Test fun percentEncodingKeepsOnlyTheUnreservedCharacters() {
        assertEquals("a%20b%2Bc%2A~-._%2F%3D%26", OAuth1.pct("a b+c*~-._/=&"))
        assertEquals("%C3%A8", OAuth1.pct("è"))
    }

    @Test fun aSignatureWithoutATokenSecretEndsItsKeyWithAnEmptyOne() {
        val p = OAuth1.params("key", null, "n", 1)
        assertEquals(OAuth1.sign("GET", "https://x.example/a", p, "s", null), OAuth1.sign("GET", "https://x.example/a", p, "s", ""))
        assertFalse(p.any { it.first == "oauth_token" })
    }

    // ---- reading

    @Test fun everyCallIsSignedAndAReadCarriesEverythingInItsAddress() {
        BridgeMock.answer("""{"results":[${playlist(7001, "road-trip", "Road trip", 3)},${playlist(7002, "empty", "Empty", 0)}]}""")
        BridgeMock.answer("""{"results":[]}""")
        val list = c.playlists()
        assertEquals(listOf("7001", "7002"), list.map { it.id })
        assertEquals(listOf("Road trip", "Empty"), list.map { it.name })
        assertEquals(listOf(3, 0), list.map { it.count })
        val r = call(0)
        assertEquals("GET", r.method)
        assertEquals("api.audiomack.com", r.getHeader(BridgeMock.ORIGINAL_HOST))
        assertEquals("/v1/user/playlists/page/1", r.requestUrl!!.encodedPath)
        assertEquals("50", r.q("limit"))
        assertEquals(consumerKey, r.q("oauth_consumer_key"))
        assertEquals(otoken, r.q("oauth_token"))
        assertEquals("HMAC-SHA1", r.q("oauth_signature_method"))
        assertEquals("1.0", r.q("oauth_version"))
        assertEquals(32, r.q("oauth_nonce")!!.length)
        assertTrue(r.q("oauth_timestamp")!!.toLong() > 1_700_000_000)
        assertEquals(expectedSignature(r), r.q(OAuth1.SIGNATURE))
        // The token's secret and the consumer's never travel.
        assertFalse(r.requestUrl.toString().contains(osecret) || r.requestUrl.toString().contains(consumerSecret))
        assertEquals("/v1/user/playlists/page/2", call(1).requestUrl!!.encodedPath)
    }

    @Test fun aPlaylistIsReadByTheAddressItsListingGave() {
        BridgeMock.answer("""{"results":[${playlist(7001, "road-trip", "Road trip", 2)}]}""")
        BridgeMock.answer("""{"results":[]}""")
        BridgeMock.answer("""{"results":{"id":7001,"title":"Road trip","track_count":2,"tracks":[${song(9001, "One", ""","isrc":"INT002600001"""")},${song(9002, "Two")},{"title":"no id"},{"id":5,"type":"album","title":"An album"}]}}""")
        val t = c.tracks("7001")
        assertEquals(listOf("9001", "9002"), t.map { it.id })
        assertEquals("One", t[0].title)
        assertEquals(listOf("Artist 9001", "Guest A", "Guest B"), t[0].artists)
        assertEquals("Album 9001", t[0].album)
        assertEquals(200_000L, t[0].durationMs)
        assertEquals("INT002600001", t[0].isrc)
        assertEquals(false, t[0].explicit)
        assertEquals(2021, t[0].year)
        assertEquals("https://audiomack.com/artist-9001/song/song-9001", t[0].uri)
        assertNull(t[1].isrc)
        assertEquals("/v1/playlist/listener/road-trip", call(2).requestUrl!!.encodedPath)
    }

    @Test fun aPlaylistThatAnswersFewerSongsThanItListsIsNotReadAsWhole() {
        BridgeMock.answer("""{"results":{"id":7001,"track_count":3,"tracks":[${song(9001, "One")}]}}""")
        try { c.tracks("someone/a-list"); fail("a short list was returned as the whole") } catch (e: BridgeException) { assertTrue(e.message!!, e.message!!.contains("1 of")) }
    }

    @Test fun aPlaylistNamedByItsLinkIsReadWithoutAListing() {
        BridgeMock.answer("""{"results":{"id":7001,"track_count":1,"tracks":[${song(9001, "One")}]}}""")
        assertEquals(listOf("9001"), c.tracks("someone/a-list").map { it.id })
        assertEquals("/v1/playlist/someone/a-list", call(0).requestUrl!!.encodedPath)
        assertEquals(1, BridgeMock.calls.size)
    }

    @Test fun likedSongsAreTheFavouritesOfTheAccountReadPageByPageUntilNothingNew() {
        BridgeMock.answer("""{"results":[${song(1, "Fav 1", ""","isrc":"INT002600001"""")},${song(2, "Fav 2")}],"shuffle_seed":null}""")
        BridgeMock.answer("""{"results":[${song(3, "Fav 3")}]}""")
        BridgeMock.answer("""{"results":[${song(3, "Fav 3")}]}""")
        val t = c.liked()
        assertEquals(listOf("1", "2", "3"), t.map { it.id })
        assertEquals("INT002600001", t[0].isrc)
        assertEquals(200_000L, t[0].durationMs)
        assertEquals("/v1/artist/listener/favorites/page/1", call(0).requestUrl!!.encodedPath)
        assertEquals("/v1/artist/listener/favorites/page/3", call(2).requestUrl!!.encodedPath)
    }

    /** A later page with no results in it is not the end of the favourites: an error, never the first page alone. */
    @Test fun aLaterPageOfFavouritesWithNoResultsIsAnError() {
        BridgeMock.answer("""{"results":[${song(1, "Fav 1")},${song(2, "Fav 2")}]}""")
        BridgeMock.answer("{}")
        try { c.liked(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("page 2")) }
    }

    @Test fun theAccountsSlugIsAskedOnceAndKept() {
        AudiomackBridge.session.put(app, AudiomackWebClient.SLUG, null)
        BridgeMock.answer("""{"results":{"id":"42","name":"Listener","url_slug":"the-listener"}}""")
        BridgeMock.answer("""{"results":[]}""")
        assertEquals(emptyList<TrackDto>(), c.liked())
        assertEquals("/v1/user", call(0).requestUrl!!.encodedPath)
        assertEquals("/v1/artist/the-listener/favorites/page/1", call(1).requestUrl!!.encodedPath)
        assertEquals("the-listener", AudiomackBridge.session.get(app, AudiomackWebClient.SLUG))
    }

    @Test fun searchKeepsTheSongsOfAMixedAnswer() {
        BridgeMock.answer("""{"verified_artist":{"url_slug":"x"},"song_count":2,"results":[
            {"id":11,"type":"album","title":"An album","artist":"A"},${song(12, "Found")},{"id":13,"type":"playlist","title":"A list"},${song(12, "Found")},${song(14, "Other")}]}""")
        val r = c.search("found")
        assertEquals(listOf("12", "14"), r.map { it.id })
        val q = call(0)
        assertEquals("/v1/livesearch", q.requestUrl!!.encodedPath)
        assertEquals("found", q.q("q"))
        assertEquals(expectedSignature(q), q.q(OAuth1.SIGNATURE))
        assertEquals(emptyList<TrackDto>(), c.search("  "))
    }

    // ---- writing

    @Test fun creatingAPlaylistPostsItsFormAndSignsIt() {
        BridgeMock.answer("""{"id":7100,"type":"playlist","url_slug":"new-list","title":"New list","track_count":0,"private":"yes","artist":{"url_slug":"listener"}}""", 201)
        val p = c.create("New list", public = false)
        assertEquals("7100", p.id)
        assertEquals("New list", p.name)
        val r = call(0)
        assertEquals("POST", r.method)
        assertEquals("/v1/playlist", r.requestUrl!!.encodedPath)
        assertTrue(r.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals(mapOf("title" to "New list", "genre" to AudiomackWebClient.Wire.GENRE, "private" to "yes"), r.form().toMap())
        // The form is signed with the address's oauth_* parameters, and only those are in the address.
        assertNull(r.q("title"))
        assertEquals(expectedSignature(r), r.q(OAuth1.SIGNATURE))
        // The new playlist can be read at once: its address was remembered.
        BridgeMock.answer("""{"results":{"id":7100,"tracks":[]}}""")
        c.tracks("7100")
        assertEquals("/v1/playlist/listener/new-list", call(1).requestUrl!!.encodedPath)
    }

    @Test fun songsAreAddedOneByOneByTheirNumber() {
        BridgeMock.answer("", 201); BridgeMock.answer("", 201)
        c.add("7001", listOf("9001", "9002"))
        assertEquals(2, BridgeMock.calls.size)
        val r = call(0)
        assertEquals("POST", r.method)
        assertEquals("/v1/playlist/7001/track", r.requestUrl!!.encodedPath)
        assertEquals("9001", r.q("music_id"))
        assertEquals("9002", call(1).q("music_id"))
        assertEquals(expectedSignature(r), r.q(OAuth1.SIGNATURE))
    }

    /** A small Audiomack: one playlist, 7001, that holds [entries]; [longCode] and [shortCode] answer a removal when they refuse it. */
    private class Shelf(val entries: MutableList<String>, val longCode: Int? = null, val shortCode: Int? = null, val copies: Boolean = false, val readCode: Int = 200) {
        val asked = ArrayList<String>()
        fun answer(r: RecordedRequest): MockResponse {
            val path = r.requestUrl!!.encodedPath
            if (r.method == "GET") {
                asked += "read"
                if (path.startsWith("/v1/user/playlists")) return json(if (path.endsWith("/1")) """{"results":[{"id":7001,"title":"Mine","url_slug":"mine","artist":{"url_slug":"listener"}}]}""" else """{"results":[]}""")
                return json("""{"results":{"id":7001,"track_count":${entries.size},"tracks":[${entries.joinToString(",") { """{"id":$it,"title":"Song $it","artist":"A"}""" }}]}}""", readCode)
            }
            val long = path.startsWith("/v1/playlist/7001/track/")
            val song = if (long) path.substringAfterLast('/') else r.body.clone().readUtf8().substringAfter("music_id=")
            asked += (if (long) "long " else "short ") + song
            (if (long) longCode else shortCode)?.let { return json("""{"message":"refused"}""", it) }
            if (song !in entries) return json("""{"message":"not in this playlist"}""", 404)
            if (copies) entries.removeAll { it == song } else entries.remove(song)
            return MockResponse().setResponseCode(204)
        }
        private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)
    }

    private fun removing(shelf: Shelf, vararg ids: String): List<String> {
        BridgeMock.fixed = { shelf.answer(it) }
        return c.remove("7001", ids.toList())
    }

    @Test fun aSongIsRemovedAtItsOwnAddressAndThePlaylistIsReadBack() {
        val shelf = Shelf(mutableListOf("9001", "9002"))
        assertEquals(emptyList<String>(), removing(shelf, "9001"))
        assertEquals(listOf("9002"), shelf.entries)
        // The other way in is never asked once the first one said yes.
        assertEquals(listOf("long 9001"), shelf.asked.filter { it != "read" })
        assertEquals("read", shelf.asked.last())
        val r = BridgeMock.all.first { it.method == "DELETE" }
        assertEquals("/v1/playlist/7001/track/9001", r.requestUrl!!.encodedPath)
        assertEquals("", r.body.clone().readUtf8())
        assertEquals(expectedSignature(r), r.q(OAuth1.SIGNATURE))
    }

    @Test fun whereThatAddressIsRefusedTheSongGoesInTheForm() {
        for (code in listOf(404, 405, 422)) {
            BridgeMock.all.clear()
            val shelf = Shelf(mutableListOf("9001", "9002", "9003"), longCode = code)
            assertEquals(emptyList<String>(), removing(shelf, "9001", "9003"))
            assertEquals(listOf("9002"), shelf.entries)
            // The way that worked for the first song is the one asked first for the next.
            assertEquals(listOf("long 9001", "short 9001", "short 9003"), shelf.asked.filter { it != "read" })
            val r = BridgeMock.all.first { it.method == "DELETE" && it.requestUrl!!.encodedPath.endsWith("/track") }
            assertEquals(listOf("music_id" to "9001"), r.form())
            assertEquals(expectedSignature(r), r.q(OAuth1.SIGNATURE))
        }
    }

    @Test fun anotherRefusalIsNotTriedTheOtherWay() {
        val shelf = Shelf(mutableListOf("9001"), longCode = 500)
        try { removing(shelf, "9001"); fail() } catch (e: BridgeException) { assertTrue(e.message!!, "500" in e.message!!) }
        assertEquals(listOf("long 9001"), shelf.asked)
    }

    @Test fun refusedBothWaysIsAnErrorWhileTheSongIsStillThere() {
        val shelf = Shelf(mutableListOf("9001", "9002"), longCode = 422, shortCode = 422)
        try { removing(shelf, "9001", "9002"); fail() } catch (e: BridgeException) { assertEquals("Audiomack HTTP 422: refused", e.message) }
        assertEquals("the second song is not asked for", listOf("long 9001", "short 9001"), shelf.asked.filter { it != "read" })
    }

    @Test fun aSongAlreadyGoneIsNoError() {
        val shelf = Shelf(mutableListOf("9002", "9003"))
        assertEquals(emptyList<String>(), removing(shelf, "9001", "9002"))
        assertEquals(listOf("9003"), shelf.entries)
    }

    @Test fun aSongThatIsThereTwiceGoesWithBothItsCopies() {
        // One copy a call, or every copy at once: whichever Audiomack does, no copy stays and nothing else goes.
        for (all in listOf(false, true)) {
            val shelf = Shelf(mutableListOf("9001", "9002", "9001"), copies = all)
            assertEquals(emptyList<String>(), removing(shelf, "9001", "9001"))
            assertEquals(listOf("9002"), shelf.entries)
        }
    }

    @Test fun aSongAudiomackSaysItRemovedAndStillListsIsReported() {
        val stuck = Shelf(mutableListOf("9001", "9002"))
        BridgeMock.fixed = { r -> if (r.method == "DELETE" && r.requestUrl!!.encodedPath.endsWith("/9001")) { stuck.asked += "long 9001"; MockResponse().setResponseCode(204) } else stuck.answer(r) }
        assertEquals(listOf("9001"), c.remove("7001", listOf("9001", "9002")))
        assertEquals(listOf("9001"), stuck.entries)
        assertTrue("asked again a few times at most", stuck.asked.count { it == "long 9001" } <= 2)
    }

    @Test fun aPlaylistThatCannotBeReadBackDoesNotUndoTheAnswer() {
        val shelf = Shelf(mutableListOf("9001"), readCode = 500)
        assertEquals(emptyList<String>(), removing(shelf, "9001"))
        assertEquals(emptyList<String>(), shelf.entries)
    }

    @Test fun likingAndUnlikingPutAndDeleteTheFavourite() {
        BridgeMock.answer("", 204); BridgeMock.answer("", 204)
        c.like(listOf("9001"), on = true)
        c.like(listOf("9001"), on = false)
        assertEquals("PUT", call(0).method)
        assertEquals("DELETE", call(1).method)
        assertEquals("/v1/music/9001/favorite", call(0).requestUrl!!.encodedPath)
        assertEquals(expectedSignature(call(0)), call(0).q(OAuth1.SIGNATURE))
    }

    @Test fun aPlaylistIsDeletedByItsNumber() {
        BridgeMock.answer("", 204)
        c.delete("7001")
        assertEquals("DELETE", call(0).method)
        assertEquals("/v1/playlist/7001", call(0).requestUrl!!.encodedPath)
    }

    // ---- the session and the site's own values

    @Test fun anEndedSessionSaysToSignInAgain() {
        BridgeMock.answer("""{"errorcode":1038,"message":"Unauthorized"}""", 401)
        try { c.probe(); fail() } catch (e: BridgeException) { assertEquals(AudiomackWebClient.EXPIRED, e.message) }
        assertTrue(AudiomackWebClient.EXPIRED.contains("sign in again"))
        assertTrue(BridgeCore.sessionGone(AudiomackWebClient.EXPIRED))
    }

    @Test fun theSitesErrorCodeAloneIsAnEndedSessionToo() {
        BridgeMock.answer("""{"errorcode":1038,"message":"Unauthorized"}""", 200)
        try { c.probe(); fail() } catch (e: BridgeException) { assertEquals(AudiomackWebClient.EXPIRED, e.message) }
    }

    @Test fun withoutTheSessionCookiesItIsNotConnected() {
        AudiomackBridge.session.save(app, "otoken=only-one", null)
        try { c.probe(); fail() } catch (e: BridgeException) { assertEquals("not connected", e.message) }
        assertEquals(0, BridgeMock.calls.size)
    }

    @Test fun otherRefusalsKeepTheSitesWordsAndASlowDownIsSaid() {
        BridgeMock.answer("""{"message":"Playlist not found"}""", 404)
        try { c.delete("7001"); fail() } catch (e: BridgeException) { assertEquals("Audiomack HTTP 404: Playlist not found", e.message) }
        BridgeMock.answer("", 429)
        try { c.probe(); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("429")) }
    }

    @Test fun theConsumerValuesAreReadFromTheSitesScriptsAtRunTimeAndKept() {
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_KEY, null)
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_SECRET, null)
        val fresh = "fresh-secret-abcdef123456"
        BridgeMock.fixed = { r ->
            when {
                r.path == "/" -> MockResponse().setBody("""<html><script src="/_next/static/chunks/main-app-1.js"></script><script src="/_next/static/chunks/7919-abc.js"></script></html>""")
                r.path!!.endsWith("main-app-1.js") -> MockResponse().setBody("""var x=1;""")
                r.path!!.endsWith("7919-abc.js") -> MockResponse().setBody("""let o={APP_URL:"https://audiomack.com",API_CONSUMER_SECRET:"$fresh",API_CONSUMER_KEY:"fresh-key"};""")
                else -> null
            }
        }
        BridgeMock.answer("""{"results":{"id":"42","name":"Listener","url_slug":"listener"}}""")
        BridgeMock.answer("""{"results":{"id":"42","name":"Listener","url_slug":"listener"}}""")
        c.probe()
        val r = call(0)
        assertEquals("fresh-key", r.q("oauth_consumer_key"))
        assertEquals(OAuth1.sign("GET", "https://api.audiomack.com/v1/user", r.signedParams().filter { it.first != OAuth1.SIGNATURE }, fresh, osecret), r.q(OAuth1.SIGNATURE))
        // Kept next to the session: the next call does not read the site again.
        assertEquals("fresh-key", AudiomackBridge.session.get(app, AudiomackWebClient.CONSUMER_KEY))
        val pages = BridgeMock.all.size
        c.probe()
        assertEquals(pages + 1, BridgeMock.all.size)
    }

    @Test fun aSiteWithoutTheValuesInItsScriptsSaysTheAppNeedsAnUpdate() {
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_KEY, null)
        BridgeMock.fixed = { r -> if (r.path == "/") MockResponse().setBody("""<script src="/_next/static/chunks/a.js"></script>""") else MockResponse().setBody("nothing here") }
        try { c.probe(); fail() } catch (e: BridgeException) { assertTrue(e.message!!, e.message!!.contains("Trackhop needs an update")) }
    }

    @Test fun aRefusalMakesTheSitesValuesBeReadAgainOnceWhenTheyAreOld() {
        AudiomackBridge.session.put(app, AudiomackWebClient.CONSUMER_AT, "1000")
        BridgeMock.fixed = { r ->
            when {
                r.path == "/" -> MockResponse().setBody("""<script src="/_next/static/chunks/c.js"></script>""")
                r.path!!.endsWith("c.js") -> MockResponse().setBody("""{API_CONSUMER_KEY:"newer-key",API_CONSUMER_SECRET:"newer-secret-0123456789"}""")
                else -> null
            }
        }
        BridgeMock.answer("""{"message":"bad signature"}""", 401)
        BridgeMock.answer("""{"results":{"id":"42","name":"Listener","url_slug":"listener"}}""")
        assertEquals("Listener", c.probe())
        assertEquals("newer-key", call(1).q("oauth_consumer_key"))
    }

    // ---- parsing

    @Test fun theCookiesThatAreTheSessionAreFoundInAHeaderOrAnExport() {
        val s = AudiomackWebClient.sessionIn("a=1; otoken=t%2B1; osecret=s2; b=3")!!
        assertEquals("t+1", s.token)
        assertEquals("s2", s.secret)
        assertNull(AudiomackWebClient.sessionIn("otoken=t"))
        assertNull(AudiomackWebClient.sessionIn("osecret=s; otoken="))
        assertNull(AudiomackWebClient.sessionIn(null))
        assertTrue(AudiomackBridge.signedIn("otoken=t; osecret=s"))
        assertFalse(AudiomackBridge.signedIn("sid=1"))
    }

    @Test fun theSitesValuesAreFoundInItsMinifiedScript() {
        val js = """x;let o={APP_URL:"https://audiomack.com",API_PUBLIC_API_URL:"https://api.audiomack.com/v1",API_CONSUMER_SECRET:"abc123def456ghi789",API_CONSUMER_KEY:"web-k",APPLE:"1"};y"""
        assertEquals("web-k" to "abc123def456ghi789", AudiomackWebClient.consumerIn(js))
        assertNull(AudiomackWebClient.consumerIn("""{API_CONSUMER_KEY:"only-a-key"}"""))
        val html = """<script src="/_next/static/chunks/app/%5Blocale%5D/layout-1.js"></script><link href="/_next/static/css/x.css"><script src="/_next/static/chunks/7919-a.js"></script>
            "/_next/static/chunks/7919-a.js","/_next/static/chunks/webpack-b.js\"""""
        // Each once, the page's own (app/…) chunks last.
        assertEquals(listOf("/_next/static/chunks/7919-a.js", "/_next/static/chunks/webpack-b.js", "/_next/static/chunks/app/%5Blocale%5D/layout-1.js"), AudiomackWebClient.scriptsIn(html))
    }

    @Test fun theAccountsNameIsNeverAnAddress() {
        assertEquals("Listener", AudiomackWebClient.accountIn(AudiomackWebClient.userIn(com.xlollx.songport.ytmbridge.parseJson("""{"results":{"name":"Listener","url_slug":"l"}}"""))))
        assertEquals("l", AudiomackWebClient.accountIn(AudiomackWebClient.userIn(com.xlollx.songport.ytmbridge.parseJson("""{"name":"me@example.org","url_slug":"l"}"""))))
    }
}
