package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.sync.LibraryTools
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** "Unplayable tracks" on TIDAL, against a playlist that takes the adds, moves and removals as TIDAL's API does. */
class TidalUnplayableContractTest : ContractTest() {
    private val td = TidalProvider()
    private val playlist = Playlist("P", "Road trip")
    /** (track id, item id), in playlist order. Track ids from 900 up cannot be streamed. */
    private val items = Collections.synchronizedList(ArrayList<Pair<String, String>>())
    private val calls = Collections.synchronizedList(ArrayList<String>())
    private var refuseMoves = false
    private var made = 0

    /** What TIDAL says of a track's availability in a list and by its id, null when nothing. */
    private val said = HashMap<String, String>()
    private val byId = HashMap<String, String>()
    private val asked = Collections.synchronizedList(ArrayList<String>())
    /** The tracks a playlist lists with only a link to their artists. */
    private var bare = false
    private var skips = emptySet<String>()
    private fun track(id: String, available: String?, artists: Boolean) =
        """{"id":"$id","type":"tracks","attributes":{"title":"Song $id","isrc":"QZABC2600901","duration":"PT3M"${available?.let { ""","availability":$it""" }.orEmpty()}},"relationships":{"artists":{${if (artists) """"data":[{"id":"7","type":"artists"}]""" else """"links":{"self":"x"}"""}}}}"""

    private fun has(vararg ids: String) { items.clear(); ids.forEach { items += it to "first-${items.size}" } }
    private fun ids() = items.map { it.first }

    @Before fun tidal() {
        TidalProvider.clearCaches()
        BuildDefaults.values = mapOf("TIDAL_CLIENT_ID" to "tcid")
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                fun answer(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
                val url = request.requestUrl!!
                if (url.encodedPath == "/v2/tracks") {
                    // Found by its code or read by ids: 11 to 19 are one recording, and what plays of it only the lookup by id says.
                    val ids = url.queryParameter("filter[isrc]")?.let { listOf("901", "12", "13") } ?: url.queryParameter("filter[id]")!!.split(",")
                    asked += (if (url.queryParameter("filter[isrc]") != null) "isrc" else "ids")
                    return answer("""{"data":[${ids.joinToString(",") { track(it, said[it], artists = url.queryParameter("include") != null) }}]}""")
                }
                if (url.encodedPath.startsWith("/v2/tracks/")) return url.encodedPath.substringAfterLast('/').let { asked += "id $it"; answer("""{"data":${track(it, byId[it], artists = true)}}""") }
                if (url.encodedPath == "/v2/artists") return answer("""{"data":[{"id":"7","type":"artists","attributes":{"name":"Band"}}]}""")
                if (url.encodedPath != "/v2/playlists/P/relationships/items") return answer("{}", 404)
                calls += request.method!!
                val body = request.body.clone().readUtf8().takeIf { it.isNotBlank() }?.let { parseJson(it) }
                val named = body["data"].arr
                when (request.method) {
                    "POST" -> {
                        named.filter { it["id"].str !in skips }.forEach { items += it["id"].str!! to "made-${made++}" }
                        return answer("""{"data":[],"meta":{"skipped":[${named.filter { it["id"].str in skips }.joinToString(",") { """{"id":"${it["id"].str}","type":"tracks","reason":"NOT_FOUND"}""" }}]}}""")
                    }
                    "DELETE" -> named.forEach { d -> items.removeAll { it.first == d["id"].str && it.second == d["meta"]["itemId"].str } }
                    "PATCH" -> {
                        if (refuseMoves) return answer("""{"errors":[{"status":"403","detail":"not yours"}]}""", 403)
                        val moved = items.single { it.second == named.single()["meta"]["itemId"].str }
                        items.remove(moved)
                        val before = body["meta"]["positionBefore"].str
                        if (before == null) items.add(moved) else items.add(items.indexOfFirst { it.second == before }, moved)
                    }
                    else -> return answer(
                        """{"data":[${items.joinToString(",") { (t, i) -> """{"id":"$t","type":"tracks","meta":{"itemId":"$i"}}""" }}],"included":[${
                            items.map { it.first }.distinct().joinToString(",") { t ->
                                if (bare) track(t, said[t], artists = false) else """{"id":"$t","type":"tracks","attributes":{"title":"Song $t","duration":"PT3M","availability":${if (t.toInt() >= 900) "[]" else "[\"STREAM\"]"}},
                                   "relationships":{"artists":{"data":[{"id":"7","type":"artists"}]}}}"""
                            }
                        }],"links":{"self":"x"}}""",
                    )
                }
                return MockResponse().setResponseCode(204)
            }
        }
    }

    private fun song(id: String) = Track(id, "Song $id", listOf("Band"))
    private suspend fun dead(id: String) = td.unplayable(env, "P").first { it.track.id == id }

    @Test fun theReplacementTakesTheOldSongsPlaceAndTheUndoGivesItBack() = runBlocking {
        has("1", "901", "2", "3")
        LibraryTools.applyUnplayable(env, td, playlist, listOf(dead("901") to song("11")), emptyList())
        assertEquals(listOf("1", "11", "2", "3"), ids())
        assertEquals("one move, one request", 1, calls.count { it == "PATCH" })
        LibraryTools.undoUnplayable(env, td, LibraryTools.lastUnplayableFix(env, td, "P")!!)
        assertEquals(listOf("1", "901", "2", "3"), ids())
    }

    @Test fun anEntryOnlyRemovedBeforeItDoesNotShiftThePlace() = runBlocking {
        has("901", "1", "902", "2", "903", "3")
        LibraryTools.applyUnplayable(env, td, playlist, listOf(dead("903") to song("13"), dead("902") to song("12")), listOf(dead("901")))
        assertEquals(listOf("1", "12", "2", "13", "3"), ids())
        LibraryTools.undoUnplayable(env, td, LibraryTools.lastUnplayableFix(env, td, "P")!!)
        assertEquals(listOf("901", "1", "902", "2", "903", "3"), ids())
    }

    @Test fun aCopyThePlaylistHadAlreadyStaysThroughTheFixAndTheUndo() = runBlocking {
        has("11", "1", "901", "2")
        LibraryTools.applyUnplayable(env, td, playlist, listOf(dead("901") to song("11")), emptyList())
        assertEquals(listOf("11" to "first-0", "1" to "first-1", "11" to "made-0", "2" to "first-3"), items.toList())
        LibraryTools.undoUnplayable(env, td, LibraryTools.lastUnplayableFix(env, td, "P")!!)
        assertEquals(listOf("11", "1", "901", "2"), ids())
        assertEquals("first-0", items[0].second)
    }

    @Test fun aRefusedMoveLeavesTheReplacementAtTheEnd() = runBlocking {
        has("1", "901", "2")
        refuseMoves = true
        LibraryTools.applyUnplayable(env, td, playlist, listOf(dead("901") to song("11")), emptyList())
        assertEquals(listOf("1", "2", "11"), ids())
    }

    /** Of the versions under the same code, the one TIDAL says it streams when asked by its id. */
    @Test fun aVersionIsChosenOnlyWhenTidalStreamsIt() = runBlocking {
        has("901")
        said["901"] = "[]"; byId["12"] = "[\"DJ\"]"; byId["13"] = "[\"STREAM\"]"
        val entry = dead("901").let { it.copy(track = it.track.copy(isrc = "QZABC2600901")) }
        assertEquals("13" to true, LibraryTools.proposeReplacement(env, td, entry)!!.let { it.track.id to it.sure })
        byId.remove("13")
        assertEquals("nothing said is no yes", "13" to false, LibraryTools.proposeReplacement(env, td, entry)!!.let { it.track.id to it.sure })
        byId["13"] = "[]"
        assertEquals(null, LibraryTools.proposeReplacement(env, td, entry))
    }

    /** TIDAL answers yes and passes over a track it does not have: the old entry stays. */
    @Test fun aVersionTidalPassesOverTakesNoSongAway() = runBlocking {
        has("1", "901")
        skips = setOf("11")
        assertEquals(true, runCatching { LibraryTools.applyUnplayable(env, td, playlist, listOf(dead("901") to song("11")), emptyList()) }.isFailure)
        assertEquals(listOf("1", "901"), ids())
        // Everywhere else an add goes on with the others, as it always did.
        td.addTracks(env, "P", listOf(song("11"), song("12")))
        assertEquals(listOf("1", "901", "12"), ids())
    }

    /** What is kept of a track to read a list quicker does not hide that it no longer plays. */
    @Test fun aTrackThatStopsPlayingIsSeenInTheSameProcess() = runBlocking {
        has("1", "2"); bare = true
        said["1"] = "[\"STREAM\"]"; said["2"] = "[\"STREAM\"]"
        assertEquals(emptyList<String>(), td.unplayable(env, "P").map { it.track.id })
        val before = asked.size
        assertEquals(emptyList<String>(), td.unplayable(env, "P").map { it.track.id })
        assertEquals("nothing asked again", before, asked.size)
        said["2"] = "[]"
        assertEquals(listOf("2"), td.unplayable(env, "P").map { it.track.id })
    }
}
