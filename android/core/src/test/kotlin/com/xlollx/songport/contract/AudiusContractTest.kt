package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.str
import com.xlollx.songport.providers.AudiusProvider
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Audius's public API (docs.audius.co): OAuth 2.0 with PKCE and a developer app's API key, then the
 * REST API at api.audius.co/v1 with the Bearer access. Response shapes follow the docs' SDK reference
 * (snake_case JSON, ids are short strings, durations in seconds); none of it could be tried against
 * the live service here.
 */
class AudiusContractTest : ContractTest() {
    private val au = AudiusProvider()
    private val host = "api.audius.co"

    @Before fun signIn() {
        env.store.updateSettings { it.copy(clientIds = mapOf("audius" to "key123")) }
        env.tokens.set("audius", Tokens("AT1", "RT1", userId = "7eP5n", userName = "me"))
    }

    private fun track(id: String, title: String, artist: String, secs: Int = 200, isrc: String? = null, available: Boolean = true) =
        """{"id":"$id","title":${q(title)},"duration":$secs,"permalink":"/x/$id","is_available":$available,
           ${isrc?.let { "\"isrc\":\"$it\"," } ?: ""}"user":{"id":"u$id","name":${q(artist)},"handle":"h$id"}}"""

    private fun playlist(id: String, name: String, contents: List<Pair<String, Long>>, album: Boolean = false, private: Boolean = false) =
        """{"id":"$id","playlist_name":${q(name)},"description":"d","is_album":$album,"is_private":$private,"track_count":${contents.size},
           "updated_at":"2026-11-01T10:00:00Z","user":{"id":"7eP5n","name":"me"},
           "playlist_contents":[${contents.joinToString(",") { """{"track_id":"${it.first}","timestamp":${it.second}}""" }}]}"""

    // ---- sign-in

    @Test fun theAuthorizeUrlNamesTheAppByItsKeyAndNeedsNoSecret() {
        val u = au.authUrl(env, "st", "chal").toHttpUrl()
        assertEquals("api.audius.co", u.host)
        assertEquals("/v1/oauth/authorize", u.encodedPath)
        assertEquals("code", u.queryParameter("response_type"))
        assertEquals("write", u.queryParameter("scope"))
        assertEquals("key123", u.queryParameter("api_key"))
        assertNull(u.queryParameter("client_id"))
        assertEquals("S256", u.queryParameter("code_challenge_method"))
        assertEquals("chal", u.queryParameter("code_challenge"))
        assertEquals("query", u.queryParameter("response_mode"))
        // Audius takes http(s) redirects only: the phone's app scheme goes through the site's page.
        assertEquals(AudiusProvider.REDIRECT_PAGE, u.queryParameter("redirect_uri"))
        assertTrue(au.isConfigured(env))
        assertFalse(au.setupGuide!!.needsSecret)
    }

    @Test fun noKeyNoSignIn() {
        env.store.updateSettings { it.copy(clientIds = emptyMap()) }
        assertFalse(au.isConfigured(env))
    }

    @Test fun theCodeIsExchangedAsJsonAndTheAccountRead() = runBlocking {
        env.tokens.clear("audius")
        json("""{"access_token":"NEW_AT","refresh_token":"NEW_RT"}""")
        json("""{"data":{"id":"7eP5n","name":"Ada","handle":"ada","verified":false}}""")
        au.completeAuth(env, mapOf("code" to "the-code", "state" to "s"), "the-verifier")
        val x = next()
        assertCall(x, "POST", host, "/v1/oauth/token")
        assertTrue(x.getHeader("Content-Type")!!.startsWith("application/json"))
        val b = x.jsonBody()
        assertEquals("authorization_code", b["grant_type"].str)
        assertEquals("the-code", b["code"].str)
        assertEquals("the-verifier", b["code_verifier"].str)
        assertEquals("key123", b["client_id"].str)
        assertEquals(AudiusProvider.REDIRECT_PAGE, b["redirect_uri"].str)
        val me = next()
        assertCall(me, "GET", host, "/v1/me")
        assertEquals("Bearer NEW_AT", me.getHeader("Authorization"))
        val t = env.tokens.get("audius")!!
        assertEquals("7eP5n", t.userId)
        assertEquals("ada", t.userName)
        assertEquals("NEW_RT", t.refreshToken)
    }

    @Test fun theMeAnswerIsReadInBothDocumentedShapes() {
        assertEquals("7eP5n" to "ada", AudiusProvider.parseMe(com.xlollx.songport.net.parseJson("""{"userId":"7eP5n","name":"Ada","handle":"ada"}""")))
        assertEquals("7eP5n" to "ada", AudiusProvider.parseMe(com.xlollx.songport.net.parseJson("""{"data":{"id":"7eP5n","name":"Ada","handle":"ada"}}""")))
    }

    @Test fun anExpiredAccessIsRenewedOnce() = runBlocking {
        json("""{"error":"unauthorized"}""", 401)
        json("""{"access_token":"AT2","refresh_token":"RT2"}""")
        json("""{"data":[${playlist("P1", "Mix", listOf("a" to 1L))}]}""")
        val ps = au.playlists(env)
        assertEquals(listOf("P1"), ps.map { it.id })
        next()
        val r = next()
        assertCall(r, "POST", host, "/v1/oauth/token")
        val b = r.jsonBody()
        assertEquals("refresh_token", b["grant_type"].str)
        assertEquals("RT1", b["refresh_token"].str)
        assertEquals("key123", b["client_id"].str)
        assertEquals("Bearer AT2", next().getHeader("Authorization"))
        assertEquals("RT2", env.tokens.get("audius")!!.refreshToken)
    }

    @Test fun aRefusedRefreshSignsOut() = runBlocking {
        json("""{"error":"unauthorized"}""", 401)
        json("""{"error":"invalid_grant"}""", 400)
        try { au.playlists(env); throw AssertionError("expected a failure") } catch (e: com.xlollx.songport.model.ProviderException) { assertTrue(e.message!!.contains("reconnect")) }
        assertNull(env.tokens.get("audius"))
    }

    // ---- reading

    @Test fun thePlaylistsOfTheAccountAreListedWithoutAlbums() = runBlocking {
        json("""{"data":[${playlist("P1", "Road trip", listOf("a" to 1L, "b" to 2L))},${playlist("A1", "An album", emptyList(), album = true)},${playlist("P2", UNICODE, emptyList(), private = true)}]}""")
        val ps = au.playlists(env)
        assertEquals(listOf("P1", "P2"), ps.map { it.id })
        assertEquals(2, ps[0].trackCount)
        assertEquals(UNICODE, ps[1].name)
        assertEquals(true, ps[0].isPublic)
        assertEquals(false, ps[1].isPublic)
        val r = next()
        assertCall(r, "GET", host, "/v1/users/7eP5n/playlists")
        assertEquals("Bearer AT1", r.getHeader("Authorization"))
        assertEquals("Trackhop", r.query("app_name"))
        noMoreRequests()
    }

    @Test fun aPlaylistsTracksCarryTitleArtistSecondsAndIsrc() = runBlocking {
        json("""{"data":[${track("t1", "Strobe", "deadmau5", 637, "CA6D21000001")},${track("t2", UNICODE, "Ñ", 61, available = false)}]}""")
        val ts = au.tracks(env, "D7KyD")
        assertEquals(listOf("t1", "t2"), ts.map { it.id })
        assertEquals(listOf("deadmau5"), ts[0].artists)
        assertEquals(637_000L, ts[0].durationMs)
        assertEquals("CA6D21000001", ts[0].isrc)
        assertNull(ts[0].available)
        assertEquals(false, ts[1].available)
        assertEquals(UNICODE, ts[1].title)
        assertCall(next(), "GET", host, "/v1/playlists/D7KyD/tracks")
        noMoreRequests()
    }

    @Test fun favoritesAreReadInPagesWithTheirDates() = runBlocking {
        fun fav(i: Int) = """{"item_type":"track","timestamp":"2026-10-0${1 + i % 9}T08:00:00Z","item":${track("f$i", "Song $i", "Artist")}}"""
        json("""{"data":[${(0 until 100).joinToString(",") { fav(it) }}]}""")
        json("""{"data":[${fav(100)}]}""")
        val ts = au.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(101, ts.size)
        assertTrue(ts[0].addedAt > 0)
        val r1 = next()
        assertCall(r1, "GET", host, "/v1/users/7eP5n/favorites/tracks")
        assertEquals("100", r1.query("limit"))
        assertEquals("0", r1.query("offset"))
        assertEquals("7eP5n", r1.query("user_id"))
        assertEquals("100", next().query("offset"))
        noMoreRequests()
    }

    @Test fun aServiceThatIgnoresTheOffsetDoesNotLoopForever() = runBlocking {
        val page = """{"data":[${(0 until 100).joinToString(",") { """{"item":${track("f$it", "S$it", "A")}}""" }}]}"""
        json(page); json(page)
        assertEquals(100, au.tracks(env, MusicProvider.LIKED_ID).size)
    }

    @Test fun searchAsksForArtistAndTitle() = runBlocking {
        json("""{"data":[${track("s1", "Strobe", "deadmau5")}]}""")
        val r = au.search(env, Track("x", "Strobe (Radio Edit)", listOf("deadmau5")))
        assertEquals("s1", r.single().id)
        val q = next()
        assertCall(q, "GET", host, "/v1/tracks/search")
        assertTrue(q.query("query")!!.lowercase().contains("deadmau5".lowercase()))
        assertTrue(q.query("query")!!.lowercase().contains("Strobe".lowercase()))
        assertEquals("10", q.query("limit"))
    }

    // ---- writing

    @Test fun aPlaylistIsCreatedForTheAccount() = runBlocking {
        json("""{"playlist_id":"NEWP","transaction_hash":"0x1","block_hash":"0x2","block_number":5}""")
        val p = au.createPlaylist(env, "Summer", "Synced")
        assertEquals("NEWP", p.id)
        val r = next()
        assertCall(r, "POST", host, "/v1/playlists")
        assertEquals("7eP5n", r.query("user_id"))
        assertEquals("Bearer AT1", r.getHeader("Authorization"))
        assertEquals("Summer", r.jsonBody()["playlist_name"].str)
        assertEquals("Synced", r.jsonBody()["description"].str)
    }

    @Test fun addingTracksWritesTheWholeListWithTheOldEntriesKept() = runBlocking {
        json("""{"data":[${playlist("P1", "Mix", listOf("a" to 100L, "b" to 200L))}]}""")
        json("""{"transaction_hash":"0x1"}""")
        au.addTracks(env, "P1", listOf(Track("b", "B"), Track("c", "C"), Track("c", "C")))
        assertCall(next(), "GET", host, "/v1/playlists/P1")
        val put = next()
        assertCall(put, "PUT", host, "/v1/playlists/P1")
        assertEquals("7eP5n", put.query("user_id"))
        val c = put.jsonBody()["playlist_contents"].arr
        assertEquals(listOf("a", "b", "c"), c.map { it["track_id"].str })
        assertEquals(100L, c[0]["timestamp"].long)
        assertTrue(c[2]["timestamp"].long!! > 1_000_000_000L)
        noMoreRequests()
    }

    @Test fun addingOnlyWhatIsThereWritesNothing() = runBlocking {
        json("""{"data":[${playlist("P1", "Mix", listOf("a" to 100L))}]}""")
        au.addTracks(env, "P1", listOf(Track("a", "A")))
        next()
        noMoreRequests()
    }

    @Test fun aPlaylistAnsweredWithoutItsContentsIsNeverWritten() = runBlocking {
        json("""{"data":[{"id":"P1","playlist_name":"Mix","track_count":3,"user":{"id":"7eP5n"}}]}""")
        val e = runCatching { au.addTracks(env, "P1", listOf(Track("c", "C"))) }.exceptionOrNull()
        assertTrue(e is com.xlollx.songport.model.ProviderException)
        next()
        noMoreRequests()
    }

    @Test fun aPlaylistWithFewerContentsThanItsTrackCountIsNeverWritten() = runBlocking {
        json("""{"data":[{"id":"P1","playlist_name":"Mix","track_count":3,"user":{"id":"7eP5n"},"playlist_contents":[{"track_id":"a","timestamp":1}]}]}""")
        val e = runCatching { au.removeTracks(env, "P1", listOf(Track("a", "A"))) }.exceptionOrNull()
        assertTrue(e is com.xlollx.songport.model.ProviderException)
        next()
        noMoreRequests()
    }

    /** The ids of a write of the playlist's list. */
    private fun ids(put: okhttp3.mockwebserver.RecordedRequest) = put.jsonBody()["playlist_contents"].arr.map { it["track_id"].str }
    private fun answers(vararg ids: String) = json("""{"data":[${playlist("P1", "Mix", ids.map { it to 1L })}]}""")

    @Test fun laterChunksOfOneRunBuildOnTheListJustWrittenEvenIfAudiusStillAnswersTheOldOne() = runBlocking {
        answers("a"); json("""{"transaction_hash":"0x1"}""")
        answers("a"); json("""{"transaction_hash":"0x2"}""")
        answers("a", "b"); json("""{"transaction_hash":"0x3"}""")
        au.addTracks(env, "P1", listOf(Track("b", "B")))
        au.addTracks(env, "P1", listOf(Track("c", "C")))
        au.addTracks(env, "P1", listOf(Track("d", "D")))
        next(); assertEquals(listOf("a", "b"), ids(next()))
        assertCall(next(), "GET", host, "/v1/playlists/P1")
        assertEquals(listOf("a", "b", "c"), ids(next()))
        next(); assertEquals(listOf("a", "b", "c", "d"), ids(next()))
        noMoreRequests()
    }

    /** An Audius that keeps one playlist's list: answers it, and replaces it at each write. */
    private fun audiusKeeping(ids: MutableList<String>) {
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                if (request.method == "PUT") { val sent = ids(request).map { it!! }; ids.clear(); ids += sent }
                return okhttp3.mockwebserver.MockResponse().setBody("""{"data":[${playlist("P1", "Mix", ids.map { it to 1L })}]}""")
            }
        }
    }

    @Test fun aSongAddedByHandBetweenTwoWritesStays() = runBlocking {
        val kept = mutableListOf("a", "x")
        audiusKeeping(kept)
        au.addTracks(env, "P1", listOf(Track("b", "B")))
        kept += "byHand"
        au.addTracks(env, "P1", listOf(Track("c", "C")))
        assertEquals(listOf("a", "x", "b", "byHand", "c"), kept)
        kept += "byHandToo"; kept -= "a"
        au.removeTracks(env, "P1", listOf(Track("x", "X")))
        assertEquals(listOf("b", "byHand", "c", "byHandToo"), kept)
    }

    @Test fun whatAPersonChangedIsCarriedOntoTheLastListWritten() {
        fun l(vararg ids: String) = ids.map { it to 1L }
        fun m(ours: List<List<Pair<String, Long>>>, now: List<Pair<String, Long>>) = AudiusProvider.merged(ours, now).map { it.first }
        val ours = listOf(l("a", "x"), l("a", "x", "b", "c"), l("a", "b", "c", "d", "e"))
        assertEquals("nothing of ours: the answer", listOf("q"), m(emptyList(), l("q")))
        assertEquals("up to date", listOf("a", "b", "c", "d", "e"), m(ours, ours[2]))
        assertEquals("up to date, put in order by hand", listOf("e", "d", "c", "b", "a"), m(ours, ours[2].reversed()))
        assertEquals("up to date, one of ours removed by hand", listOf("a", "c", "d", "e"), m(ours, l("a", "c", "d", "e")))
        for (old in ours.dropLast(1)) assertEquals("an older list of ours", listOf("a", "b", "c", "d", "e"), m(ours, old))
        assertEquals("an older one with a song added by hand", listOf("a", "b", "c", "d", "e", "h"), m(ours, l("a", "x", "h")))
        assertEquals("an older one with a song removed by hand", listOf("b", "c", "d", "e"), m(ours, l("x", "b", "c")))
        assertEquals("a removal of ours not seen yet", listOf("a"), m(listOf(l("a", "x"), l("a")), l("a", "x")))
    }

    @Test fun aHalfUpdatedAnswerBetweenTwoWritesIsAskedAgain() = runBlocking {
        answers("a"); json("""{"transaction_hash":"0x1"}""")
        json("""{"data":[{"id":"P1","playlist_name":"Mix","track_count":2,"user":{"id":"7eP5n"},"playlist_contents":[{"track_id":"a","timestamp":1}]}]}""")
        answers("a", "b"); json("""{"transaction_hash":"0x2"}""")
        au.addTracks(env, "P1", listOf(Track("b", "B")))
        au.addTracks(env, "P1", listOf(Track("c", "C")))
        next(); next(); next(); next()
        assertEquals(listOf("a", "b", "c"), ids(next()))
        noMoreRequests()
    }

    @Test fun removingTracksWritesTheListWithoutThem() = runBlocking {
        json("""{"data":[${playlist("P1", "Mix", listOf("a" to 1L, "b" to 2L, "c" to 3L))}]}""")
        json("""{"transaction_hash":"0x1"}""")
        au.removeTracks(env, "P1", listOf(Track("b", "B"), Track("zzz", "not there")))
        next()
        val put = next()
        assertEquals(listOf("a", "c"), put.jsonBody()["playlist_contents"].arr.map { it["track_id"].str })
    }

    @Test fun likingAndUnlikingUseTheFavoritesEndpoint() = runBlocking {
        json("{}"); json("{}")
        au.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("t1", "T")))
        val like = next()
        assertCall(like, "POST", host, "/v1/tracks/t1/favorites")
        assertEquals("7eP5n", like.query("user_id"))
        au.removeTracks(env, MusicProvider.LIKED_ID, listOf(Track("t1", "T")))
        val unlike = next()
        assertCall(unlike, "DELETE", host, "/v1/tracks/t1/favorites")
        assertEquals("7eP5n", unlike.query("user_id"))
        noMoreRequests()
    }

    @Test fun renameVisibilityAndDeleteAreOwnerWrites() = runBlocking {
        json("{}"); json("{}"); json("{}")
        au.renamePlaylist(env, "P1", "New name")
        assertEquals("New name", next().jsonBody()["playlist_name"].str)
        au.setPlaylistVisibility(env, "P1", true)
        val v = next()
        assertEquals("PUT", v.method)
        assertEquals("false", v.jsonBody()["is_private"].toString())
        au.deletePlaylist(env, "P1")
        assertCall(next(), "DELETE", host, "/v1/playlists/P1")
    }

    @Test fun aRefusedWriteIsSaidInAudiusWords() = runBlocking {
        json("""{"error":{"message":"Forbidden: this app has no write access"}}""", 403)
        try { au.createPlaylist(env, "x", ""); throw AssertionError("expected a failure") } catch (e: com.xlollx.songport.model.ProviderException) {
            assertTrue(e.message!!, e.message!!.contains("no write access"))
        }
    }

    @Test fun theConnectorIsOfficialAndKeepsNoSecret() {
        assertEquals(MusicProvider.Route.OFFICIAL, au.route)
        assertTrue(au.canWrite && au.canCreatePlaylists && au.supportsLikedTarget)
        assertNotNull(au.setupGuide)
    }
}
