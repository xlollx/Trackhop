package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Apple Music API (developer.apple.com/documentation/applemusicapi), shapes per the reference. */
class AppleMusicContractTest : ContractTest() {
    private val am = AppleMusicProvider()
    private val api = "api.music.apple.com"

    @Before fun signIn() {
        BuildDefaults.values = mapOf("APPLE_DEVELOPER_TOKEN" to "DEVJWT")
        env.tokens.set("apple", Tokens("MUT", userName = "Apple Music", extra = mapOf("storefront" to "it")))
    }

    private fun lib(i: Int, catalog: Boolean = true, playable: Boolean = true, name: String = "Song $i") =
        """{"id":"i.lib$i","type":"library-songs","href":"/v1/me/library/songs/i.lib$i","attributes":{"name":${q(name)},"artistName":"Daft Punk & Pharrell Williams",
           "albumName":"Random Access Memories","durationInMillis":${240000 + i},"releaseDate":"2013-05-17","dateAdded":"2024-02-02T10:00:00Z",
           "genreNames":["Electronic"],"trackNumber":8,"hasLyrics":true
           ${if (playable) ",\"playParams\":{\"id\":\"i.lib$i\",\"kind\":\"song\",\"isLibrary\":true,\"reporting\":true" + (if (catalog) ",\"catalogId\":\"${617000000 + i}\"" else "") + "}" else ""}}}"""

    @Test fun libraryPlaylistTracksFollowRelativeNext() = runBlocking {
        json("""{"next":"/v1/me/library/playlists/p.X/tracks?offset=100","data":[${(0 until 100).joinToString(",") { lib(it) }}],"meta":{"total":102}}""")
        json("""{"data":[${lib(100, catalog = false)},${lib(101, playable = false)},${lib(0)}],"meta":{"total":103}}""")
        val ts = am.tracks(env, "p.X")
        assertEquals(103, ts.size)
        assertEquals("617000000", ts[0].id)
        assertEquals("i.lib0", ts[0].itemId)
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), ts[0].artists)
        assertEquals("i.lib100", ts[100].id) // no catalogue id: the library one
        assertEquals(false, ts[101].available)
        assertEquals("617000000", ts[102].id) // duplicate kept
        val r = next()
        assertCall(r, "GET", api, "/v1/me/library/playlists/p.X/tracks")
        assertEquals("Bearer DEVJWT", r.getHeader("Authorization"))
        assertEquals("MUT", r.getHeader("Music-User-Token"))
        assertEquals("100", next().query("offset"))
        noMoreRequests()
    }

    @Test fun catalogPlaylistNeedsNoUserToken() = runBlocking {
        env.tokens.clear("apple")
        json("""{"data":[{"id":"1440818839","type":"songs","attributes":{"name":${q(UNICODE)},"artistName":"Måneskin","albumName":"","durationInMillis":1,
            "isrc":"ITB001700001","contentRating":"explicit","releaseDate":"2017"}}]}""")
        val ts = am.tracks(env, "pl.u-abc")
        assertEquals(UNICODE, ts[0].title)
        assertEquals(true, ts[0].explicit)
        val r = next()
        assertTrue(r.pathOnly().startsWith("/v1/catalog/"))
        assertTrue(r.pathOnly().endsWith("/playlists/pl.u-abc/tracks"))
        assertNull(r.getHeader("Music-User-Token"))
    }

    @Test fun playlistsWithCanEdit() = runBlocking {
        json("""{"data":[{"id":"p.A","type":"library-playlists","attributes":{"name":${q(UNICODE)},"canEdit":true,"isPublic":false,"playParams":{"id":"p.A"}}},
            {"id":"p.B","type":"library-playlists","attributes":{"name":"Apple's","canEdit":false}}],"meta":{"total":2}}""")
        val ls = am.playlists(env)
        assertEquals(listOf(true, false), ls.map { it.ownedByMe })
        assertEquals("100", next().query("limit"))
    }

    @Test fun addInTwentyFivesInOrder() = runBlocking {
        repeat(3) { server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(204)) }
        val tracks = (0 until 60).map { Track("${1440000000 + it}", "S") }
        am.addTracks(env, "p.X", tracks)
        val sent = (0 until 3).flatMap {
            val r = next()
            assertCall(r, "POST", api, "/v1/me/library/playlists/p.X/tracks")
            r.jsonBody()["data"].arr.map { d -> assertEquals("songs", d["type"].str); d["id"].str!! }
        }
        assertEquals(tracks.map { it.id }, sent)
    }

    @Test fun createWithUnicode() = runBlocking {
        json("""{"data":[{"id":"p.NEW","type":"library-playlists","attributes":{"name":${q(UNICODE)}}}]}""", 201)
        assertEquals("p.NEW", am.createPlaylist(env, UNICODE, LONG).id)
        val r = next()
        assertCall(r, "POST", api, "/v1/me/library/playlists")
        assertEquals(UNICODE, r.jsonBody()["attributes"]["name"].str)
        assertEquals(LONG, r.jsonBody()["attributes"]["description"].str)
    }

    private fun folder(id: String, name: String) = """{"id":"$id","type":"library-playlist-folders","attributes":{"name":${q(name)}}}"""
    private fun list(id: String) = """{"id":"$id","type":"library-playlists","attributes":{"name":"x"}}"""
    private val children = "/v1/me/library/playlist-folders/%s/children"

    /** "Get a Library Playlist Folder's Relationship": the folders inside folders too, each read once, page after page. */
    @Test fun foldersAreReadFromTheTopDown() = runBlocking {
        json("""{"next":"/v1/me/library/playlist-folders/p.playlistsroot/children?offset=2","data":[${list("p.top")},${folder("p.ROCK", UNICODE)}],"meta":{"total":3}}""")
        json("""{"data":[${folder("p.EMPTY", "Empty")}],"meta":{"total":3}}""")
        json("""{"data":[${list("p.1")},${folder("p.90S", "90s")}]}""")
        json("""{"data":[${list("p.2")},${folder("p.ROCK", "a loop")}]}""")
        json("""{"data":[]}""")
        val map = am.playlistFolders(env)
        assertEquals(mapOf("p.1" to listOf(UNICODE), "p.2" to listOf(UNICODE, "90s")), map.of.mapValues { (_, l) -> l.map { it.name } })
        assertTrue(map.whole)
        val r = next(); assertCall(r, "GET", api, children.format("p.playlistsroot")); assertEquals("100", r.query("limit"))
        assertEquals("2", next().query("offset"))
        assertCall(next(), "GET", api, children.format("p.ROCK")); assertCall(next(), "GET", api, children.format("p.90S")); assertCall(next(), "GET", api, children.format("p.EMPTY"))
        noMoreRequests()
    }

    private suspend fun createIn(vararg names: String) = kotlinx.coroutines.withContext(MusicProvider.InFolder(names.toList())) { am.createPlaylist(env, "Gym", "") }
    private val made = """{"data":[{"id":"p.NEW","type":"library-playlists"}]}"""

    /** The folder that is there is used, the one missing is made inside it, and once: Apple lists it only after a while. */
    @Test fun aPlaylistIsMadeInItsFolderAndTheFolderOnce() = runBlocking {
        json("""{"data":[${list("p.1")},${folder("p.ROCK", "rock")}]}"""); json("""{"data":[]}"""); json("""{"data":[${folder("p.90S", "90s")}]}""", 201); json(made, 201)
        assertEquals("p.NEW", createIn("Rock", "90s").id)
        assertCall(next(), "GET", api, children.format("p.playlistsroot")); assertCall(next(), "GET", api, children.format("p.ROCK"))
        val f = next(); assertCall(f, "POST", api, "/v1/me/library/playlist-folders")
        assertEquals("90s", f.jsonBody()["attributes"]["name"].str)
        assertEquals("p.ROCK" to "library-playlist-folders", f.jsonBody()["relationships"]["parent"]["data"].arr.single().let { it["id"].str to it["type"].str })
        val p = next(); assertCall(p, "POST", api, "/v1/me/library/playlists")
        assertEquals("p.90S" to "library-playlist-folders", p.jsonBody()["relationships"]["parent"]["data"].arr.single().let { it["id"].str to it["type"].str })
        json("""{"data":[${folder("p.ROCK", "rock")}]}"""); json("""{"data":[]}"""); json(made, 201)
        createIn("Rock", "90s")
        repeat(2) { next() }
        assertEquals("p.90S", next().jsonBody()["relationships"]["parent"]["data"][0]["id"].str)
        noMoreRequests()
    }

    /** Apple says no to a folder: the playlist is made all the same, as before there were folders. */
    @Test fun aRefusedFolderLeavesThePlaylistOutsideIt() = runBlocking {
        json("""{"data":[]}"""); json("""{"errors":[{"detail":"no"}]}""", 400); json(made, 201)
        assertEquals("p.NEW", createIn("Rock").id)
        repeat(2) { next() }
        val p = next(); assertCall(p, "POST", api, "/v1/me/library/playlists"); assertNull(p.jsonBody()["relationships"])
        noMoreRequests()
    }

    @Test fun removeRenameDeleteAreRefusedWithoutARequest() = runBlocking {
        for (call in listOf<suspend () -> Unit>(
            { am.removeTracks(env, "p.X", listOf(Track("1", "a"))) },
            { am.renamePlaylist(env, "p.X", "n") },
            { am.deletePlaylist(env, "p.X") },
            { am.setPlaylistVisibility(env, "p.X", true) },
        )) try { call(); fail() } catch (e: ProviderException) { }
        noMoreRequests()
    }

    private fun empty(code: Int = 204) = server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(code))

    /**
     * 2.2: removals by writing the whole list, where the build allows it. Checked first on a playlist of
     * its own (never on the user's: an append would double it), then remembered.
     */
    @Test fun removalsWriteTheWholeListOnceTheCheckSaysItReplaces() = runBlocking {
        AppleMusicProvider.fullListWrites = true
        AppleMusicProvider.checkPause = {}
        try {
            json("""{"data":[${lib(1)},${lib(2)}]}""")                      // the user's playlist, for two songs to check with
            json("""{"data":[{"id":"p.CHK","type":"library-playlists","attributes":{"name":"x"}}]}""", 201)
            empty()                                                          // the two songs added to the check playlist
            json("""{"data":[${lib(1)},${lib(2)}]}""")                      // listed there
            empty()                                                          // PUT of the first alone
            json("""{"data":[${lib(1)}]}""")                                // replaced
            json("""{"data":[${lib(1)},${lib(2)}]}""")                      // the user's playlist, a page short
            json("""{"data":[${lib(1)},${lib(2)},${lib(3, catalog = false)},${lib(1)}]}""") // and now, twice the same
            json("""{"data":[${lib(1)},${lib(2)},${lib(3, catalog = false)},${lib(1)}]}""")
            empty()                                                          // PUT without song 1
            val kept = am.removeTracksReportingKept(env, "p.X", listOf(Track("617000001", "Song 1")))
            assertEquals(emptySet<String>(), kept)
            assertCall(next(), "GET", api, "/v1/me/library/playlists/p.X/tracks")
            assertCall(next(), "POST", api, "/v1/me/library/playlists")
            assertCall(next(), "POST", api, "/v1/me/library/playlists/p.CHK/tracks")
            assertCall(next(), "GET", api, "/v1/me/library/playlists/p.CHK/tracks")
            val check = next()
            assertCall(check, "PUT", api, "/v1/me/library/playlists/p.CHK/tracks")
            assertEquals(listOf("617000001"), check.jsonBody()["data"].arr.map { it["id"].str })
            assertCall(next(), "GET", api, "/v1/me/library/playlists/p.CHK/tracks")
            repeat(3) { assertCall(next(), "GET", api, "/v1/me/library/playlists/p.X/tracks") }
            val put = next()
            assertCall(put, "PUT", api, "/v1/me/library/playlists/p.X/tracks")
            assertEquals(listOf("617000002" to "songs", "i.lib3" to "library-songs"), put.jsonBody()["data"].arr.map { it["id"].str to it["type"].str })
            assertEquals("replaces", env.keyValues("apple_full_list_write")["apple"])
            noMoreRequests()
        } finally {
            AppleMusicProvider.fullListWrites = false
        }
    }

    /** Refused (405 here): remembered, nothing removed, never tried again, and the sign-in stays. */
    @Test fun aRefusedWholeListWriteIsRememberedAndKeepsTheSession() = runBlocking {
        AppleMusicProvider.fullListWrites = true
        AppleMusicProvider.checkPause = {}
        try {
            json("""{"data":[${lib(1)},${lib(2)}]}""")
            json("""{"data":[{"id":"p.CHK","type":"library-playlists","attributes":{"name":"x"}}]}""", 201)
            empty()
            json("""{"data":[${lib(1)},${lib(2)}]}""")
            json("""{"errors":[{"status":"405","detail":"Method Not Allowed"}]}""", 405)
            assertEquals(setOf("617000001"), am.removeTracksReportingKept(env, "p.X", listOf(Track("617000001", "Song 1"))))
            repeat(5) { next() }
            assertEquals("refused 405", env.keyValues("apple_full_list_write")["apple"])
            assertTrue(env.tokens.get("apple") != null)
            assertEquals(setOf("617000001"), am.removeTracksReportingKept(env, "p.X", listOf(Track("617000001", "Song 1"))))
            try { am.removeTracks(env, "p.X", listOf(Track("617000001", "a"))); fail() } catch (e: ProviderException) { assertTrue(e.message, e.message!!.startsWith("error_no_removals")) }
            noMoreRequests()
        } finally {
            AppleMusicProvider.fullListWrites = false
        }
    }

    /** A check that shows the write appending is remembered too: the user's playlist is never written. */
    @Test fun aWholeListWriteThatAppendsIsNeverUsed() = runBlocking {
        AppleMusicProvider.fullListWrites = true
        AppleMusicProvider.checkPause = {}
        try {
            json("""{"data":[${lib(1)},${lib(2)}]}""")
            json("""{"data":[{"id":"p.CHK","type":"library-playlists","attributes":{"name":"x"}}]}""", 201)
            empty()
            json("""{"data":[${lib(1)},${lib(2)}]}""")
            empty()
            json("""{"data":[${lib(1)},${lib(2)},${lib(1)}]}""")
            assertEquals(setOf("617000001"), am.removeTracksReportingKept(env, "p.X", listOf(Track("617000001", "Song 1"))))
            repeat(6) { next() }
            assertEquals("appends", env.keyValues("apple_full_list_write")["apple"])
            noMoreRequests()
        } finally {
            AppleMusicProvider.fullListWrites = false
        }
    }

    @Test fun theFavoritesAreNeverWrittenWhole() = runBlocking {
        AppleMusicProvider.fullListWrites = true
        try {
            assertEquals(setOf("1"), am.removeTracksReportingKept(env, MusicProvider.LIKED_ID, listOf(Track("1", "a"))))
            noMoreRequests()
        } finally {
            AppleMusicProvider.fullListWrites = false
        }
    }

    /** The developer token alone, asked after a 401 to tell which token Apple refused: [ok] when it takes it. */
    private fun developerTokenCheck(ok: Boolean) =
        if (ok) json("""{"data":[]}""") else server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))

    @Test fun userTokenRefusedClearsTheSession() = runBlocking {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        developerTokenCheck(ok = true)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_session_expired(Apple Music)", e.message) }
        assertNull(env.tokens.get("apple"))
        next()
        val check = next()
        assertCall(check, "GET", api, "/v1/storefronts/us")
        assertNull(check.getHeader("Music-User-Token"))
    }

    /** A JWT whose `exp` is [exp] (seconds), as a developer token is. */
    private fun jwt(exp: Long) = "eyJhbGciOiJFUzI1NiJ9." +
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"iss":"TEAM","exp":$exp}""".toByteArray()) + ".sig"

    @Test fun aRefusedDeveloperTokenNeverSignsTheUserOut() = runBlocking {
        env.store.updateSettings { it.copy(clientIds = it.clientIds + ("apple" to jwt(1_600_000_000))) }
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        developerTokenCheck(ok = false)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_dev_token_expired(Apple Music,2020-09-13)", e.message) }
        assertEquals("MUT", env.tokens.get("apple")?.accessToken)
        // Not expired by its date, refused all the same: said so, the sign-in kept.
        env.store.updateSettings { it.copy(clientIds = it.clientIds + ("apple" to jwt(4_000_000_000))) }
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        developerTokenCheck(ok = false)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_dev_token_refused(Apple Music)", e.message) }
        assertEquals("MUT", env.tokens.get("apple")?.accessToken)
    }

    @Test fun aCatalogueRefusalIsTheDeveloperTokens() = runBlocking {
        env.store.updateSettings { it.copy(clientIds = it.clientIds + ("apple" to "not-a-jwt")) }
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        try { am.chartPlaylists(env, "it"); fail() } catch (e: ProviderException) { assertEquals("apple_dev_token_refused(Apple Music)", e.message) }
        assertEquals("MUT", env.tokens.get("apple")?.accessToken)
    }

    @Test fun whenTheTokenCannotBeToldNothingIsSignedOut() = runBlocking {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        text("busy", 503)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("Apple Music API 401: no detail", e.message) }
        assertEquals("MUT", env.tokens.get("apple")?.accessToken)
    }

    /** A route that can renew the user token (the web player's session, in the Bridge): [renews] says whether it does. */
    private inner class Renewing(val renews: Boolean) : AppleMusicProvider() {
        var asked = ArrayList<String>()
        override fun renewUserToken(ctx: com.xlollx.songport.platform.Env, refused: String): Boolean {
            asked += refused
            if (renews) env.tokens.set("apple", Tokens("MUT2", userName = "Apple Music", extra = mapOf("storefront" to "it")))
            return renews
        }
    }

    @Test fun aRefusedUserTokenIsRenewedOnceAndTheCallMadeAgain() = runBlocking {
        val am = Renewing(renews = true)
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        json("""{"data":[]}""")
        assertEquals(0, am.playlists(env).size)
        assertEquals(listOf("MUT"), am.asked)
        assertEquals("MUT", next().getHeader("Music-User-Token"))
        assertEquals("MUT2", next().getHeader("Music-User-Token"))
        assertEquals("MUT2", env.tokens.get("apple")?.accessToken)
    }

    @Test fun aRenewedUserTokenRefusedAgainClearsTheSessionWithoutALoop() = runBlocking {
        val am = Renewing(renews = true)
        repeat(2) { server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401)) }
        developerTokenCheck(ok = true)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_session_expired(Apple Music)", e.message) }
        assertEquals(1, am.asked.size)
        assertNull(env.tokens.get("apple"))
        repeat(3) { next() }
        noMoreRequests()
    }

    @Test fun aUserTokenNotRenewedClearsTheSession() = runBlocking {
        val am = Renewing(renews = false)
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(401))
        developerTokenCheck(ok = true)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_session_expired(Apple Music)", e.message) }
        assertEquals(1, am.asked.size)
        assertNull(env.tokens.get("apple"))
    }

    @Test fun noSubscriptionIsSaidPlainly() = runBlocking {
        val detail = "User's subscription tier does not have access to privilege: CloudLibrary"
        json("""{"errors":[{"id":"X","title":"Bad Request","detail":"$detail","status":"400","code":"40000"}]}""", 400)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_subscription_needed(Apple Music,$detail)", e.message) }
    }

    /** Apple's 403 is about the user's token, expired or revoked: signing in again comes first, the subscription after. */
    @Test fun aRefusedUserTokenIsNotAMissingSubscription() = runBlocking {
        json("""{"errors":[{"id":"X","title":"Forbidden","detail":"Invalid authentication","status":"403","code":"40300"}]}""", 403)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertEquals("apple_signin_refused(Apple Music,Invalid authentication)", e.message) }
        assertTrue(am.isConnected(env))
    }

    /** Regression: a non-JSON error page ends as a clear Apple Music error, not a JSON parser crash. */
    @Test fun nonJsonErrorBodyIsAClearError() = runBlocking {
        text("<html><head><title>500 Internal Server Error</title></head></html>", 500)
        try { am.playlists(env); fail() } catch (e: ProviderException) { assertTrue(e.message, e.message!!.startsWith("Apple Music API 500: <html>")) }
    }

    @Test fun emptyLibraryPlaylistIsEmptyNotAnError() = runBlocking {
        // Apple's answer for the tracks of a library playlist with no song in it (#46).
        json("""{"errors":[{"id":"X","title":"Not Found","detail":"No related resources found for tracks","status":"404","code":"40403"}]}""", 404)
        assertEquals(emptyList<Track>(), am.tracks(env, "p.EMPTY"))
        assertCall(next(), "GET", api, "/v1/me/library/playlists/p.EMPTY/tracks")
    }

    @Test fun goneLibraryPlaylistIsStillAnError() = runBlocking {
        json("""{"errors":[{"id":"X","title":"Not Found","detail":"Resource with requested id was not found","status":"404","code":"40400"}]}""", 404)
        try { am.tracks(env, "p.GONE"); fail() } catch (e: ProviderException) { assertTrue(e.message, e.message!!.contains("404")) }
    }

    @Test fun webRouteSendsTheUserTokenOnLibraryCallsOnly() = runBlocking {
        // The web route's extra headers: the catalogue refuses a search carrying the user's token (429 42900, #46).
        val web = object : AppleMusicProvider() {
            override fun apiHeaders(ctx: com.xlollx.songport.platform.Env, user: Boolean) =
                if (user) mapOf("media-user-token" to "MUT") else emptyMap()
        }
        json("""{"data":[{"id":"1","type":"songs","attributes":{"name":"A","artistName":"B","isrc":"USUM71703861"}}]}""")
        web.search(env, Track("x", "A", listOf("B"), isrc = "usum71703861"))
        val search = next()
        assertTrue(search.pathOnly().startsWith("/v1/catalog/"))
        assertNull(search.getHeader("media-user-token"))
        assertNull(search.getHeader("Music-User-Token"))
        json("""{"data":[]}""")
        web.playlists(env)
        assertEquals("MUT", next().getHeader("media-user-token"))
    }

    @Test fun searchByIsrcFilter() = runBlocking {
        json("""{"data":[{"id":"1","type":"songs","attributes":{"name":"A","artistName":"B","isrc":"USUM71703861"}}]}""")
        assertEquals(listOf("1"), am.search(env, Track("x", "A", listOf("B"), isrc = "usum71703861")).map { it.id })
        val r = next()
        assertCall(r, "GET", api, "/v1/catalog/it/songs")
        assertEquals("USUM71703861", r.query("filter[isrc]"))
    }

    @Test fun savedAlbumsByCatalogId() = runBlocking {
        json("""{"data":[{"id":"l.A","type":"library-albums","attributes":{"name":"Discovery","artistName":"Daft Punk","playParams":{"id":"l.A","catalogId":"697194953"}}},
            {"id":"l.B","type":"library-albums","attributes":{"name":"Home","artistName":"X"}}]}""")
        assertEquals(listOf("697194953", "l.B"), am.tracks(env, MusicProvider.ALBUMS_ID).map { it.id })
    }
}
