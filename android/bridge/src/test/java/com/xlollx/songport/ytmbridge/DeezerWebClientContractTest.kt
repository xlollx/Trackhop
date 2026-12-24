package com.xlollx.songport.ytmbridge

import android.app.Application
import kotlinx.serialization.json.JsonElement
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Deezer through the web player's gateway (gw-light.php) and the public catalogue API, against a
 * local mock server. The answers below are built from the formats open-source gateway clients
 * document (deemix, deezer-py: `results`/`error`, SNG_ID, SNG_TITLE, ISRC, checkForm...) and from
 * developers.deezer.com for the public API. They pin what this client sends and what it makes of
 * each answer; they have NOT been checked against a live Deezer account.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DeezerWebClientContractTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var dz: DeezerWebClient
    private var userData = """{"error":[],"results":{"USER":{"USER_ID":1234567,"BLOG_NAME":"dzuser","LOVEDTRACKS_ID":"9001"},"checkForm":"tok-1","SESSION_ID":"s1"}}"""
    private var userDataCookie: String? = null

    @Before fun setUp() {
        BridgeMock.start()
        BridgeMock.fixed = { r ->
            if (r.requestUrl?.queryParameter("method") == "deezer.getUserData") {
                MockResponse().setBody(userData).apply { userDataCookie?.let { setHeader("Set-Cookie", it) } }
            } else null
        }
        app = RuntimeEnvironment.getApplication()
        DeezerBridge.session.clear(app)
        DeezerBridge.session.save(app, "arl=arl-cookie; dzr_uniq_id=u1", "dzuser")
        DeezerWebClient.forget()
        DeezerWebClient.quotaWaitMs = 1
        DeezerWebClient.pauseMs = 0
        DeezerWebClient.limitWaitMs = 1
        DeezerWebClient.limitBudgetMs = 90_000
        dz = DeezerWebClient(app)
    }

    @After fun tearDown() { BridgeMock.stop() }

    private fun call(i: Int): RecordedRequest = BridgeMock.calls[i]
    private fun RecordedRequest.json(): JsonElement = parseJson(body.clone().readUtf8())
    private fun RecordedRequest.host() = getHeader(BridgeMock.ORIGINAL_HOST)
    private fun RecordedRequest.method() = requestUrl!!.queryParameter("method")
    private fun answer(body: String, code: Int = 200) = BridgeMock.answer(body, code)
    private fun ok(results: String) = answer("""{"error":[],"results":$results}""")
    private fun userDataCalls() = BridgeMock.all.count { it.requestUrl?.queryParameter("method") == "deezer.getUserData" }

    private fun song(id: String, title: String, artist: String = "Daft Punk", version: String = "", artists: String = """[{"ART_ID":"27","ART_NAME":"$artist"}]""", extra: String = "") =
        """{"SNG_ID":"$id","SNG_TITLE":"$title","VERSION":"$version","ART_NAME":"$artist","ARTISTS":$artists,
            "ALB_TITLE":"Discovery","DURATION":"224","ISRC":"GBDUW00000$id","EXPLICIT_LYRICS":"0","DATE_ADD":1700000000,"__TYPE__":"song"$extra}"""

    private fun assertGateway(r: RecordedRequest, method: String) {
        assertEquals("POST", r.method)
        assertEquals("www.deezer.com", r.host())
        assertEquals("/ajax/gw-light.php", r.requestUrl!!.encodedPath)
        assertEquals(method, r.method())
        assertEquals("tok-1", r.requestUrl!!.queryParameter("api_token"))
        assertEquals("3", r.requestUrl!!.queryParameter("input"))
        assertEquals("1.0", r.requestUrl!!.queryParameter("api_version"))
        assertTrue(r.getHeader("Cookie")!!.contains("arl=arl-cookie"))
        assertEquals("https://www.deezer.com", r.getHeader("Origin"))
        assertEquals("application/json", r.getHeader("Content-Type")!!.substringBefore(';'))
    }

    // ------------------------------------------------------------------ session

    @Test fun theTokenComesFromGetUserDataWithANullToken() {
        ok("""{"TAB":{"playlists":{"data":[],"count":0,"total":0}}}""")
        dz.libraryPlaylists()
        val first = BridgeMock.all.first()
        assertEquals("deezer.getUserData", first.requestUrl!!.queryParameter("method"))
        assertEquals("null", first.requestUrl!!.queryParameter("api_token"))
        assertGateway(call(0), "deezer.pageProfile")
    }

    @Test fun theGatewaySidTravelsWithTheToken() {
        userDataCookie = "sid=fr0123456789abcdef; path=/; domain=.deezer.com; secure; HttpOnly"
        ok("""{"TAB":{"playlists":{"data":[]}}}""")
        dz.libraryPlaylists()
        val cookie = call(0).getHeader("Cookie")!!
        assertTrue(cookie, cookie.contains("sid=fr0123456789abcdef"))
        assertTrue(cookie.contains("arl=arl-cookie"))
    }

    @Test fun aStaleTokenIsRenewedOnceAndTheCallRepeated() {
        answer("""{"error":{"VALID_TOKEN_REQUIRED":"Invalid CSRF token"},"results":{}}""")
        ok("987654")
        val p = dz.createPlaylist("New", "")
        assertEquals("987654", p.id)
        assertEquals(2, userDataCalls())
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun aRefusedSessionIsRenewedOnceFromTheSignInThenNeedsASignIn() {
        DeezerBridge.session.put(app, "sid", "fr-stale")
        answer("", code = 401)
        ok("987654")
        assertEquals("987654", dz.createPlaylist("New", "").id)
        assertEquals(2, userDataCalls())
        // The renewed call goes without the refused short session; the sign-in's cookies stay.
        assertTrue(!(call(1).getHeader("Cookie") ?: "").contains("fr-stale"))
        assertTrue(DeezerBridge.session.isConnected(app))
        // Refused again: "sign in again", without a loop.
        answer("", code = 403)
        answer("", code = 403)
        try { dz.createPlaylist("New", ""); fail() } catch (e: BridgeException) { assertEquals(DeezerWebClient.EXPIRED, e.message) }
        assertEquals(4, BridgeMock.calls.size)
        assertTrue(DeezerBridge.session.isConnected(app))
    }

    @Test fun aSignedOutSessionSaysWhatToDoAndNamesNoApp() {
        userData = """{"error":[],"results":{"USER":{"USER_ID":0},"checkForm":"visitor"}}"""
        try { dz.libraryPlaylists(); fail() } catch (e: BridgeException) {
            assertEquals(DeezerWebClient.EXPIRED, e.message)
            assertTrue(e.message!!.contains("sign out of Deezer and sign in again"))
            assertTrue(!e.message!!.contains("Trackhop") && !e.message!!.contains("Bridge"))
        }
        assertEquals(0, BridgeMock.calls.size)
    }

    @Test fun anAuthErrorFromAnyMethodIsTheExpiredSession() {
        answer("""{"error":{"NEED_USER_AUTH_REQUIRED":"User must be authenticated"},"results":{}}""")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertEquals(DeezerWebClient.EXPIRED, e.message) }
    }

    @Test fun otherGatewayErrorsAreReportedWithTheMethod() {
        answer("""{"error":{"DATA_ERROR":"playlist does not exist"},"results":{}}""")
        try { dz.deletePlaylist("5"); fail() } catch (e: BridgeException) { assertEquals("Deezer playlist.delete: DATA_ERROR: playlist does not exist", e.message) }
    }

    // ------------------------------------------------------------------ reads

    @Test fun libraryListsPlaylistsWithoutLovedTracksAndKnowsWhichAreOwned() {
        ok("""{"TAB":{"playlists":{"data":[
            {"PLAYLIST_ID":"9001","TITLE":"Loved Tracks","NB_SONG":"3","PARENT_USER_ID":"1234567"},
            {"PLAYLIST_ID":"111","TITLE":"Mine – 日本語","NB_SONG":"2","PARENT_USER_ID":"1234567","DESCRIPTION":"d"},
            {"PLAYLIST_ID":222,"TITLE":"Followed","NB_SONG":40,"PARENT_USER_ID":"5"}],"count":3,"total":3}}}""")
        val lists = dz.libraryPlaylists()
        assertEquals(listOf("111", "222"), lists.map { it.id })
        assertEquals("Mine – 日本語", lists[0].name)
        assertEquals(2, lists[0].count)
        assertEquals(true, lists[0].owned)
        assertEquals(false, lists[1].owned)
        val body = call(0).json()
        assertEquals("1234567", body["USER_ID"].str)
        assertEquals("playlists", body["tab"].str)
    }

    @Test fun playlistTracksCarryIsrcVersionArtistsAndSkipUploads() {
        ok("""{"data":[
            ${song("3135556", "Harder, Better, Faster, Stronger")},
            ${song("3135557", "One More Time", version = "(Live)", artists = """[{"ART_NAME":"Daft Punk"},{"ART_NAME":"Romanthony"}]""", extra = ""","EXPLICIT_TRACK_CONTENT":{"EXPLICIT_LYRICS_STATUS":1}""")},
            {"SNG_ID":"-12345","SNG_TITLE":"my upload.mp3","DURATION":"100","__TYPE__":"song"}],"count":3,"total":3}""")
        val t = dz.playlistTracks("111")
        assertEquals(2, t.size)
        assertEquals("3135556", t[0].id)
        assertEquals("GBDUW000003135556", t[0].isrc)
        assertEquals(224_000L, t[0].durationMs)
        assertEquals(listOf("Daft Punk"), t[0].artists)
        assertEquals("Discovery", t[0].album)
        assertEquals(false, t[0].explicit)
        assertEquals(1_700_000_000_000L, t[0].addedAt)
        assertEquals("One More Time (Live)", t[1].title)
        assertEquals(listOf("Daft Punk", "Romanthony"), t[1].artists)
        assertEquals(true, t[1].explicit)
        assertNull(t[1].setVideoId) // removal is by track id
        assertGateway(call(0), "playlist.getSongs")
        assertEquals("111", call(0).json()["PLAYLIST_ID"].str)
        assertEquals(-1L, call(0).json()["nb"].long)
    }

    /** A later page that brings nothing is not the end of a playlist Deezer counts eight songs for. */
    @Test fun aLaterPageThatBringsNothingIsAnErrorNotAShorterPlaylist() {
        ok("""{"data":[${song("1", "One")},${song("2", "Two")},${song("3", "Three")}],"count":3,"total":8}""")
        ok("""{"data":[],"count":0,"total":8}""")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 3 of the 8")) }
        assertEquals(3L, call(1).json()["start"].long)
    }

    /** The same for a later answer of another shape (no list, no count). */
    @Test fun aLaterAnswerOfAnotherShapeIsAnErrorNotAShorterPlaylist() {
        ok("""{"data":[${song("1", "One")},${song("2", "Two")},${song("3", "Three")}],"count":3,"total":8}""")
        ok("{}")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 3 of the 8")) }
    }

    /** Deezer counts a song or two it never sends: the playlist as it is, read like yesterday. Refused, it could never be read again. */
    @Test fun aCountALittleAboveWhatComesIsThePlaylistAsItIs() {
        ok("""{"data":[${song("1", "One")},${song("2", "Two")},${song("3", "Three")}],"count":3,"total":5}""")
        ok("""{"data":[],"count":0,"total":5}""")
        assertEquals(3, dz.playlistTracks("111").size)
    }

    /** The last hundred lost from a playlist of five thousand are 2% of it: a lost page all the same, an error. */
    @Test fun aLostPageOfALongPlaylistIsAnErrorEvenUnderTwoPercent() {
        ok("""{"data":[${(1..4900).joinToString(",") { song("$it", "Song $it") }}],"count":4900,"total":5000}""")
        ok("""{"data":[],"count":0,"total":5000}""")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 4900 of the 5000")) }
    }

    /**
     * Deezer counts the account's own uploads in a playlist (NB_SONG) and a listing never holds them:
     * once one was read, the count Trackhop is given is the songs a listing can hold, so the playlist
     * does not look a song short at every sync.
     */
    @Test fun thePlaylistsCountLeavesOutTheUploadsItsListingSkipped() {
        val header = """{"DATA":{"PLAYLIST_ID":"111","TITLE":"Mine","NB_SONG":"3","PARENT_USER_ID":"1234567"}}"""
        ok(header)
        assertEquals(3, dz.playlistInfo("111").count)
        ok("""{"data":[${song("1", "One")},${song("2", "Two")},{"SNG_ID":"-12345","SNG_TITLE":"my upload.mp3","DURATION":"100","__TYPE__":"song"}],"count":3,"total":3}""")
        val read = dz.playlistTracks("111").size
        assertEquals(2, read)
        ok(header)
        assertEquals(read, dz.playlistInfo("111").count)
        ok("""{"TAB":{"playlists":{"data":[{"PLAYLIST_ID":"111","TITLE":"Mine","NB_SONG":"3","PARENT_USER_ID":"1234567"},
            {"PLAYLIST_ID":"222","TITLE":"Other","NB_SONG":"3","PARENT_USER_ID":"1234567"}],"count":2,"total":2}}}""")
        assertEquals(listOf(read, 3), dz.libraryPlaylists().map { it.count })
        // The upload taken out of the playlist: the next listing says so, and the count is Deezer's again.
        ok("""{"data":[${song("1", "One")},${song("2", "Two")}],"count":2,"total":2}""")
        dz.playlistTracks("111")
        ok("""{"DATA":{"PLAYLIST_ID":"111","TITLE":"Mine","NB_SONG":"2","PARENT_USER_ID":"1234567"}}""")
        assertEquals(2, dz.playlistInfo("111").count)
    }

    @Test fun aListingThatCannotBeReadIsAnErrorNotAnEmptyPlaylist() {
        val broken = (1..12).joinToString(",") { """{"SNG_ID":"$it","TITLE_MOVED":"x","__TYPE__":"song"}""" }
        ok("""{"data":[$broken],"total":12}""")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("12 of 12")) }
    }

    @Test fun anEmptyAnswerForANonEmptyPlaylistIsAnError() {
        ok("""{"data":[],"total":5}""")
        try { dz.playlistTracks("111"); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("nothing readable")) }
    }

    @Test fun likedTracksAreTheFavouriteIdsInOrderWithTheirDetails() {
        ok("""{"data":[{"SNG_ID":"3135557","DATE_FAVORITE":1710000000,"__TYPE__":"song"},{"SNG_ID":"3135556","DATE_FAVORITE":1690000000,"__TYPE__":"song"}],"total":2,"checksum":"c1"}""")
        ok("""{"data":[${song("3135556", "Harder")},${song("3135557", "One More Time")}],"count":2}""")
        val t = dz.likedTracks()
        assertEquals(listOf("3135557", "3135556"), t.map { it.id })
        // The day it was liked, not the song's own DATE_ADD (1700000000 in both details).
        assertEquals(listOf(1_710_000_000_000L, 1_690_000_000_000L), t.map { it.addedAt })
        assertGateway(call(0), "song.getFavoriteIds")
        assertGateway(call(1), "song.getListData")
        assertEquals(listOf("3135557", "3135556"), call(1).json()["SNG_IDS"].arr.map { it.str })
    }

    /** Oldest first as the gateway sends them, two liked in the same second (an import): newest first all the same. */
    @Test fun likedTracksWithDatesAreSortedNewestFirst() {
        ok("""{"data":[{"SNG_ID":"1","DATE_FAVORITE":1700000000},{"SNG_ID":"2","DATE_FAVORITE":1710000000},{"SNG_ID":"3","DATE_FAVORITE":1710000000}],"total":3,"checksum":"c1"}""")
        ok("""{"data":[${song("1", "Oldest")},${song("2", "Middle")},${song("3", "Newest")}],"count":3}""")
        assertEquals(listOf("3", "2", "1"), dz.likedTracks().map { it.id })
    }

    /** A list without the dates: its order is all there is. */
    @Test fun likedTracksWithoutDatesAreTheGatewaysOrderReversed() {
        ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"},{"SNG_ID":"3"}],"total":3,"checksum":"c1"}""")
        ok("""{"data":[${song("1", "Oldest")},${song("2", "Middle")},${song("3", "Newest")}],"count":3}""")
        assertEquals(listOf("3", "2", "1"), dz.likedTracks().map { it.id })
    }

    /** Deezer counts six favourites and gives two ids, then nothing more: an error, never a list of two. */
    @Test fun favouritesShortOfDeezersCountAreAnError() {
        ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}],"total":6,"checksum":"c1"}""")
        ok("""{"data":[],"total":6,"checksum":"c1"}""")
        try { dz.liked(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 2 of the 6")) }
        assertEquals(listOf(0L, 2L), (0 until 2).map { call(it).json()["start"].long })
        assertEquals(2, BridgeMock.calls.size)
    }

    /** An answer that ignores where to start gives the first ids again: not counted twice, an error all the same. */
    @Test fun favouritesRepeatedInsteadOfContinuedAreAnError() {
        repeat(2) { ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}],"total":6,"checksum":"c1"}""") }
        try { dz.liked(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 2 of the 6")) }
    }

    /** Favourites one under Deezer's count go through with that count: Trackhop adds from them and its removals wait. */
    @Test fun favouritesALittleUnderDeezersCountComeWithIt() {
        ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}],"total":3,"checksum":"c1"}""")
        ok("""{"data":[],"total":3,"checksum":"c1"}""")
        ok("""{"data":[${song("1", "Older")},${song("2", "Newer")}],"count":2}""")
        val l = dz.liked()
        assertEquals(listOf("2", "1"), l.tracks.map { it.id })
        assertEquals(3, l.total)
    }

    /**
     * An id Deezer sends twice is two of the favourites it counts and one here: the count is held
     * against what was received, and the list is whole. It was held against the ids kept, and refused.
     */
    @Test fun aFavouriteSentTwiceIsCountedAsReceived() {
        ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"},{"SNG_ID":"2"},{"SNG_ID":"3"},{"SNG_ID":"3"},{"SNG_ID":"3"}],"total":6,"checksum":"c1"}""")
        ok("""{"data":[${song("1", "Oldest")},${song("2", "Middle")},${song("3", "Newest")}],"count":3}""")
        val l = dz.liked()
        assertEquals(listOf("3", "2", "1"), l.tracks.map { it.id })
        assertEquals("the favourites as the listing holds them, for Trackhop to compare", 3, l.total)
        assertEquals(2, BridgeMock.calls.size)
    }

    /** The last hundred ids lost from ten thousand favourites are 1% of them: a lost page all the same, an error. */
    @Test fun aLostPageOfManyFavouritesIsAnErrorEvenUnderTwoPercent() {
        ok("""{"data":[${(1..9900).joinToString(",") { """{"SNG_ID":"$it"}""" }}],"total":10000,"checksum":"c1"}""")
        ok("""{"data":[],"total":10000,"checksum":"c1"}""")
        try { dz.liked(); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.contains("listed 9900 of the 10000")) }
    }

    /** Past what one answer holds the rest is asked for; with Deezer's count and the favourites it gave no details for. */
    @Test fun favouritesAreReadToTheirEndWithDeezersCountAndTheOnesNotRead() {
        ok("""{"data":[{"SNG_ID":"1"},{"SNG_ID":"2"}],"total":4,"checksum":"c1"}""")
        ok("""{"data":[{"SNG_ID":"3"},{"SNG_ID":"-77"}],"total":4,"checksum":"c1"}""")
        ok("""{"data":[${song("1", "Oldest")},${song("2", "Middle")},${song("3", "Newest")}],"count":3}""")
        val l = dz.liked()
        assertEquals(listOf("3", "2", "1"), l.tracks.map { it.id })
        assertEquals(4, l.total)
        assertEquals(listOf("-77"), l.skipped.map { it.id })
        assertEquals(2L, call(1).json()["start"].long)
    }

    @Test fun noLikedTracksIsAnEmptyList() {
        ok("""{"data":[],"total":0,"checksum":"c0"}""")
        assertEquals(0, dz.likedTracks().size)
    }

    @Test fun versionIsThePlaylistChecksum() {
        ok("""{"DATA":{"PLAYLIST_ID":"111","TITLE":"Mine","NB_SONG":2,"PARENT_USER_ID":"1234567","CHECKSUM":"abc123"},"SONGS":{"data":[]}}""")
        assertEquals("abc123", dz.version("111"))
        assertGateway(call(0), "deezer.pagePlaylist")
        ok("""{"data":[{"SNG_ID":"1"}],"total":7,"checksum":"fav9"}""")
        assertEquals("fav9", dz.version("__liked__"))
    }

    @Test fun playlistInfoReadsThePageHeader() {
        ok("""{"DATA":{"PLAYLIST_ID":"111","TITLE":"Mine","NB_SONG":"2","PARENT_USER_ID":"1234567","DESCRIPTION":"desc"}}""")
        val p = dz.playlistInfo("111")
        assertEquals("Mine", p.name); assertEquals(2, p.count); assertEquals(true, p.owned); assertEquals("desc", p.description)
    }

    // ------------------------------------------------------------------ writes

    /**
     * The answer to a write lost on the way back: Deezer may have made the playlist, so the call is
     * not sent a second time (it used to be, and a second playlist of the same name was left empty).
     */
    @Test fun aWriteWhoseAnswerIsLostIsNotSentAgain() {
        var cut = true
        BridgeMock.lost = { r -> (r.url.queryParameter("method") == "playlist.create" && cut).also { if (it) cut = false } }
        ok("987654"); ok("987655")
        try { dz.createPlaylist("Synced", ""); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.startsWith("Deezer unreachable")) }
        assertEquals(listOf("playlist.create"), BridgeMock.calls.map { it.method() })
    }

    /** The same with the line cut under a connection already used, where OkHttp sends a request again by itself. */
    @Test fun aWriteOnAConnectionThatDropsArrivesOnce() {
        BridgeMock.queue.add(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST))
        ok("987655")
        try { dz.createPlaylist("Synced", ""); fail() } catch (e: BridgeException) { assertTrue(e.message, e.message!!.startsWith("Deezer unreachable")) }
        assertEquals(listOf("playlist.create"), BridgeMock.calls.map { it.method() })
    }

    /** A read whose answer is lost is asked again, as before. */
    @Test fun aReadWhoseAnswerIsLostIsAskedAgain() {
        var cut = true
        BridgeMock.lost = { r -> (r.url.queryParameter("method") == "playlist.getSongs" && cut).also { if (it) cut = false } }
        repeat(2) { ok("""{"data":[${song("1", "One")}],"count":1,"total":1}""") }
        assertEquals(1, dz.playlistTracks("111").size)
        assertEquals(listOf("playlist.getSongs", "playlist.getSongs"), BridgeMock.calls.map { it.method() })
    }

    @Test fun createIsPrivateAndEmpty() {
        ok("987654")
        val p = dz.createPlaylist("Synced – ✓", "Synced with Trackhop")
        assertEquals("987654", p.id); assertEquals(true, p.owned)
        assertGateway(call(0), "playlist.create")
        val b = call(0).json()
        assertEquals("Synced – ✓", b["title"].str)
        assertEquals(1L, b["status"].long)
        assertEquals(0, b["songs"].arr.size)
    }

    @Test fun addAndRemoveSendSongPairsAsNumbers() {
        ok("true"); ok("true")
        dz.addToPlaylist("111", listOf("3135556", "3135557"))
        dz.removeFromPlaylist("111", listOf("3135556", "3135556"))
        assertGateway(call(0), "playlist.addSongs")
        val add = call(0).json()
        assertEquals(111L, add["playlist_id"].long)
        assertEquals(-1L, add["offset"].long)
        assertEquals("[[3135556,0],[3135557,0]]", add["songs"].toString())
        assertGateway(call(1), "playlist.deleteSongs")
        assertEquals("[[3135556,0]]", call(1).json()["songs"].toString())
    }

    @Test fun addInBatchesOfAHundred() {
        repeat(3) { ok("true") }
        dz.addToPlaylist("111", (1..250).map { it.toString() })
        assertEquals(listOf(100, 100, 50), BridgeMock.calls.map { parseJson(it.body.clone().readUtf8())["songs"].arr.size })
    }

    @Test fun renameAndDelete() {
        ok("true"); ok("true")
        dz.renamePlaylist("111", "New name")
        dz.deletePlaylist("111")
        assertGateway(call(0), "playlist.update")
        assertEquals("New name", call(0).json()["title"].str)
        assertEquals(111L, call(0).json()["playlist_id"].long)
        assertNull(call(0).json()["songs"]) // a rename never touches the tracks
        assertGateway(call(1), "playlist.delete")
    }

    @Test fun likingIsOneFavouriteCallPerTrack() {
        ok("true"); ok("true"); ok("true")
        val l = dz.like(listOf("1", "2"), on = true)
        dz.like(listOf("3"), on = false)
        assertEquals(listOf("favorite_song.add", "favorite_song.add", "favorite_song.remove"), BridgeMock.calls.map { it.method() })
        assertEquals(1L, call(0).json()["SNG_ID"].long)
        assertEquals(listOf("1", "2"), l.done)
        assertTrue(l.left.isEmpty())
        assertNull(l.why)
    }

    // 2.1.4: Deezer limited the likes after a few hundred; the rest was lost as "not found".

    @Test fun aLimitOnLikesIsWaitedOutAndTheLikesGoOn() {
        DeezerWebClient.limitWaitMs = 1
        ok("true"); ok("true")
        answer("", code = 429)
        answer("""{"error":{"QUOTA_EXCEEDED":"Too many requests"},"results":{}}""")
        ok("true"); ok("true")
        val l = dz.like(listOf("1", "2", "3", "4"), on = true)
        assertEquals(listOf("1", "2", "3", "4"), l.done)
        assertTrue(l.left.isEmpty())
        // Track 3 asked three times (two limits, then taken): retried, never skipped, never twice taken.
        assertEquals(listOf(1L, 2L, 3L, 3L, 3L, 4L), BridgeMock.calls.map { it.json()["SNG_ID"].long })
    }

    @Test fun aLimitThatLastsStopsCleanlyAndNamesWhatIsLeft() {
        DeezerWebClient.limitWaitMs = 1
        ok("true"); ok("true")
        repeat(DeezerWebClient.LIMIT_RETRIES + 1) { answer("""{"error":{"QUOTA_EXCEEDED":"Too many requests"},"results":{}}""") }
        val l = dz.like(listOf("1", "2", "3", "4", "5"), on = true)
        assertEquals(listOf("1", "2"), l.done)
        assertEquals(listOf("3", "4", "5"), l.left)
        // Deezer's reason, without ids or the token.
        assertTrue(l.why, l.why!!.contains("limited") && l.why!!.contains("QUOTA_EXCEEDED"))
        assertTrue(l.why, !l.why!!.contains("tok-1") && !l.why!!.contains("SNG"))
        // Bounded: the first try and LIMIT_RETRIES more, then nothing; 4 and 5 never asked.
        assertEquals(2 + 1 + DeezerWebClient.LIMIT_RETRIES, BridgeMock.calls.size)
    }

    @Test fun aLimitAsksForTheWaitDeezerNames() {
        DeezerWebClient.limitWaitMs = 60_000 // never used: Deezer says how long
        BridgeMock.answer("", 429, "Retry-After" to "1")
        ok("true")
        val started = System.currentTimeMillis()
        val l = dz.like(listOf("1"), on = true)
        assertEquals(listOf("1"), l.done)
        assertTrue(System.currentTimeMillis() - started in 900L..30_000L)
    }

    @Test fun anotherRefusalAfterSomeLikesStopsWithTheRestLeft() {
        ok("true")
        answer("""{"error":{"DATA_ERROR":"song not available"},"results":{}}""")
        val l = dz.like(listOf("1", "2", "3"), on = true)
        assertEquals(listOf("1"), l.done)
        assertEquals(listOf("2", "3"), l.left)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun theConnectorsHandWhatIsLeftToAnAppThatAsksAndAnErrorToAnOlderOne() {
        fun limited() = repeat(DeezerWebClient.LIMIT_RETRIES + 1) { answer("", code = 429) }
        fun ids(partial: Boolean) = android.os.Bundle().apply { putStringArray("ids", arrayOf("1", "2", "3")); if (partial) putBoolean("partial", true) }
        ok("true"); limited()
        val b = BridgeCore.call(app, "deezer.add", "__liked__", ids(partial = true))
        assertNull(b.getString("error"))
        assertEquals(listOf("2", "3"), b.getStringArray("notAdded")!!.toList())
        assertTrue(b.getString("notAddedWhy")!!.contains("429"))
        // Trackhop 2.1.3 and older: the error it always had, at once, without a single wait.
        BridgeMock.calls.clear()
        DeezerWebClient.limitWaitMs = 60_000
        ok("true"); answer("", code = 429)
        val started = System.currentTimeMillis()
        assertTrue(BridgeCore.call(app, "deezer.add", "__liked__", ids(partial = false)).getString("error")!!.contains("429"))
        assertEquals(2, BridgeMock.calls.size)
        assertTrue(System.currentTimeMillis() - started < 10_000)
    }

    @Test fun theWaitsAreCountedForTheWholeCallNotForEachSong() {
        // Every song limited once, then taken: three waits in all, then the rest is handed back.
        repeat(4) { answer("", code = 429); ok("true") }
        val l = dz.like(listOf("1", "2", "3", "4", "5"), on = true)
        assertEquals(listOf("1", "2", "3"), l.done)
        assertEquals(listOf("4", "5"), l.left)
        assertEquals(3 * 2 + 1, BridgeMock.calls.size)
    }

    @Test fun theWaitsStopAtTheirTotalTime() {
        DeezerWebClient.limitWaitMs = 40
        DeezerWebClient.limitBudgetMs = 100
        // 40 ms, then 80 ms would pass the 100 ms in all: the rest is handed back after one wait.
        answer("", code = 429); ok("true"); answer("", code = 429)
        val l = dz.like(listOf("1", "2", "3"), on = true)
        assertEquals(listOf("1"), l.done)
        assertEquals(listOf("2", "3"), l.left)
        assertEquals(3, BridgeMock.calls.size)
    }

    @Test fun aSessionGoneAfterSomeLikesIsAnErrorNotSongsLeftForLater() {
        ok("true")
        answer("", code = 401); answer("", code = 401)
        try { dz.like(listOf("1", "2", "3"), on = true); fail() } catch (e: BridgeException) { assertEquals(DeezerWebClient.EXPIRED, e.message) }
    }

    @Test fun aRefusalBeforeAnyLikeIsAnErrorAsBefore() {
        answer("""{"error":{"DATA_ERROR":"song not available"},"results":{}}""")
        try { dz.like(listOf("1", "2"), on = true); fail() } catch (e: BridgeException) { assertTrue(e.message!!.contains("DATA_ERROR")) }
    }

    // ------------------------------------------------------------------ public catalogue

    @Test fun searchGoesByIsrcFirstWithoutTheSession() {
        answer("""{"id":3135556,"type":"track","title":"Harder, Better, Faster, Stronger","isrc":"GBDUW0000059","duration":224,"explicit_lyrics":false,"readable":true,
            "release_date":"2001-03-07","artist":{"id":27,"name":"Daft Punk"},"contributors":[{"id":27,"name":"Daft Punk","role":"Main"}],"album":{"id":302127,"title":"Discovery"}}""")
        val r = dz.search("Daft Punk Harder", "gbduw0000059")
        assertEquals(1, r.size)
        assertEquals("GBDUW0000059", r[0].isrc)
        assertEquals(2001, r[0].year)
        val c = call(0)
        assertEquals("api.deezer.com", c.host())
        assertEquals("/track/isrc:GBDUW0000059", c.requestUrl!!.encodedPath)
        assertNull(c.getHeader("Cookie"))
        assertEquals(0, userDataCalls())
    }

    @Test fun anUnknownIsrcFallsBackToTextSearch() {
        answer("""{"error":{"type":"DataException","message":"no data","code":800}}""")
        answer("""{"data":[{"id":1,"type":"track","title":"Ñandú","duration":200,"artist":{"name":"Él"},"album":{"title":"A"}}],"total":1}""")
        val r = dz.search("Él Ñandú", "XX0000000000")
        assertEquals("Ñandú", r.single().title)
        assertEquals("/search", call(1).requestUrl!!.encodedPath)
        assertEquals("Él Ñandú", call(1).requestUrl!!.queryParameter("q"))
        assertEquals("10", call(1).requestUrl!!.queryParameter("limit"))
    }

    @Test fun theCatalogueQuotaIsWaitedOut() {
        answer("""{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""")
        answer("""{"data":[],"total":0}""")
        assertEquals(0, dz.search("x", null).size)
        assertEquals(2, BridgeMock.calls.size)
    }

    @Test fun trackLookupOfAMissingIdIsNull() {
        answer("""{"error":{"type":"DataException","message":"no data","code":800}}""")
        assertNull(dz.track("42"))
    }

    @Test fun gatewayErrorShapes() {
        assertNull(DeezerWebClient.errorOf(parseJson("[]")))
        assertNull(DeezerWebClient.errorOf(parseJson("{}")))
        assertEquals("A: b", DeezerWebClient.errorOf(parseJson("""{"A":"b"}""")))
        assertEquals("arl=x; sid=new", DeezerWebClient.withCookie("arl=x; sid=old", "sid", "new"))
    }

    // ------------------------------------------------------------------ Family profiles (#82)

    private val newArl = "f".repeat(64)
    /** A Family account: the holder (1234567, Marco) and two members, one the holder may act as. */
    private var switched = false
    private var switchWorks = true
    private fun family() {
        BridgeMock.fixed = { r ->
            fun ok(results: String, cookie: String? = null) = MockResponse().setBody("""{"error":[],"results":$results}""").apply { cookie?.let { setHeader("Set-Cookie", it) } }
            when (r.requestUrl?.queryParameter("method")) {
                "deezer.getUserData" -> ok(
                    if (switched) """{"USER":{"USER_ID":"222","BLOG_NAME":"Giulia","LOVEDTRACKS_ID":"9002","MULTI_ACCOUNT":{"ENABLED":false}},"checkForm":"tok-2"}"""
                    else """{"USER":{"USER_ID":1234567,"BLOG_NAME":"Marco","LOVEDTRACKS_ID":"9001","MULTI_ACCOUNT":{"ENABLED":true}},"checkForm":"tok-1"}""",
                )
                "deezer.getChildAccounts" -> ok(if (switched) "[]" else """[
                    {"USER_ID":"222","BLOG_NAME":"Giulia","USER_PICTURE":"ab12cd","EXTRA_FAMILY":{"IS_LOGGABLE_AS":true}},
                    {"USER_ID":"333","BLOG_NAME":"Away","EXTRA_FAMILY":{"IS_LOGGABLE_AS":false}},
                    {"USER_ID":"444","FIRSTNAME":"Luca","USER_PICTURE":"","EXTRA_FAMILY":{"IS_LOGGABLE_AS":"1"}}]""")
                "user.loginMulti" -> { if (switchWorks) switched = true; ok("true", if (switchWorks) "arl=$newArl; path=/; domain=.deezer.com; secure; HttpOnly" else null) }
                "deezer.userAutolog" -> ok("true")
                else -> null
            }
        }
    }
    private fun gwCalls(method: String) = BridgeMock.all.filter { it.requestUrl?.queryParameter("method") == method }

    @Test fun aFamilyAccountListsTheProfilesTheHolderMayActAsHolderFirst() {
        family()
        val p = dz.profiles()
        assertEquals(listOf("1234567", "222", "444"), p.map { it.id })
        assertEquals(listOf("Marco", "Giulia", "Luca"), p.map { it.name })
        assertTrue(p[0].holder && p[0].selected)
        assertTrue(!p[1].holder && !p[1].selected)
        assertEquals("https://cdn-images.dzcdn.net/images/user/ab12cd/100x100-000000-80-0-0.jpg", p[1].picture)
        assertNull(p[2].picture)
        assertEquals("1", DeezerBridge.session.get(app, DeezerWebClient.FAMILY))
    }

    @Test fun anAccountThatIsNotFamilyHasNoProfilesAndAsksForNone() {
        assertEquals(0, dz.profiles().size)
        assertEquals(0, gwCalls("deezer.getChildAccounts").size)
        assertEquals("0", DeezerBridge.session.get(app, DeezerWebClient.FAMILY))
    }

    @Test fun choosingAProfileMovesTheSessionThereAndChecksIt() {
        family()
        dz.profiles()
        val u = dz.setProfile("222")
        assertEquals("222", u.id)
        assertEquals("Giulia", u.name)
        val multi = gwCalls("user.loginMulti").single()
        assertEquals(222L, multi.json()["account_id"].long)
        assertEquals("tok-1", multi.requestUrl!!.queryParameter("api_token"))
        assertTrue(multi.getHeader("Cookie")!!.contains("familyUserId=222"))
        assertEquals(1, gwCalls("deezer.userAutolog").size)
        // The sign-in Deezer handed out for the profile is the one used from then on.
        BridgeMock.answer("""{"error":[],"results":{"TAB":{"playlists":{"data":[]}}}}""")
        dz.libraryPlaylists()
        val page = gwCalls("deezer.pageProfile").single()
        assertEquals("222", page.json()["USER_ID"].str)
        assertEquals("tok-2", page.requestUrl!!.queryParameter("api_token"))
        assertTrue(page.getHeader("Cookie")!!.contains("arl=$newArl"))
        assertTrue(!page.getHeader("Cookie")!!.contains("arl=arl-cookie"))
        // Seen from the profile, the family is the one listed from the holder's session.
        val p = dz.profiles()
        assertEquals(listOf("1234567", "222", "444"), p.map { it.id })
        assertTrue(p[1].selected)
    }

    @Test fun everyNewSessionIsMovedToTheChosenProfileAgain() {
        family()
        dz.profiles()
        dz.setProfile("222")
        // A new session: Deezer answers as the holder again until moved.
        switched = false
        DeezerWebClient.forget()
        BridgeMock.answer("""{"error":[],"results":{"TAB":{"playlists":{"data":[]}}}}""")
        dz.libraryPlaylists()
        assertEquals(2, gwCalls("user.loginMulti").size)
        assertEquals("222", gwCalls("deezer.pageProfile").single().json()["USER_ID"].str)
    }

    @Test fun aRefusedSwitchKeepsTheChoiceBeforeAndNeverActsAsAnotherProfile() {
        family()
        dz.profiles()
        switchWorks = false
        try { dz.setProfile("222"); fail() } catch (e: BridgeException) { assertEquals(DeezerWebClient.PROFILE_REFUSED, e.message) }
        assertNull(dz.chosenProfile())
        // A chosen profile Deezer no longer moves to: the calls stop, none goes to the holder's library.
        DeezerBridge.session.put(app, DeezerWebClient.PROFILE, "222")
        DeezerWebClient.forget()
        try { dz.libraryPlaylists(); fail() } catch (e: BridgeException) { assertEquals(DeezerWebClient.PROFILE_REFUSED, e.message) }
        assertEquals(0, gwCalls("deezer.pageProfile").size)
    }

    @Test fun backToTheHoldersOwnProfile() {
        family()
        dz.profiles()
        dz.setProfile("222")
        // The holder is a profile like the others: the session is moved back to it the same way.
        val multi = { switched = false }
        BridgeMock.fixed.let { f -> BridgeMock.fixed = { r -> if (r.requestUrl?.queryParameter("method") == "user.loginMulti" && r.body.clone().readUtf8().contains("1234567")) { multi(); MockResponse().setBody("""{"error":[],"results":true}""") } else f(r) } }
        assertEquals("1234567", dz.setProfile("1234567").id)
        assertTrue(dz.profiles().first { it.holder }.selected)
    }

    // ---- playlist pictures (2.3)

    private fun coverFixture(name: String) = javaClass.getResource("/covers/$name")!!.readText()

    @Test fun libraryPlaylistsCarryTheirPicture() {
        answer(coverFixture("deezer-profile-playlists.json"))
        val lists = dz.libraryPlaylists()
        assertEquals(listOf("111", "222", "333"), lists.map { it.id })
        assertEquals("https://cdn-images.dzcdn.net/images/playlist/a1b2c3d4e5f60718293a4b5c6d7e8f90/500x500-000000-80-0-0.jpg", lists[0].image)
        assertEquals("https://cdn-images.dzcdn.net/images/cover/b2c3d4e5f60718293a4b5c6d7e8f90a1/500x500-000000-80-0-0.jpg", lists[1].image)
        org.junit.Assert.assertNull(lists[2].image)
    }
}
