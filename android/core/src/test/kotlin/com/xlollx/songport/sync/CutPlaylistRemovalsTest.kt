package com.xlollx.songport.sync

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * A playlist on a Subsonic server left short while it was written again, then not finished: changed by
 * the person, too old, or its first step never known to be made. The songs that were never written back
 * are fewer than the quarter a two-way sync asks about, and they are no removals of the person: they
 * stay on the other side and go back, while what the person did take off still goes.
 */
class CutPlaylistRemovalsTest {
    private var list = ArrayList<String>()
    /** Asked for each write: an HTTP status to answer; [after]: with the write made all the same. */
    private var fail: (String) -> Int? = { null }
    private var after = false
    private var readsFail = false
    private var size = 0

    private fun song(id: String) = """{"id":"$id","title":"Song ${id.drop(1)}","artist":"Band","album":"Album","duration":200}"""
    private fun ok(extra: String = "") = 200 to """{"subsonic-response":{"status":"ok","version":"1.16.1"$extra}}"""
    private fun answer(call: String, p: Map<String, List<String>>): Pair<Int, String> = when (call) {
        "getPlaylists" -> ok(""","playlists":{"playlist":[{"id":"mix","name":"mix","owner":"me","songCount":${list.size}}]}""")
        "getPlaylist" -> if (readsFail) 503 to "" else ok(""","playlist":{"id":"mix","songCount":${list.size},"entry":[${list.joinToString(",") { song(it) }}]}""")
        "search3" -> ok(""","searchResult3":{"song":[${(1..size).map { "n$it" }.filter { p["query"].orEmpty().any { q -> q.endsWith("Song ${it.drop(1)}", ignoreCase = true) } }.joinToString(",") { song(it) }}]}""")
        "createPlaylist", "updatePlaylist" -> {
            val status = fail(call)
            if (status != null && !after) status to "" else {
                if (call == "createPlaylist") list = ArrayList(p["songId"].orEmpty()) else {
                    p["songIndexToRemove"].orEmpty().map { it.toInt() }.sortedDescending().forEach { list.removeAt(it) }
                    list += p["songIdToAdd"].orEmpty()
                }
                if (status != null) status to "" else ok()
            }
        }
        else -> ok()
    }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val params = (ex.requestURI.rawQuery ?: "").split('&').filter { it.isNotEmpty() }
                .groupBy({ URLDecoder.decode(it.substringBefore('='), "UTF-8") }, { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") })
            val (code, text) = answer(ex.requestURI.path.substringAfterLast('/'), params)
            val bytes = text.toByteArray()
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
        }
        start()
    }

    private lateinit var env: ContractEnv
    private lateinit var a: MemoryService
    private lateinit var c: MemoryService
    private lateinit var sub: SubsonicProvider
    private val pause = Http.pause

    @Before fun setUp() { Http.pause = {}; Features.build = true }
    @After fun tearDown() { Http.pause = pause; Features.build = false; Providers.testDoubles = emptyList(); server.stop(0) }

    private fun start(songs: Int) {
        SigCache.clear()
        size = songs; fail = { null }; after = false; readsFail = false
        env = ContractEnv(); sub = SubsonicProvider()
        a = MemoryService("cuta"); c = MemoryService("cutc")
        for (s in listOf(a, c)) {
            s.catalogue += (1..songs).map { Track("${s.id}$it", "Song $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = ArrayList()
        }
        a.lists["mix"] = a.catalogue.toMutableList()
        list = ArrayList((1..songs).map { "n$it" })
        env.tokens.set(sub.id, Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${server.address.port}")))
        Providers.testDoubles = listOf(a, c, sub)
    }

    /** [STEP_MADE], [FIRST_STEP]: the step on its way was made, and nothing could say so; [NOT_MADE]: the first one was not. */
    private enum class Dropped(val songs: Int, val left: Int) {
        CHANGED(250, 200), ADDED_TO(250, 200), OLD(250, 200), STEP_MADE(250, 200), FIRST_STEP(120, 100), NOT_MADE(120, 120)
    }

    /** The playlist written again in reverse, cut, and its journal made void; answers the songs the person took off. */
    private suspend fun cut(how: Dropped): Set<Int> {
        var updates = 0
        after = how == Dropped.STEP_MADE || how == Dropped.FIRST_STEP
        fail = when (how) {
            Dropped.FIRST_STEP, Dropped.NOT_MADE -> { _ -> readsFail = true; 504 }
            Dropped.STEP_MADE -> { call -> if (call == "updatePlaylist") { readsFail = true; 504 } else null }
            else -> { call -> if (call == "updatePlaylist" && ++updates > 1) 502 else null }
        }
        val e = runCatching { sub.replaceTracks(env, "mix", list.reversed().map { Track(it, it) }) }.exceptionOrNull()
        assertTrue("$e", if (how.songs == 120) e != null else e is PlaylistCut)
        assertEquals(how.left, list.size)
        fail = { null }; after = false; readsFail = false
        val key = "${sub.id}|mix"
        val rewrites = env.keyValues(SubsonicProvider.REWRITES)
        // One of the last songs too, where they were there to be taken off.
        val off = setOf(how.songs, how.songs - 7, how.songs - 40, if (how == Dropped.NOT_MADE) 15 else 100)
        when (how) {
            Dropped.CHANGED, Dropped.STEP_MADE, Dropped.FIRST_STEP, Dropped.NOT_MADE -> list.removeAll(off.map { "n$it" }.toSet())
            // Some of the missing ones put back by hand: the others are missing all the same.
            Dropped.ADDED_TO -> { list.removeAll(off.map { "n$it" }.toSet()); list += listOf("n5", "n9") }
            Dropped.OLD -> { rewrites[key] = rewrites[key]!!.replaceFirst(Regex("^\\d+"), "${System.currentTimeMillis() - 9 * 24 * 3_600_000L}"); return emptySet() }
        }
        return off
    }

    private fun onServer() = list.map { it.drop(1).toInt() }.sorted()
    private fun on(s: MemoryService) = s.lists["mix"]!!.map { it.title.removePrefix("Song ").toInt() }.sorted()
    private fun ref(id: String) = PlaylistRef(id, "mix", "mix")

    @Test fun aTwoWayPairTakesOffOnlyWhatThePersonTookOff() = runBlocking {
        for (how in Dropped.entries) for (order in listOf(listOf("ab", "ba"), listOf("ba", "ab"))) {
            start(how.songs)
            env.store.upsertJob(SyncJob(id = "ab", name = "pair", source = ref(a.id), target = ref(sub.id), linkedJobId = "ba", twoWayRemovals = true))
            env.store.upsertJob(SyncJob(id = "ba", name = "pair ↔", source = ref(sub.id), target = ref(a.id), linkedJobId = "ab", twoWayRemovals = true, twin = true))
            val engine = SyncEngine(env)
            suspend fun both() { for (id in order) { val r = engine.run(env.store.job(id)!!); assertEquals("$how $order", null, r.error) } }
            both()
            val off = cut(how)
            val expected = (1..how.songs).toList() - off
            repeat(2) { both() }
            assertEquals("$how $order: the other side", expected, on(a))
            assertEquals("$how $order: the server", expected, onServer())
            // Back on the server, a song the person takes off is a removal like any other.
            list.remove("n3")
            both()
            assertEquals("$how $order: after", expected - 3, on(a))
            assertEquals("$how $order: after", expected - 3, onServer())
        }
    }

    @Test fun aMultiSyncTakesOffOnlyWhatThePersonTookOff() = runBlocking {
        for (how in Dropped.entries) for (main in listOf(true, false)) {
            start(how.songs)
            val group = Nway.create(env, "Mix", listOf(ref(a.id) to true, ref(sub.id) to main, ref(c.id) to false))
            val engine = SyncEngine(env)
            suspend fun sync() = Nway.run(env, engine, group).forEach { assertTrue("$how $main ${it.jobName}: ${it.error}", it.ok) }
            sync(); sync()
            val off = cut(how)
            val all = (1..how.songs).toList()
            repeat(3) { sync() }
            assertEquals("$how main=$main: the server", all - off, onServer())
            // What a follower's person takes off stays off there alone.
            for (s in listOf(a, c)) assertEquals("$how main=$main: ${s.id}", if (main) all - off else all, on(s))
        }
    }

    /** A Mirror from the playlist left short: its target keeps the songs that were never written back. */
    @Test fun aMirrorOfItTakesOffOnlyWhatThePersonTookOff() = runBlocking {
        for (how in Dropped.entries) {
            start(how.songs)
            val job = SyncJob(id = "m", name = "mirror", source = ref(sub.id), target = ref(a.id), mirrorRemovals = true)
            env.store.upsertJob(job)
            assertEquals(null, SyncEngine(env).run(job).error)
            val off = cut(how)
            repeat(2) { assertEquals(null, SyncEngine(env).run(env.store.job("m")!!).error) }
            assertEquals("$how", (1..how.songs).toList() - off, on(a))
        }
    }

    /** A one-way sync whose last run added the songs: they are missing, not "added and only not shown". */
    @Test fun aSyncThatHadJustAddedTheSongsAddsThemAgain() = runBlocking {
        start(250)
        list = ArrayList()
        val job = SyncJob(id = "o", name = "one way", source = ref(a.id), target = ref(sub.id))
        env.store.upsertJob(job)
        assertEquals(250, SyncEngine(env).run(job).added)
        cut(Dropped.CHANGED)
        assertEquals(null, SyncEngine(env).run(env.store.job("o")!!).error)
        assertEquals((1..250).toList().filter { it <= 50 }, onServer().filter { it <= 50 })
    }
}
