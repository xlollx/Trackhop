package com.xlollx.songport.ytmbridge

import android.app.Application
import com.xlollx.songport.diycases.CasePlayer
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The bench of the do-it-yourself connector is as good as its truth: here each case is played to the connector we wrote by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DiyCasesTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private lateinit var server: okhttp3.mockwebserver.MockWebServer

    @Before fun setUp() { server = BridgeMock.start(); app = RuntimeEnvironment.getApplication() }
    @After fun tearDown() { BridgeMock.stop() }

    private fun play(name: String, vararg any: String, fixed: (RecordedRequest) -> MockResponse? = { null }, playlists: (() -> List<PlaylistDto>)?, songs: (String) -> List<TrackDto>) {
        val case = CasePlayer(name, BridgeMock.ORIGINAL_HOST, any.toSet())
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = fixed(request) ?: case.answer(request) }
        fun <T> read(what: () -> T): T = try { what() } catch (e: BridgeException) { throw AssertionError((case.unknown.distinct() + e.message).joinToString("\n")) }
        val lists = playlists?.let { p -> read(p).map { CasePlayer.Read(it.id, it.name, count = it.count) } }
        val rows = read { songs(case.opened) }.map { CasePlayer.Read(it.id, it.title, it.artists, it.durationMs.takeIf { ms -> ms > 0 }) }
        assertEquals("", case.check(lists, rows).joinToString("\n"))
    }

    @Test fun spotify() {
        SpotifyBridge.session.clear(app)
        SpotifyBridge.session.save(app, "sp_dc=dc-cookie; sp_t=device-1; sp_key=k", "spuser")
        val web = SpotifyWebClient(app)
        web.rememberClientToken("CT-1", System.currentTimeMillis() + 86_400_000)
        play("spotify-web", "sha256Hash", fixed = { r ->
            when (r.getHeader(BridgeMock.ORIGINAL_HOST)) {
                "open.spotify.com" -> MockResponse().setBody("""<html><script id="session" data-testid="session" type="application/json">
                    {"accessToken":"BQ-web-token","accessTokenExpirationTimestampMs":${System.currentTimeMillis() + 3_600_000},"isAnonymous":false,"clientId":"d8a5ed958d274c2e8ee717e6a4b0971d"}</script></html>""")
                "raw.githubusercontent.com" -> MockResponse().setBody("""{"operations":{${listOf("fetchPlaylist", "libraryV3").joinToString(",") { "\"$it\":{\"hash\":\"${"ab".repeat(32)}\"}" }}}}""")
                "www.spotify.com" -> MockResponse().setBody("""{"profile":{"username":"spuser","name":"Me"}}""")
                else -> null
            }
        }, playlists = web::libraryPlaylists, songs = web::playlistTracks)
    }

    @Test fun deezer() {
        DeezerBridge.session.clear(app)
        DeezerBridge.session.save(app, "arl=arl-cookie; dzr_uniq_id=u1", "dzuser")
        DeezerWebClient.forget(); DeezerWebClient.pauseMs = 0
        val dz = DeezerWebClient(app)
        play("deezer-web", "api_token", fixed = { r ->
            if (r.requestUrl?.queryParameter("method") == "deezer.getUserData") MockResponse().setBody("""{"error":[],"results":{"USER":{"USER_ID":1234567,"BLOG_NAME":"dzuser","LOVEDTRACKS_ID":"9001"},"checkForm":"tok-1","SESSION_ID":"s1"}}""") else null
        }, playlists = dz::libraryPlaylists, songs = dz::playlistTracks)
    }

    @Test fun soundCloud() {
        SoundCloudBridge.session.clear(app)
        SoundCloudBridge.session.save(app, "oauth_token=2-290000-123-AbCdEf; sc_anonymous_id=x", "scuser")
        SoundCloudBridge.session.put(app, "clientId", "a".repeat(32))
        SoundCloudWebClient.pauseMs = 0
        val sc = SoundCloudWebClient(app)
        play("soundcloud", "client_id", "app_version", "app_locale", fixed = { r -> if (r.requestUrl!!.encodedPath == "/me") MockResponse().setBody("""{"id":123,"kind":"user","username":"scuser","permalink":"scuser"}""") else null },
            playlists = sc::libraryPlaylists, songs = { id -> sc.tracks(id).map { t: JsonObject -> TrackDto(t["id"].str.orEmpty(), t["title"].str.orEmpty(), listOf(t["publisher_metadata"]["artist"].str.orEmpty()), durationMs = t["full_duration"].long ?: 0) } })
    }

    @Test fun qobuz() {
        assertNull(QobuzBridge.keep(app, "Ab3_" + "x".repeat(80) + "-Z", "798273057"))
        val c = QobuzWebClient(app)
        play("qobuz", playlists = c::playlists, songs = c::tracks)
    }

    @Test fun audiomack() {
        AudiomackWebClient.forgetAddresses(); AudiomackWebClient.gapMs = 0
        AudiomackBridge.session.clear(app)
        AudiomackBridge.session.save(app, "otoken=tok${"a1B2".repeat(8)}; osecret=sec${"c3D4".repeat(8)}", "Listener")
        mapOf(AudiomackWebClient.CONSUMER_KEY to "test-web", AudiomackWebClient.CONSUMER_SECRET to "test-consumer-secret-0123456789", AudiomackWebClient.CONSUMER_AT to System.currentTimeMillis().toString(), AudiomackWebClient.SLUG to "listener")
            .forEach { (k, v) -> AudiomackBridge.session.put(app, k, v) }
        val c = AudiomackWebClient(app)
        play("audiomack", "oauth_nonce", "oauth_timestamp", "oauth_signature", "oauth_token", playlists = c::playlists, songs = c::tracks)
        AudiomackBridge.session.clear(app)
    }

    @Test fun gaana() {
        GaanaWebClient.gapMs = 0
        assertNull(GaanaBridge.keep(app, "tk_" + "a1B2".repeat(12), deviceId = "dev-123", country = "IN"))
        val c = GaanaWebClient(app)
        play("gaana", playlists = c::playlists, songs = c::tracks)
        GaanaBridge.session.clear(app)
    }

    @Test fun anghami() {
        assertNull(AnghamiBridge.keep(app, "i7:abcdefgh:" + "Q".repeat(126), "6efce375-48b6-412e-b449-6cdd93178190"))
        val c = AnghamiWebClient(app)
        play("anghami", playlists = c::playlists, songs = c::tracks)
    }

    @Test fun tunefind() {
        TunefindWebClient.gapMs = 0
        TunefindBridge.keep(app, "sid=abc123; theme=dark")
        val c = TunefindWebClient(app)
        play("tunefind", playlists = null, songs = { c.favourites() })
        TunefindBridge.session.clear(app)
    }

    @Test fun amazon() {
        AmazonSession.save(app, "session-id=262-1234567-7654321; ubid-main=133-1; at-main=Atza|" + "x".repeat(40), "music.amazon.it", null)
        AmazonClient.forgetConfig()
        val c = AmazonClient(app)
        play("amazon", "extensions", fixed = { r ->
            if (r.getHeader(BridgeMock.ORIGINAL_HOST) == "music.amazon.it" && r.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<html><script>amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1CUSTOMER","deviceId":"13700000000000000","deviceType":"A16ZV8BU3SN1N3",
                "csrf":{"token":"gCSRF+tok=","ts":1700000000,"rnd":"424242"},"displayName":"x"};</script></html>""") else null
        }, playlists = c::libraryPlaylists, songs = c::playlistTracks)
    }
}
