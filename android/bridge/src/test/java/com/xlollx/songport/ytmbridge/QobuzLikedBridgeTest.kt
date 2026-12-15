package com.xlollx.songport.ytmbridge

import android.app.Application
import android.os.Bundle
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What the connectors tell Trackhop of Qobuz's Liked songs for a two-way pair: Qobuz's own count of
 * the favourites and the entries it gave that cannot be read, with the first page of their listing;
 * and a favourite gone from the list, looked up by id (`qobuz.offer`, track/get). Compatible both
 * ways: an older Trackhop reads the pages as before (the count is in keys of its own, on the first
 * page of the favourites only, and it never asks `qobuz.offer`); an older Bridge has neither, and
 * Trackhop keeps its bound of five. Against a local mock server; the answers are made up in the
 * shape of the player's (track/get was not recorded from a signed-in player).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class QobuzLikedBridgeTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val token = "Ab3_" + "q".repeat(80) + "-Z"
    private val realPage = QobuzRenewal.hiddenPage

    /** The favourites (JSON items, in order) and the total Qobuz gives beside them (none: null). */
    private var favourites: List<String> = emptyList()
    private var total: Int? = null
    /** track/get's answers by track id, (HTTP status, body); any other track is there and streams. */
    private val lookups = HashMap<String, Pair<Int, String>>()

    private fun item(n: Int, title: String? = "Song $n", withId: Boolean = true): String = "{" + listOfNotNull(
        "\"id\":${100 + n}".takeIf { withId },
        title?.let { "\"title\":\"$it\"" },
        "\"performer\":{\"id\":9,\"name\":\"Band\"}",
        "\"album\":{\"title\":\"Album\",\"artist\":{\"name\":\"Band\"}}",
        "\"duration\":200", "\"streamable\":true",
    ).joinToString(",") + "}"

    @Before fun setUp() {
        QobuzRenewal.forget()
        // No WebView here: a renewal's page gives nothing.
        QobuzRenewal.hiddenPage = { _, _, _ -> HiddenSessionPage.Result(null, "no page in tests") }
        BridgeMock.start()
        app = RuntimeEnvironment.getApplication()
        assertNull(QobuzBridge.keep(app, token, "798273057"))
        BridgeCore.forgetCached("qobuz", "")
        QobuzWebClient.gapMs = 0
        BridgeMock.fixed = { r -> answer(r) }
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }
        BridgeMock.stop()
        BridgeCore.forgetCached("qobuz", "")
        QobuzRenewal.hiddenPage = realPage
        QobuzRenewal.forget()
        QobuzWebClient.gapMs = 400
    }

    private fun answer(r: RecordedRequest): MockResponse? {
        val url = r.requestUrl!!
        return when {
            url.encodedPath.endsWith("/favorite/getUserFavorites") -> {
                val offset = url.queryParameter("offset")!!.toInt()
                val limit = url.queryParameter("limit")!!.toInt()
                val counted = total?.let { "\"total\":$it," } ?: ""
                MockResponse().setBody("""{"user":{"id":"7"},"tracks":{"offset":$offset,"limit":$limit,$counted"items":[${favourites.drop(offset).take(limit).joinToString(",")}]}}""")
            }
            url.encodedPath.endsWith("/playlist/get") ->
                MockResponse().setBody("""{"id":7001,"tracks":{"offset":0,"limit":500,"total":1,"items":[${item(1)}]}}""")
            url.encodedPath.endsWith("/track/get") -> {
                val id = url.queryParameter("track_id")!!
                val (code, body) = lookups[id] ?: (200 to """{"id":$id,"title":"Song","streamable":true,"purchasable":true,"displayable":true}""")
                MockResponse().setResponseCode(code).setBody(body)
            }
            else -> null
        }
    }

    private fun page(offset: Int, id: String = "__liked__"): Bundle = BridgeCore.call(app, "qobuz.tracks", id, Bundle().apply { putInt("offset", offset) })
    private fun ids(b: Bundle): List<String?> = parseJson(b.getString("json")!!).arr.map { it["id"].str }
    private fun reads(path: String) = BridgeMock.all.filter { it.requestUrl!!.encodedPath.endsWith(path) }
    private fun offer(id: String?): Bundle = BridgeCore.call(app, "qobuz.offer", id, null)

    @Test fun theFirstPageOfTheFavouritesCarriesQobuzsCountAndWhatCouldNotBeRead() {
        // Two readable; song 3 without its title, another without its id: Qobuz counts the four.
        favourites = listOf(item(1), item(2), item(3, title = null), item(4, title = "Lost Song", withId = false))
        total = 4
        val b = page(0)
        assertNull(b.getString("error"))
        assertEquals(listOf("101", "102"), ids(b))
        assertEquals("the entries listed, as before", 2, b.getInt("total"))
        assertFalse(b.containsKey("next"))
        assertEquals(4, b.getInt("likedTotal"))
        val skipped = parseJson(b.getString("likedSkipped")!!).arr
        assertEquals(listOf("103" to "", "" to "Lost Song"), skipped.map { it["id"].str to it["title"].str })
        assertEquals(listOf("Band"), skipped[0]["artists"].arr.map { it.str })
        assertEquals("Album", skipped[0]["album"].str)
    }

    @Test fun anOlderTrackhopReadsThePagesAsBefore() {
        // 450 favourites: two pages of the connectors, every entry once, "total" the entries listed.
        favourites = (1..450).map { item(it) }
        total = 450
        val first = page(0)
        val second = page(400)
        assertEquals((1..450).map { "${100 + it}" }, ids(first) + ids(second))
        assertEquals(listOf(450, 450), listOf(first.getInt("total"), second.getInt("total")))
        assertEquals(400, first.getInt("next"))
        assertFalse(second.containsKey("next"))
        assertEquals("the count, in a key of its own, on the first page", 450, first.getInt("likedTotal"))
        assertFalse("nothing left out, nothing to tell", first.containsKey("likedSkipped"))
        assertFalse(second.containsKey("likedTotal") || second.containsKey("likedSkipped"))
        assertEquals("one listing read once", 1, reads("/favorite/getUserFavorites").size)
        // A playlist is not the favourites: no count.
        val playlist = page(0, "7001")
        assertEquals(listOf("101"), ids(playlist))
        assertFalse(playlist.containsKey("likedTotal") || playlist.containsKey("likedSkipped"))
    }

    @Test fun withoutQobuzsTotalThereIsNoCount() {
        favourites = listOf(item(1), item(2, title = null))
        total = null
        val b = page(0)
        assertEquals(listOf("101"), ids(b))
        assertFalse(b.containsKey("likedTotal"))
        assertEquals("the entry left out is told all the same", 1, parseJson(b.getString("likedSkipped")!!).arr.size)
    }

    @Test fun favouritesReadForAFindKeepTheirCountForThePages() {
        favourites = listOf(item(1), item(2), item(3, title = null))
        total = 3
        val found = BridgeCore.call(app, "qobuz.find", "__liked__", Bundle().apply { putStringArray("ids", arrayOf("102")) })
        assertEquals(listOf("102"), ids(found))
        assertEquals(3, page(0).getInt("likedTotal"))
        assertEquals("the pages served from the listing the find read", 1, reads("/favorite/getUserFavorites").size)
    }

    @Test fun aTrackQobuzStillStreamsIsPlayable() {
        val b = offer("5001")
        assertNull(b.getString("error"))
        assertEquals("playable", b.getString("offer"))
        val r = reads("/track/get").single()
        assertEquals("/api.json/0.2/track/get", r.requestUrl!!.encodedPath)
        assertEquals("5001", r.requestUrl!!.queryParameter("track_id"))
        assertEquals("GET", r.method)
        assertEquals("798273057", r.getHeader("X-App-Id"))
        assertEquals(token, r.getHeader("X-User-Auth-Token"))
        assertNull("not signed", r.requestUrl!!.queryParameter("request_sig"))
    }

    @Test fun aTrackQobuzNoLongerStreamsOrShowsIsUnavailable() {
        lookups["5002"] = 200 to """{"id":5002,"title":"Song","streamable":false,"purchasable":true,"previewable":true,"sampleable":true,"displayable":true}"""
        lookups["5003"] = 200 to """{"id":5003,"title":"Song","streamable":true,"displayable":false}"""
        assertEquals("bought or sampled is not played", "unavailable", offer("5002").getString("offer"))
        assertEquals("no longer shown", "unavailable", offer("5003").getString("offer"))
    }

    @Test fun aTrackQobuzNoLongerFindsIsUnavailable() {
        lookups["5004"] = 404 to """{"status":"error","code":404,"message":"No result matching given argument"}"""
        // The same, said in a 200.
        lookups["5005"] = 200 to """{"status":"error","code":404,"message":"No result matching given argument"}"""
        assertEquals("unavailable", offer("5004").getString("offer"))
        assertEquals("unavailable", offer("5005").getString("offer"))
    }

    @Test fun anAnswerThatDoesNotSayWhetherItStreamsIsUnknown() {
        lookups["5006"] = 200 to """{"id":5006,"title":"Song","purchasable":true}"""
        lookups["5007"] = 200 to """{"id":5007,"title":"Song","streamable":"perhaps"}"""
        assertEquals("unknown", offer("5006").getString("offer"))
        assertEquals("unknown", offer("5007").getString("offer"))
    }

    @Test fun aFailedLookupGivesQobuzsStatus() {
        lookups["5008"] = 429 to ""
        lookups["5009"] = 503 to "<html>down for maintenance</html>"
        lookups["5010"] = 200 to """{"title":"no id"}"""
        offer("5008").let { assertTrue(it.getString("error")!!.contains("429")); assertEquals(429, it.getInt("status")) }
        offer("5009").let { assertEquals("Qobuz HTTP 503", it.getString("error")); assertEquals(503, it.getInt("status")) }
        offer("5010").let {
            assertEquals("Qobuz: no track in the answer for 5010", it.getString("error"))
            assertFalse("about that song alone", it.containsKey("status"))
        }
        assertEquals("missing track id", offer(null).getString("error"))
    }

    @Test fun aLookupTheSiteTurnsAwayEndsAtOnce() {
        lookups["5011"] = 403 to "<html>Access denied</html>"
        val b = offer("5011")
        assertTrue(b.getString("error")!!.contains("403"))
        assertEquals("as Qobuz unavailable for now", 503, b.getInt("status"))
        assertEquals("asked once, without the waits of a listing", 1, reads("/track/get").size)
    }

    @Test fun anEndedSessionSaysSo() {
        lookups["5012"] = 401 to """{"status":"error","code":401,"message":"User authentication is required."}"""
        val b = offer("5012")
        assertEquals(QobuzWebClient.EXPIRED, b.getString("error"))
        assertEquals(401, b.getInt("status"))
    }
}
