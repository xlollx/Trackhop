package com.xlollx.songport.server

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ytmbridge.BridgeNet
import com.xlollx.songport.ytmbridge.SoundCloudRenewal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** SoundCloud with an account on Desktop and Docker, against made-up answers: the client itself is tested in :bridge. */
class SoundCloudWebServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val asked = ArrayList<Request>()
    private var signedOut = false
    private val p = SoundCloudWebServerProvider()

    private fun env() = ServerEnv(tmp.newFolder(), Strings.load(null), "http://localhost:8080")

    @Before fun answers() {
        BridgeNet.interceptor = Interceptor { chain ->
            val r = chain.request(); asked += r
            var code = 200
            val body = when {
                r.url.host == "soundcloud.com" -> """<script crossorigin src="https://a-v2.sndcdn.com/assets/0-abc.js"></script>"""
                r.url.host == "a-v2.sndcdn.com" -> """x={client_id:"abcdefghijklmnopqrstuvwxyz012345"}"""
                signedOut -> { code = 401; "{}" }
                r.url.encodedPath == "/me" -> """{"id":7,"username":"Someone","likes_count":1}"""
                r.url.encodedPath.endsWith("/playlists_without_albums") -> """{"collection":[{"id":11,"title":"Mine","user_id":7,"track_count":2}]}"""
                r.url.encodedPath.endsWith("/track_likes") -> """{"collection":[{"created_at":"2026-01-02T03:04:05Z","track":{"id":5,"kind":"track","title":"Song","duration":200000,"user":{"username":"Artist"}}}]}"""
                else -> """{"collection":[]}"""
            }
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("made-up").body(body.toResponseBody("application/json".toMediaType())).build()
        }
        SoundCloudRenewal.forget()
        installServerConnectors()
    }

    @After fun reset() { BridgeNet.interceptor = null; BrowserEngine.place = null }

    @Test fun `a pasted session is checked, kept without anything else, and its calls name one browser`() = runBlocking {
        val env = env()
        try { p.connect(env, "sc_anonymous_id=1; datadome=dd", ""); fail() } catch (e: ProviderException) { assertEquals(env.text("soundcloud_web_no_session"), e.message) }
        assertTrue(asked.isEmpty())
        p.connect(env, "oauth_token=2-290000-7-AbCdEfGh; datadome=dd; sc_anonymous_id=1", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/151.0.0.0 Safari/537.36")
        assertTrue(p.isConnected(env))
        assertEquals("Someone", p.accountName(env))
        assertEquals(listOf("Mine"), p.playlists(env).map { it.name })
        assertEquals(listOf("Song"), p.tracks(env, "__liked__").map { it.title })
        assertEquals(1, p.likedCount(env)!!.total)
        val api = asked.filter { it.url.host == "api-v2.soundcloud.com" }
        assertEquals(setOf("OAuth 2-290000-7-AbCdEfGh"), api.map { it.header("Authorization") }.toSet())
        assertEquals("DataDome's mark goes along, the rest of the site's cookies does not", setOf("datadome=dd"), api.map { it.header("Cookie") }.toSet())
        assertTrue(asked.all { "Chrome/151" in it.header("User-Agent").orEmpty() })
        // The token is written once, where sessions are kept.
        assertFalse(env.dataDir.walk().filter { it.isFile && it.name != "tokens.json" }.any { "AbCdEfGh" in it.readText() })
    }

    @Test fun `a pasted session without a browser ends with its token, and says so`() = runBlocking {
        val env = env()
        p.connect(env, "oauth_token=2-290000-7-AbCdEfGh", "")
        signedOut = true
        try { p.playlists(env); fail() } catch (e: ProviderException) { assertTrue(e.message, KeepAlive.sessionGone(e.message)) }
        assertEquals(KeepAlive.State.EXPIRED, p.keepAlive(env).state)
        // Nothing proves the session gone for good: a new token may still be pasted, and nothing was cleared.
        assertTrue(p.isConnected(env))
        p.disconnect(env)
        assertFalse(p.isConnected(env))
        assertEquals(KeepAlive.State.NOT_SIGNED_IN, p.keepAlive(env).state)
    }

    @Test fun `without an account SoundCloud is what it was, a source for public links`() {
        val env = env()
        val web = Web(env, Runner(env), Auth(env), null, "test")
        val sc = Providers.byId(SoundCloudWebServerProvider.SERVICE)!!
        assertEquals(env.text("soundcloud_label"), sc.label(env))
        assertTrue(sc.opensPublicLinks)
        assertTrue(sc.canRead(env, "someone/sets/road-trip"))
        assertFalse(sc.canRead(env, "123"))
        val said = web.serviceJson(sc)
        fun flag(k: String) = said[k]!!.jsonPrimitive.booleanOrNull
        assertEquals(listOf(true, true, false, false, false, false), listOf("connected", "linkOnly", "canWrite", "canCreatePlaylists", "canRemoveTracks", "canRenamePlaylists").map(::flag))
        env.tokens.set(sc.id, com.xlollx.songport.data.Tokens(accessToken = "oauth_token=2-290000-7-AbCdEfGh"))
        val then = web.serviceJson(sc)
        assertEquals(false, then["linkOnly"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(true, then["canWrite"]!!.jsonPrimitive.booleanOrNull)
        // The Store's package has neither.
        installServerConnectors(officialOnly = true)
        assertNull(Providers.byId(SoundCloudWebServerProvider.SERVICE))
        installServerConnectors()
    }
}
