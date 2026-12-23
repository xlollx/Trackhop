package com.xlollx.songport.yandex

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.util.Collections

/**
 * The connector against a stand-in on this machine. Its answers were built by hand (see
 * resources/yandex/README.md), NOT recorded live: these tests say what the connector does with the
 * answers we expect, not that the service gives them.
 */
class YandexMusicProviderTest {
    private class Asked(val method: String, val path: String, val query: String?, val headers: Map<String, String>, val body: String)
    private class Answer(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

    private val token = "y0_" + "Test-token.not_a_real_one".repeat(2)
    private val asked: MutableList<Asked> = Collections.synchronizedList(ArrayList())
    private val answers = HashMap<String, (Asked) -> Answer>()
    private lateinit var server: HttpServer
    private val env = StandInEnv()
    private val p = YandexMusicProvider()
    private val oldBase = YandexMusicProvider.base

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val a = Asked(
                x.requestMethod, x.requestURI.path, x.requestURI.query,
                x.requestHeaders.entries.associate { it.key.lowercase() to it.value.joinToString() }, x.requestBody.readBytes().decodeToString(),
            )
            asked += a
            val r = answers[a.path]?.invoke(a) ?: Answer(404, """{"error": {"name": "not-found"}}""")
            r.headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
            val bytes = r.body.toByteArray()
            x.sendResponseHeaders(r.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            x.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        server.start()
        YandexMusicProvider.base = "http://127.0.0.1:${server.address.port}"
        YandexMusicProvider.gapMs = 0
        on("/account/status", file("status"))
        on("/users/7001/likes/tracks", """{"result": {"library": {"uid": 7001, "tracks": []}}}""")
    }

    /** Whatever a test did, only the documented reads were sent, and none said it was another app. */
    @After fun stop() {
        server.stop(0)
        YandexMusicProvider.base = oldBase
        YandexMusicProvider.gapMs = 250
        val reads = listOf(
            Regex("GET /account/status"), Regex("GET /users/\\d+/playlists/list"), Regex("GET /users/\\d+/likes/playlists"),
            Regex("GET /users/\\d+/playlists/\\d+"), Regex("GET /users/\\d+/likes/tracks"), Regex("POST /tracks"),
        )
        for (a in asked) {
            assertTrue("${a.method} ${a.path}", reads.any { it.matches("${a.method} ${a.path}") })
            assertTrue(a.headers.keys.toString(), a.headers.keys.none { "yandex" in it })
            if (a.method == "POST") assertTrue(a.body, a.body.startsWith("track-ids=") && '&' !in a.body)
        }
        assertFalse("the token in the log", env.lines.any { token in it })
        assertFalse("the account's number in the log", env.lines.any { "7001" in it })
    }

    private fun file(name: String) = javaClass.getResource("/yandex/$name.json")!!.readText()
    private fun on(path: String, body: String, code: Int = 200, headers: Map<String, String> = emptyMap()) { answers[path] = { Answer(code, body, headers) } }
    private fun signIn() = env.tokens.set(p.id, Tokens(accessToken = token, userId = "7001", userName = "Test"))
    private fun <T> run(block: suspend () -> T): T = runBlocking { block() }
    private fun failure(block: suspend () -> Unit): ProviderException =
        try { run(block); throw AssertionError("no error") } catch (e: ProviderException) { e }

    /** The ids asked for in a POST /tracks. */
    private fun ids(a: Asked): List<String> = URLDecoder.decode(a.body.removePrefix("track-ids="), "UTF-8").split(",")
    private fun song(id: String) = """{"id": "$id", "title": "Song $id", "artists": [{"name": "Artist"}], "albums": [], "durationMs": 1000, "available": true}"""
    /** Answers /tracks with every song asked for but [without]; in reverse, as an order of its own. */
    private fun songs(without: Set<String> = emptySet()) {
        answers["/tracks"] = { a -> Answer(200, """{"result": [${ids(a).map { it.substringBefore(':') }.filter { it !in without }.reversed().joinToString(",") { song(it) }}]}""") }
    }
    private fun rows(ids: Iterable<Int>, date: (Int) -> String? = { null }) =
        ids.joinToString(",") { i -> """{"id": $i, "albumId": ${i + 5000}${date(i)?.let { d -> """, "timestamp": "$d"""" } ?: ""}}""" }
    private fun playlist(declared: Int, ids: Iterable<Int>) = on("/users/7001/playlists/11", """{"result": {"kind": 11, "title": "x", "trackCount": $declared, "tracks": [${rows(ids)}]}}""")
    private fun likes(ids: Iterable<Int>, date: (Int) -> String?) = on("/users/7001/likes/tracks", """{"result": {"library": {"tracks": [${rows(ids, date)}]}}}""")

    // ------------------------------------------------------------------ Sign-in

    @Test fun signsInWithAPastedToken() {
        run { p.login(env, "", "", "  $token\n") }
        val t = env.tokens.get(p.id)!!
        assertEquals(token, t.accessToken)
        assertEquals("7001", t.userId)
        assertEquals("Тестовый Слушатель", t.userName)
        assertEquals(listOf("/account/status", "/users/7001/likes/tracks"), asked.map { it.path })
        assertTrue(asked.all { it.headers["authorization"] == "OAuth $token" && it.headers["accept"] == "application/json" })
    }

    @Test fun whatIsNotATokenIsNeverSent() {
        for (s in listOf("", "short", "https://example.org/#access_token=abcdefghijklmnopqrstuvwxyz", "two words that are long enough", "жетонжетонжетонжетонжетон")) {
            assertEquals(s, "yandex_not_a_token", failure { p.login(env, "", "", s) }.message)
        }
        assertTrue(asked.isEmpty())
    }

    @Test fun aWrongTokenIsNotSaved() {
        on("/account/status", """{"error": {"name": "session-expired", "message": "secret words"}}""", 401)
        assertEquals("yandex_token_refused", failure { p.login(env, "", "", token) }.message)
        // Answered as to nobody: an account with no number.
        on("/account/status", file("status_nobody"))
        assertEquals("yandex_token_refused", failure { p.login(env, "", "", token) }.message)
        assertNull(env.tokens.get(p.id))
    }

    @Test fun aTokenThatCannotReadMusicIsNotSaved() {
        on("/users/7001/likes/tracks", "{}", 403)
        assertEquals("yandex_token_refused", failure { p.login(env, "", "", token) }.message)
        assertNull(env.tokens.get(p.id))
    }

    @Test fun theDailyCheckTellsAnEndedTokenFromAnOutage() {
        assertEquals(KeepAlive.NOT_SIGNED_IN, run { p.keepAlive(env) })
        signIn()
        assertEquals(KeepAlive.RENEWED, run { p.keepAlive(env) })
        on("/account/status", "{}", 401)
        assertEquals(KeepAlive.EXPIRED, run { p.keepAlive(env) })
        on("/account/status", "{}", 451)
        assertEquals(KeepAlive.State.FAILED, run { p.keepAlive(env) }.state)
    }

    // ------------------------------------------------------------------ Playlists

    @Test fun listsOwnAndSavedPlaylistsOnce() {
        signIn()
        on("/users/7001/playlists/list", file("own_playlists"))
        on("/users/7001/likes/playlists", file("saved_playlists"))
        val l = run { p.playlists(env) }
        assertEquals(listOf("7001:11", "7001:12", "8002:3"), l.map { it.id })
        assertEquals(listOf("Осенняя дорога", "Kitchen", "Чужая подборка"), l.map { it.name })
        assertEquals(listOf(4, 0, 9), l.map { it.trackCount })
        assertEquals(listOf(true, true, false), l.map { it.ownedByMe })
        assertEquals(listOf<Boolean?>(false, true, true), l.map { it.isPublic })
        // Only an https cover.
        assertEquals(listOf("https://covers.example/a/400x400", null, null), l.map { it.imageUrl })
    }

    @Test fun ownPlaylistsStayWhenTheSavedOnesFail() {
        signIn()
        on("/users/7001/playlists/list", file("own_playlists"))
        on("/users/7001/likes/playlists", "{}", 500)
        assertEquals(listOf("7001:11", "7001:12"), run { p.playlists(env) }.map { it.id })
        assertTrue(env.lines.any { "saved playlists not read" in it })
    }

    // ------------------------------------------------------------------ Songs

    @Test fun readsAPlaylistInItsOrderWithItsRepeats() {
        signIn()
        on("/users/7001/playlists/11", file("playlist_mixed"))
        on("/tracks", file("songs_mixed"))
        val l = run { p.tracks(env, "7001:11") }
        assertEquals(listOf("501", "502", "0a1b2c3d-1111-2222-3333-444455556666", "501"), l.map { it.id })
        assertEquals("Мокрый асфальт (Live)", l[0].title)
        assertEquals(listOf("Группа Пример", "Second Voice"), l[0].artists)
        assertEquals("Дождь" to 2019, l[0].album to l[0].year)
        assertEquals(201_000L, l[0].durationMs)
        assertEquals(true, l[0].explicit)
        // The version is not said twice; a song that cannot be played now is kept, and marked.
        assertEquals("Northern Light (Remix)", l[1].title)
        assertEquals(listOf<Boolean?>(true, false, true, true), l.map { it.available })
        assertEquals(java.time.Instant.parse("2026-03-01T09:00:00Z").toEpochMilli(), l[0].addedAt)
        assertTrue(l.all { it.isrc == null })
        // Only the songs the playlist did not describe were asked for.
        assertEquals(listOf("502:902", "0a1b2c3d-1111-2222-3333-444455556666"), ids(asked.single { it.method == "POST" }))
    }

    @Test fun asksForSongsAHundredAtATime() {
        signIn()
        playlist(250, 1..250)
        songs()
        assertEquals((1..250).map { "$it" }, run { p.tracks(env, "7001:11") }.map { it.id })
        assertEquals(listOf(100, 100, 50), asked.filter { it.method == "POST" }.map { ids(it).size })
    }

    @Test fun likesComeNewestFirst() {
        signIn()
        // Listed in neither order; the zones differ, so the text of the dates would sort them wrong.
        likes((1..150).shuffled(java.util.Random(1))) { "2026-01-01T%02d:%02d:00+0%d:00".format(5 + it / 60, it % 60, 0) }
        songs()
        assertEquals((150 downTo 1).map { "$it" }, run { p.tracks(env, MusicProvider.LIKED_ID) }.map { it.id })
        assertEquals(2, asked.count { it.method == "POST" })
        assertEquals("if-modified-since-revision=0", asked.first { it.path.endsWith("/likes/tracks") }.query)
        likes(listOf(1, 2)) { if (it == 1) "2026-01-01T23:00:00+05:00" else "2026-01-01T20:00:00+00:00" }
        assertEquals(listOf("2", "1"), run { p.tracks(env, MusicProvider.LIKED_ID) }.map { it.id })
    }

    @Test fun likesKeepTheServicesOrderWhenADateIsMissing() {
        signIn()
        likes(listOf(3, 1, 2)) { if (it == 1) null else "2026-01-0${it}T00:00:00+00:00" }
        songs()
        assertEquals(listOf("3", "1", "2"), run { p.tracks(env, MusicProvider.LIKED_ID) }.map { it.id })
    }

    // ------------------------------------------------------------------ Never a part taken for the whole

    @Test fun aSongTheServiceSaysNothingAboutIsCounted() {
        signIn()
        likes(1..150) { "2026-01-01T00:00:00+00:00" }
        songs(without = setOf("7"))
        assertEquals(149, run { p.tracks(env, MusicProvider.LIKED_ID) }.size)
        val c = run { p.likedCount(env) }!!
        assertEquals(150, c.total)
        assertEquals(listOf("7"), c.skipped.map { it.id })
        assertTrue(c.whole(149))
        assertTrue(env.lines.any { "1 of 150 songs, left out: 7" in it })
    }

    @Test fun aListCutShortIsAnError() {
        signIn()
        songs()
        playlist(200, 1..100)
        assertEquals("yandex_incomplete(100,200)", failure { p.tracks(env, "7001:11") }.message)
        // An empty answer for a playlist that has songs.
        playlist(5, emptyList())
        assertEquals("yandex_incomplete(0,5)", failure { p.tracks(env, "7001:11") }.message)
        // The songs of a whole batch missing.
        playlist(150, 1..150)
        songs(without = (1..100).map { "$it" }.toSet())
        assertEquals("yandex_incomplete(50,150)", failure { p.tracks(env, "7001:11") }.message)
        likes(1..150) { null }
        assertEquals("yandex_incomplete(50,150)", failure { p.tracks(env, MusicProvider.LIKED_ID) }.message)
        assertNull(run { p.likedCount(env) })
    }

    @Test fun aFailedBatchFailsTheRead() {
        signIn()
        playlist(250, 1..250)
        songs()
        val good = answers["/tracks"]!!
        answers["/tracks"] = { a -> if (ids(a).first().startsWith("101:")) Answer(500, "{}") else good(a) }
        assertEquals("yandex_unexpected", failure { p.tracks(env, "7001:11") }.message)
    }

    @Test fun aListWithoutItsSongsIsAnError() {
        signIn()
        on("/users/7001/playlists/11", """{"result": {"kind": 11, "title": "Private name", "trackCount": 3}}""")
        assertEquals("yandex_unexpected", failure { p.tracks(env, "7001:11") }.message)
        // The names of the fields help to fix it; the values stay out of the log.
        assertTrue(env.lines.any { "fields: kind, title, trackCount" in it })
        assertFalse(env.lines.any { "Private name" in it })
        playlist(10_001, 1..10_001)
        assertEquals("yandex_too_long(10001,10000)", failure { p.tracks(env, "7001:11") }.message)
    }

    // ------------------------------------------------------------------ Errors

    @Test fun everyRefusalHasItsOwnPlainMessage() {
        signIn()
        val page = "<!doctype html><title>Are you a robot?</title>"
        val rows = listOf(
            Triple(401, "{}", "yandex_token_refused"), Triple(403, "{}", "yandex_token_refused"),
            Triple(451, "", "yandex_country"), Triple(451, page, "yandex_country"),
            Triple(404, "{}", "yandex_playlist_gone"),
            Triple(200, page, "yandex_check"), Triple(403, page, "yandex_check"),
            Triple(500, "oops", "yandex_unexpected"), Triple(500, page, "yandex_unexpected"),
            Triple(200, "not json", "yandex_unexpected"), Triple(200, "[]", "yandex_unexpected"), Triple(200, """{"other": 1}""", "yandex_unexpected"),
            Triple(200, """{"result": {"tracks": []}, "error": {"message": "secret words"}}""", "yandex_unexpected"),
        )
        for ((code, body, message) in rows) {
            on("/users/7001/playlists/11", body, code)
            val e = failure { p.tracks(env, "7001:11") }
            assertEquals("$code $body", message, e.message)
            assertEquals(if (code == 200 && message == "yandex_unexpected") 0 else code, e.code)
        }
        assertFalse(env.lines.any { "secret words" in it || "robot" in it })
        // An id of another service, or a path, never becomes a request.
        asked.clear()
        for (id in listOf("abc", "7001", "7001:11/change", "../7001:11")) assertEquals("yandex_playlist_gone", failure { p.tracks(env, id) }.message)
        assertTrue(asked.isEmpty())
    }

    @Test fun aLongPauseIsPassedOnToTheEngine() {
        signIn()
        on("/users/7001/playlists/11", "{}", 429, mapOf("Retry-After" to "60"))
        val e = failure { p.tracks(env, "7001:11") }
        assertEquals("yandex_busy (429, retry in 60 s)", e.message)
        assertEquals(429, e.code)
        assertEquals(1, asked.size)
    }

    @Test fun aShortPauseIsWaitedOut() {
        signIn()
        playlist(1, listOf(1))
        songs()
        val good = answers["/tracks"]!!
        var first = true
        answers["/tracks"] = { a -> if (first) { first = false; Answer(429, "{}", mapOf("Retry-After" to "1")) } else good(a) }
        assertEquals(listOf("1"), run { p.tracks(env, "7001:11") }.map { it.id })
    }

    // ------------------------------------------------------------------ Read only

    @Test fun nothingCanBeWritten() {
        signIn()
        val t = listOf(Track(id = "1", title = "x"))
        val writes: List<suspend () -> Any?> = listOf(
            { p.createPlaylist(env, "x", "") }, { p.addTracks(env, "7001:11", t) }, { p.addTracks(env, MusicProvider.LIKED_ID, t) },
            { p.addTracksReportingPresent(env, "7001:11", t) }, { p.removeTracks(env, "7001:11", t) }, { p.removeTracksReportingKept(env, "7001:11", t) },
            { p.reorderTracks(env, "7001:11", t, t) }, { p.replaceTracks(env, "7001:11", t) }, { p.setPlaylistCover(env, "7001:11", ByteArray(1)) },
            { p.renamePlaylist(env, "7001:11", "x") }, { p.deletePlaylist(env, "7001:11") }, { p.setPlaylistVisibility(env, "7001:11", true) },
            { p.setDescription(env, "7001:11", "x") }, { p.saveLyrics(env, t[0], "x", false) },
        )
        writes.forEachIndexed { i, w -> assertTrue("write $i", runCatching { run { w() } }.exceptionOrNull() is ProviderException) }
        assertTrue("a write sent a request", asked.isEmpty())
        assertFalse(p.canWrite || p.canCreatePlaylists || p.canRemoveTracks)
        assertTrue(p.experimental)
    }

    /** One place that sends, and no address in the source besides the reads. */
    @Test fun theSourceHasNoOtherRequest() {
        val src = java.io.File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertEquals(1, Regex("Http\\.send\\(").findAll(src).count())
        assertEquals(0, Regex("Http\\.(open|follow|client)|OkHttp|HttpURLConnection").findAll(src).count())
        val paths = Regex("\"(/[a-z][^\"]*)\"").findAll(src).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "/account/status", "/users/\${digits(uid)}/playlists/list", "/users/\${digits(uid)}/likes/playlists",
                "/users/\${digits(owner)}/playlists/\${digits(kind)}", "/users/\${digits(uid)}/likes/tracks?if-modified-since-revision=0", "/tracks",
            ),
            paths,
        )
        assertFalse(Regex("\"(PUT|PATCH|DELETE)\"").containsMatchIn(src))
    }

    /** Every text the connector names is in all 12 languages, with the same placeholders. */
    @Test fun theTextsAreInEveryLanguage() {
        val texts = java.io.File("src/texts").listFiles()!!.associate { d ->
            d.name to Regex("<string name=\"(\\w+)\">(.*)</string>").findAll(java.io.File(d, "strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        }
        assertEquals(12, texts.size)
        val english = texts.getValue("values")
        val holes = Regex("%\\d\\$[a-z]")
        for ((lang, t) in texts) {
            assertEquals(lang, english.keys, t.keys)
            for ((k, v) in t) assertEquals("$lang $k", holes.findAll(english.getValue(k)).map { it.value }.toSortedSet(), holes.findAll(v).map { it.value }.toSortedSet())
        }
        val src = java.io.File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertEquals(english.keys, Regex("\"(\\w*yandex_\\w+|\\w+_yandex)\"").findAll(src).map { it.groupValues[1] }.filter { it != YandexMusicProvider.SERVICE }.toSet())
    }
}

/** Just enough of an [Env]: tokens in memory, texts by their name, the log kept to be looked at. */
private class StandInEnv : Env {
    val lines: MutableList<String> = Collections.synchronizedList(ArrayList())
    override val dataDir = Files.createTempDirectory("trackhop-yandex").toFile().apply { deleteOnExit() }
    override val store = FileStore(dataDir)
    private val vault = HashMap<String, Tokens>()
    override val tokens = object : TokenVault {
        override fun get(providerId: String) = vault[providerId]
        override fun set(providerId: String, tokens: Tokens) { vault[providerId] = tokens }
        override fun clear(providerId: String) { vault.remove(providerId) }
    }
    override val redirectUri = ""
    override fun text(name: String, vararg args: Any) = name + if (args.isEmpty()) "" else args.joinToString(",", "(", ")")
    override fun log(tag: String, message: String) { lines += "[$tag] $message" }
    override fun startAuth(provider: MusicProvider, mode: AuthMode) = Unit
    override fun keyValues(name: String): KeyValues = object : KeyValues {
        private val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun set(key: String, value: String) { m[key] = value }
        override val size get() = m.size
        override fun clear() = m.clear()
    }
    override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? = null
}
