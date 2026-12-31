package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.sync.Unplayable
import java.util.Collections
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Whether a TIDAL track plays, told in the two ways its API has: the track's `availability` (deprecated), and the
 * `usageRules` it is linked to, sent only when asked for (`include`). The shapes are those of TIDAL's API description
 * 2026.12.22.1; the songs are invented.
 */
class TidalUsageRulesContractTest : ContractTest() {
    private val td = TidalProvider()
    /** The `availability` of each track, and the attributes of its usage rules; a track in neither has no word on it. */
    private val availability = HashMap<String, String>()
    private val rules = HashMap<String, String>()
    private var refuses = false
    private val asked = Collections.synchronizedList(ArrayList<String>())
    private val playlist = listOf("1", "2", "3", "4", "5")

    private fun track(id: String, linked: Boolean) = """{"id":"$id","type":"tracks","attributes":{"title":"Song $id","isrc":"QZABC260090$id","duration":"PT3M"${availability[id]?.let { ""","availability":$it""" }.orEmpty()}},
        "relationships":{"artists":{"data":[{"id":"7","type":"artists"}]},"usageRules":{${if (linked && id in rules) """"data":{"id":"rule-$id","type":"usageRules"},""" else ""}"links":{"self":"x"}}}}"""
    private fun included(ids: List<String>) = ids.filter { it in rules }.map { """{"id":"rule-$it","type":"usageRules","attributes":${rules[it]}}""" }

    @Before fun tidal() {
        TidalProvider.clearCaches()
        BuildDefaults.values = mapOf("TIDAL_CLIENT_ID" to "tcid")
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                fun answer(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
                val url = request.requestUrl!!
                val include = url.queryParameter("include").orEmpty().split(",")
                asked += url.encodedPath.removePrefix("/v2/") + " " + include.joinToString(",")
                val ruled = include.any { it.endsWith("usageRules") }
                if (ruled && refuses) return answer("""{"errors":[{"status":"400","detail":"bad include"}]}""", 400)
                fun list(kind: String, ids: List<String>): String {
                    val nested = "$kind.usageRules" in include
                    return """"included":[${(ids.map { track(it, nested) } + if (nested) included(ids) else emptyList()).joinToString(",")}]"""
                }
                val path = url.encodedPath
                return when {
                    path == "/v2/artists" -> answer("""{"data":[{"id":"7","type":"artists","attributes":{"name":"Band"}}]}""")
                    path.startsWith("/v2/tracks/") -> path.substringAfterLast('/').let { answer("""{"data":${track(it, ruled)},"included":[${if (ruled) included(listOf(it)).joinToString(",") else ""}]}""") }
                    path == "/v2/tracks" -> answer("""{"data":[${playlist.joinToString(",") { track(it, ruled) }}],"included":[${if (ruled) included(playlist).joinToString(",") else ""}]}""")
                    path == "/v2/searchResults" -> answer("""{"data":[{"id":"s","type":"searchResults","relationships":{"tracks":{"data":[${playlist.joinToString(",") { """{"id":"$it","type":"tracks"}""" }}]}}}],${list("tracks", playlist)}}""")
                    path.endsWith("/relationships/items") -> answer("""{"data":[${playlist.joinToString(",") { """{"id":"$it","type":"tracks","meta":{"itemId":"i$it","addedAt":"2026-11-01T00:00:00Z"}}""" }}],${list("items", playlist)},"links":{"self":"x"}}""")
                    else -> answer("{}", 404)
                }
            }
        }
    }

    private fun lists() = asked.filter { "artists" !in it.substringBefore(' ') }
    /** Every shape the rules come in: plays, does not, nothing said, no subscription named, not in force yet. */
    private fun ruled() {
        rules["1"] = """{"countryCode":"IT","subscription":["STREAM","DJ"],"paid":["DOWNLOAD"]}"""
        rules["2"] = """{"countryCode":"IT","free":[],"subscription":[],"paid":["DOWNLOAD"]}"""
        rules["4"] = """{"countryCode":"IT"}"""
        rules["5"] = """{"countryCode":"IT","subscription":["DJ"],"validFrom":"2999-01-01T00:00:00Z"}"""
    }

    /** As long as TIDAL sends `availability`, nothing more is asked of it. */
    @Test fun theOldFieldIsReadAsItWas() = runBlocking {
        playlist.forEach { availability[it] = "[\"STREAM\"]" }
        availability["2"] = "[\"DJ\"]"
        assertEquals(listOf(true, false, true, true, true), td.tracks(env, "P").map { it.available })
        assertEquals(Offer.UNAVAILABLE, td.offer(env, "2"))
        assertEquals(listOf("playlists/P/relationships/items items", "tracks/2 artists"), lists())
    }

    @Test fun withoutTheOldFieldTheRulesAreAskedForAndRead() = runBlocking {
        ruled()
        assertEquals(listOf(true, false, null, null, null), td.tracks(env, "P").map { it.available })
        assertEquals(listOf("playlists/P/relationships/items items", "playlists/P/relationships/items items,items.usageRules"), lists())
        assertEquals("only the song said not to play", listOf("2"), td.unplayable(env, "P").map { it.track.id })
        assertEquals("from then on in the same request", 3, lists().size)
        assertEquals(listOf(true, false, null, null, null), td.tracks(env, MusicProvider.LIKED_ID).map { it.available })
        assertEquals(listOf(Offer.PLAYABLE, Offer.UNAVAILABLE, Offer.UNKNOWN, Offer.UNKNOWN, Offer.UNKNOWN), playlist.map { td.offer(env, it) })
        // Several at once, as the songs looked for again are.
        val before = lists().size
        assertEquals(mapOf("1" to Offer.PLAYABLE, "2" to Offer.UNAVAILABLE, "3" to Offer.UNKNOWN, "4" to Offer.UNKNOWN, "5" to Offer.UNKNOWN), td.offers(env, playlist))
        assertEquals(listOf("tracks usageRules"), lists().drop(before))
        // A song looked for, by its code and by its name.
        assertEquals(listOf(true, false, null, null, null), td.search(env, Track("x", "Song", listOf("Band"), isrc = "QZABC2600901")).map { it.available })
        assertEquals(listOf(true, false, null, null, null), td.search(env, Track("x", "Song", listOf("Band"))).map { it.available })
    }

    /** Both at once: the rules are the ones that stay, the old field answers where they say nothing. */
    @Test fun theRulesComeBeforeTheOldField() = runBlocking {
        ruled()
        td.tracks(env, "P")
        availability["1"] = "[]"; availability["2"] = "[\"STREAM\"]"; availability["3"] = "[]"; availability["4"] = "[\"STREAM\"]"
        assertEquals(listOf(true, false, false, true, null), td.tracks(env, "P").map { it.available })
    }

    /** A song whose rules change is seen in the same process: what is kept of a track does not hide it. */
    @Test fun aSongThatStopsPlayingIsSeen() = runBlocking {
        ruled()
        td.tracks(env, "P")
        rules["1"] = """{"countryCode":"IT","subscription":[]}"""
        assertEquals(listOf("1", "2"), td.unplayable(env, "P").map { it.track.id })
    }

    /** Rules TIDAL refuses to send: the list is read all the same, no song is called dead, and they are not asked for at each read. */
    @Test fun aRefusalCallsNoSongDead() = runBlocking {
        ruled(); refuses = true
        assertEquals(playlist, td.tracks(env, "P").map { it.id })
        assertEquals(emptyList<String>(), td.unplayable(env, "P").map { it.track.id })
        assertEquals(Offer.UNKNOWN, td.offer(env, "2"))
        assertEquals(1, asked.count { "items.usageRules" in it })
    }

    @Test fun onlyAPlainNoIsANo() {
        val stream = listOf("STREAM")
        assertEquals(true, Unplayable.tidalAllowed(subscription = stream))
        assertEquals(true, Unplayable.tidalAllowed(subscription = listOf("DJ"), free = stream))
        assertEquals(false, Unplayable.tidalAllowed(subscription = listOf("DJ")))
        assertEquals("may have been bought", null, Unplayable.tidalAllowed(subscription = emptyList(), paid = stream))
        assertEquals("no word on the subscription", null, Unplayable.tidalAllowed(subscription = null, free = emptyList(), paid = listOf("DOWNLOAD")))
    }
}
