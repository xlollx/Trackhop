package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.JamendoProvider
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Jamendo's official API v3.0 (developer.jamendo.com/v3.0): OAuth 2.0 authorization code with the
 * user's own app (client id + secret), then calls that carry `client_id` and `access_token` as
 * parameters and answer 200 with a `headers` object. Sample JSON follows the docs' pages (tracks,
 * playlists, playlists/tracks, users, setuser/favorite, response codes); none of it could be tried
 * against the live service here.
 */
class JamendoContractTest : ContractTest() {
    private val ja = JamendoProvider()
    private val host = "api.jamendo.com"

    @Before fun signIn() {
        env.store.updateSettings { it.copy(clientIds = mapOf("jamendo" to "cid123"), clientSecrets = mapOf("jamendo" to "sec456")) }
        env.tokens.set("jamendo", Tokens("AT1", "RT1", userId = "972174", userName = "ada"))
    }

    private fun ok(results: String, count: Int = 1) =
        """{"headers":{"status":"success","code":0,"error_message":"","warnings":"","results_count":$count},"results":$results}"""

    private fun failed(code: Int, msg: String) =
        """{"headers":{"status":"failed","code":$code,"error_message":${q(msg)},"warnings":"","results_count":0},"results":[]}"""

    private fun track(id: String, name: String, artist: String, secs: Any = 216, album: String = "Alb") =
        """{"id":"$id","name":${q(name)},"duration":${if (secs is String) q(secs) else secs.toString()},"artist_id":"15","artist_name":${q(artist)},"album_name":${q(album)},"album_id":"32","releasedate":"2021-04-11","audiodownload_allowed":true}"""

    // ---- sign-in

    @Test fun theAuthorizeUrlCarriesTheStateAndNoPkce() {
        val u = ja.authUrl(env, "st-1", "chal").toHttpUrl()
        assertEquals("api.jamendo.com", u.host)
        assertEquals("/v3.0/oauth/authorize", u.encodedPath)
        assertEquals("cid123", u.queryParameter("client_id"))
        assertEquals("songport://callback", u.queryParameter("redirect_uri"))
        assertEquals("music", u.queryParameter("scope"))
        assertEquals("code", u.queryParameter("response_type"))
        assertEquals("st-1", u.queryParameter("state"))
        assertNull(u.queryParameter("code_challenge"))
        assertNull(u.queryParameter("client_secret"))
    }

    @Test fun theAppNeedsBothTheIdAndTheSecret() {
        assertTrue(ja.isConfigured(env))
        assertTrue(ja.setupGuide!!.needsSecret)
        env.store.updateSettings { it.copy(clientSecrets = emptyMap()) }
        assertFalse(ja.isConfigured(env))
        env.store.updateSettings { it.copy(clientIds = emptyMap(), clientSecrets = mapOf("jamendo" to "sec456")) }
        assertFalse(ja.isConfigured(env))
    }

    @Test fun theCodeIsGrantedWithTheSecretAndTheAccountRead() = runBlocking {
        env.tokens.clear("jamendo")
        json("""{"access_token":"NEW_AT","expires_in":7200,"token_type":"bearer","scope":"music","refresh_token":"NEW_RT"}""")
        json(ok("""[{"id":"972174","name":"ada","dispname":"Ada L.","lang":"en","creationdate":"2020-01-01","image":"x"}]"""))
        ja.completeAuth(env, mapOf("code" to "the-code", "state" to "s"), "unused-verifier")
        val g = next()
        assertCall(g, "POST", host, "/v3.0/oauth/grant")
        val f = g.form()
        assertEquals("authorization_code", f["grant_type"])
        assertEquals("the-code", f["code"])
        assertEquals("cid123", f["client_id"])
        assertEquals("sec456", f["client_secret"])
        assertEquals("songport://callback", f["redirect_uri"])
        assertFalse(f.containsKey("code_verifier"))
        val me = next()
        assertCall(me, "GET", host, "/v3.0/users/")
        assertEquals("NEW_AT", me.query("access_token"))
        assertEquals("cid123", me.query("client_id"))
        val t = env.tokens.get("jamendo")!!
        assertEquals("972174", t.userId)
        assertEquals("Ada L.", t.userName)
        assertEquals("NEW_RT", t.refreshToken)
        assertTrue(t.expiresAt > System.currentTimeMillis() + 7000_000)
    }

    @Test fun anAnswerWithoutItsStateIsRefused() = runBlocking {
        env.tokens.clear("jamendo")
        try { ja.completeAuth(env, mapOf("code" to "c"), "v"); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue(e.message!!.contains("state")) }
        assertNull(env.tokens.get("jamendo"))
        noMoreRequests()
    }

    @Test fun aRefusedCodeIsReportedWithJamendosWords() = runBlocking {
        env.tokens.clear("jamendo")
        json("""{"error":"invalid_grant","error_description":"Authorization code doesn't exist or is invalid for the client"}""", 400)
        try { ja.completeAuth(env, mapOf("code" to "old", "state" to "s"), "v"); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue(e.message!!.contains("Authorization code doesn't exist")) }
        assertNull(env.tokens.get("jamendo"))
    }

    @Test fun anAccountThatCannotBeReadIsNotLeftSignedIn() = runBlocking {
        env.tokens.clear("jamendo")
        json("""{"access_token":"A","expires_in":7200,"refresh_token":"R"}""")
        json(failed(13, "Insufficient scope"))
        try { ja.completeAuth(env, mapOf("code" to "c", "state" to "s"), "v"); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue(e.message!!.contains("error 13")) }
        assertNull(env.tokens.get("jamendo"))
    }

    // ---- refresh: the refresh token rotates

    @Test fun anInvalidTokenAnswerRenewsOnceAndTheRotatedRefreshTokenIsStored() = runBlocking {
        json(failed(12, "Invalid access token"))
        json("""{"access_token":"AT2","expires_in":7200,"token_type":"bearer","scope":"music","refresh_token":"RT2"}""")
        json(ok("""[{"id":"11696","name":"Road trip","creationdate":"2007-03-28","user_id":"972174","user_name":"ada"}]"""))
        assertEquals(listOf("11696"), ja.playlists(env).map { it.id })
        assertEquals("AT1", next().query("access_token"))
        val r = next()
        assertCall(r, "POST", host, "/v3.0/oauth/grant")
        val f = r.form()
        assertEquals("refresh_token", f["grant_type"])
        assertEquals("RT1", f["refresh_token"])
        assertEquals("cid123", f["client_id"])
        assertEquals("sec456", f["client_secret"])
        assertEquals("AT2", next().query("access_token"))
        assertEquals("RT2", env.tokens.get("jamendo")!!.refreshToken)
        // The next renewal sends the NEW refresh token, never the first.
        json("""{"access_token":"AT3","expires_in":7200,"refresh_token":"RT3"}""")
        assertEquals(com.xlollx.songport.providers.KeepAlive.RENEWED, ja.keepAlive(env))
        assertEquals("RT2", next().form()["refresh_token"])
        assertEquals("RT3", env.tokens.get("jamendo")!!.refreshToken)
    }

    @Test fun anExpiredAccessIsRenewedBeforeTheCall() = runBlocking {
        env.tokens.set("jamendo", Tokens("OLD", "RT1", expiresAt = System.currentTimeMillis() - 1000, userId = "1"))
        json("""{"access_token":"AT2","expires_in":7200,"refresh_token":"RT2"}""")
        json(ok("[]", 0))
        ja.playlists(env)
        assertCall(next(), "POST", host, "/v3.0/oauth/grant")
        assertEquals("AT2", next().query("access_token"))
    }

    @Test fun aRefusedRefreshSignsOut() = runBlocking {
        json(failed(12, "Invalid access token"))
        json("""{"error":"invalid_grant","error_description":"Refresh token is invalid"}""", 400)
        try { ja.playlists(env); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue(e.message!!.contains("reconnect")) }
        assertNull(env.tokens.get("jamendo"))
    }

    // ---- reading

    @Test fun thePlaylistsOfTheAccountAreListed() = runBlocking {
        json(ok("""[{"id":"11696","name":"Instrumental","creationdate":"2007-03-28","user_id":"972174","user_name":"ada","zip":"z"},{"id":"11697","name":${q(UNICODE)},"user_id":"972174"}]""", 2))
        val ps = ja.playlists(env)
        assertEquals(listOf("11696", "11697"), ps.map { it.id })
        assertEquals(UNICODE, ps[1].name)
        val r = next()
        assertCall(r, "GET", host, "/v3.0/playlists/")
        assertEquals("AT1", r.query("access_token"))
        assertEquals("cid123", r.query("client_id"))
        assertEquals("json", r.query("format"))
        assertEquals("200", r.query("limit"))
        assertEquals("0", r.query("offset"))
        noMoreRequests()
    }

    @Test fun aPlaylistsTracksComeFromThePlaylistsTracksCall() = runBlocking {
        json(ok("""[{"id":"11696","name":"Instrumental","tracks":[${track("235", "Natural Sheen", "Various Artists", "216")},${track("236", UNICODE, "Ñ", 61)}]}]"""))
        val ts = ja.tracks(env, "11696")
        assertEquals(listOf("235", "236"), ts.map { it.id })
        assertEquals(listOf("Various Artists"), ts[0].artists)
        assertEquals(216_000L, ts[0].durationMs)
        assertEquals(61_000L, ts[1].durationMs)
        assertEquals(UNICODE, ts[1].title)
        assertEquals(2021, ts[0].year)
        val r = next()
        assertCall(r, "GET", host, "/v3.0/playlists/tracks/")
        assertEquals("11696", r.query("id"))
        assertEquals("single albumtrack", r.query("track_type"))
        noMoreRequests()
    }

    @Test fun favouritesAreReadInPagesOf200() = runBlocking {
        json(ok("[" + (0 until 200).joinToString(",") { track("f$it", "S$it", "A") } + "]", 200))
        json(ok("[" + track("f200", "S200", "A") + "]"))
        val ts = ja.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(201, ts.size)
        val r1 = next()
        assertCall(r1, "GET", host, "/v3.0/users/tracks/")
        assertEquals("favorite", r1.query("relation"))
        assertEquals("200", r1.query("limit"))
        assertEquals("0", r1.query("offset"))
        assertEquals("200", next().query("offset"))
        noMoreRequests()
    }

    @Test fun aServiceThatIgnoresTheOffsetDoesNotLoopForever() = runBlocking {
        val page = ok("[" + (0 until 200).joinToString(",") { track("f$it", "S$it", "A") } + "]", 200)
        json(page); json(page)
        assertEquals(200, ja.tracks(env, MusicProvider.LIKED_ID).size)
    }

    @Test fun searchAsksByNameAndArtistThenByNameAlone() = runBlocking {
        json(ok("[]", 0))
        json(ok("[${track("1848357", "Strobe", "deadmau5")}]"))
        val r = ja.search(env, Track("x", "Strobe (Radio Edit)", listOf("deadmau5")))
        assertEquals("1848357", r.single().id)
        val a = next()
        assertCall(a, "GET", host, "/v3.0/tracks/")
        assertEquals("Strobe", a.query("namesearch"))
        assertEquals("deadmau5", a.query("artist_name"))
        assertEquals("10", a.query("limit"))
        val b = next()
        assertEquals("Strobe", b.query("namesearch"))
        assertNull(b.query("artist_name"))
    }

    @Test fun aSongJamendoDoesNotHaveIsJustNotFound() = runBlocking {
        json(ok("[]", 0)); json(ok("[]", 0))
        assertTrue(ja.search(env, Track("x", "Blinding Lights", listOf("The Weeknd"))).isEmpty())
    }

    // ---- writing

    @Test fun likedSongsAreAddedAsFavouritesWithAPostForm() = runBlocking {
        json(ok("[]", 0)); json(ok("[]", 0))
        ja.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("10", "a"), Track("11", "b"), Track("10", "a")))
        val a = next()
        assertCall(a, "POST", host, "/v3.0/setuser/favorite/")
        assertTrue(a.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
        val f = a.form()
        assertEquals("10", f["track_id"])
        assertEquals("AT1", f["access_token"])
        assertEquals("cid123", f["client_id"])
        assertEquals("11", next().form()["track_id"])
        noMoreRequests()
    }

    @Test fun aDuplicateFavouriteIsTakenAsDone() = runBlocking {
        json(failed(23, "Duplicate value")); json(ok("[]", 0))
        ja.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("10", "a"), Track("11", "b")))
        next(); assertEquals("11", next().form()["track_id"])
    }

    @Test fun playlistsAreNotWrittenBecauseTheDocsListNoCallForIt() = runBlocking {
        assertFalse(ja.canCreatePlaylists)
        assertFalse(ja.canRemoveTracks)
        assertFalse(ja.canRenamePlaylists)
        assertTrue(ja.supportsLibrary(MusicProvider.LIKED_ID, asTarget = true))
        try { ja.addTracks(env, "11696", listOf(Track("1", "a"))); throw AssertionError("expected a failure") } catch (e: ProviderException) { }
        try { ja.createPlaylist(env, "x", ""); throw AssertionError("expected a failure") } catch (e: ProviderException) { }
        noMoreRequests()
    }

    // ---- errors

    @Test fun errorSixIsARateLimitThatStopsAnAddAndKeepsTheRest() = runBlocking {
        json(ok("[]", 0)); json(failed(6, "Rate limit exceeded"))
        try {
            ja.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("10", "a"), Track("11", "b"), Track("12", "c")))
            throw AssertionError("expected a failure")
        } catch (e: AddsLimited) {
            assertEquals(setOf("11", "12"), e.notAdded)
            assertTrue(e.why.contains("rate limit"))
        }
    }

    @Test fun errorSixOnAReadIsASayableRateLimit() = runBlocking {
        json(failed(6, "Rate limit exceeded"))
        try { ja.playlists(env); throw AssertionError("expected a failure") } catch (e: ProviderException) {
            assertEquals(429, e.code)
            assertTrue(e.message!!, e.message!!.contains("rate limit exceeded (error 6"))
        }
        // The sign-in is kept: a rate limit is no sign-out.
        assertEquals("RT1", env.tokens.get("jamendo")!!.refreshToken)
    }

    @Test fun otherCodesAreSaidInWords() = runBlocking {
        for ((code, word) in listOf(5 to "client ID", 11 to "suspended", 13 to "Read & write", 101 to "subscription")) {
            json(failed(code, "x"))
            try { ja.playlists(env); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue("$code: ${e.message}", e.message!!.contains(word) && e.message!!.contains("error $code")) }
            next()
        }
    }

    @Test fun anUnknownCodeKeepsJamendosMessage() = runBlocking {
        json(failed(24, "Invalid playlist"))
        try { ja.tracks(env, "999"); throw AssertionError("expected a failure") } catch (e: ProviderException) { assertTrue(e.message!!.contains("Invalid playlist")) }
    }
}
