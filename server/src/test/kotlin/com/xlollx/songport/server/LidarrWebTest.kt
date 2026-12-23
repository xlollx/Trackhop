package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

private const val BEATLES = "b10bbbfc-cf9e-42e0-be17-e2c3e1d2600d"
private const val SABBATH = "5182c1d9-c7d2-4dad-afa0-ccfeada921a8"
private const val JUDE = "11111111-aaaa-aaaa-aaaa-111111111111"
private const val PARANOID = "22222222-aaaa-aaaa-aaaa-222222222222"
private const val KEY = "lidarr-key-4f9c2a71d3"

/**
 * A Lidarr on a local port, as far as Send to Lidarr needs it: Black Sabbath is there (its album Paranoid
 * not monitored), The Beatles are not (they are added, with their single). Every request is written down.
 */
private class StubLidarr(private val key: String) {
    class Seen(val method: String, val path: String, val query: String, val body: String, val key: String?)

    val seen: MutableList<Seen> = Collections.synchronizedList(ArrayList())
    private val monitored = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
    @Volatile private var beatlesAdded = false
    /** False: Lidarr is still setting The Beatles up, their albums are not there yet. */
    @Volatile var albumsReady = true
    /** Whether the metadata profile lets Singles in (Lidarr's default "Standard" does not). */
    @Volatile var singles = true

    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { ex -> runCatching { handle(ex) }.onFailure { reply(ex, 500, "{}") } }
        start()
    }
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    fun stop() = server.stop(0)

    fun writes() = seen.filter { it.method != "GET" }
    fun count(method: String, path: String) = seen.count { it.method == method && it.path == path }
    fun clear() = seen.clear()

    private fun artist(id: Int, mbid: String, name: String) = """{"id":$id,"foreignArtistId":"$mbid","artistName":"$name","monitored":true}"""

    private fun reply(ex: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
    }

    private fun handle(ex: HttpExchange) {
        val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
        val method = ex.requestMethod
        val path = ex.requestURI.path
        val query = ex.requestURI.rawQuery.orEmpty()
        val given = ex.requestHeaders.getFirst("X-Api-Key")
        seen += Seen(method, path, query, body, given)
        if (given != key) return reply(ex, 401, """{"message":"Unauthorized"}""")
        when {
            method == "GET" && path == "/api/v1/system/status" -> reply(ex, 200, """{"version":"2.1.0"}""")
            method == "GET" && path == "/api/v1/qualityprofile" -> reply(ex, 200, """[{"id":1,"name":"Any"}]""")
            method == "GET" && path == "/api/v1/metadataprofile" -> reply(ex, 200,
                """[{"id":1,"name":"${if (singles) "Albums and singles" else "Standard"}","primaryAlbumTypes":[{"albumType":{"id":0,"name":"Album"},"allowed":true},{"albumType":{"id":1,"name":"Single"},"allowed":$singles}]}]""")
            method == "GET" && path == "/api/v1/rootfolder" -> reply(ex, 200, """[{"path":"/music"}]""")
            method == "GET" && path == "/api/v1/artist" ->
                reply(ex, 200, listOfNotNull(artist(7, SABBATH, "Black Sabbath"), artist(101, BEATLES, "The Beatles").takeIf { beatlesAdded }).joinToString(",", "[", "]"))
            method == "GET" && path.startsWith("/api/v1/artist/") && path != "/api/v1/artist/lookup" ->
                reply(ex, 200, if (path.endsWith("/7")) artist(7, SABBATH, "Black Sabbath") else artist(101, BEATLES, "The Beatles"))
            method == "GET" && path == "/api/v1/artist/lookup" -> {
                val term = URLDecoder.decode(query, "UTF-8").substringAfter("term=")
                reply(ex, 200, if (term == "lidarr:$BEATLES") """[{"id":0,"artistName":"The Beatles","foreignArtistId":"$BEATLES","addOptions":null}]""" else "[]")
            }
            method == "POST" && path == "/api/v1/artist" -> { beatlesAdded = true; reply(ex, 201, artist(101, BEATLES, "The Beatles")) }
            method == "GET" && path == "/api/v1/album" -> {
                val artistId = query.substringAfter("artistId=").substringBefore('&').toInt()
                if (artistId != 7 && !albumsReady) return reply(ex, 200, "[]")
                val (id, group, title) = if (artistId == 7) Triple(71, PARANOID, "Paranoid") else Triple(1001, JUDE, "Hey Jude")
                reply(ex, 200, """[{"id":$id,"foreignAlbumId":"$group","title":"$title","monitored":${monitored[id] == true}}]""")
            }
            method == "PUT" && path == "/api/v1/album/monitor" -> {
                val json = Json.parseToJsonElement(body).jsonObject
                val on = json["monitored"]!!.jsonPrimitive.booleanOrNull == true
                json["albumIds"]!!.jsonArray.forEach { monitored[it.jsonPrimitive.int] = on }
                reply(ex, 202, "[]")
            }
            method == "POST" && path == "/api/v1/command" -> reply(ex, 201, """{"id":1,"name":"AlbumSearch","status":"queued"}""")
            else -> reply(ex, 404, "{}")
        }
    }
}

/** An address that only redirects, to [target] with a query that must never be shown: what is asked of it is written down. */
private class Redirector(private val code: Int, private val target: String) {
    class Seen(val method: String, val path: String, val key: String?)

    val seen: MutableList<Seen> = Collections.synchronizedList(ArrayList())
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { ex ->
            ex.requestBody.readBytes()
            seen += Seen(ex.requestMethod, ex.requestURI.path, ex.requestHeaders.getFirst("X-Api-Key"))
            ex.responseHeaders.add("Location", target + ex.requestURI.path + "?token=never-shown")
            ex.sendResponseHeaders(code, -1)
            ex.close()
        }
        start()
    }
    val url: String get() = "http://127.0.0.1:${server.address.port}"

    fun stop() = server.stop(0)
}

/** Send to Lidarr: its settings (never showing the key), the page's card, the API's two calls and the automatic send, against a real server and a local Lidarr. */
class LidarrWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private lateinit var lidarr: StubLidarr
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        lidarr = StubLidarr(KEY)
    }

    @After fun stop() {
        server.stop(0)
        lidarr.stop()
    }

    // ------------------------------------------------------------------ helpers

    private class Answer(val code: Int, val text: String) {
        val obj: JsonObject get() = Json.parseToJsonElement(text).jsonObject
        override fun toString() = "$code $text"
    }

    private fun call(method: String, path: String, body: String? = null, auth: Boolean = true): Answer {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).apply { if (auth) header("Authorization", "Bearer $token") }
                .header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return Answer(res.statusCode(), res.body())
    }

    private fun page(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun form(path: String, vararg fields: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** Where a form went, and what the page said there (ok= or err=). */
    private fun HttpResponse<String>.location(): String = headers().firstValue("Location").orElse("")
    private fun HttpResponse<String>.said(): String = location().substringAfter('?', "").split('&').firstOrNull { it.startsWith("ok=") || it.startsWith("err=") }
        ?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private fun JsonObject.n(k: String) = this[k]!!.jsonPrimitive.int
    private fun JsonObject.counts() = this["counts"]!!.jsonObject

    /** Lidarr's address and key saved, as the settings call takes them (with a trailing slash, as people paste it). */
    private fun connect(auto: Boolean = false, vararg more: Pair<String, String>) {
        val body = buildJsonObject {
            put("lidarrUrl", lidarr.url + "/")
            put("lidarrApiKey", KEY)
            if (auto) put("lidarrAutoSend", true)
            more.forEach { (k, v) -> put(k, v) }
        }
        val saved = call("PATCH", "settings", body.toString())
        assertEquals(saved.toString(), 200, saved.code)
    }

    /** Two songs missing on the person's Jellyfin (a Deezer playlist's), and what MusicBrainz said of them: asked here once, never by the code under test. */
    private fun missing() {
        fun t(id: String, title: String, artist: String, album: String) = Track(id, title, listOf(artist), album = album, durationMs = 180_000)
        env.store.update { d ->
            d.copy(
                jobs = listOf(SyncJob("a", "To Jellyfin", PlaylistRef("deezer", "p", "P"), PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(SyncReport("ra", "a", "To Jellyfin", 1_780_000_000_000, 10, sourceCount = 5,
                    unmatchedTracks = listOf(t("1", "Hey Jude", "The Beatles", "Hey Jude"), t("2", "Paranoid", "Black Sabbath", "Paranoid")))),
            )
        }
        runBlocking { LidarrSend.plan(env, wants(), lookup = ::musicBrainz) }
    }

    private fun wants() = Wanted.list(env, env.store.data, Wanted.Filter())

    private fun musicBrainz(w: Wanted.Want): List<LidarrSend.Recording> = when (w.title) {
        "Hey Jude" -> listOf(LidarrSend.Recording("rec-jude", w.title, listOf(BEATLES), listOf("The Beatles"), 180_000,
            listOf(LidarrSend.ReleaseGroup(JUDE, "Hey Jude", "Single", "1968-08-26", BEATLES)), exact = true))
        "Paranoid" -> listOf(LidarrSend.Recording("rec-paranoid", w.title, listOf(SABBATH), listOf("Black Sabbath"), 180_000,
            listOf(LidarrSend.ReleaseGroup(PARANOID, "Paranoid", "Album", "1970-09-18", SABBATH)), exact = true))
        else -> emptyList()
    }

    private fun taskPage(location: String): String {
        assertTrue(location, location.startsWith("/tools/task/"))
        repeat(150) {
            val body = page(location).body()
            if (!body.contains("refreshes by itself")) return body
            Thread.sleep(100)
        }
        fail("The task did not end: $location")
        return ""
    }

    /** The key is kept in the vault and nowhere else: not in the set-up file, the store, the lists or the logs. */
    private fun assertTheKeyIsOnlyInTheVault() {
        data.walkTopDown().filter { it.isFile && it.name != "tokens.json" }.forEach { f ->
            assertFalse("${f.path} holds the key", f.readBytes().toString(Charsets.ISO_8859_1).contains(KEY))
        }
        assertFalse(ConfigBackup.export(env, "test").contains(KEY))
        assertTrue("the log holds the key", Log.recent().none { it.contains(KEY) })
    }

    // ------------------------------------------------------------------ the API

    @Test fun theTwoCallsNeedTheApiToken() {
        missing()
        assertEquals(401, call("POST", "wanted/lidarr/send", "{}", auth = false).code)
        assertEquals(401, call("POST", "wanted/lidarr/test", "{}", auth = false).code)
        assertEquals(401, call("POST", "wanted/lidarr/send", """{"dryRun":true}""", auth = false).code)
        // A token opens them; the Lidarr list's own key (GET /wanted only) does not.
        val listKey = Api.listKey(env)!!
        assertEquals(401, call("POST", "wanted/lidarr/send?key=$listKey", """{"dryRun":true}""", auth = false).code)
        // They are POSTs: a GET is not a call.
        assertEquals(404, call("GET", "wanted/lidarr/send").code)
        assertEquals(404, call("PUT", "wanted/lidarr/test", "{}").code)
        assertEquals(404, call("POST", "wanted/lidarr/other", "{}").code)
        assertEquals(400, call("POST", "wanted/lidarr/send", "not json").code)
        assertTrue(lidarr.seen.isEmpty())
    }

    @Test fun aPreviewChangesNothingAndNeedsNoLidarr() {
        missing()
        val preview = call("POST", "wanted/lidarr/send", """{"dryRun":true}""")
        assertEquals(preview.toString(), 200, preview.code)
        assertEquals(true, preview.obj["dryRun"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(2, preview.obj.counts().n("songs"))
        assertEquals(2, preview.obj.counts().n("planned"))
        assertEquals(0, preview.obj.counts().n("monitored"))
        assertEquals(0, preview.obj.counts().n("artistsAdded"))
        val songs = preview.obj["songs"]!!.jsonArray.map { it.jsonObject }.associateBy { it.s("title") }
        assertEquals("planned", songs.getValue("Hey Jude").s("status"))
        assertEquals("The Beatles", songs.getValue("Hey Jude").s("artist"))
        assertEquals("Hey Jude", songs.getValue("Hey Jude")["album"]!!.jsonObject.s("title"))
        assertEquals("Single", songs.getValue("Hey Jude")["album"]!!.jsonObject.s("type"))
        assertEquals("Album", songs.getValue("Paranoid")["album"]!!.jsonObject.s("type"))
        assertEquals(BEATLES, songs.getValue("Hey Jude").s("artistMusicBrainzId"))
        // Nothing is remembered as sent, and a sync that has no songs says so.
        assertEquals(0, env.keyValues("lidarr_sent_albums").size)
        assertEquals(0, call("POST", "wanted/lidarr/send", """{"dryRun":true,"sync":"No such sync"}""").obj.counts().n("songs"))
        assertEquals(2, call("POST", "wanted/lidarr/send", """{"dryRun":true,"sync":"to jellyfin"}""").obj.counts().n("songs"))
        // The same, with no body at all (a script's plain POST is a real send: that one needs Lidarr).
        assertEquals(409, call("POST", "wanted/lidarr/send").code)
    }

    @Test fun aPreviewDoesNotCallLidarrEvenWhenItIsSetUp() {
        missing()
        connect()
        val preview = call("POST", "wanted/lidarr/send", """{"dryRun":true}""")
        assertEquals(preview.toString(), 200, preview.code)
        assertEquals(2, preview.obj.counts().n("planned"))
        assertTrue("a preview asks Lidarr nothing: " + lidarr.seen.map { it.method + " " + it.path }, lidarr.seen.isEmpty())
    }

    @Test fun sendingNeedsLidarrToBeSetUp() {
        missing()
        val refused = call("POST", "wanted/lidarr/send", "{}")
        assertEquals(refused.toString(), 409, refused.code)
        assertTrue(refused.text, refused.obj.s("error")!!.contains("lidarrUrl"))
        // The address alone is not enough: the key is needed too.
        assertEquals(200, call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}"}""").code)
        assertEquals(409, call("POST", "wanted/lidarr/send", "{}").code)
        assertEquals(409, call("POST", "wanted/lidarr/test", "{}").code)
        assertTrue(lidarr.seen.isEmpty())
    }

    @Test fun anAddressThatIsNotLidarrsIsRefused() {
        for (url in listOf("ftp://lidarr/x", "lidarr:8686", "//lidarr", "http://", "http:///x", "http://user:secret@lidarr:8686", "http://lidarr:8686/?apikey=1", "http://lidarr:8686/#x", "http://lid arr")) {
            val r = call("PATCH", "settings", """{"lidarrUrl":"$url"}""")
            assertEquals("$url: $r", 400, r.code)
            assertFalse(r.text, r.text.contains("secret"))
            val t = call("POST", "wanted/lidarr/test", """{"url":"$url","apiKey":"k"}""")
            assertEquals("$url: $t", 400, t.code)
        }
        val settings = call("GET", "settings").obj
        assertEquals("", settings.s("lidarrUrl"))
        assertEquals(false, settings["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        // https, an address with a port and a URL base are fine; a trailing slash is dropped.
        val ok = call("PATCH", "settings", """{"lidarrUrl":" https://music.example.org:8686/lidarr/ "}""")
        assertEquals(ok.toString(), 200, ok.code)
        assertEquals("https://music.example.org:8686/lidarr", ok.obj.s("lidarrUrl"))
    }

    @Test fun theKeyIsWriteOnly() {
        missing()
        connect(more = arrayOf("lidarrQualityProfile" to "Any", "lidarrMetadataProfile" to "Albums and singles", "lidarrRootFolder" to "/music"))
        val settings = call("GET", "settings")
        assertEquals(200, settings.code)
        assertEquals(lidarr.url, settings.obj.s("lidarrUrl"))
        assertEquals(true, settings.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertEquals("Any", settings.obj.s("lidarrQualityProfile"))
        assertEquals("Albums and singles", settings.obj.s("lidarrMetadataProfile"))
        assertEquals("/music", settings.obj.s("lidarrRootFolder"))
        assertEquals(false, settings.obj["lidarrAutoSend"]!!.jsonPrimitive.booleanOrNull)
        assertNull("there is no field that could hold the key", settings.obj["lidarrApiKey"])
        assertFalse(settings.text, settings.text.contains(KEY))
        // Not in what a change answers, in the page, in the other files of the data folder or in the plain set-up file.
        val changed = call("PATCH", "settings", """{"lidarrQualityProfile":"Any"}""")
        assertFalse(changed.text, changed.text.contains(KEY))
        assertEquals(true, changed.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertFalse(page("/tools/wanted").body().contains(KEY))
        assertFalse(page("/tools/api").body().contains(KEY))
        // Sending uses it, and still shows it nowhere: not in the answer, not in the log, not in the memory of what was sent.
        val sent = call("POST", "wanted/lidarr/send", "{}")
        assertEquals(sent.toString(), 200, sent.code)
        assertFalse(sent.text, sent.text.contains(KEY))
        assertTrue(lidarr.seen.isNotEmpty() && lidarr.seen.all { it.key == KEY })
        assertTheKeyIsOnlyInTheVault()
        // The read-only flag is no way to write or drop the key: settings sent back as they were read change nothing.
        val sentBack = call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrApiKeySet":false,"lidarrAutoSend":false}""")
        assertEquals(sentBack.toString(), 200, sentBack.code)
        assertEquals(true, sentBack.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(KEY, LidarrSettings.read(env).apiKey)
        assertEquals(KEY, call("PATCH", "settings", """{"lidarrApiKeySet":false}""").let { LidarrSettings.read(env).apiKey })
        // An empty key removes it.
        val removed = call("PATCH", "settings", """{"lidarrApiKey":""}""")
        assertEquals(false, removed.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(lidarr.url, removed.obj.s("lidarrUrl"))
        assertNull(env.tokens.get(LidarrSettings.VAULT)?.accessToken?.takeIf { it.isNotEmpty() })
    }

    @Test fun aSavedKeyIsNeverKeptForAnotherAddress() {
        connect()
        // Same address written another way: the key stays.
        assertEquals(true, call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}/"}""").obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        // Other settings do not touch it.
        assertEquals(true, call("PATCH", "settings", """{"lidarrRootFolder":"/music"}""").obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(true, call("PATCH", "settings", """{"theme":"dark"}""").obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        // Another address: the key stays behind, and so does the automatic send that needs it.
        call("PATCH", "settings", """{"lidarrAutoSend":true}""")
        val other = call("PATCH", "settings", """{"lidarrUrl":"http://other.example.org:8686"}""")
        assertEquals("http://other.example.org:8686", other.obj.s("lidarrUrl"))
        assertEquals(false, other.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(false, other.obj["lidarrAutoSend"]!!.jsonPrimitive.booleanOrNull)
        assertEquals("", env.tokens.get(LidarrSettings.VAULT)!!.accessToken)
        // With its own key the new address works.
        val again = call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrApiKey":"$KEY"}""")
        assertEquals(true, again.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        // Emptying the address empties the key; with nothing left, nothing is kept.
        val gone = call("PATCH", "settings", """{"lidarrUrl":"","lidarrRootFolder":""}""")
        assertEquals("", gone.obj.s("lidarrUrl"))
        assertEquals(false, gone.obj["lidarrApiKeySet"]!!.jsonPrimitive.booleanOrNull)
        assertNull(env.tokens.get(LidarrSettings.VAULT))
    }

    @Test fun theAutomaticSendNeedsTheAddressAndTheKeyAndIsOffByDefault() {
        assertEquals(false, call("GET", "settings").obj["lidarrAutoSend"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(400, call("PATCH", "settings", """{"lidarrAutoSend":true}""").code)
        assertEquals(400, call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrAutoSend":true}""").code)
        val on = call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrApiKey":"$KEY","lidarrAutoSend":true}""")
        assertEquals(on.toString(), 200, on.code)
        assertEquals(true, on.obj["lidarrAutoSend"]!!.jsonPrimitive.booleanOrNull)
        // The key taken away, the automatic send goes with it.
        assertEquals(false, call("PATCH", "settings", """{"lidarrApiKey":""}""").obj["lidarrAutoSend"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(200, call("PATCH", "settings", """{"lidarrAutoSend":false}""").code)
        // Nothing of the changes was kept when one was refused: the answer is all or nothing.
        val theme = call("GET", "settings").obj.s("theme")
        val newTheme = if (theme == "dark") "light" else "dark"
        val mixed = call("PATCH", "settings", """{"theme":"$newTheme","lidarrUrl":"ftp://x"}""")
        assertEquals(400, mixed.code)
        val after = call("GET", "settings")
        assertFalse(after.text, after.text.contains("ftp://"))
        assertEquals(theme, after.obj.s("theme"))
    }

    @Test fun theConnectionIsTestedWithTheSavedKeyOrOneGivenForItsAddress() {
        // Nothing saved, nothing given.
        assertEquals(409, call("POST", "wanted/lidarr/test", "{}").code)
        connect()
        val ok = call("POST", "wanted/lidarr/test", "{}")
        assertEquals(ok.toString(), 200, ok.code)
        assertEquals(true, ok.obj["ok"]!!.jsonPrimitive.booleanOrNull)
        assertEquals("2.1.0", ok.obj.s("version"))
        assertEquals("Any", ok.obj.s("qualityProfile"))
        assertEquals("Albums and singles", ok.obj.s("metadataProfile"))
        assertEquals(true, ok.obj["metadataAllowsSingles"]!!.jsonPrimitive.booleanOrNull)
        assertEquals("/music", ok.obj.s("rootFolder"))
        assertFalse(ok.text, ok.text.contains(KEY))
        assertEquals(lidarr.seen.size, lidarr.seen.count { it.key == KEY })
        // A wrong key is an answer, not an error of the call, and it does not repeat the key.
        val wrong = call("POST", "wanted/lidarr/test", """{"url":"${lidarr.url}","apiKey":"not-the-key-9"}""")
        assertEquals(wrong.toString(), 200, wrong.code)
        assertEquals(false, wrong.obj["ok"]!!.jsonPrimitive.booleanOrNull)
        assertTrue(wrong.text, wrong.obj.s("error")!!.contains("API key"))
        assertFalse(wrong.text, wrong.text.contains("not-the-key-9"))
        // Not reachable: said so, in words.
        val down = call("POST", "wanted/lidarr/test", """{"url":"http://127.0.0.1:1","apiKey":"k"}""")
        assertEquals(down.toString(), 200, down.code)
        assertEquals(false, down.obj["ok"]!!.jsonPrimitive.booleanOrNull)
        assertTrue(down.text, down.obj.s("error")!!.isNotBlank())
        // The saved key goes to the address it was saved with and to no other: another address needs a key of its own.
        val other = StubLidarr("other-key")
        try {
            val refused = call("POST", "wanted/lidarr/test", """{"url":"${other.url}"}""")
            assertEquals(refused.toString(), 400, refused.code)
            assertTrue(refused.text, refused.obj.s("error")!!.contains("apiKey"))
            assertTrue("nothing was sent there: " + other.seen.map { it.path }, other.seen.isEmpty())
            val given = call("POST", "wanted/lidarr/test", """{"url":"${other.url}","apiKey":"other-key"}""")
            assertEquals(given.toString(), 200, given.code)
            assertEquals(true, given.obj["ok"]!!.jsonPrimitive.booleanOrNull)
            assertTrue(other.seen.isNotEmpty() && other.seen.all { it.key == "other-key" })
            // What was tried is not saved.
            assertEquals(lidarr.url, call("GET", "settings").obj.s("lidarrUrl"))
        } finally {
            other.stop()
        }
        // The same address written another way is the same Lidarr: the saved key is used.
        assertEquals(true, call("POST", "wanted/lidarr/test", """{"url":"${lidarr.url}/"}""").obj["ok"]!!.jsonPrimitive.booleanOrNull)
    }

    @Test fun sendingAddsTheMissingArtistsAndMonitorsOnlyTheirAlbums() {
        missing()
        connect()
        val sent = call("POST", "wanted/lidarr/send", "{}")
        assertEquals(sent.toString(), 200, sent.code)
        val counts = sent.obj.counts()
        assertEquals(sent.text, 2, counts.n("songs"))
        assertEquals(sent.text, 2, counts.n("monitored"))
        assertEquals(1, counts.n("artistsAdded"))
        assertEquals(2, counts.n("albumsMonitored"))
        assertEquals(2, counts.n("albumsSearched"))
        assertEquals(listOf("The Beatles"), sent.obj["addedArtists"]!!.jsonArray.map { it.jsonObject.s("name") })
        assertEquals(0, sent.obj["errors"]!!.jsonArray.size)
        val songs = sent.obj["songs"]!!.jsonArray.map { it.jsonObject }.associateBy { it.s("title") }
        assertEquals("monitored", songs.getValue("Hey Jude").s("status"))
        assertEquals("1001", songs.getValue("Hey Jude").s("lidarrAlbumId"))
        assertEquals("71", songs.getValue("Paranoid").s("lidarrAlbumId"))
        // What Lidarr was told: one new artist (never Black Sabbath, which it has), one monitor call, one search.
        assertEquals(1, lidarr.count("POST", "/api/v1/artist"))
        val added = Json.parseToJsonElement(lidarr.seen.first { it.method == "POST" && it.path == "/api/v1/artist" }.body).jsonObject
        assertEquals(BEATLES, added.s("foreignArtistId"))
        assertEquals("/music", added.s("rootFolderPath"))
        assertEquals("none", added.s("monitorNewItems"))
        assertEquals(lidarr.seen.map { it.method + " " + it.path }.toString(), 1, lidarr.writes().count { it.path == "/api/v1/album/monitor" })
        val monitored = Json.parseToJsonElement(lidarr.writes().first { it.path == "/api/v1/album/monitor" }.body).jsonObject
        assertEquals(setOf(71, 1001), monitored["albumIds"]!!.jsonArray.map { it.jsonPrimitive.int }.toSet())
        assertEquals(1, lidarr.count("POST", "/api/v1/command"))
        assertTrue("an artist Lidarr has is never written: " + lidarr.seen.map { it.method + " " + it.path }, lidarr.writes().none { it.path.startsWith("/api/v1/artist/") })
        assertEquals(lidarr.url, env.keyValues("lidarr_sent_albums")["@instance"])
        // Sent once: the next call has nothing new, and Lidarr hears nothing.
        lidarr.clear()
        val again = call("POST", "wanted/lidarr/send", "{}")
        assertEquals(again.toString(), 200, again.code)
        assertEquals(0, again.obj.counts().n("songs"))
        assertTrue(lidarr.writes().isEmpty())
        // research: the albums are searched again, not changed.
        val researched = call("POST", "wanted/lidarr/send", """{"research":true}""")
        assertEquals(researched.toString(), 200, researched.code)
        assertEquals(2, researched.obj.counts().n("already"))
        assertEquals(0, lidarr.writes().count { it.path == "/api/v1/album/monitor" })
        assertEquals(1, lidarr.count("POST", "/api/v1/command"))
        assertTheKeyIsOnlyInTheVault()
    }

    /**
     * A Spotify playlist's sync to Jellyfin as well: War Pigs only it misses, Paranoid the Deezer one misses too.
     * War Pigs is never looked up or sent (by the API, the page or after a sync) and each answer says so; Paranoid is.
     */
    @Test fun theSongsOnlyInSpotifyPlaylistsAreNeverSent() {
        missing()
        fun t(id: String, title: String) = Track(id, title, listOf("Black Sabbath"), album = "Paranoid", durationMs = 180_000)
        env.store.update { d ->
            d.copy(
                jobs = d.jobs + SyncJob("s", "Spotify to Jellyfin", PlaylistRef("spotify_bridge@2", "q", "Q"), PlaylistRef("jellyfin", "u", "U")),
                reports = d.reports + SyncReport("rs", "s", "Spotify to Jellyfin", 1_780_000_000_000, 10, sourceCount = 4, unmatchedTracks = listOf(t("3", "War Pigs"), t("2", "Paranoid"))),
            )
        }
        val all = wants()
        assertEquals(all.toString(), 3, all.size)
        val warPigs = all.filter { it.title == "War Pigs" }
        assertTrue(LidarrSend.onlyFromSpotify(warPigs.single()))
        assertFalse(LidarrSend.onlyFromSpotify(all.single { it.title == "Paranoid" }))
        val line = "1 song only found in Spotify playlists was left out."

        // The preview: the API, its count and its note.
        val preview = call("POST", "wanted/lidarr/send", """{"dryRun":true}""")
        assertEquals(preview.toString(), 200, preview.code)
        assertEquals(2, preview.obj.counts().n("songs"))
        assertEquals(1, preview.obj.counts().n("leftOut"))
        assertEquals(line, preview.obj["notes"]!!.jsonArray.first().jsonPrimitive.content)
        assertFalse(preview.text, preview.text.contains("War Pigs"))
        val onlySpotify = call("POST", "wanted/lidarr/send", """{"dryRun":true,"sync":"Spotify to Jellyfin"}""").obj
        assertEquals("Paranoid is in a Deezer playlist too", listOf("Paranoid"), onlySpotify["songs"]!!.jsonArray.map { it.jsonObject.s("title") })
        assertEquals(1, onlySpotify.counts().n("leftOut"))

        // The page: the same line under the preview's and the send's heading.
        connect()
        lidarr.clear()
        val shown = taskPage(form("/tools/wanted", "action" to "lidarr-preview").location())
        assertTrue(shown, shown.contains("Preview, nothing was sent: 2 songs would be sent"))
        assertTrue(shown, shown.contains(line))
        assertFalse(shown, shown.contains("War Pigs"))
        val done = taskPage(form("/tools/wanted", "action" to "lidarr-send").location())
        assertTrue(done, done.contains("Sent to Lidarr: 1 artist added, 2 songs monitored and searched"))
        assertTrue(done, done.contains(line))
        assertFalse(done, done.contains("War Pigs"))
        val again = taskPage(form("/tools/wanted", "action" to "lidarr-send").location())
        assertTrue(again, again.contains("Nothing new to send: every other missing song was sent before") && again.contains(line))

        // After a sync: a new song only a Spotify playlist has starts nothing.
        connect(auto = true)
        lidarr.clear()
        assertNull(LidarrAuto.afterSync(env, warPigs))
        assertTrue(lidarr.seen.isEmpty())
        assertNull(env.keyValues("lidarr_sent_albums")[warPigs.single().id])
        assertTheKeyIsOnlyInTheVault()

        // Everything left out: said as such, never "sent before".
        val nothing = lidarrResultHtml(LidarrSend.Result(LidarrSend.Plan(), leftOut = 3), 3)
        assertTrue(nothing, nothing.contains("Nothing to send.") && nothing.contains("3 songs only found in Spotify playlists were left out."))
        assertFalse(nothing, nothing.contains("sent before"))
        assertFalse(lidarrResultHtml(LidarrSend.Result(LidarrSend.Plan()), 0).contains("Spotify"))
    }

    @Test fun aWrongKeyIsReportedAndNothingIsSent() {
        missing()
        call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrApiKey":"a-key-lidarr-does-not-know"}""")
        val sent = call("POST", "wanted/lidarr/send", "{}")
        assertEquals(sent.toString(), 200, sent.code)
        assertEquals(2, sent.obj.counts().n("failed"))
        assertTrue(sent.text, sent.obj["errors"]!!.jsonArray.any { it.jsonObject.s("subject") == "lidarr" && it.jsonObject.s("message")!!.contains("API key") })
        assertFalse(sent.text, sent.text.contains("a-key-lidarr-does-not-know"))
        assertTrue(lidarr.writes().isEmpty())
        // Nothing failed is remembered as sent: a corrected key sends them.
        call("PATCH", "settings", """{"lidarrApiKey":"$KEY"}""")
        assertEquals(2, call("POST", "wanted/lidarr/send", "{}").obj.counts().n("monitored"))
    }

    @Test fun anAddressThatRedirectsIsNeverFollowed() {
        missing()
        for (code in listOf(301, 302, 307, 308)) {
            val redirector = Redirector(code, lidarr.url)
            try {
                // Testing it: said, with where it leads and without the query; the Lidarr it leads to hears nothing.
                val t = call("POST", "wanted/lidarr/test", """{"url":"${redirector.url}","apiKey":"$KEY"}""")
                assertEquals("$code: $t", 200, t.code)
                assertEquals(false, t.obj["ok"]!!.jsonPrimitive.booleanOrNull)
                val said = t.obj.s("error")!!
                assertTrue("$code: $said", said.contains("redirects to ${lidarr.url}/api/v1/system/status (HTTP $code)"))
                assertFalse(said, said.contains("never-shown") || said.contains(KEY))
                // Saved, a send fails the same way: nothing is "added" or "searched", and Lidarr is never reached.
                call("PATCH", "settings", """{"lidarrUrl":"${redirector.url}","lidarrApiKey":"$KEY"}""")
                val sent = call("POST", "wanted/lidarr/send", "{}")
                assertEquals("$code: $sent", 200, sent.code)
                assertEquals(2, sent.obj.counts().n("failed"))
                assertEquals(0, sent.obj.counts().n("artistsAdded"))
                assertTrue(sent.text, sent.obj["errors"]!!.jsonArray.any { it.jsonObject.s("message")!!.contains("redirects to") })
                assertFalse(sent.text, sent.text.contains("never-shown") || sent.text.contains(KEY))
                // The page says it too.
                val flash = form("/tools/wanted", "action" to "lidarr-test", "url" to redirector.url, "key" to "").said()
                assertTrue("$code: $flash", flash.startsWith("err=Lidarr's address redirects to ${lidarr.url}/api/v1/system/status"))
                assertFalse(flash, flash.contains("never-shown"))
                assertTrue("$code: the Lidarr behind the redirect heard " + lidarr.seen.map { it.method + " " + it.path }, lidarr.seen.isEmpty())
                // The address saved is asked, with the key, and only to read.
                assertTrue(redirector.seen.isNotEmpty() && redirector.seen.all { it.method == "GET" && it.key == KEY })
            } finally {
                redirector.stop()
            }
        }
    }

    @Test fun theDefaultHttpFollowsNothingAndForwardsNothing() {
        val redirector = Redirector(302, lidarr.url)
        try {
            for (method in listOf("GET", "POST", "PUT")) {
                val body = if (method == "GET") null else """{"name":"AlbumSearch"}"""
                val r = runBlocking { LidarrHttp.Default.request(method, redirector.url + "/api/v1/command", mapOf("X-Api-Key" to KEY, "Accept" to "application/json"), body) }
                assertEquals(method, 302, r.code)
                assertEquals(method, lidarr.url + "/api/v1/command?token=never-shown", r.location)
            }
            // Followed, the POST and the PUT would have come back as a GET with the key: nothing reached the other address.
            assertTrue("it led to " + lidarr.seen.map { it.method + " " + it.path }, lidarr.seen.isEmpty())
            assertEquals(listOf("GET", "POST", "PUT"), redirector.seen.map { it.method })
        } finally {
            redirector.stop()
        }
    }

    // ------------------------------------------------------------------ after a sync

    @Test fun theAutomaticSendSendsOnlyTheNewSongsAndOnlyWhenTurnedOn() {
        missing()
        val all = wants()
        val jude = all.filter { it.title == "Hey Jude" }
        assertEquals(1, jude.size)
        // Off by default, and with nothing to send: no thread, no call.
        assertNull(LidarrAuto.afterSync(env, jude))
        connect()
        assertNull("connected but not asked for", LidarrAuto.afterSync(env, jude))
        assertTrue(lidarr.seen.isEmpty())
        connect(auto = true)
        assertNull("no new song", LidarrAuto.afterSync(env, emptyList()))
        assertTrue(lidarr.seen.isEmpty())
        // On: the new song's album, in the background; the other song stays alone.
        val thread = LidarrAuto.afterSync(env, jude)!!
        thread.join(20_000)
        assertFalse(thread.isAlive)
        assertEquals("lidarr-send", thread.name)
        assertTrue(thread.isDaemon)
        assertEquals(1, lidarr.count("POST", "/api/v1/artist"))
        val monitored = Json.parseToJsonElement(lidarr.writes().first { it.path == "/api/v1/album/monitor" }.body).jsonObject
        assertEquals(listOf(1001), monitored["albumIds"]!!.jsonArray.map { it.jsonPrimitive.int })
        assertEquals(0, lidarr.seen.count { it.path == "/api/v1/album" && it.query.contains("artistId=7") })
        // The song the person had before stays for the button.
        assertEquals(1, call("POST", "wanted/lidarr/send", "{}").obj.counts().n("songs"))
        assertTheKeyIsOnlyInTheVault()
    }

    @Test fun anAutomaticSendThatFailsIsLoggedNotRaised() {
        missing()
        call("PATCH", "settings", """{"lidarrUrl":"http://127.0.0.1:1","lidarrApiKey":"$KEY","lidarrAutoSend":true}""")
        val thread = LidarrAuto.afterSync(env, wants().take(1))!!
        thread.join(30_000)
        assertFalse(thread.isAlive)
        assertTrue(lidarr.seen.isEmpty())
        assertTheKeyIsOnlyInTheVault()
    }

    @Test fun aSongLidarrWasNotReadyForIsSentAfterALaterSync() {
        missing()
        connect(auto = true)
        val jude = wants().filter { it.title == "Hey Jude" }
        lidarr.albumsReady = false
        val now = System.currentTimeMillis()
        LidarrAuto.afterSync(env, jude, now)!!.join(60_000)
        assertEquals("nothing to monitor yet", 0, lidarr.count("PUT", "/api/v1/album/monitor"))
        lidarr.albumsReady = true
        // The next sync finds nothing new: a minute later is too early, an hour later the song goes.
        assertNull(LidarrAuto.afterSync(env, emptyList(), now + 60_000))
        LidarrAuto.afterSync(env, emptyList(), now + LidarrAuto.RETRY_MS)!!.join(60_000)
        val monitored = Json.parseToJsonElement(lidarr.writes().single { it.path == "/api/v1/album/monitor" }.body).jsonObject
        assertEquals(listOf(1001), monitored["albumIds"]!!.jsonArray.map { it.jsonPrimitive.int })
        // Sent: nothing is left for another time.
        assertNull(LidarrAuto.afterSync(env, emptyList(), now + 3 * LidarrAuto.RETRY_MS))
        assertTheKeyIsOnlyInTheVault()
    }

    @Test fun aSongLeftForLaterThatIsNoLongerMissingIsForgotten() {
        missing()
        connect(auto = true)
        lidarr.albumsReady = false
        val now = System.currentTimeMillis()
        LidarrAuto.afterSync(env, wants().filter { it.title == "Hey Jude" }, now)!!.join(60_000)
        env.store.update { it.copy(reports = emptyList()) }
        lidarr.albumsReady = true
        LidarrAuto.afterSync(env, emptyList(), now + LidarrAuto.RETRY_MS)!!.join(60_000)
        assertEquals(0, lidarr.count("PUT", "/api/v1/album/monitor"))
        assertNull(LidarrAuto.afterSync(env, emptyList(), now + 3 * LidarrAuto.RETRY_MS))
    }

    // ------------------------------------------------------------------ the page

    @Test fun theCardIsOnThePageWithoutTheKey() {
        missing()
        val before = page("/tools/wanted").body()
        assertTrue(before, before.contains("""id="lidarr"""") && before.contains("Send to Lidarr"))
        // While it is new, the card says so: the pill the services in preview have, and a line asking to check the result.
        assertTrue(before, before.contains("""<h3>Send to Lidarr <span class="badge">preview</span></h3>""") && before.contains("This is new: please check the result in Lidarr and"))
        assertTrue(before.contains("""name="url"""") && before.contains("""type="password"""") && before.contains("""name="key""""))
        assertTrue(before.contains("""value="lidarr-test"""") && before.contains("""value="lidarr-preview"""") && before.contains("""value="lidarr-send""""))
        // The dry run's button is not called "Preview" next to the "preview" badge: it says what it does, and so does the line above it.
        assertTrue(before, before.contains("""<button class="secondary" name="action" value="lidarr-preview">Show what would be sent</button>"""))
        assertTrue(before, before.contains("<b>Show what would be sent</b> lists, for each song, the single or album it would send"))
        assertFalse(before, before.contains(">Preview</button>") || before.contains("<b>Preview</b>"))
        assertTrue("Send waits for the address and the key", Regex("""<button name="action" value="lidarr-send" disabled""").containsMatchIn(before))
        assertFalse(before.contains("Remove the saved key"))
        connect(auto = true, "lidarrQualityProfile" to "Any")
        val after = page("/tools/wanted").body()
        assertFalse(after.contains(KEY))
        assertTrue(after.contains("""value="${lidarr.url}""""))
        assertTrue(after.contains("Saved: leave empty to keep it") && after.contains("Remove the saved key"))
        assertTrue(after.contains("""name="auto" checked"""))
        assertTrue(after.contains("""value="Any""""))
        assertFalse(Regex("""<button name="action" value="lidarr-send" disabled""").containsMatchIn(after))
        // Also before the first sync to a server, to be set up in advance.
        env.store.update { it.copy(jobs = emptyList(), reports = emptyList()) }
        val empty = page("/tools/wanted").body()
        assertTrue(empty, empty.contains("None of your syncs goes to your own server yet") && empty.contains("""id="lidarr""""))
        assertFalse(empty.contains(KEY))
    }

    @Test fun theFormSavesTheSettingsAndKeepsOrDropsTheKey() {
        missing()
        // An address that is not Lidarr's, or an automatic send with nothing to send with, is said at once.
        val bad = form("/tools/wanted", "action" to "lidarr-save", "url" to "ftp://x", "key" to KEY)
        assertTrue(bad.said(), bad.said().startsWith("err="))
        assertFalse(bad.location().contains(KEY))
        val noKey = form("/tools/wanted", "action" to "lidarr-save", "url" to lidarr.url, "auto" to "on")
        assertTrue(noKey.said(), noKey.said().startsWith("err="))
        assertNull(env.tokens.get(LidarrSettings.VAULT))
        // Saved, with the key typed once.
        val saved = form("/tools/wanted", "action" to "lidarr-save", "url" to " ${lidarr.url}/ ", "key" to KEY, "quality" to "Any", "metadata" to "", "root" to "/music", "auto" to "on")
        assertEquals(303, saved.statusCode())
        assertTrue(saved.said(), saved.said().startsWith("ok=Saved"))
        assertTrue(saved.location(), saved.location().endsWith("#lidarr"))
        var c = LidarrSettings.read(env)
        assertEquals(LidarrSettings.Config(lidarr.url, KEY, "Any", "", "/music", true), c)
        assertFalse(saved.location(), saved.location().contains(KEY))
        // Saved again with the key field left empty: it stays.
        form("/tools/wanted", "action" to "lidarr-save", "url" to lidarr.url, "key" to "", "quality" to "Lossless", "root" to "", "auto" to "on")
        c = LidarrSettings.read(env)
        assertEquals(LidarrSettings.Config(lidarr.url, KEY, "Lossless", "", "", true), c)
        // Another address and no key: the key does not follow, and the automatic send needs it.
        val moved = form("/tools/wanted", "action" to "lidarr-save", "url" to "http://other.example.org:8686", "key" to "")
        assertTrue(moved.said(), moved.said().contains("Enter the API key"))
        assertEquals("", LidarrSettings.read(env).apiKey)
        assertFalse(LidarrSettings.read(env).auto)
        // Back at the first address with a key, then "remove the saved key".
        form("/tools/wanted", "action" to "lidarr-save", "url" to lidarr.url, "key" to KEY)
        assertEquals(KEY, LidarrSettings.read(env).apiKey)
        form("/tools/wanted", "action" to "lidarr-save", "url" to lidarr.url, "key" to "", "clearkey" to "on")
        assertEquals("", LidarrSettings.read(env).apiKey)
        assertEquals(lidarr.url, LidarrSettings.read(env).url)
        // Everything emptied: nothing is kept.
        form("/tools/wanted", "action" to "lidarr-save", "url" to "", "key" to "")
        assertNull(env.tokens.get(LidarrSettings.VAULT))
        assertTheKeyIsOnlyInTheVault()
    }

    @Test fun theConnectionIsTestedFromThePage() {
        missing()
        val none = form("/tools/wanted", "action" to "lidarr-test", "url" to "", "key" to "")
        assertTrue(none.said(), none.said().startsWith("err="))
        val ok = form("/tools/wanted", "action" to "lidarr-test", "url" to lidarr.url, "key" to KEY)
        assertTrue(ok.said(), ok.said().startsWith("ok=Connected to Lidarr 2.1.0"))
        assertTrue(ok.said(), ok.said().contains("Any") && ok.said().contains("/music"))
        assertFalse(ok.location().contains(KEY))
        // It saved what it tested.
        assertEquals(KEY, LidarrSettings.read(env).apiKey)
        // A key Lidarr does not accept: said, without the key.
        val wrong = form("/tools/wanted", "action" to "lidarr-test", "url" to lidarr.url, "key" to "not-accepted-77")
        assertTrue(wrong.said(), wrong.said().startsWith("err=") && wrong.said().contains("API key"))
        assertFalse(wrong.location().contains("not-accepted-77"))
    }

    @Test fun aProfileWithoutSinglesIsSaidWhenTheConnectionIsTested() {
        lidarr.singles = false
        val said = form("/tools/wanted", "action" to "lidarr-test", "url" to lidarr.url, "key" to KEY).said()
        assertTrue(said, said.startsWith("ok=Connected") && said.contains("\"Standard\"") && said.contains("leaves out Singles and EPs"))
        val api = call("PATCH", "settings", """{"lidarrUrl":"${lidarr.url}","lidarrApiKey":"$KEY"}""").let { call("POST", "wanted/lidarr/test", "{}") }
        assertEquals(false, api.obj["metadataAllowsSingles"]!!.jsonPrimitive.booleanOrNull)
        assertEquals("Standard", api.obj.s("metadataProfile"))
        // The page says it before anything is tried, too.
        assertTrue(page("/tools/wanted").body().contains("(Standard) leaves out Singles and EPs"))
    }

    @Test fun thePageShowsAPreviewThenSends() {
        missing()
        connect()
        lidarr.clear()
        val preview = form("/tools/wanted", "action" to "lidarr-preview")
        assertEquals(303, preview.statusCode())
        val shown = taskPage(preview.location())
        assertTrue(shown, shown.contains("Preview, nothing was sent: 2 songs would be sent"))
        assertTrue(shown.contains("Would be sent") && shown.contains("The Beatles") && shown.contains("Hey Jude") && shown.contains("Black Sabbath") && shown.contains("Paranoid"))
        assertTrue(shown, shown.contains("Single") && shown.contains("1968"))
        assertTrue("the preview asks Lidarr nothing", lidarr.seen.isEmpty())
        assertFalse(shown.contains(KEY))
        assertTrue(shown.contains("""href="/tools/wanted#lidarr""""))
        // Send: the same page, with what was done.
        val send = form("/tools/wanted", "action" to "lidarr-send")
        val done = taskPage(send.location())
        assertTrue(done, done.contains("Sent to Lidarr: 1 artist added, 2 songs monitored and searched"))
        assertTrue(done.contains("Monitored and searched") && done.contains("The Beatles"))
        assertFalse(done.contains(KEY))
        assertEquals(1, lidarr.count("POST", "/api/v1/artist"))
        assertEquals(1, lidarr.count("POST", "/api/v1/command"))
        // And again: nothing new.
        val nothing = taskPage(form("/tools/wanted", "action" to "lidarr-send").location())
        assertTrue(nothing, nothing.contains("Nothing new to send"))
        // A search again (the box ticked) goes through the albums once more.
        val research = taskPage(form("/tools/wanted", "action" to "lidarr-send", "research" to "on").location())
        assertTrue(research, research.contains("2 already monitored"))
        assertEquals(2, lidarr.count("POST", "/api/v1/command"))
        assertTheKeyIsOnlyInTheVault()
    }

    @Test fun sendingFromThePageNeedsLidarrButAPreviewDoesNot() {
        missing()
        val refused = form("/tools/wanted", "action" to "lidarr-send")
        assertEquals(303, refused.statusCode())
        assertTrue(refused.said(), refused.said().startsWith("err=Save Lidarr"))
        val preview = form("/tools/wanted", "action" to "lidarr-preview", "sync" to "a")
        assertTrue(taskPage(preview.location()).contains("2 songs would be sent"))
        // A sync that holds no song: nothing to preview, said as such.
        val none = form("/tools/wanted", "action" to "lidarr-preview", "sync" to "nothing")
        assertTrue(taskPage(none.location()).contains("No song is missing on your server"))
        assertTrue(lidarr.seen.isEmpty())
    }

    @Test fun crossSiteFormsAreRefusedLikeEveryOtherForm() {
        val forged = client.send(
            HttpRequest.newBuilder(URI("$base/tools/wanted")).header("Authorization", basic).header("Origin", "http://evil.example")
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("action=lidarr-save&url=${URLEncoder.encode(lidarr.url, "UTF-8")}&key=$KEY")).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, forged.statusCode())
        assertNull(env.tokens.get(LidarrSettings.VAULT))
    }

    // ------------------------------------------------------------------ the docs and the other doors

    @Test fun theCallsAreInTheApiDescription() {
        val calls = ApiDocs.CALLS.map { it.method + " " + it.path }
        assertTrue(calls.contains("POST /wanted/lidarr/send") && calls.contains("POST /wanted/lidarr/test"))
        val settings = ApiDocs.CALLS.first { it.method == "PATCH" && it.path == "/settings" }
        for (k in LidarrSettings.KEYS) assertTrue("$k is documented", settings.body!!.contains(k) && settings.summary.contains(k))
        assertTrue(ApiDocs.CALLS.first { it.method == "GET" && it.path == "/settings" }.summary.contains("lidarrApiKeySet"))
        val send = ApiDocs.CALLS.first { it.path == "/wanted/lidarr/send" }
        for (k in listOf("dryRun", "research", "sync")) assertTrue(k, send.body!!.contains(k))
        val open = call("GET", "openapi.json", auth = false).text
        assertTrue(open.contains("/wanted/lidarr/send") && open.contains("/wanted/lidarr/test"))
    }

    /** It is new, so every place that offers it says "preview": the two API calls (in the description and in openapi.json) and the guides. */
    @Test fun theNewFeatureIsMarkedAsAPreviewEverywhere() {
        for (p in listOf("/wanted/lidarr/send", "/wanted/lidarr/test")) assertTrue(p, ApiDocs.CALLS.first { it.path == p }.summary.startsWith("Preview: "))
        val open = call("GET", "openapi.json", auth = false).text
        assertTrue(open.contains("Preview: send to Lidarr") && open.contains("Preview: test the connection to Lidarr"))
        // The guides (found when the tests run from the repository, as ApiCallsTest does for the API guide).
        fun guide(name: String) = listOf(File("../docs/guide/$name"), File("docs/guide/$name")).firstOrNull { it.isFile }?.readText()?.replace("\r\n", "\n")
        guide("docker.md")?.let { docker ->
            assertTrue(docker.contains("**Send to Lidarr (preview).** This is new: please check the result in Lidarr and"))
            for (p in listOf("send", "test")) assertTrue(p, docker.lines().first { it.startsWith("| `POST /api/v1/wanted/lidarr/$p`") }.contains("| Preview: "))
            // The dry run is named as the card's button says it, never "Preview" (that is the feature's badge).
            assertTrue(docker.contains("*Show what would be sent* (`dryRun`)") && !docker.contains("*Preview* (`dryRun`)"))
        }
        guide("cli.md")?.let { cli ->
            for (c in listOf("trackhop wanted lidarr-send", "send_missing_to_lidarr")) {
                val row = cli.lines().first { it.startsWith("| `$c") }
                assertTrue(row, row.contains("(preview)") && row.contains("This is new: please check the result in Lidarr and"))
            }
        }
        guide("missing-on-my-server.md")?.let { page ->
            assertTrue(page.contains("## Send the missing songs to your own Lidarr (preview)\n\nThis is new: please check the result in Lidarr and"))
            assertTrue(page.contains("**Show what would be sent** lists, for each song") && !page.contains("**Preview** lists"))
        }
    }
}
