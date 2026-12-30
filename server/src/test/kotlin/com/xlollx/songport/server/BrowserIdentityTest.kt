package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.ytmbridge.BridgeNet
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

/**
 * One story, told by everyone: the calls made with a session carry the user agent, the client hints and
 * the language of the browser it was born in ([BrowserIdentity]), in every web connector, for a sign-in
 * in the browser and for a pasted session. A session whose browser is not known is used as it always was.
 */
class BrowserIdentityTest {
    @get:Rule val tmp = TemporaryFolder()
    private val seen: MutableList<Request> = Collections.synchronizedList(ArrayList())

    private val chrome = BrowserIdentity(
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36",
        "\"Chromium\";v=\"158\", \"Not)A;Brand\";v=\"24\"", "?0", "\"Linux\"", "it-IT,it;q=0.9,en;q=0.8",
    )
    private val wanted = mapOf("User-Agent" to chrome.userAgent, "sec-ch-ua" to chrome.brands, "sec-ch-ua-mobile" to "?0", "sec-ch-ua-platform" to "\"Linux\"", "Accept-Language" to chrome.language)

    @Before fun answerNothing() {
        BridgeNet.interceptor = Interceptor { chain ->
            seen += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }
    }
    @After fun stop() { BridgeNet.interceptor = null }

    private fun env() = ServerEnv(tmp.newFolder(), Strings.load(null), "http://localhost:8080")

    private val sessions: List<Pair<CookieConnector, String>> = listOf(
        AppleWebServerProvider() to "media-user-token=0.made-up",
        SoundCloudWebServerProvider() to "oauth_token=2-290000-7-AbCdEfGh",
        SpotifyWebServerProvider() to "sp_dc=dc; sp_t=t",
        DeezerWebServerProvider() to "arl=a",
        YtmServerProvider() to "SAPISID=a; __Secure-3PAPISID=a; SID=s",
        QobuzWebServerProvider() to "curl 'https://www.qobuz.com/api.json/0.2/' -H 'x-app-id: 123456789' -H 'x-user-auth-token: ${"t".repeat(80)}'",
        TunefindWebServerProvider() to "sid=abc123",
        AudiomackWebServerProvider() to "${com.xlollx.songport.ytmbridge.AudiomackWebClient.TOKEN_COOKIE}=${"a".repeat(32)}; ${com.xlollx.songport.ytmbridge.AudiomackWebClient.SECRET_COOKIE}=${"b".repeat(32)}",
        NeteaseWebServerProvider() to "MUSIC_U=${"a".repeat(120)}; __csrf=b",
    )

    @Test fun `an address with a line's end in it starts nothing`() {
        for (bad in listOf("https://music.example/\r\nSet-Cookie: a=b", "https://music.example/\n", "https://music.example/a b")) assertTrue(bad, runCatching { StartPage(bad) }.isFailure)
        StartPage("https://music.example/?a=%20b#c").close()
    }

    @Test fun `every connector's calls say what the browser of the session said`() {
        for ((p, session) in sessions) {
            seen.clear()
            // The made-up answers sign nobody in: what matters is what was sent to get them.
            runCatching { runBlocking { p.connect(env(), session, chrome) } }
            assertTrue("${p.id} asked nothing", seen.isNotEmpty())
            for (r in seen) for ((name, value) in wanted) assertEquals("${p.id}: $name to ${r.url.host}", listOf(value), r.headers(name))
        }
    }

    @Test fun `later calls say it too, and follow the browser's update`() {
        val env = env()
        val host = ServerWebHost(env, "deezer_bridge", env.keyValues("deezer_web"))
        env.tokens.set("deezer_bridge", Tokens(accessToken = "arl=a", extra = chrome.extra() + ("kept" to "yes")))
        assertEquals(wanted, host.identity)
        assertEquals(chrome.userAgent, host.userAgent)
        val updated = chrome.copy(userAgent = chrome.userAgent.replace("158", "159"), brands = chrome.brands!!.replace("158", "159"), version = "159.0")
        env.tokens.set("deezer_bridge", BrowserIdentity.into(env.tokens.get("deezer_bridge")!!, updated))
        assertEquals(updated.userAgent, host.identity["User-Agent"])
        assertEquals(updated.brands, host.identity["sec-ch-ua"])
        assertEquals("what is not the browser's stays", "yes", env.tokens.get("deezer_bridge")!!.extra["kept"])
        // A browser without client hints leaves none behind.
        val firefox = BrowserIdentity("Mozilla/5.0 (X11; Linux x86_64; rv:146.0) Gecko/20100101 Firefox/146.0", language = "it")
        env.tokens.set("deezer_bridge", BrowserIdentity.into(env.tokens.get("deezer_bridge")!!, firefox))
        assertEquals(setOf("User-Agent", "Accept-Language"), host.identity.keys)
    }

    @Test fun `a session from before this, or with the user agent alone, is used as it was`() {
        assertTrue(BrowserIdentity.headers(null).isEmpty())
        assertTrue(BrowserIdentity.headers(emptyMap()).isEmpty())
        assertTrue(BrowserIdentity.headers(mapOf(BrowserIdentity.UA to "Mozilla/5.0 (X11) One")).isEmpty())
        assertEquals("Mozilla/5.0 (X11) One", BrowserIdentity.pasted(" Mozilla/5.0 (X11) One ")!!.extra()[ServerWebHost.UA])
        assertNull(BrowserIdentity.pasted(""))
        assertNull("not a browser's", BrowserIdentity.pasted("curl/8"))
    }

    @Test fun `only what a browser really sent is taken from a request`() {
        val sent = mapOf("User-Agent" to chrome.userAgent, "sec-ch-ua" to chrome.brands!!, "sec-ch-ua-mobile" to "?0", "sec-ch-ua-platform" to "\"Linux\"", "Accept-Language" to chrome.language!!)
        assertEquals(chrome, BrowserIdentity.of({ sent[it] }))
        assertNull(BrowserIdentity.of({ null }))
        // Never a second header smuggled in.
        assertNull(BrowserIdentity.of({ if (it == "User-Agent") "Mozilla/5.0\r\nX-Other: 1" else null }))
        assertNull(BrowserIdentity.of({ if (it == "User-Agent") chrome.userAgent else if (it == "sec-ch-ua") "a\nb" else null })!!.brands)
    }

    @Test fun `the first page writes it down and goes on, for the one address only`() {
        val page = StartPage("https://accounts.example.com/login")
        val path = page.url.removePrefix("http://${StartPage.GATE_HOST}")
        assertTrue(String(page.answer(HttpHead("GET", "/", listOf("User-Agent" to "Mozilla/5.0 other")))).startsWith("HTTP/1.1 404"))
        assertNull(page.identity(1))
        val answer = String(page.answer(HttpHead("GET", path, wanted.map { it.key.lowercase() to it.value!! })))
        assertTrue(answer, answer.startsWith("HTTP/1.1 302") && "Location: https://accounts.example.com/login\r\n" in answer && "Referrer-Policy: no-referrer" in answer)
        assertEquals(chrome, page.identity(1))
    }
}
