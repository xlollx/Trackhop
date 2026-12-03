package com.xlollx.songport.contract

import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The sign-in review of 03/12/2026: what each fix guarantees, against a local mock server. */
class SignInFixesContractTest : ContractTest() {
    private fun deviceIdIn(header: String?): String = Regex("""DeviceId="([^"]+)"""").find(header.orEmpty())!!.groupValues[1]

    private fun jellyfinAuthAnswer() = json("""{"AccessToken":"TOK","User":{"Id":"u1","Name":"me"}}""")

    // ---- #1: each installation signs in to Jellyfin/Emby with a DeviceId of its own

    @Test fun jellyfinSignsInWithThisInstallationsOwnDeviceIdAndKeepsUsingIt() = runBlocking {
        val jf = JellyfinProvider()
        jellyfinAuthAnswer()
        jf.login(env, "https://jf.example.org", "me", "pw")
        val sent = deviceIdIn(next().getHeader("Authorization"))
        assertEquals("songport-" + ConfigBackup.deviceId(env), sent)
        assertNotEquals("songport-android", sent)
        assertEquals(sent, env.tokens.get("jellyfin")!!.extra[JellyfinProvider.DEVICE])
        json("""{"Items":[]}""")
        jf.playlists(env)
        assertEquals(sent, deviceIdIn(next().getHeader("Authorization")))
    }

    @Test fun twoInstallationsAndTwoAccountsNeverShareADeviceId() = runBlocking {
        val other = ContractEnv()
        jellyfinAuthAnswer(); JellyfinProvider().login(env, "https://jf.example.org", "me", "pw")
        jellyfinAuthAnswer(); JellyfinProvider().login(other, "https://jf.example.org", "me", "pw")
        jellyfinAuthAnswer(); JellyfinProvider("2").login(env, "https://jf.example.org", "me", "pw")
        val ids = (1..3).map { deviceIdIn(next().getHeader("Authorization")) }
        assertEquals(3, ids.toSet().size)
    }

    @Test fun aSignInMadeBeforeKeepsItsOldDeviceIdUntilTheNextOne() = runBlocking {
        env.tokens.set("jellyfin", Tokens("OLD", userId = "u1", userName = "me", extra = mapOf("url" to "https://jf.example.org")))
        json("""{"Items":[]}""")
        JellyfinProvider().playlists(env)
        assertEquals("songport-android", deviceIdIn(next().getHeader("Authorization")))
        while (server.takeRequest(200, java.util.concurrent.TimeUnit.MILLISECONDS) != null) Unit
        env.tokens.set("emby", Tokens("OLD", userId = "u1", userName = "me", extra = mapOf("url" to "https://emby.example.org")))
        json("""{"Items":[]}""")
        runCatching { EmbyProvider().playlists(env) }
        assertEquals("trackhop", deviceIdIn(next().getHeader("X-Emby-Authorization")))
    }

    @Test fun embySignsInWithItsOwnDeviceIdToo() = runBlocking {
        jellyfinAuthAnswer()
        EmbyProvider().login(env, "https://emby.example.org", "me", "pw")
        val sent = deviceIdIn(next().getHeader("X-Emby-Authorization"))
        assertEquals("songport-" + ConfigBackup.deviceId(env), sent)
        assertEquals(sent, env.tokens.get("emby")!!.extra[JellyfinProvider.DEVICE])
    }

    @Test fun quickConnectKeepsTheDeviceIdItAskedTheCodeWith() = runBlocking {
        val jf = JellyfinProvider()
        text("true", 200, "application/json")
        json("""{"Secret":"S","Code":"123456"}""")
        val qc = jf.quickConnectStart(env, "https://jf.example.org")
        json("""{"Authenticated":true}""")
        jellyfinAuthAnswer()
        assertTrue(jf.quickConnectPoll(env, qc))
        val ids = (1..4).map { deviceIdIn(next().getHeader("Authorization")) }.toSet()
        assertEquals(setOf("songport-" + ConfigBackup.deviceId(env)), ids)
        assertEquals(ids.single(), env.tokens.get("jellyfin")!!.extra[JellyfinProvider.DEVICE])
    }

    // ---- #5: a personal server's 401 is a session gone ("sign in again"), the account kept

    @Test fun aJellyfinRefusalSaysSignInAgainAndKeepsTheAccount() = runBlocking {
        env.tokens.set("jellyfin", Tokens("T", userId = "u1", userName = "me", extra = mapOf("url" to "https://jf.example.org", "device" to "d")))
        text("", 401, "text/plain")
        val k = JellyfinProvider().keepAlive(env)
        assertEquals(KeepAlive.State.EXPIRED, k.state)
        assertNotNull(env.tokens.get("jellyfin"))
    }

    @Test fun aPlexRefusalSaysSignInAgainButAWrongTokenAtSignInDoesNot() = runBlocking {
        env.tokens.set("plex", Tokens("T", extra = mapOf("url" to "https://plex.example.org")))
        text("", 401, "text/plain")
        try { PlexProvider().playlists(env); fail() } catch (e: ProviderException) { assertTrue(KeepAlive.sessionGone(e.message)) }
        text("", 401, "text/plain")
        try { PlexProvider("2").login(env, "https://plex2.example.org", "", "bad"); fail() } catch (e: ProviderException) { assertTrue(!KeepAlive.sessionGone(e.message)) }
    }

    @Test fun aSubsonicWrongPasswordOnASignedInAccountIsASessionGone() = runBlocking {
        env.tokens.set("subsonic", Tokens("pw", userName = "me", extra = mapOf("url" to "https://nd.example.org")))
        json("""{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""")
        assertEquals(KeepAlive.State.EXPIRED, SubsonicProvider().keepAlive(env).state)
        assertNotNull(env.tokens.get("subsonic"))
        json("""{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""")
        try { SubsonicProvider("2").login(env, "https://nd.example.org", "me", "bad"); fail() } catch (e: ProviderException) { assertTrue(!KeepAlive.sessionGone(e.message)) }
    }

    // ---- #7 and #15: a sign-in again with another user is not kept; a network error does not throw a good token away

    private fun spotifyToken(at: String) = json("""{"access_token":"$at","refresh_token":"R$at","expires_in":3600}""")

    @Test fun signingInAgainAsAnotherUserKeepsTheAccountAsItWas() = runBlocking {
        BuildDefaults.values = mapOf("SPOTIFY_CLIENT_ID" to "cid")
        env.tokens.set("spotify", Tokens("AT1", refreshToken = "RT1", userId = "alice", userName = "Alice"))
        spotifyToken("AT2")
        json("""{"id":"bob","display_name":"Bob"}""")
        try { SpotifyProvider().completeAuth(env, mapOf("code" to "C"), "V"); fail() } catch (e: ProviderException) {
            assertEquals("auth_other_account(Spotify,Bob)", e.message)
        }
        assertEquals("AT1", env.tokens.get("spotify")!!.accessToken)
        // The same user: the new sign-in is kept.
        spotifyToken("AT3")
        json("""{"id":"alice","display_name":"Alice"}""")
        SpotifyProvider().completeAuth(env, mapOf("code" to "C"), "V")
        assertEquals("AT3", env.tokens.get("spotify")!!.accessToken)
    }

    @Test fun theUserIsRememberedWhenTheServiceEndedTheSessionButNotAfterDisconnect() = runBlocking {
        BuildDefaults.values = mapOf("SPOTIFY_CLIENT_ID" to "cid")
        val sp = SpotifyProvider()
        spotifyToken("AT1"); json("""{"id":"alice","display_name":"Alice"}""")
        sp.completeAuth(env, mapOf("code" to "C"), "V")
        env.tokens.clear("spotify") // the refresh refused: signed out by the service
        spotifyToken("AT2"); json("""{"id":"bob","display_name":"Bob"}""")
        try { sp.completeAuth(env, mapOf("code" to "C"), "V"); fail() } catch (e: ProviderException) { assertEquals("auth_other_account(Spotify,Bob)", e.message) }
        sp.disconnect(env)
        spotifyToken("AT3"); json("""{"id":"bob","display_name":"Bob"}""")
        sp.completeAuth(env, mapOf("code" to "C"), "V")
        assertEquals("bob", env.tokens.get("spotify")!!.userId)
    }

    @Test fun aFirstSignInIsKeptWhenOnlyTheNameCouldNotBeRead() = runBlocking {
        BuildDefaults.values = mapOf("SPOTIFY_CLIENT_ID" to "cid")
        spotifyToken("AT1")
        server.enqueue(okhttp3.mockwebserver.MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_START))
        SpotifyProvider().completeAuth(env, mapOf("code" to "C"), "V")
        assertEquals("AT1", env.tokens.get("spotify")!!.accessToken)
    }
}
