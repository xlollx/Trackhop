package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.IBroadcastProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.NewWrites
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceCatalog
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.roleOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * iBroadcast's JSON API (help.ibroadcast.com/developer): OAuth 2 + PKCE at oauth.ibroadcast.com, the
 * library (arrays with a field `map`) from library.ibroadcast.com, playlist modes on api.ibroadcast.com.
 * The library below follows the documentation's sample; none of it could be checked against a live account.
 */
class IBroadcastContractTest : ContractTest() {
    private val ib = IBroadcastProvider()
    private val api = "api.ibroadcast.com"

    @Before fun signIn() {
        IBroadcastProvider.clearCaches()
        BuildDefaults.values = mapOf("IBROADCAST_CLIENT_ID" to "icid")
        env.tokens.set("ibroadcast", Tokens("AT1", "RT1", userId = "5", userName = "ada"))
    }

    private fun trackRow(title: String, album: Int, artist: Int, seconds: Int, year: Int = 2013, trashed: Boolean = false) =
        """[1,$year,${q(title)},"Pop",$seconds,$album,160155,$artist,0,"2021-02-17",$trashed,2573544,"","",0,0,"/128/74c/fdd/10026629","audio/mpeg3","-7.9","18:42:39"]"""

    private val tracksMap = """"map":{"length":4,"track":0,"uploaded_time":19,"enid":8,"rating":14,"path":12,"uid":13,"title":2,"trashed":10,"type":17,"replay_gain":18,"artwork_id":6,"genre":3,"file":16,"plays":15,"year":1,"album_id":5,"uploaded_on":9,"artist_id":7,"size":11}"""

    /** Three tracks (one in the trash), one album, two artists, a playlist of the user's and one the service made. */
    private val library = """{
      "artists":{"22917502":["Zoe.LeelA",[211504300],false,0],"22917503":["Måneskin",[211504301],false,0],"map":{"name":0,"tracks":1,"trashed":2,"rating":3}},
      "tags":{"455976":{"name":"Test Tag","archived":false,"tracks":[]}},
      "tracks":{"211504300":${trackRow("Pop Up", 78903103, 22917502, 105)},"211504301":${trackRow("Zitti e buoni", 78903104, 22917503, 194, 2021)},"211504302":${trackRow("Old", 78903103, 22917502, 60, trashed = true)},$tracksMap},
      "expires":1645123362,
      "playlists":{"329378":["Starter Songs",[211504300,211504301],1234,false,"9981",null,"my mix",null,0],"329379":["Thumbs up",[211504301],1234,true,null,"thumbsup",null,null,1],
        "map":{"artwork_id":7,"sort":8,"uid":2,"tracks":1,"description":6,"system_created":3,"name":0,"public_id":4,"type":5}},
      "trash":{"0":["Trash"],"map":{"name":0,"tracks":1}},
      "albums":{"78903103":["Digital Guilt",[211504300],22917502,false,0,0,2013],"78903104":["Teatro d'ira",[211504301],22917503,false,0,0,2021],"map":{"rating":4,"artist_id":2,"year":6,"tracks":1,"disc":5,"trashed":3,"name":0}},
      "status":{"result":true}}"""

    @Test fun isNotShippedWithAnyKeyAndNeedsTheUsersOwnApp() {
        BuildDefaults.values = emptyMap()
        // No shared client id and no secret anywhere: the account's own app, made on media.ibroadcast.com.
        assertEquals("", ib.clientId(env))
        assertFalse(ib.isConfigured(env))
        assertEquals("songport://callback", ib.setupGuide!!.redirectUri)
        assertFalse(ib.setupGuide!!.needsSecret)
        assertEquals("setup_steps_ibroadcast", ib.setupGuide!!.stepsArrayName)
        assertEquals(MusicProvider.Route.OFFICIAL, ib.route)
        assertTrue(Providers.engineFactories().any { it.service == "ibroadcast" })
        assertEquals(ServiceCatalog.Category.STREAMING, ib.category)
    }

    @Test fun signsInWithPkceAndTheUsersOwnClientId() = runBlocking {
        val url = ib.authUrl(env, "st4te", "chal")
        assertTrue(url.startsWith("https://oauth.ibroadcast.com/authorize?"))
        for (part in listOf("client_id=icid", "response_type=code", "state=st4te", "code_challenge=chal", "code_challenge_method=S256", "scope=user.account%3Aread%20user.library%3Aread%20user.library%3Awrite"))
            assertTrue(part + " in " + url, url.contains(part))
        env.tokens.clear("ibroadcast")
        json("""{"access_token":"A","token_type":"Bearer","expires_in":3600,"refresh_token":"R","scope":["user.library:read"]}""")
        json("""{"result":true,"authenticated":true,"user":{"id":5,"username":"ada"},"status":{},"settings":{}}""")
        ib.completeAuth(env, mapOf("code" to "the-code"), "the-verifier")
        val tok = next()
        assertCall(tok, "POST", "oauth.ibroadcast.com", "/token")
        val f = tok.form()
        assertEquals("authorization_code", f["grant_type"]); assertEquals("the-code", f["code"]); assertEquals("icid", f["client_id"])
        assertEquals("the-verifier", f["code_verifier"]); assertEquals("songport://callback", f["redirect_uri"])
        assertFalse(f.containsKey("client_secret"))
        val status = next()
        assertCall(status, "POST", api, "/")
        assertEquals("Bearer A", status.getHeader("Authorization"))
        assertEquals("status", status.jsonBody()["mode"].str)
        assertEquals("ada", env.tokens.get("ibroadcast")!!.userName)
        assertEquals("R", env.tokens.get("ibroadcast")!!.refreshToken)
    }

    @Test fun readsPlaylistsAndTracksFromTheLibraryMap() = runBlocking {
        json(library)
        val lists = ib.playlists(env)
        assertEquals(listOf("Starter Songs", "Thumbs up"), lists.map { it.name })
        assertEquals(listOf(2, 1), lists.map { it.trackCount })
        // The playlist iBroadcast made itself is read-only; a public one carries its public id.
        assertEquals(listOf(true, false), lists.map { it.ownedByMe })
        assertEquals(listOf(true, false), lists.map { it.isPublic })
        assertEquals("my mix", lists[0].description)
        val ts = ib.tracks(env, "329378")
        assertEquals(listOf("Pop Up", "Zitti e buoni"), ts.map { it.title })
        assertEquals(listOf("211504300", "211504301"), ts.map { it.id })
        assertEquals(listOf("Zoe.LeelA"), ts[0].artists)
        assertEquals("Digital Guilt", ts[0].album)
        assertEquals(105_000L, ts[0].durationMs)
        assertEquals(2013, ts[0].year)
        assertEquals(listOf("Måneskin"), ts[1].artists)
        val r = next()
        assertCall(r, "POST", "library.ibroadcast.com", "/")
        assertEquals("Bearer AT1", r.getHeader("Authorization"))
        assertEquals("application/json", r.getHeader("Content-Type")!!.substringBefore(';'))
        val b = r.jsonBody()
        assertEquals("library", b["mode"].str)
        for (k in listOf("client", "version", "device_name", "user_agent")) assertTrue("$k in body", !b[k].str.isNullOrBlank())
        assertEquals(b["user_agent"].str, r.getHeader("User-Agent"))
        // One library read serves the playlists and the tracks.
        noMoreRequests()
    }

    /** A song added on iBroadcast between two syncs less than a minute apart: the second lists it; the searches still share the library. */
    @Test fun aPlaylistIsReadAgainAfterAMomentWhileSearchesUseTheLibraryKept() = runBlocking {
        var now = 1_000_000L
        IBroadcastProvider.clock = { now }
        try {
            json(library)
            val id = ib.playlists(env).first().id
            now += 14_000
            val before = ib.tracks(env, id).size
            next(); noMoreRequests()
            now += 30_000
            ib.search(env, Track("x", "Pop Up", listOf("Zoe.LeelA")))
            noMoreRequests()
            json(library)
            assertEquals(before, ib.tracks(env, id).size)
            next(); noMoreRequests()
        } finally {
            IBroadcastProvider.clock = System::currentTimeMillis
        }
    }

    @Test fun libraryCanAlsoComeWrappedInALibraryKey() = runBlocking {
        json("""{"result":true,"library":$library}""")
        assertEquals(2, ib.playlists(env).size)
    }

    @Test fun createsAppendsRenamesAndDeletesPlaylists() = runBlocking {
        json("""{"result":true,"message":"ok","playlist_id":777,"public_id":null,"tracks":[]}""")
        val made = ib.createPlaylist(env, "From Spotify", "Synced with Trackhop")
        assertEquals("777", made.id)
        val c = next()
        assertCall(c, "POST", api, "/")
        val cb = c.jsonBody()
        assertEquals("createplaylist", cb["mode"].str); assertEquals("From Spotify", cb["name"].str)
        assertEquals("Synced with Trackhop", cb["description"].str)
        assertEquals("false", cb["make_public"].toString()); assertEquals(0, cb["tracks"].arr.size)

        json("""{"result":true,"message":"ok"}"""); json("""{"result":true,"message":"ok"}""")
        ib.addTracks(env, "777", (1..250).map { Track(id = "${1000 + it}", title = "T$it") } + Track(id = "not-a-number", title = "skipped"))
        val a1 = next().jsonBody(); val a2 = next().jsonBody()
        assertEquals("appendplaylist", a1["mode"].str); assertEquals("777", a1["playlist_id"].toString())
        assertEquals(listOf(200, 50), listOf(a1["tracks"].arr.size, a2["tracks"].arr.size))
        assertEquals("1001", a1["tracks"].arr.first().toString())

        json("""{"result":true,"message":"ok"}""")
        ib.renamePlaylist(env, "777", "New name")
        val n = next().jsonBody()
        assertEquals("updateplaylist", n["mode"].str); assertEquals("New name", n["name"].str)

        json("""{"result":true,"message":"ok"}""")
        ib.deletePlaylist(env, "777")
        val d = next().jsonBody()
        assertEquals("deleteplaylist", d["mode"].str); assertEquals("777", d["playlist_id"].toString())
        noMoreRequests()
    }

    @Test fun removingTracksSendsTheListToKeep() = runBlocking {
        json(library)
        json("""{"result":true,"message":"ok"}""")
        ib.removeTracks(env, "329378", listOf(Track(id = "211504300", title = "Pop Up")))
        next()
        val u = next().jsonBody()
        assertEquals("updateplaylist", u["mode"].str)
        assertEquals("329378", u["playlist_id"].toString())
        assertEquals(listOf("211504301"), u["tracks"].arr.map { it.toString() })
        noMoreRequests()
    }

    @Test fun aPlaylistTheServiceMadeIsNotWritten() = runBlocking {
        json(library)
        val e = runCatching { ib.removeTracks(env, "329379", listOf(Track(id = "211504301", title = "x"))) }.exceptionOrNull()
        assertEquals("error_manage_unsupported(iBroadcast)", e?.message)
        next(); noMoreRequests()
    }

    @Test fun visibilityAndOrderUseTheirOwnModes() = runBlocking {
        json("""{"result":true,"message":"ok","public_id":55}"""); json("""{"result":true,"message":"ok"}""")
        ib.setPlaylistVisibility(env, "329378", true)
        ib.setPlaylistVisibility(env, "329378", false)
        assertEquals(listOf("makeplaylistpublic", "revokeplaylistpublic"), listOf(next().jsonBody()["mode"].str, next().jsonBody()["mode"].str))
        json(library); json("""{"result":true,"message":"ok"}""")
        ib.reorderTracks(env, "329378", emptyList(), listOf(Track(id = "2", title = "b"), Track(id = "211504300", title = "a")))
        next()
        val o = next().jsonBody()
        assertEquals("playlistorder", o["mode"].str)
        assertEquals("a song of the playlist that was not listed is kept, after the others", listOf("2", "211504300", "211504301"), o["tracks"].arr.map { it.toString() })
        assertFalse("so no listing can take one off", ib.orderDropsUnlisted(emptyList()))
        assertTrue(ib.canReorder && ib.canSetVisibility)
    }

    @Test fun anExpiredAccessIsRenewedOnceAndTheCallRepeated() = runBlocking {
        json("""{"result":false,"authenticated":false,"message":"expired"}""")
        json("""{"access_token":"AT2","token_type":"Bearer","expires_in":3600,"refresh_token":"RT2","scope":[]}""")
        json(library)
        assertEquals(2, ib.playlists(env).size)
        next()
        val refresh = next()
        assertCall(refresh, "POST", "oauth.ibroadcast.com", "/token")
        val f = refresh.form()
        assertEquals("refresh_token", f["grant_type"]); assertEquals("RT1", f["refresh_token"])
        assertEquals("icid", f["client_id"]); assertEquals("songport://callback", f["redirect_uri"])
        assertEquals("Bearer AT2", next().getHeader("Authorization"))
        assertEquals("RT2", env.tokens.get("ibroadcast")!!.refreshToken)
    }

    @Test fun aRefusalIsSaidWithTheServicesOwnMessage() = runBlocking {
        json("""{"result":false,"message":"Playlist not found"}""")
        val e = runCatching { ib.deletePlaylist(env, "1") }.exceptionOrNull()
        assertEquals("iBroadcast: Playlist not found", e?.message)
    }

    // ---- likes, albums, artists: ratings (Rate Track, Rate Album, Rate Artist)

    /** The documentation's library with ratings: the song a thumbs up and [second] for the other, an album of five stars and one of [album], an artist of five. */
    private fun rated(second: Int = 1, album: Int = 3): String {
        fun row(title: String, a: Int, artist: Int, rating: Int) = """[1,2013,${q(title)},"Pop",105,$a,160155,$artist,0,"2021-02-17",false,2573544,"","",$rating,0,"/x","audio/mpeg3","-7.9","18:42:39"]"""
        return """{"artists":{"22917502":["Zoe.LeelA",[211504300],false,5],"22917503":["Måneskin",[211504301],false,0],"map":{"name":0,"tracks":1,"trashed":2,"rating":3}},
          "tracks":{"211504300":${row("Pop Up", 78903103, 22917502, 5)},"211504301":${row("Zitti e buoni", 78903104, 22917503, second)},$tracksMap},"playlists":{"map":{}},
          "albums":{"78903103":["Digital Guilt",[211504300],22917502,false,5,0,2013],"78903104":["Teatro d'ira",[211504301],22917503,false,$album,0,2021],"map":{"rating":4,"artist_id":2,"year":6,"tracks":1,"disc":5,"trashed":3,"name":0}},
          "status":{"result":true}}"""
    }
    private val ok = """{"result":true,"message":"ok"}"""
    private val zitti = Track(id = "211504301", title = "Zitti e buoni")

    @Test fun likesAreTheThumbsUpAlbumsAndArtistsTheOnesWithFiveStars() = runBlocking {
        json(rated())
        assertEquals(listOf("Pop Up"), ib.tracks(env, MusicProvider.LIKED_ID).map { it.title })
        val albums = ib.tracks(env, MusicProvider.ALBUMS_ID)
        assertEquals(listOf("Digital Guilt" to listOf("Zoe.LeelA")), albums.map { it.title to it.artists })
        assertEquals(Track.KIND_ALBUM, albums.single().kind)
        assertEquals(listOf("Zoe.LeelA" to Track.KIND_ARTIST), ib.tracks(env, MusicProvider.ARTISTS_ID).map { it.title to it.kind })
        // One library read for the three, and reading waits for nothing.
        next(); noMoreRequests()
    }

    @Test fun findsAnAlbumAndAnArtistOfTheLibrary() = runBlocking {
        json(rated())
        assertEquals(listOf("78903104"), ib.search(env, Track("x", "Teatro d'ira", listOf("Måneskin"), kind = Track.KIND_ALBUM)).map { it.id })
        assertEquals(listOf("22917503"), ib.search(env, Track("x", "Måneskin", listOf("Måneskin"), kind = Track.KIND_ARTIST)).map { it.id })
        assertTrue(ib.search(env, Track("x", "Another Record", listOf("Nobody"), kind = Track.KIND_ALBUM)).isEmpty())
    }

    @Test fun writingLikesIsOffUntilThePersonTurnsItOn() = runBlocking {
        for (list in listOf(MusicProvider.LIKED_ID, MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID)) {
            assertEquals("new_writes_off(iBroadcast)", runCatching { ib.addTracks(env, list, listOf(zitti)) }.exceptionOrNull()?.message)
            assertEquals("new_writes_off(iBroadcast)", runCatching { ib.removeTracks(env, list, listOf(zitti)) }.exceptionOrNull()?.message)
        }
        noMoreRequests()
        assertEquals(Why.NEW_WRITES_OFF, roleOf(ib, MusicProvider.LIKED_ID, env).noReceive)
        assertNull("read all the same", roleOf(ib, MusicProvider.LIKED_ID, env).noGive)
        assertNull("playlists are written as before", roleOf(ib, "329378", env, owned = true).noReceive)
        NewWrites.allow(env, ib, true)
        assertNull(roleOf(ib, MusicProvider.LIKED_ID, env).noEqual)
        assertFalse("each account by itself", NewWrites.allowed(env, IBroadcastProvider("2")))
        NewWrites.allow(env, ib, false)
        assertFalse(NewWrites.allowed(env, ib))
    }

    @Test fun aLikeIsAThumbsUpAndGoesBackToWhatItWas() = runBlocking {
        NewWrites.allow(env, ib, true)
        json(rated()); json(ok)
        // The song the person had liked already is not written, nor taken for Trackhop's.
        ib.addTracks(env, MusicProvider.LIKED_ID, listOf(Track(id = "211504300", title = "Pop Up"), zitti))
        next()
        val r = next().jsonBody()
        assertEquals(listOf("ratetrack", "211504301", "5"), listOf(r["mode"].str, r["track_id"].toString(), r["rating"].toString()))
        noMoreRequests()
        json(rated(second = 5)); json(ok)
        val kept = ib.removeTracksReportingKept(env, MusicProvider.LIKED_ID, listOf(Track(id = "211504300", title = "Pop Up"), zitti))
        assertEquals("the person's own like stays", setOf("211504300"), kept)
        next()
        assertEquals("the thumbs down it had", "1", next().jsonBody()["rating"].toString())
        noMoreRequests()
    }

    @Test fun anAlbumAndAnArtistGetFiveStarsAndOneChangedSinceIsNotTouched() = runBlocking {
        NewWrites.allow(env, ib, true)
        json(rated()); json(ok)
        ib.addTracks(env, MusicProvider.ALBUMS_ID, listOf(Track(id = "78903104", title = "Teatro d'ira", kind = Track.KIND_ALBUM)))
        next()
        val a = next().jsonBody()
        assertEquals(listOf("ratealbum", "78903104", "5"), listOf(a["mode"].str, a["album_id"].toString(), a["rating"].toString()))
        json(rated()); json(ok)
        ib.addTracks(env, MusicProvider.ARTISTS_ID, listOf(Track(id = "22917503", title = "Måneskin", kind = Track.KIND_ARTIST)))
        next()
        val b = next().jsonBody()
        assertEquals(listOf("rateartist", "22917503", "5"), listOf(b["mode"].str, b["artist_id"].toString(), b["rating"].toString()))
        // Four stars given meanwhile on iBroadcast: no like any more, nothing to write.
        json(rated(album = 4))
        assertEquals(emptySet<String>(), ib.removeTracksReportingKept(env, MusicProvider.ALBUMS_ID, listOf(Track(id = "78903104", title = "Teatro d'ira", kind = Track.KIND_ALBUM))))
        next(); noMoreRequests()
    }

    @Test fun starsOnAlbumsAndAThumbsUpForFiveOnASong() = runBlocking {
        assertEquals("new_writes_off(iBroadcast)", runCatching { ib.setAlbumRating(env, "78903104", 4) }.exceptionOrNull()?.message)
        NewWrites.allow(env, ib, true)
        json(rated(second = 0, album = 0)); json(ok); json(ok)
        assertEquals("78903104", ib.song(env, "211504301")!!.albumId)
        assertFalse("four stars are no thumbs up", ib.setSongRating(env, "211504301", 4))
        assertTrue(ib.setSongRating(env, "211504301", 5))
        assertTrue(ib.setAlbumRating(env, "78903104", 4))
        assertEquals(4, ib.albumRating(env, "78903104"))
        // The person's own five stars stay, until they say otherwise; the library was read once for all of this.
        assertFalse(ib.setAlbumRating(env, "78903103", 2))
        next()
        next().jsonBody().let { assertEquals(listOf("ratetrack", "5"), listOf(it["mode"].str, it["rating"].toString())) }
        next().jsonBody().let { assertEquals(listOf("ratealbum", "4"), listOf(it["mode"].str, it["rating"].toString())) }
        noMoreRequests()
        env.store.update { RatingWriter.replaces(it, ib, true) }
        json(ok)
        assertTrue(ib.setAlbumRating(env, "78903103", 2))
    }

    @Test fun searchesTheLibraryByTitleThenArtist() = runBlocking {
        json(library)
        val hit = ib.search(env, Track(id = "x", title = "Zitti e buoni", artists = listOf("Måneskin")))
        assertEquals(listOf("211504301"), hit.map { it.id })
        // Asked again within the minute: the library is not fetched twice. A trashed track is never found.
        assertTrue(ib.search(env, Track(id = "y", title = "Old", artists = listOf("Zoe.LeelA"))).isEmpty())
        assertTrue(ib.search(env, Track(id = "z", title = "Nothing like it", artists = listOf("Nobody"))).isEmpty())
        next(); noMoreRequests()
    }
}
