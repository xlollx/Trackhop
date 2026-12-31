package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.diycases.CasePlayer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The bench of the do-it-yourself connector is as good as its truth: here each case is played to the connector we wrote by hand. */
class DiyCasesTest : ContractTest() {
    private fun play(name: String, provider: MusicProvider?, vararg any: String, songs: (suspend () -> List<Track>)? = null, playlists: Boolean = true, id: String? = null, fixed: (RecordedRequest) -> MockResponse? = { null }) = runBlocking {
        val case = CasePlayer(name, ORIGINAL_HOST, any.toSet())
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = fixed(request) ?: case.answer(request) }
        val source: suspend () -> List<Track> = songs ?: { provider!!.tracks(env, id ?: case.opened) }
        // An error of the connector is told after what it asked: that is why.
        fun <T> read(what: () -> T): T = try { what() } catch (e: com.xlollx.songport.model.ProviderException) { throw AssertionError((case.unknown.distinct() + e.message).joinToString("\n")) }
        val lists = if (playlists) read { runBlocking { provider!!.playlists(env).map { p: Playlist -> CasePlayer.Read(p.id, p.name, count = p.trackCount) } } } else null
        val rows = read { runBlocking { source().map { t: Track -> CasePlayer.Read(t.id, t.title, t.artists, t.durationMs.takeIf { it > 0 }) } } }
        assertEquals("", case.check(lists, rows).joinToString("\n"))
    }

    @Test fun audius() {
        env.store.updateSettings { it.copy(clientIds = mapOf("audius" to "key123")) }
        env.tokens.set("audius", Tokens("AT1", "RT1", userId = "7eP5n", userName = "me"))
        play("audius-api", AudiusProvider(), "app_name", "api_key")
    }

    @Test fun jamendo() {
        env.store.updateSettings { it.copy(clientIds = mapOf("jamendo" to "cid123"), clientSecrets = mapOf("jamendo" to "sec456")) }
        env.tokens.set("jamendo", Tokens("AT1", "RT1", userId = "972174", userName = "ada"))
        play("jamendo-api", JamendoProvider(), "access_token")
    }

    @Test fun ibroadcast() {
        IBroadcastProvider.clearCaches()
        BuildDefaults.values = mapOf("IBROADCAST_CLIENT_ID" to "icid")
        env.tokens.set("ibroadcast", Tokens("AT1", "RT1", userId = "5", userName = "ada"))
        play("ibroadcast", IBroadcastProvider(), "client", "version", "device_name", "user_agent")
    }

    @Test fun youTube() {
        BuildDefaults.values = mapOf("GOOGLE_CLIENT_ID" to "gcid.apps.googleusercontent.com")
        env.tokens.set("youtube", Tokens("YA1", "YR1", userId = "UCme", userName = "Me"))
        play("youtube-api", YouTubeProvider())
    }

    @Test fun spotify() {
        BuildDefaults.values = mapOf("SPOTIFY_CLIENT_ID" to "cid123")
        env.tokens.set("spotify", Tokens(accessToken = "AT1", refreshToken = "RT1", userId = "me_user", userName = "Me"))
        play("spotify-api", SpotifyProvider(), "fields")
    }

    @Test fun appleMusic() {
        BuildDefaults.values = mapOf("APPLE_DEVELOPER_TOKEN" to "DEVJWT")
        env.tokens.set("apple", Tokens("MUT", userName = "Apple Music", extra = mapOf("storefront" to "it")))
        play("apple-music-api", AppleMusicProvider())
    }

    @Test fun deezer() {
        env.tokens.set("deezer", Tokens(accessToken = "DZTOKEN", userId = "42", userName = "Me"))
        play("deezer-api", DeezerProvider(), "access_token")
    }

    @Test fun tidal() {
        TidalProvider.clearCaches()
        BuildDefaults.values = mapOf("TIDAL_CLIENT_ID" to "tcid")
        env.tokens.set("tidal", Tokens("TT1", "TR1", userId = "u1", userName = "me", extra = mapOf("country" to "IT")))
        play("tidal-api", TidalProvider())
    }

    @Test fun lastFmsPage() {
        LastFmWeb.enabled = true
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
        try { play("lastfm-web", LastFmProvider(), playlists = false, id = MusicProvider.LIKED_ID) } finally { LastFmWeb.enabled = false }
    }

    @Test fun jioSaavn() = play("jiosaavn", null, playlists = false, songs = { com.xlollx.songport.sync.JioSaavnPublic.tracks("featured/road-trip/" + CasePlayer("jiosaavn", ORIGINAL_HOST).opened) })

    @Test fun soundCloudWithoutASignIn() {
        com.xlollx.songport.sync.SoundCloudPublic::class.java.getDeclaredField("clientId").apply { isAccessible = true }.set(null, null)
        play("soundcloud-api", null, "client_id", "app_version", "app_locale", playlists = false, songs = { com.xlollx.songport.sync.SoundCloudPublic.tracks("label/sets/night-bus") }) { r ->
            when (r.getHeader(ORIGINAL_HOST)) {
                "soundcloud.com" -> MockResponse().setHeader("Content-Type", "text/html").setBody("<html><script crossorigin src=\"https://a-v2.sndcdn.com/assets/0-aa.js\"></script></html>")
                "a-v2.sndcdn.com" -> MockResponse().setBody("e={client_id:\"" + "c".repeat(32) + "\"}")
                else -> null
            }
        }
    }
}
