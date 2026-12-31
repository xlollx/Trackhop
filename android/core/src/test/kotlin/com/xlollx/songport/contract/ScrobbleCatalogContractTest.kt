package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.KkboxProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.KoitoProvider
import com.xlollx.songport.providers.MalojaProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.ServiceCatalog
import com.xlollx.songport.sync.PlaylistLinks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Libre.fm (GNU FM's Audioscrobbler 2.0 at libre.fm/2.0) through the code it shares with Last.fm. */
class LibreFmContractTest : ContractTest() {
    private val lf = LibreFmProvider()
    private fun md5(s: String) = java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private val lovedPage = """{"lovedtracks":{"track":[
        {"name":"Cantaloupe Island","artist":{"name":"Herbie Hancock","url":"https://libre.fm/artist/Herbie+Hancock","mbid":""},"mbid":"","url":"https://libre.fm/artist/Herbie+Hancock/_/Cantaloupe+Island","date":{"uts":"1700000000","#text":"x"}},
        {"name":"Gymnopédie No.1","artist":{"name":"Erik Satie","url":"u","mbid":""},"mbid":"b1a9c0e9-d987-4042-ae91-78d6a3267d69","url":"u2"}],
        "@attr":{"user":"rj","totalPages":"1","page":"1","perPage":"200","total":"2"}}}"""

    private fun posted(r: okhttp3.mockwebserver.RecordedRequest) = r.form()

    @Test fun lovedTracksComeFromLibreFmWithTheKeylessPlaceholder() = runBlocking {
        env.tokens.set("librefm", Tokens("rj", userName = "rj"))
        json(lovedPage)
        val ts = lf.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(listOf("Cantaloupe Island", "Gymnopédie No.1"), ts.map { it.title })
        assertEquals(listOf("Herbie Hancock"), ts[0].artists)
        assertEquals("b1a9c0e9-d987-4042-ae91-78d6a3267d69", ts[1].id)
        val r = next()
        assertCall(r, "GET", "libre.fm", "/2.0/")
        assertEquals("user.getlovedtracks", r.query("method"))
        assertEquals("rj", r.query("user"))
        assertEquals("json", r.query("format"))
        assertEquals(32, r.query("api_key")!!.length)
        noMoreRequests()
    }

    @Test fun passwordSessionUsesTheAuthTokenAndNeverSendsThePassword() = runBlocking {
        json("""{"user":{"name":"rj"}}""")
        json("""{"session":{"name":"rj","key":"SK-LIBRE","subscriber":"0"}}""")
        lf.login(env, "", " rj ", "s3cret")
        val info = next()
        assertEquals("user.getinfo", info.query("method"))
        val r = next()
        assertCall(r, "POST", "libre.fm", "/2.0/")
        val body = posted(r)
        assertEquals("auth.getMobileSession", body["method"])
        assertEquals("rj", body["username"])
        assertEquals(md5("rj" + md5("s3cret")), body["authToken"])
        assertFalse("password" in body)
        assertFalse(r.bodyText().contains("s3cret"))
        assertEquals(32, body["api_sig"]!!.length)
        assertEquals("SK-LIBRE", env.tokens.get("librefm")!!.extra["sk"])
        assertTrue(lf.canLove(env))
        assertEquals("librefm", lf.serviceId)
    }

    @Test fun lovingAndUnlovingPostTheTrackWithTheSession() = runBlocking {
        env.tokens.set("librefm", Tokens("rj", userName = "rj", extra = mapOf("sk" to "SK1")))
        json("""{}"""); json("""{}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "Cantaloupe Island", listOf("Herbie Hancock"))))
        lf.removeTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "Cantaloupe Island", listOf("Herbie Hancock"))))
        val love = next(); val unlove = next()
        assertCall(love, "POST", "libre.fm", "/2.0/")
        assertEquals(mapOf("method" to "track.love", "track" to "Cantaloupe Island", "artist" to "Herbie Hancock", "sk" to "SK1"), posted(love).filterKeys { it in setOf("method", "track", "artist", "sk") })
        assertEquals("track.unlove", posted(unlove)["method"])
    }

    @Test fun withoutAPasswordItIsASourceThatSaysHowToLove() = runBlocking {
        env.tokens.set("librefm", Tokens("rj", userName = "rj"))
        assertFalse(lf.canLove(env))
        assertEquals("librefm_needs_password", lf.libraryEntries(env, asTarget = true).single().description)
        assertEquals(listOf(MusicProvider.LIKED_ID, MusicProvider.RECENT_ID), lf.libraryEntries(env, asTarget = false).map { it.id })
        assertEquals("librefm_loved_desc", lf.libraryEntries(env, asTarget = false).first().description)
        try { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "b"))); fail() } catch (e: ProviderException) { assertEquals("librefm_needs_password", e.message) }
        assertEquals(emptyList<Any>(), lf.playlists(env))
        noMoreRequests()
    }

    @Test fun errorsAreSaidAsLibreFmSaysThem() = runBlocking {
        json("""{"error":6,"message":"No user with that name was found"}""", 400)
        try { lf.login(env, "", "nobody", ""); fail() } catch (e: ProviderException) { assertEquals("Libre.fm: No user with that name was found", e.message) }
    }

    @Test fun lastFmStaysItselfAndLibreFmIsAnotherService() {
        assertEquals("Last.fm", LastFmProvider().displayName)
        assertEquals("Libre.fm", lf.displayName)
        assertEquals(ServiceCatalog.Category.LISTENING, lf.category)
        // Last.fm keeps its month's top tracks as a playlist; Libre.fm offers none.
        assertEquals(LastFmProvider.TOP_MONTH_ID, runBlocking { LastFmProvider().playlists(env) }.single().id)
    }
}

/** Maloja's native API (API.md, /apis/mlj_1), sample answers as the server sends them. */
class MalojaContractTest : ContractTest() {
    private val m = MalojaProvider()

    private fun signIn(key: String? = null) = env.tokens.set("maloja", Tokens("", extra = buildMap { put("url", "https://maloja.lan:42010"); key?.let { put("key", it) } }))

    @Test fun addressAndKeyAreCheckedWithTest() = runBlocking {
        json("""{"status":"ok"}""")
        m.login(env, "maloja.lan:42010/apis/mlj_1/", "", " K-1 ")
        val r = next()
        assertCall(r, "GET", "maloja.lan", "/apis/mlj_1/test").let { }
        assertEquals("K-1", r.query("key"))
        val t = env.tokens.get("maloja")!!
        assertEquals("https://maloja.lan:42010", t.extra["url"])
        assertEquals("K-1", t.extra["key"])
        assertTrue(m.isConnected(env))
        assertTrue(m.offersSecondAddress)
    }

    @Test fun aWrongKeyIsRefusedAtOnce() = runBlocking {
        json("""{"status":"error","error":"Wrong API key"}""", 403)
        try { m.login(env, "http://maloja.lan:42010", "", "nope"); fail() } catch (e: ProviderException) { assertEquals("maloja_bad_key", e.message) }
        assertFalse(m.isConnected(env))
    }

    /** Maloja has no password: one that is asked for is the proxy's, and its headers can be given. */
    @Test fun aPasswordAskedForIsTheProxys() = runBlocking {
        text("", 401, "text/plain")
        try { m.login(env, "http://maloja.lan:42010", "", ""); fail() } catch (e: ProviderException) { assertEquals("error_proxy_refused(Maloja)", e.message) }
        text("<!DOCTYPE html><title>Access denied</title>", 403, "text/html")
        try { m.login(env, "http://maloja.lan:42010", "", ""); fail() } catch (e: ProviderException) { assertEquals("error_proxy_refused(Maloja)", e.message) }
        assertTrue(m.offersExtraHeaders)
    }

    @Test fun noServerThereSaysSo() = runBlocking {
        text("<html>nginx</html>", 502, "text/html"); text("<html>nginx</html>", 502, "text/html")
        try { m.login(env, "http://maloja.lan:42010", "", ""); fail() } catch (e: ProviderException) { assertEquals("error_maloja_not_found", e.message) }
    }

    @Test fun scrobblesAreTheRecentTracksNewestFirstEachOnce() = runBlocking {
        signIn()
        json("""{"status":"ok","list":[
            {"time":1700000200,"track":{"artists":["Måneskin"],"title":"Zitti e buoni","album":{"albumtitle":"Teatro d'ira - Vol. I","artists":["Måneskin"]},"length":184},"duration":184,"origin":"client:navidrome"},
            {"time":1700000100,"track":{"artists":["Daft Punk","Pharrell Williams"],"title":"Get Lucky","album":null,"length":369},"duration":300,"origin":"client:x"},
            {"time":1700000000,"track":{"artists":["Daft Punk","Pharrell Williams"],"title":"Get Lucky","album":"Random Access Memories"}}],
            "pagination":{"page":0,"perpage":200,"next_page":null,"prev_page":null}}""")
        val ts = m.tracks(env, MusicProvider.RECENT_ID)
        assertEquals(listOf("Zitti e buoni", "Get Lucky"), ts.map { it.title })
        assertEquals("Teatro d'ira - Vol. I", ts[0].album)
        assertEquals(1_700_000_200_000L, ts[0].addedAt)
        assertEquals(184_000L, ts[0].durationMs)
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), ts[1].artists)
        val r = next()
        assertCall(r, "GET", "maloja.lan", "/apis/mlj_1/scrobbles")
        assertEquals("200", r.query("perpage")); assertEquals("0", r.query("page"))
        noMoreRequests()
    }

    @Test fun chartsKeepTheFirstHundredMostPlayed() = runBlocking {
        signIn("K")
        val rows = (1..130).joinToString(",") { """{"track":{"artists":["A$it"],"title":"T$it","length":100},"scrobbles":${200 - it},"rank":$it}""" }
        json("""{"status":"ok","list":[$rows]}"""); json("""{"status":"ok","list":[{"track":{"artists":["Only"],"title":"One"},"scrobbles":3}]}""")
        val all = m.tracks(env, MalojaProvider.TOP_ALL_ID)
        assertEquals(100, all.size); assertEquals("T1", all.first().title)
        assertEquals(listOf("One"), m.tracks(env, MalojaProvider.TOP_MONTH_ID).map { it.title })
        assertCall(next(), "GET", "maloja.lan", "/apis/mlj_1/charts/tracks")
        assertEquals("thismonth", next().query("in"))
        assertEquals(listOf(MalojaProvider.TOP_ALL_ID, MalojaProvider.TOP_MONTH_ID), m.playlists(env).map { it.id })
    }

    @Test fun aSourceOnly() = runBlocking {
        signIn()
        assertFalse(m.canWrite)
        assertEquals(listOf(MusicProvider.RECENT_ID), m.libraryEntries(env, asTarget = false).map { it.id })
        assertEquals(emptyList<Any>(), m.libraryEntries(env, asTarget = true))
        try { m.addTracks(env, "x", listOf(Track("a", "b"))); fail() } catch (_: ProviderException) { }
        assertEquals(ServiceCatalog.Category.LISTENING, m.category)
    }

    @Test fun parsesOlderServersAndMissingFields() {
        val j = com.xlollx.songport.net.parseJson("""{"list":[{"time":5,"track":{"artists":[],"title":"No artist"}},{"time":6,"track":{"artists":["x"]}}]}""")
        assertEquals(listOf("No artist"), MalojaProvider.parseScrobbles(j).map { it.title })
    }
}

/** Koito's own API (/apis/web/v1), sample answers made after its published source. */
class KoitoContractTest : ContractTest() {
    private val k = KoitoProvider()
    private val page = "<!DOCTYPE html><html><title>Koito</title></html>"
    private val mbid = "0f3a1c2e-1111-4222-8333-444455556666"

    private fun signIn(key: String? = null) = env.tokens.set("koito", Tokens("", extra = buildMap { put("url", "https://koito.lan"); key?.let { put("key", it) } }))
    private suspend fun refused(key: String = "") = try { k.login(env, "http://koito.lan:4110", "", key); fail("signed in"); "" } catch (e: ProviderException) { assertFalse(k.isConnected(env)); e.message.orEmpty() }

    @Test fun anAddressAloneIsEnough() = runBlocking {
        json("""{"items":[],"total_record_count":0,"items_per_page":1,"has_next_page":false,"current_page":1}""")
        k.login(env, "https://koito.lan/apis/web/v1/", "", "")
        val r = next()
        assertCall(r, "GET", "koito.lan", "/apis/web/v1/listens")
        assertEquals(null, r.getHeader("Authorization"))
        assertEquals(mapOf("url" to "https://koito.lan"), env.tokens.get("koito")!!.extra)
        assertTrue(k.isConnected(env)); assertTrue(k.offersSecondAddress)
        noMoreRequests()
    }

    @Test fun aKeyIsCheckedAndGoesWithEveryQuestion() = runBlocking {
        json("""{"code":200,"message":"Token valid.","valid":true,"user_name":"me"}"""); json("""{"items":[]}""")
        k.login(env, "https://koito.lan", "", " K-1 ")
        val r = next()
        assertCall(r, "GET", "koito.lan", "/apis/listenbrainz/1/validate-token")
        assertEquals("Token K-1", r.getHeader("Authorization")); assertEquals("Token K-1", next().getHeader("Authorization"))
        assertEquals("K-1", env.tokens.get("koito")!!.extra["key"])
    }

    @Test fun whyItCannotSignInIsSaid() = runBlocking {
        json("""{"error":"unauthorized"}""", 401)
        assertEquals("koito_bad_key", refused("nope"))
        // Set to ask for a sign-in (KOITO_LOGIN_GATE), and no key given.
        json("""{"error":"unauthorized"}""", 401)
        assertEquals("koito_needs_key", refused())
        text("<html>Sign in</html>", 401, "text/html")
        assertEquals("error_proxy_refused(Koito)", refused())
        // A server of something else that answers everything with its page.
        text(page, 200, "text/html")
        assertEquals("error_koito_not_found", refused())
        json("""{"hello":"there"}""")
        assertEquals("error_koito_not_found", refused())
    }

    @Test fun listensAreTheRecentTracksNewestFirstEachOnce() = runBlocking {
        signIn("K")
        json("""{"items":[
            {"time":"2026-12-30T20:03:20Z","track":{"id":3,"title":"Tide","artists":[{"id":1,"name":"Nora Vale"},{"id":2,"name":"Mina Sol"}],"image":null}},
            {"time":"2026-12-30T20:00:00+01:00","track":{"id":4,"title":"Lamp","artists":[{"id":2,"name":"Mina Sol"}]}},
            {"time":"2026-12-29T10:00:00Z","track":{"id":3,"title":"Tide","artists":[{"id":1,"name":"Nora Vale"},{"id":2,"name":"Mina Sol"}]}},
            {"time":"2026-12-29T09:00:00Z","track":{"id":5,"title":""}}],"total_record_count":4,"items_per_page":200,"has_next_page":false,"current_page":1}""")
        val ts = k.tracks(env, MusicProvider.RECENT_ID)
        assertEquals(listOf("Tide", "Lamp"), ts.map { it.title })
        assertEquals(listOf("Nora Vale", "Mina Sol"), ts[0].artists)
        assertEquals(java.time.Instant.parse("2026-12-30T20:03:20Z").toEpochMilli(), ts[0].addedAt)
        val r = next()
        // Without the period Koito answers with the last day alone.
        assertEquals(listOf("200", "1", "all_time", "Token K"), listOf(r.query("limit"), r.query("page"), r.query("period"), r.getHeader("Authorization")))
        noMoreRequests()
    }

    @Test fun theMostPlayedComeWithTheirRecordingId() = runBlocking {
        signIn()
        json("""{"items":[{"item":{"id":3,"title":"Tide","artists":[{"id":1,"name":"Nora Vale"}],"musicbrainz_id":"$mbid","listen_count":9,"duration":184},"rank":1},{"item":{"id":4,"title":"Lamp","artists":[],"musicbrainz_id":null,"duration":0},"rank":2}]}""")
        val ts = k.tracks(env, KoitoProvider.TOP_ALL_ID)
        assertEquals(listOf("Tide", "Lamp"), ts.map { it.title })
        assertEquals(184_000L to listOf(mbid), ts[0].durationMs to ts[0].mbids)
        next().let { r -> assertCall(r, "GET", "koito.lan", "/apis/web/v1/top/tracks"); assertEquals("100" to "all_time", r.query("limit") to r.query("period")) }
        // Before 0.3.0: another address, and the song itself in the list. The new one gives Koito's page.
        text(page, 200, "text/html"); json("""{"items":[{"id":3,"title":"Tide","artists":[{"id":1,"name":"Nora Vale"}],"duration":184}]}""")
        assertEquals(listOf("Tide"), k.tracks(env, KoitoProvider.TOP_MONTH_ID).map { it.title })
        next(); next().let { r -> assertCall(r, "GET", "koito.lan", "/apis/web/v1/top-tracks"); assertEquals("month", r.query("period")) }
        assertEquals(listOf(KoitoProvider.TOP_ALL_ID, KoitoProvider.TOP_MONTH_ID), k.playlists(env).map { it.id })
    }

    @Test fun aSourceOnly() = runBlocking {
        signIn()
        assertFalse(k.canWrite)
        assertEquals(listOf(MusicProvider.RECENT_ID), k.libraryEntries(env, asTarget = false).map { it.id })
        assertEquals(emptyList<Any>(), k.libraryEntries(env, asTarget = true))
        try { k.addTracks(env, "x", listOf(Track("a", "b"))); fail() } catch (_: ProviderException) { }
        assertEquals(ServiceCatalog.Category.LISTENING, k.category)
    }
}

/** KKBOX's Open API as the reference documents it: client credentials, shared playlists, charts. */
class KkboxContractTest : ContractTest() {
    private val k = KkboxProvider()
    private fun withKey() = env.store.updateSettings { it.copy(clientIds = mapOf("kkbox" to "CID"), clientSecrets = mapOf("kkbox" to "CSEC")) }
    private fun token() = json("""{"access_token":"TOK","expires_in":86400,"token_type":"Bearer"}""")

    private fun song(i: Int) = """{"id":"trk$i","name":"Song $i","duration":${180_000 + i},"isrc":"TWA010000$i","url":"https://www.kkbox.com/tw/tc/song/trk$i","track_number":1,"explicitness":${i % 2 == 0},
        "available_territories":["TW"],"album":{"id":"a$i","name":"Album $i","url":"u","explicitness":false,"available_territories":["TW"],"release_date":"2024-0${i}-01","images":[],"artist":{"id":"ar$i","name":"Jay Chou $i","url":"u","images":[]}}}"""

    @Test fun nothingWorksWithoutTheUsersOwnKey() = runBlocking {
        assertFalse(k.isConfigured(env))
        try { k.tracks(env, "abc"); fail() } catch (e: ProviderException) { assertEquals("kkbox_needs_key", e.message) }
        noMoreRequests()
    }

    @Test fun clientCredentialsTokenThenASharedPlaylistsTracks() = runBlocking {
        withKey(); token()
        json("""{"data":[${song(1)},${song(2)}],"paging":{"offset":0,"limit":500,"previous":null,"next":null},"summary":{"total":2}}""")
        val ts = k.tracks(env, "4nUZM-TY2aVxZ2xaA-")
        assertEquals(listOf("Song 1", "Song 2"), ts.map { it.title })
        val t = ts[0]
        assertEquals(listOf("Jay Chou 1"), t.artists); assertEquals("Album 1", t.album)
        assertEquals("TWA0100001", t.isrc); assertEquals(180_001L, t.durationMs); assertEquals(2024, t.year)
        assertEquals(false, t.explicit); assertEquals(true, ts[1].explicit)
        val auth = next()
        assertCall(auth, "POST", "account.kkbox.com", "/oauth2/token")
        assertEquals(mapOf("grant_type" to "client_credentials", "client_id" to "CID", "client_secret" to "CSEC"), auth.form())
        val r = next()
        assertCall(r, "GET", "api.kkbox.com", "/v1.1/shared-playlists/4nUZM-TY2aVxZ2xaA-/tracks")
        assertEquals("Bearer TOK", r.getHeader("Authorization"))
        assertEquals("TW", r.query("territory")); assertEquals("500", r.query("limit")); assertEquals("0", r.query("offset"))
        noMoreRequests()
    }

    @Test fun aChartIdIsFoundWhenItIsNoSharedPlaylistAndPagesFollowTheTotal() = runBlocking {
        withKey(); token()
        json("""{"error":{"message":"not found"}}""", 404)
        json("""{"data":[${song(1)}],"paging":{"offset":0,"limit":1,"next":"x"},"summary":{"total":2}}""")
        json("""{"data":[${song(2)}],"paging":{"offset":1,"limit":1,"next":null},"summary":{"total":2}}""")
        assertEquals(listOf("Song 1", "Song 2"), k.tracks(env, "OsDJdOMq1KTwKIZjLY").map { it.title })
        next() // token
        assertCall(next(), "GET", "api.kkbox.com", "/v1.1/shared-playlists/OsDJdOMq1KTwKIZjLY/tracks")
        assertCall(next(), "GET", "api.kkbox.com", "/v1.1/charts/OsDJdOMq1KTwKIZjLY/tracks")
        assertEquals("1", next().query("offset"))
    }

    @Test fun anIdNoKindKnowsIsNotFound() = runBlocking {
        withKey(); token()
        repeat(4) { json("""{}""", 404) }
        try { k.tracks(env, "nope"); fail() } catch (e: ProviderException) { assertEquals("kkbox_not_found", e.message); assertEquals(404, e.code) }
    }

    @Test fun anExpiredTokenIsRenewedOnce() = runBlocking {
        withKey(); token()
        json("""{"error":"expired"}""", 401)
        json("""{"access_token":"TOK2","expires_in":3600,"token_type":"Bearer"}""")
        json("""{"id":"x","title":"Mandopop Hits","description":"d","images":[{"url":"https://i/1.jpg"}],"tracks":{"summary":{"total":50}},"updated_at":"2026-11-20T00:00:00+00:00"}""")
        val p = k.playlistInfo(env, "shared-id")
        assertEquals("Mandopop Hits", p.name); assertEquals(50, p.trackCount); assertEquals("https://i/1.jpg", p.imageUrl)
        next(); next()
        assertCall(next(), "POST", "account.kkbox.com", "/oauth2/token")
        assertEquals("Bearer TOK2", next().getHeader("Authorization"))
    }

    @Test fun aRefusedKeyIsSaidAtLogin() = runBlocking {
        withKey()
        json("""{"error":"invalid_client"}""", 401)
        try { k.login(env, "", "", ""); fail() } catch (e: ProviderException) { assertEquals("kkbox_bad_key", e.message) }
        assertFalse(k.isConnected(env))
    }

    @Test fun chartsAndNewHitsListThemselvesWithTheirKind() = runBlocking {
        withKey(); token()
        json("""{"data":[{"id":"c1","title":"Hit FM","description":"","images":[],"owner":{},"updated_at":"x"}],"paging":{},"summary":{"total":1}}""")
        json("""{"data":[{"id":"n1","title":"New hits","description":"","images":[]}],"paging":{},"summary":{"total":1}}""")
        assertEquals(listOf("charts:c1" to "Hit FM", "new-hits:n1" to "New hits"), k.playlists(env).map { it.id to it.name })
        next()
        assertCall(next(), "GET", "api.kkbox.com", "/v1.1/charts")
        assertCall(next(), "GET", "api.kkbox.com", "/v1.1/new-hits-playlists")
    }

    @Test fun aListedChartReadsFromItsOwnKindOnly() = runBlocking {
        withKey(); token()
        json("""{"data":[${song(1)}],"paging":{},"summary":{"total":1}}""")
        assertEquals(listOf("Song 1"), k.tracks(env, "charts:c1").map { it.title })
        next()
        assertCall(next(), "GET", "api.kkbox.com", "/v1.1/charts/c1/tracks")
        noMoreRequests()
    }

    @Test fun linksOfKkboxPlaylistsAreRecognised() {
        fun id(s: String) = PlaylistLinks.parse(s)?.takeIf { it.providerId == "kkbox" }?.playlistId
        assertEquals("4nUZM-TY2aVxZ2xaA-", id("https://www.kkbox.com/tw/tc/playlist/4nUZM-TY2aVxZ2xaA-"))
        assertEquals("OsDJdOMq1KTwKIZjLY", id("https://www.kkbox.com/hk/en/playlist/OsDJdOMq1KTwKIZjLY?utm=1"))
        assertEquals("abc_DEF-1", id("https://play.kkbox.com/playlist/abc_DEF-1"))
        assertEquals("zz9", id("https://event.kkbox.com/content/playlist/zz9"))
        assertNull(id("https://www.kkbox.com/tw/tc/song/xyz"))
        assertNull(id("https://notkkbox.com/playlist/abc"))
        assertEquals("https://www.kkbox.com/tw/en/playlist/c1", PlaylistLinks.webUrl("kkbox", "charts:c1"))
    }

    @Test fun noKeyIsShippedForKkbox() {
        assertEquals(ServiceCatalog.Category.REGIONAL, k.category)
        assertFalse(k.canWrite)
        assertTrue(k.setupGuide!!.needsSecret)
        assertFalse(k.isConfigured(env))
    }
}
