package com.xlollx.songport.ytmbridge

import okhttp3.Interceptor
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/**
 * A service that answers a signed-in call with a redirect to another site: nothing of the session goes there, client by
 * client. Between the service's own hosts a redirect goes on as before.
 */
class SessionRedirectsTest {
    companion object {
        init { BridgeMock.install() }
        private const val SECRET = "S3CRETs3cretS3CRETs3cretS3CRETs3cretS3CRETs3cret"
    }

    /** Another site, one that answers everything. */
    private val other = MockWebServer()
    private val there = Collections.synchronizedList(ArrayList<RecordedRequest>())

    @Before fun start() {
        BridgeMock.start()
        other.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { there += request; return MockResponse().setBody("{}") }
        }
        other.start()
        GaanaWebClient.gapMs = 0; GaanaWebClient.retryWaitMs = 1
        AudiomackWebClient.gapMs = 0; AudiomackWebClient.retryWaitMs = 1
        TunefindWebClient.gapMs = 0; DeezerWebClient.pauseMs = 0; DeezerWebClient.limitWaitMs = 1; DeezerWebClient.quotaWaitMs = 1; SoundCloudWebClient.pauseMs = 0
    }

    @After fun stop() { BridgeMock.fixed = { null }; BridgeMock.stop(); other.shutdown() }

    private val soon = (System.currentTimeMillis() + 86_400_000).toString()
    private val justNow = System.currentTimeMillis().toString()

    /** A signed-in session: every value that opens the account holds [SECRET]. */
    private open inner class Session(vararg kept: Pair<String, String>) : AmazonHost, SoundCloudHost, SpotifyWebClient.Host {
        private val values = java.util.concurrent.ConcurrentHashMap(kept.toMap())
        override fun cookies() = "arl=$SECRET; sp_dc=$SECRET; sid=$SECRET; oauth_token=$SECRET; datadome=$SECRET; media-user-token=$SECRET; at-main=Atza|$SECRET; session-id=$SECRET; otoken=$SECRET; osecret=$SECRET"
        override fun account(): String? = "someone"
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        override fun keep(vararg values: Pair<String, String?>) = values.forEach { (k, v) -> put(k, v) }
        override val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0.0.0"
        override val cacheScope = "redirects-" + System.nanoTime()
        override val turn = SessionTurn()
        override fun bearer() = SECRET
        override fun bearerRefused() {}
        override fun saveCookies(cookies: String) {}
        override fun openSite(old: String?) = SoundCloudRenewal.Page(null, null, "no page in a test")
        override fun liveCookies(url: String): String? = null
        override val pageOpen = false
        override fun forgetPlayer() {}
        override fun player(domain: String): AmazonPlayer = throw BridgeException("no player in a test")
        override fun skillPlayer(domain: String) = throw BridgeException("no player in a test")
        override fun gqlInPage(domain: String, body: String) = -1 to ""
    }

    private val youtube = object : YtmHost {
        override fun cookies() = "SAPISID=$SECRET; SID=$SECRET; __Secure-3PAPISID=$SECRET"
        override val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0.0.0"
        override val interceptor: Interceptor? get() = BridgeNet.interceptor
        override val web: YtmWebTransport? = null
        override val verification = object : YtmVerificationStore {
            override fun until() = 0L
            override fun seen() = 0L
            override fun level() = 0
            override fun html(): String? = null
            override fun save(until: Long, seen: Long, level: Int, html: String) {}
            override fun clear() {}
        }
        override val signInAgain = "sign in again"
        override val blockedHint: String? = null
    }

    /** One signed-in call of every client that carries a session. */
    private fun calls(): Map<String, () -> Any?> = mapOf(
        "Amazon Music, the player's page" to { AmazonClient.forgetConfig(); AmazonClient(Session("domain" to "music.amazon.it")).config() },
        "Amazon Music, the skill API" to {
            AmazonSkillClient(Session("domain" to "music.amazon.it", "skill_host" to "eu.web.skill.music.a2z.com", "skill_headers_at" to justNow,
                "skill_headers" to """{"x-amzn-csrf":"$SECRET","x-amzn-session-id":"$SECRET"}""")).call("showHome", emptyMap())
        },
        "Anghami" to { AnghamiWebClient(Session(AnghamiWebClient.SID to SECRET)).playlists() },
        "Apple Music" to { AppleWebClient(Session("devToken" to SECRET, "devTokenExp" to soon)).me(SECRET) },
        "Audiomack" to {
            AudiomackWebClient(Session(AudiomackWebClient.CONSUMER_KEY to "key", AudiomackWebClient.CONSUMER_SECRET to SECRET, AudiomackWebClient.CONSUMER_AT to justNow, AudiomackWebClient.SLUG to "someone")).playlists()
        },
        "Deezer" to { DeezerWebClient(Session()).user(refresh = true) },
        "Gaana" to { GaanaWebClient(Session(GaanaWebClient.TOKEN to SECRET)).playlists() },
        "LiveOne" to {
            LiveOneWebClient(Session("account" to "1", "refresh" to SECRET, "ws" to SECRET, "wsAt" to justNow, "playerVersion" to "8", "k" to "k", "oauthK" to "o", "keysAt" to justNow)).presets()
        },
        "LiveOne, the sign-in renewed" to {
            LiveOneWebClient(Session("account" to "1", "refresh" to SECRET, "playerVersion" to "8", "k" to "k", "oauthK" to "o", "keysAt" to justNow)).wsToken()
        },
        "Qobuz" to { QobuzWebClient(Session(QobuzWebClient.TOKEN to SECRET, QobuzWebClient.APP_ID to "1")).playlists() },
        "SoundCloud" to { SoundCloudWebClient(Session("oauthToken" to SECRET, "clientId" to "c".repeat(32))).me(refresh = true) },
        "Spotify, the player's page" to { SpotifyWebClient(Session()).page() },
        "Spotify, the account" to { SpotifyWebClient(Session()).profile() },
        "Tunefind" to { TunefindWebClient(Session()).probe() },
        "YouTube Music" to { YtmClient(youtube).playlists() },
    )

    private fun RecordedRequest.said() = "$requestLine\n" + headers.joinToString("\n") + "\n" + body.clone().readUtf8()
    private fun RecordedRequest.names(): String {
        val names = headers.filter { SECRET in it.second }.map { it.first }
        return (names + listOfNotNull("the address".takeIf { SECRET in requestLine }, "the body".takeIf { SECRET in body.clone().readUtf8() })).joinToString()
    }

    /** What reached the other site, by client, when every call is answered with [code] and [location]. */
    private fun leaks(code: Int, location: (RecordedRequest) -> String): Map<String, String> {
        val found = LinkedHashMap<String, String>()
        calls().forEach { (name, call) ->
            there.clear(); BridgeMock.all.clear()
            BridgeMock.fixed = { r -> MockResponse().setResponseCode(code).setHeader("Location", location(r)) }
            val end = runCatching { call() }.exceptionOrNull()
            // A GET is asked there too, without the session; a body is not sent on.
            if (code == 302) assertTrue("$name: the other site was not asked: $end", there.isNotEmpty())
            assertTrue("$name: its call carried no session, the test shows nothing", BridgeMock.all.any { SECRET in it.said() })
            there.filter { SECRET in it.said() }.map { it.names() }.distinct().takeIf { it.isNotEmpty() }?.let { found[name] = it.joinToString(" | ") }
        }
        return found
    }

    @Test fun nothingOfASessionGoesToAnotherSite() {
        assertEquals("", leaks(302) { other.url("/taken").toString() }.entries.joinToString("\n"))
    }

    @Test fun noBodyOfASessionGoesToAnotherSite() {
        assertEquals("", leaks(307) { other.url("/taken").toString() }.entries.joinToString("\n"))
    }

    @Test fun norWhatTheAddressCarried() {
        assertEquals("", leaks(302) { r -> other.url("/taken").newBuilder().query(r.requestUrl!!.query).build().toString() }.entries.joinToString("\n"))
    }

    /** What the second request carried when the first, of [call], is sent on to [to]. */
    private fun hop(to: String, call: () -> Any?): RecordedRequest {
        BridgeMock.all.clear()
        BridgeMock.fixed = { if (BridgeMock.all.size == 1) MockResponse().setResponseCode(302).setHeader("Location", to) else MockResponse().setBody("{}") }
        runCatching { call() }
        assertEquals(java.net.URI(to).host, BridgeMock.all[1].getHeader(BridgeMock.ORIGINAL_HOST))
        return BridgeMock.all[1]
    }

    @Test fun aServicesOwnHostsKeepTheSession() {
        val spotify = { SpotifyWebClient(Session()).page() }
        assertTrue(SECRET in hop("https://open.spotify.com/intl-it/", spotify).getHeader("Cookie")!!)
        assertTrue(SECRET in hop("https://www.spotify.com/", spotify).getHeader("Cookie")!!)
        // The player's site of another country, and no domain that only looks like one.
        val amazon = { AmazonClient.forgetConfig(); AmazonClient(Session("domain" to "music.amazon.it")).config() }
        assertTrue(SECRET in hop("https://music.amazon.com/", amazon).getHeader("Cookie")!!)
        assertEquals(null, hop("https://music.amazon.tk/", amazon).getHeader("Cookie"))
    }

    @Test fun norAnUnencryptedAddressNorTheWayBack() {
        val spotify = { SpotifyWebClient(Session()).page() }
        assertEquals(null, hop("http://open.spotify.com/", spotify).getHeader("Cookie"))
        BridgeMock.all.clear()
        BridgeMock.fixed = {
            when (BridgeMock.all.size) {
                1 -> MockResponse().setResponseCode(302).setHeader("Location", "https://elsewhere.example/")
                2 -> MockResponse().setResponseCode(302).setHeader("Location", "https://open.spotify.com/")
                else -> MockResponse().setBody("{}")
            }
        }
        spotify()
        assertEquals(3, BridgeMock.all.size)
        assertEquals(null, BridgeMock.all[2].getHeader("Cookie"))
        assertTrue(BridgeMock.all[2].getHeader("User-Agent")!!.startsWith("Mozilla/"))
    }

    @Test fun aRedirectWithoutEndIsAnError() {
        BridgeMock.fixed = { MockResponse().setResponseCode(302).setHeader("Location", "https://open.spotify.com/") }
        val e = runCatching { SpotifyWebClient(Session()).page() }.exceptionOrNull()
        assertTrue("$e", generateSequence(e) { it.cause }.any { "Too many redirects" in it.message.orEmpty() })
        assertEquals(21, BridgeMock.all.size)
    }
}
