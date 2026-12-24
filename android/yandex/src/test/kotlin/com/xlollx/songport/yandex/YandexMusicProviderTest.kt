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
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.ServiceHosts
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.connectors
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { t -> Thread(t).apply { isDaemon = true } }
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
        // The robot check, as a 403: the token is still good.
        on("/account/status", "<html>Are you a robot?</html>", 403)
        assertEquals(KeepAlive.State.FAILED, run { p.keepAlive(env) }.state)
    }

    @Test fun anAccountWithNoLikesYetCanSignIn() {
        on("/users/7001/likes/tracks", """{"result": "no-updates"}""")
        run { p.login(env, "", "", token) }
        assertEquals("7001", env.tokens.get(p.id)!!.userId)
        // As a list to copy it stays an answer not understood, never "no songs".
        assertEquals("yandex_unexpected", failure { p.tracks(env, MusicProvider.LIKED_ID) }.message)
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
        assertEquals(1, p.leftOut(MusicProvider.LIKED_ID))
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

    /** Syncs side by side (a multi sync's targets) do not triple the requests of the moment: one list at a time. */
    @Test fun twoReadsAtOnceTakeTurns() {
        signIn()
        val now = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        playlist(150, 1..150)
        songs()
        val good = answers["/tracks"]!!
        answers["/tracks"] = { a -> most.accumulateAndGet(now.incrementAndGet(), ::maxOf); Thread.sleep(30); now.decrementAndGet(); good(a) }
        run { coroutineScope { List(3) { async(Dispatchers.Default) { p.tracks(env, "7001:11") } }.awaitAll() } }.forEach { assertEquals(150, it.size) }
        assertEquals(1, most.get())
    }

    /** The songs the engine must not take for removed: none in a whole list, and to the song in one a little short. */
    @Test fun aListALittleShortSaysByHowMuch() {
        signIn()
        songs()
        playlist(3, 1..3)
        assertEquals(3, run { p.tracks(env, "7001:11") }.size)
        assertEquals(0, p.leftOut("7001:11"))
        // The service counts three and gives one.
        playlist(3, listOf(1))
        run { p.tracks(env, "7001:11") }
        assertEquals(2, p.leftOut("7001:11"))
        // Gives three and knows nothing of one.
        playlist(3, 1..3)
        songs(without = setOf("2"))
        run { p.tracks(env, "7001:11") }
        assertEquals(1, p.leftOut("7001:11"))
        // The answer has no count: the one the list of playlists gave (own_playlists.json: 4).
        on("/users/7001/playlists/list", file("own_playlists"))
        run { p.playlists(env) }
        songs()
        on("/users/7001/playlists/11", """{"result": {"tracks": [${rows(1..2)}]}}""")
        run { p.tracks(env, "7001:11") }
        assertEquals(2, p.leftOut("7001:11"))
        p.disconnect(env)
        assertEquals(0, p.leftOut("7001:11"))
    }

    // ------------------------------------------------------------------ The source of a Mirror

    /** One run of a Mirror from [list] onto a target of ten songs, the first five of them alike on both sides. */
    private var targets = 0
    private fun mirror(list: String): Pair<SyncReport, Target> {
        signIn()
        // Each run on a target of its own: the engine remembers what the one before did.
        val target = Target("stand-in-${++targets}", (1..10).map { Track(id = "t$it", title = "Song $it", artists = listOf("Artist"), durationMs = 1000) })
        Providers.testDoubles = listOf(p, target)
        try {
            val job = SyncJob(id = target.id, name = "mirror", source = PlaylistRef(p.id, list, "x"), target = PlaylistRef(target.id, "t", "t"), mirrorRemovals = true)
            env.store.upsertJob(job)
            return run { SyncEngine(env).run(job, unattended = true) } to target
        } finally { Providers.testDoubles = emptyList() }
    }

    /** With a good answer the Mirror does its work: otherwise the test below would prove nothing. */
    @Test fun aWholeListIsMirrored() {
        on("/users/7001/playlists/list", """{"result": [{"kind": 11, "title": "x", "trackCount": 5}]}""")
        on("/users/7001/likes/playlists", """{"result": []}""")
        playlist(5, 1..5)
        songs()
        val (r, target) = mirror("7001:11")
        assertTrue(r.error, r.ok)
        assertEquals("${r.notes} ${env.lines}", (1..5).map { "t$it" }, target.songs.map { it.id })
        likes(1..5) { null }
        val (liked, other) = mirror(MusicProvider.LIKED_ID)
        assertEquals("${liked.error} ${liked.notes} ${env.lines}", (1..5).map { "t$it" }, other.songs.map { it.id })
    }

    /** Whatever the service answers, no song leaves the target unless a whole list says so. */
    @Test fun noStrangeAnswerTakesASongOffTheTarget() {
        // Two reads where the engine asks again; its three seconds between them are not waited here.
        val pause = Class.forName("com.xlollx.songport.sync.SyncEngineKt").let { c -> c.methods.first { it.name.startsWith("setShrinkRereadMs") } }
        pause.invoke(null, 0L)
        val page = "<!doctype html><html><body>Please confirm that you are not a robot</body></html>"
        val five = """[{"kind": 11, "title": "x", "trackCount": 5}]"""
        val whole = """{"result": {"kind": 11, "title": "x", "trackCount": 5, "tracks": [${rows(1..5)}]}}"""
        fun songsAs(answer: Answer) { answers["/tracks"] = { answer } }
        try {
            val strange: List<Pair<String, () -> Unit>> = listOf(
                "an empty list, counted empty" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 0, "tracks": []}}""") },
                "an empty list of five" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 5, "tracks": []}}""") },
                "an empty list with no count" to { on("/users/7001/playlists/11", """{"result": {"tracks": []}}""") },
                "a result without the list" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 5}}""") },
                "an empty result" to { on("/users/7001/playlists/11", """{"result": {}}""") },
                "no result" to { on("/users/7001/playlists/11", "{}") },
                "nothing at all" to { on("/users/7001/playlists/11", "") },
                "three of the five" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 5, "tracks": [${rows(1..3)}]}}""") },
                "one of the five" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 5, "tracks": [${rows(1..1)}]}}""") },
                "three songs with no count" to { on("/users/7001/playlists/11", """{"result": {"tracks": [${rows(1..3)}]}}""") },
                "rows that are not songs" to { on("/users/7001/playlists/11", """{"result": {"trackCount": 5, "tracks": [1, 2, 3, 4, 5]}}""") },
                "a page" to { on("/users/7001/playlists/11", page) },
                "a page, refused" to { on("/users/7001/playlists/11", page, 403) },
                "another country" to { on("/users/7001/playlists/11", page, 451) },
                "gone" to { on("/users/7001/playlists/11", "{}", 404) },
                "the songs' data missing for two" to { songs(without = setOf("2", "4")) },
                "the songs' data missing for all" to { songsAs(Answer(200, """{"result": []}""")) },
                "the songs' data without a list" to { songsAs(Answer(200, """{"result": {}}""")) },
                "a page for the songs' data" to { songsAs(Answer(200, page)) },
                "no country for the songs' data" to { songsAs(Answer(451, "")) },
                "no playlists listed, the list empty" to {
                    on("/users/7001/playlists/list", """{"result": []}""")
                    on("/users/7001/playlists/11", """{"result": {"kind": 11, "title": "x", "tracks": []}}""")
                },
                "every call another country" to { answers.keys.toList().forEach { on(it, "", 451) } },
                "every call a page" to { answers.keys.toList().forEach { on(it, page) } },
            )
            for ((what, set) in strange) {
                on("/users/7001/playlists/list", """{"result": $five}""")
                on("/users/7001/likes/playlists", """{"result": []}""")
                on("/users/7001/playlists/11", whole)
                songs()
                set()
                val (r, target) = mirror("7001:11")
                assertEquals("$what: ${r.error} ${r.notes}", 0, r.removed)
                assertTrue(what, target.songs.map { it.id }.containsAll((1..10).map { "t$it" }))
            }
            val likesAnswers = listOf(
                """{"result": {"library": {"tracks": []}}}""" to 200, """{"result": {"library": {}}}""" to 200, """{"result": "no-updates"}""" to 200,
                """{"result": {"library": {"tracks": [{}, {}]}}}""" to 200, "{}" to 200, page to 200, page to 403, "" to 451, "" to 500,
            )
            for ((body, code) in likesAnswers) {
                songs()
                on("/users/7001/likes/tracks", body, code)
                val (r, target) = mirror(MusicProvider.LIKED_ID)
                assertEquals("$code $body: ${r.error} ${r.notes}", 0, r.removed)
                assertEquals(10, target.songs.size)
            }
            // Likes come with no count: one whose song has no data is known, and holds the removals.
            likes(1..5) { null }
            songs(without = setOf("3"))
            val (r, target) = mirror(MusicProvider.LIKED_ID)
            assertTrue(r.error, r.ok)
            assertEquals(10, target.songs.size)
        } finally { pause.invoke(null, 3_000L) }
    }

    /** A source and nothing else, for every list and picker that asks: its Liked songs too. */
    @Test fun neverATarget() {
        assertFalse(p.canWrite || p.supportsLikedTarget || p.canReorder || p.canRenamePlaylists)
        assertTrue(p.supportsLibrary(MusicProvider.LIKED_ID, asTarget = false))
        assertFalse(p.supportsLibrary(MusicProvider.LIKED_ID, asTarget = true))
        Providers.testDoubles = listOf(p)
        try {
            // In a multi sync the others copy from it: it is never kept equal, nor added to, Liked songs or not.
            for (id in listOf(MusicProvider.LIKED_ID, "1:3", null)) {
                val r = roleOf(p, id)
                assertTrue("$id", r.gives)
                assertEquals("$id", List(4) { Why.READ_ONLY_SERVICE }, listOf(r.noReceive, r.noRemove, r.noExact, r.noEqual))
                assertEquals("$id", emptyList<NwayEdit.Mode>(), NwayEdit.modes(p.id, id))
            }
        } finally { Providers.testDoubles = emptyList() }
    }

    /** What a technical report needs to be of use: the service's hosts readable, and lines under the connector's own id. */
    @Test fun aReportKeepsTheServicesHostsAndLines() {
        listOf(YandexModule()).connectors()
        try {
            assertTrue(ServiceHosts.known("api.music.yandex.net"))
            val src = java.io.File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
            val hosts = Regex("https://([a-z0-9.-]+\\.[a-z]+)").findAll(src).map { it.groupValues[1] }.toSet()
            assertTrue(hosts.toString(), hosts.isNotEmpty() && hosts.all(ServiceHosts::known))
            assertFalse(ServiceHosts.known("yandex.net.example.org"))
        } finally { ServiceHosts.added = emptySet() }
        signIn()
        on("/users/7001/playlists/11", "{}", 451)
        failure { p.tracks(env, "7001:11") }
        assertEquals(listOf("[${p.id}] playlist: HTTP 451"), env.lines)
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
            Triple(200, """{"type": "captcha", "captcha": {"page": "secret words"}}""", "yandex_check"), Triple(403, """{"captcha": {}}""", "yandex_check"),
            Triple(500, "oops", "yandex_unexpected"), Triple(500, page, "yandex_unexpected"),
            Triple(200, "not json", "yandex_unexpected"), Triple(200, "[]", "yandex_unexpected"), Triple(200, """{"other": 1}""", "yandex_unexpected"),
            Triple(200, """{"result": {"tracks": []}, "error": {"message": "secret words"}}""", "yandex_unexpected"),
        )
        for ((code, body, message) in rows) {
            on("/users/7001/playlists/11", body, code)
            val e = failure { p.tracks(env, "7001:11") }
            assertEquals("$code $body", message, e.message)
            // The robot check says nothing of the token, even where it comes as a 403.
            assertEquals(if (message == "yandex_check" || code == 200) 0 else code, e.code)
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
        // What's new is the app's own (src/full).
        assertEquals(english.keys.filter { !it.startsWith("whats_new_") }.toSet(), Regex("\"(\\w*yandex_\\w+|\\w+_yandex)\"").findAll(src).map { it.groupValues[1] }.filter { it != YandexMusicProvider.SERVICE }.toSet())
    }
}

/** The other side of a Mirror: one playlist, "t", that takes and gives up what it is told to. */
private class Target(override val serviceId: String, start: List<Track>) : MusicProvider {
    val songs = ArrayList(start)
    override val displayName = "Stand-in"
    override val brandColor = 0xFF888888
    override val noteName = ""
    override val searchParallelism = 1
    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit
    override suspend fun playlists(ctx: Env) = listOf(Playlist("t", "t", songs.size))
    override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist("t", "t", songs.size)
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = songs.toList()
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = throw ProviderException("not here")
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs += tracks }
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs.removeAll { s -> tracks.any { it.id == s.id } } }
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
