package com.xlollx.songport.providers

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * A Subsonic playlist written again whole (the source's order kept, entries that lead to no song taken
 * out): whatever fails on the way, the songs the user has in it are never left out in silence. A
 * server that keeps one playlist, over GET alone or with OpenSubsonic's formPost.
 */
class SubsonicRewriteTest {
    private class Req(val method: String, val path: String, val params: Map<String, List<String>>)

    private val requests = mutableListOf<Req>()
    private var formPost = false
    private var list = ArrayList<String>()
    /** Song ids the server answers "not found" for, the whole call refused (Gonic). */
    private val gone = HashSet<String>()
    /** Asked for each write before it is made: an HTTP status to answer instead; [after]: the write is made all the same. */
    private var fail: (Req) -> Int? = { null }
    private var after = false
    private var readsFail = false
    /** A server that takes the form and keeps one value of a repeated name (a PHP one). */
    private var lastOnly = false

    private fun ok(extra: String = "") = 200 to """{"subsonic-response":{"status":"ok","version":"1.16.1"$extra}}"""
    private fun refused(code: Int, why: String) = 200 to """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":$code,"message":"$why"}}}"""

    private fun answer(r: Req): Pair<Int, String> {
        val call = r.path.substringAfterLast('/')
        if (call == "getOpenSubsonicExtensions") return ok(if (formPost) ""","openSubsonicExtensions":[{"name":"formPost","versions":[1]}]""" else "")
        // A server without formPost reads the address alone: no sign-in there, nothing done.
        if (r.params["u"] == null) return refused(10, "Required parameter is missing")
        return when (call) {
            "getPlaylist" -> if (readsFail) 503 to "" else ok(""","playlist":{"id":"pl","songCount":${list.size},"entry":[${list.joinToString(",") { """{"id":"$it","title":"$it"}""" }}]}""")
            "createPlaylist", "updatePlaylist" -> {
                val sent = r.params["songId"] ?: r.params["songIdToAdd"] ?: emptyList()
                val ids = if (lastOnly && r.method == "POST") sent.takeLast(1) else sent
                val status = fail(r)
                if (status != null && !after) return status to ""
                if (ids.any { it in gone }) return refused(70, "couldn't find a track")
                if (call == "createPlaylist") list = ArrayList(ids) else list += ids
                if (status != null) status to "" else ok()
            }
            else -> ok()
        }
    }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            fun params(s: String) = s.split('&').filter { it.isNotEmpty() }.map { kv ->
                URLDecoder.decode(kv.substringBefore('='), "UTF-8") to URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
            }
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val all = params(ex.requestURI.rawQuery ?: "") + if (formPost) params(body) else emptyList()
            val req = Req(ex.requestMethod, ex.requestURI.path, all.groupBy({ it.first }, { it.second }))
            val (code, text) = synchronized(requests) { requests += req; answer(req) }
            val bytes = text.toByteArray()
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
        }
        start()
    }
    private val ctx = TestEnv()
    private val p = SubsonicProvider()
    private val pause = Http.pause

    @Before fun setUp() {
        Http.pause = {}
        ctx.tokens.set(p.id, Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${server.address.port}")))
        list = ArrayList(songs(1..250))
    }

    @After fun tearDown() { Http.pause = pause; server.stop(0) }

    private fun songs(r: IntRange) = r.map { "s$it" }
    private fun tracks(ids: List<String>) = ids.mapIndexed { i, id -> Track(id = id, title = id, itemId = "$i") }
    private val reversed = songs(1..250).reversed()
    private suspend fun rewrite(ids: List<String> = reversed) = p.reorderTracks(ctx, "pl", tracks(list.toList()), tracks(ids))
    private fun writes() = requests.filter { it.path.endsWith("createPlaylist") || it.path.endsWith("updatePlaylist") }
    private fun Req.ids() = (params["songId"] ?: params["songIdToAdd"]).orEmpty()

    /** Navidrome: one call with every song, so the server holds the old list or the new one, never a part. */
    @Test fun aLongListGoesInOneCallWhereTheServerTakesForms() = runBlocking {
        formPost = true
        rewrite()
        assertEquals(reversed, list)
        assertEquals(listOf("POST" to 250), writes().map { it.method to it.ids().size })
    }

    @Test fun aFailedFormLeavesTheOldList() = runBlocking {
        formPost = true
        fail = { 502 }
        val e = runCatching { rewrite() }.exceptionOrNull()
        assertTrue("$e", e != null && e !is PlaylistCut)
        assertEquals(songs(1..250), list)
        assertEquals("a form is never sent twice", 1, writes().count { it.method == "POST" })
    }

    /** What stands before the server fails every POST and lets GET through: the list is written in parts. */
    @Test fun aFormThatFailsOnTheWayIsWrittenInParts() = runBlocking {
        formPost = true
        fail = { r -> 502.takeIf { r.method == "POST" } }
        rewrite()
        assertEquals(reversed, list)
        assertEquals(listOf("POST", "GET", "GET", "GET"), writes().map { it.method })
    }

    /** The form was taken and its answer lost: the list read back says so, and nothing more is written. */
    @Test fun aFormTakenWhoseAnswerIsLostIsNotWrittenAgain() = runBlocking {
        formPost = true
        after = true
        fail = { r -> 504.takeIf { r.method == "POST" } }
        rewrite()
        assertEquals(reversed, list)
        assertEquals(1, writes().size)
    }

    /** "ok" for a form read in part (one song of 250): the list is read back, and written in parts. */
    @Test fun aFormReadInPartIsNoticed() = runBlocking {
        formPost = true; lastOnly = true
        rewrite()
        assertEquals(reversed, list)
    }

    /** A proxy that lets no POST through: as before, over GET. */
    @Test fun aProxyThatRefusesPostsFallsBackToParts() = runBlocking {
        formPost = true
        fail = { r -> 405.takeIf { r.method == "POST" } }
        rewrite()
        assertEquals(reversed, list)
        assertEquals(listOf("POST", "GET", "GET", "GET"), writes().map { it.method })
    }

    /** A song the server no longer has refuses the whole call: nothing written, and nothing cut by trying in parts. */
    @Test fun aFormRefusedForASongLeavesTheOldList() = runBlocking {
        formPost = true
        gone += "s5"
        assertTrue(runCatching { rewrite() }.isFailure)
        assertEquals(songs(1..250), list)
        assertEquals(1, writes().size)
    }

    @Test fun aShortListIsStillOneGet() = runBlocking {
        formPost = true
        list = ArrayList(songs(1..100))
        rewrite(songs(1..100).reversed())
        assertEquals(songs(1..100).reversed(), list)
        assertEquals(listOf("GET"), writes().map { it.method })
        assertEquals("nothing else is asked", 1, requests.size)
    }

    /** The point of 04/12: the second step fails once, and the playlist stayed at 100 songs of 250. */
    @Test fun aSecondStepThatFailsOnceIsTakenUpAgain() = runBlocking {
        var n = 0
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") && ++n == 1 } }
        rewrite()
        assertEquals(reversed, list)
    }

    /** The write was made and its answer lost: nothing goes in twice. */
    @Test fun aStepMadeWhoseAnswerIsLostIsNotMadeTwice() = runBlocking {
        after = true
        var n = 0
        fail = { 504.takeIf { ++n <= 2 } }
        rewrite()
        assertEquals(reversed, list)
    }

    /** The same song twice in the playlist, on both sides of a step: the copies stay as they are. */
    @Test fun copiesStayWhenAStepIsTakenUpAgain() = runBlocking {
        val copies = songs(1..100) + songs(90..100) + songs(1..60)
        after = true
        var n = 0
        fail = { 504.takeIf { ++n == 2 } }
        rewrite(copies)
        assertEquals(copies, list)
    }

    /** The server stays down: said as such, with the count, and the next read puts the rest back. */
    @Test fun aListLeftShortIsSaidAndFinishedByTheNextRead() = runBlocking {
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") } }
        val e = runCatching { rewrite() }.exceptionOrNull()
        assertTrue("$e", e is PlaylistCut)
        assertEquals(100, (e as PlaylistCut).there)
        assertEquals(250, e.of)
        assertEquals(100, list.size)
        fail = { null }
        assertEquals(reversed, p.tracks(ctx, "pl").map { it.id })
        assertEquals(reversed, list)
        // Finished: later reads only read.
        val before = writes().size
        p.tracks(ctx, "pl")
        assertEquals(before, writes().size)
    }

    /** While the rest cannot go back, no one works on the short list as if it were whole. */
    @Test fun aReadThatCannotFinishTheListFails() = runBlocking {
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") } }
        runCatching { rewrite() }
        assertTrue(runCatching { p.tracks(ctx, "pl") }.exceptionOrNull() is PlaylistCut)
        assertEquals(100, list.size)
    }

    /** Changed by the user in the meantime: theirs is the list that counts. */
    @Test fun aListTheUserChangedMeanwhileIsLeftAlone() = runBlocking {
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") } }
        runCatching { rewrite() }
        fail = { null }
        list.add(0, "mine")
        val now = list.toList()
        assertEquals(now, p.tracks(ctx, "pl").map { it.id })
        assertEquals(now, list)
    }

    /** A song gone from the server among the later ones (Gonic refuses the whole step): only that one stays out. */
    @Test fun aGoneSongDoesNotLeaveTheOthersOut() = runBlocking {
        gone += "s5"
        rewrite()
        assertEquals(reversed - "s5", list)
    }

    /** The first step refused: nothing was written, nothing is said to be cut, and nothing is left to finish. */
    @Test fun aFirstStepRefusedLeavesTheOldList() = runBlocking {
        gone += "s250"
        val e = runCatching { rewrite() }.exceptionOrNull()
        assertTrue("$e", e != null && e !is PlaylistCut)
        assertEquals(songs(1..250), list)
        gone.clear()
        p.tracks(ctx, "pl")
        assertEquals(songs(1..250), list)
    }

    /** The first step may have been made and nothing can be read: the next read finds out. */
    @Test fun anUnknownFirstStepIsSettledByTheNextRead() = runBlocking {
        after = true
        fail = { 504 }
        readsFail = true
        assertTrue(runCatching { rewrite() }.isFailure)
        assertEquals(100, list.size)
        fail = { null }; readsFail = false
        p.tracks(ctx, "pl")
        assertEquals(reversed, list)
    }

    /** Stopped while it writes: the playlist is finished first. */
    @Test fun aStopDoesNotCutTheList() = runBlocking {
        val run = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { rewrite() }
        fail = { r -> if (r.path.endsWith("createPlaylist")) run.cancel(); null }
        run.join()
        assertEquals(reversed, list)
        assertNull(ctx.keyValues(SubsonicProvider.REWRITES)["${p.id}|pl"]?.takeIf { it.isNotEmpty() })
    }

    private fun journal() = ctx.keyValues(SubsonicProvider.REWRITES)["${p.id}|pl"].orEmpty()
    private suspend fun cutAt100() {
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") } }
        assertTrue(runCatching { rewrite() }.exceptionOrNull() is PlaylistCut)
        assertEquals(reversed.take(100), list)
        fail = { null }
    }
    /** The list is the user's as it is now: a read writes nothing, now or later. */
    private suspend fun leftAsItIs() {
        val theirs = list.toList()
        val before = writes().size
        assertEquals(theirs, p.tracks(ctx, "pl").map { it.id })
        assertEquals(theirs, list)
        assertEquals(before, writes().size)
        assertEquals("", journal())
    }

    /** Songs the user takes off a list left short do not come back: off its end, or from its middle. */
    @Test fun songsTakenOffAShortListStayOff() = runBlocking {
        cutAt100()
        repeat(10) { list.removeAt(list.size - 1) }
        leftAsItIs()
        list = ArrayList(songs(1..250))
        cutAt100()
        list.removeAt(50)
        leftAsItIs()
    }

    /** Another device wrote the list whole and the user then took its end off: not a list left short. */
    @Test fun aListFinishedElsewhereAndTrimmedIsLeftAlone() = runBlocking {
        cutAt100()
        list = ArrayList(reversed.dropLast(50))
        leftAsItIs()
    }

    /** The server was down for the whole first step: nothing was written, so there is nothing to finish. */
    @Test fun aRewriteThatNeverReachedTheServerPutsNothingBack() = runBlocking {
        fail = { 503 }; readsFail = true
        assertTrue(runCatching { rewrite(songs(1..250)) }.isFailure)
        fail = { null }; readsFail = false
        repeat(20) { list.removeAt(list.size - 1) }
        leftAsItIs()
    }

    /** A list left short long ago is not touched any more. */
    @Test fun anOldRewriteIsNotFinished() = runBlocking {
        cutAt100()
        val kept = journal()
        val old = System.currentTimeMillis() - 9 * 24 * 3_600_000L
        ctx.keyValues(SubsonicProvider.REWRITES)["${p.id}|pl"] = kept.replaceFirst(Regex("^\\d+"), "$old")
        leftAsItIs()
    }

    /** The app closed while a step was on its way, made or not: the next read finishes either list. */
    @Test fun aRewriteCutByTheAppClosingIsFinished() = runBlocking {
        val kept = ArrayList<String>()
        fail = { r -> if (r.path.endsWith("updatePlaylist")) kept += journal(); null }
        rewrite()
        assertEquals(2, kept.size)
        fail = { null }
        for ((i, held) in listOf(0 to 100, 0 to 200, 1 to 200, 1 to 250)) {
            ctx.keyValues(SubsonicProvider.REWRITES)["${p.id}|pl"] = kept[i]
            list = ArrayList(reversed.take(held))
            assertEquals("$i, $held", reversed, p.tracks(ctx, "pl").map { it.id })
            assertEquals("", journal())
        }
    }

    /** As long as the rest cannot go back, no read hands the short list on as if it were whole. */
    @Test fun aShortListIsNeverHandedOnAsWhole() = runBlocking {
        cutAt100()
        fail = { r -> 502.takeIf { r.path.endsWith("updatePlaylist") } }
        repeat(8) { assertTrue("read $it", runCatching { p.tracks(ctx, "pl") }.exceptionOrNull() is PlaylistCut) }
        fail = { null }
        assertEquals(reversed, p.tracks(ctx, "pl").map { it.id })
    }

    /** A song added by Trackhop itself (a match changed in the review) to a list left short: the rest goes back first. */
    @Test fun aSongAddedToAShortListComesAfterTheRest() = runBlocking {
        cutAt100()
        p.addTracks(ctx, "pl", tracks(listOf("mine")))
        assertEquals(reversed + "mine", list)
    }

    /** Two syncs write one playlist at the same time: one of the two lists stays, whole. */
    @Test fun twoRewritesAtOnceLeaveOneWholeList() = runBlocking {
        val other = songs(1..250).shuffled(java.util.Random(7))
        val one = launch(Dispatchers.IO) { p.replaceTracks(ctx, "pl", tracks(reversed)) }
        val two = launch(Dispatchers.IO) { p.replaceTracks(ctx, "pl", tracks(other)) }
        one.join(); two.join()
        assertTrue(list == reversed || list == other)
    }

    /** Stopped while the server fails: nothing is waited for or tried again, and the next read finishes the list. */
    @Test fun aStopDoesNotWaitForAServerThatFails() = runBlocking {
        val waits = ArrayList<Long>()
        Http.pause = { waits += it }
        val run = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { runCatching { rewrite() } }
        fail = { r -> if (r.path.endsWith("updatePlaylist")) { run.cancel(); 502 } else null }
        run.join()
        assertEquals(emptyList<Long>(), waits)
        assertEquals(2, writes().size)
        assertEquals(100, list.size)
        fail = { null }
        assertEquals(reversed, p.tracks(ctx, "pl").map { it.id })
    }

    /** Stopped on a slow server: past a while it leaves the rest to the next read. */
    @Test fun aStopWaitsOnlyAWhileForASlowServer() = runBlocking {
        p.stopGraceMs = 0
        val run = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { runCatching { rewrite() } }
        fail = { r -> if (r.path.endsWith("createPlaylist")) run.cancel(); null }
        run.join()
        assertEquals(100, list.size)
        fail = { null }
        assertEquals(reversed, p.tracks(ctx, "pl").map { it.id })
    }
}
