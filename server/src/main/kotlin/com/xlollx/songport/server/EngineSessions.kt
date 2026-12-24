package com.xlollx.songport.server

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import com.xlollx.songport.ytmbridge.WebHost
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What the web connectors do with the hidden browser ([BrowserEngine]), as the app does with its
 * WebView: the sign-in on the service's page (Desktop: a window), the session renewed by opening the
 * site without a window, and Spotify's token handed out by its own web player. Cookies end up where
 * the pasted ones always have (tokens.json, readable by its owner only), through the connector's
 * own [CookieConnector.connect], which checks them first.
 */
internal object EngineSessions {
    /** A sign-in in progress or just ended, for the connector's page. */
    class SignIn(val running: Boolean, val ok: Boolean = false, val message: String? = null)

    private val signIns = ConcurrentHashMap<String, SignIn>()
    private fun key(env: Env, id: String) = "${env.dataDir.absolutePath}:$id"

    fun signIn(env: Env, id: String): SignIn? = signIns[key(env, id)]

    /** The ended sign-in's outcome, said once. */
    fun takeEnded(env: Env, id: String): SignIn? = signIns[key(env, id)]?.takeIf { !it.running }?.also { signIns.remove(key(env, id)) }

    /** [p]'s site has a sign-in in the browser here. */
    fun offersSignIn(p: CookieConnector): Boolean = BrowserEngine.canSignIn && WebSites.of(p.serviceId) != null

    /**
     * Opens the browser's window on [p]'s sign-in page and, once signed in, connects [p] with the
     * browser's cookies and user agent. In the background: false when one is already running.
     */
    fun startSignIn(env: Env, p: CookieConnector): Boolean {
        val site = WebSites.of(p.serviceId) ?: return false
        val k = key(env, p.id)
        var started = false
        signIns.compute(k) { _, old -> if (old?.running == true) old else SignIn(true).also { started = true } }
        if (!started) return false
        Thread({
            val outcome = runCatching {
                val (cookies, ua) = signInWindow(BrowserEngine.profileDir(env.dataDir, p.id), site)
                runBlocking { p.connect(env, cookies, ua) }
            }
            outcome.exceptionOrNull()?.let { env.log("browser", "${p.id}: sign-in in the browser: ${it.message}") }
                ?: env.log("auth", "${p.id} connected (browser sign-in)")
            signIns[k] = SignIn(false, outcome.isSuccess, outcome.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: "Connected.")
        }, "browser-sign-in").apply { isDaemon = true }.start()
        return true
    }

    /**
     * The window on [site]'s sign-in page until the session cookie is there and the site's own page
     * is reached (or a few seconds pass); the cookies as a header, and the browser's user agent.
     * Only the browser is asked (its cookie store and its tabs): the page itself is never touched.
     */
    fun signInWindow(profile: File, site: WebSite, timeoutMs: Long = 10 * 60_000): Pair<String, String> = synchronized(BrowserEngine.lockFor(profile)) {
        BrowserEngine.open(profile, headless = false, startUrl = site.loginUrl).use { b ->
            val ua = b.userAgent()
            val deadline = System.currentTimeMillis() + timeoutMs
            var seenAt = 0L
            while (System.currentTimeMillis() < deadline) {
                if (!b.alive) throw ProviderException("The browser window was closed before the sign-in to ${site.name} ended.")
                val cookies = runCatching { b.cookies() }.getOrNull()
                if (cookies != null && site.signedIn(cookies)) {
                    if (seenAt == 0L) seenAt = System.currentTimeMillis()
                    val home = runCatching { b.pageUrls() }.getOrDefault(emptyList()).any { it.startsWith(site.homeUrl) }
                    if (home || System.currentTimeMillis() - seenAt > 8_000) {
                        val header = WebCookieJar.header(b.cookies(), site.domains) ?: throw ProviderException("${site.name}: the browser holds no cookies of the site.")
                        return header to ua
                    }
                }
                Thread.sleep(1_000)
            }
            throw ProviderException("The sign-in to ${site.name} was not finished within ${timeoutMs / 60_000} minutes.")
        }
    }

    /**
     * Opens [site]'s page without a window on connector [id]'s profile (seeded with [stored] when the
     * profile has no session: a browser next to Docker), lets [watch] read the network until it says
     * done or [timeoutMs] passes, and gives back the browser's cookies of the site afterwards.
     */
    fun <T> visit(
        dataDir: File, id: String, site: WebSite, stored: String?, userAgent: String?, url: String = site.homeUrl, timeoutMs: Long = 40_000,
        watch: (BrowserSession, String, Cdp.Event) -> T?,
    ): Pair<T?, String?> {
        val profile = BrowserEngine.profileDir(dataDir, id)
        return synchronized(BrowserEngine.lockFor(profile)) {
            BrowserEngine.open(profile, headless = true).use { b ->
                if (stored != null && !site.signedIn(b.cookies())) b.setCookies(WebCookieJar.seed(stored, site))
                // The user agent the session was made with, when it is Chromium's; else the browser's own.
                val session = b.newPage(userAgent?.takeIf { "Chrome/" in it }?.replace("HeadlessChrome", "Chrome") ?: b.userAgent())
                b.navigate(session, url)
                val deadline = System.currentTimeMillis() + timeoutMs
                var result: T? = null
                while (result == null && System.currentTimeMillis() < deadline) {
                    val e = b.cdp.events.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    if (e.method == Cdp.GONE) break
                    if (e.session == session) result = watch(b, session, e)
                }
                result to runCatching { WebCookieJar.header(b.cookies(), site.domains) }.getOrNull()
            }
        }
    }

    /**
     * The session renewed by opening the site without a window, as a browser left open would: the
     * fresh cookies, or null when there is no browser, or the site no longer knows the session.
     */
    fun renewCookies(dataDir: File, id: String, site: WebSite, stored: String?, userAgent: String?): String? {
        if (!BrowserEngine.available) return null
        val (_, cookies) = runCatching {
            visit<Boolean>(dataDir, id, site, stored, userAgent, timeoutMs = 20_000) { _, _, e -> if (e.method == "Page.loadEventFired") true else null }
        }.getOrElse { Log.add("browser", "$id: no renewal (${it.message})"); return null }
        return cookies?.takeIf { WebHost.cookieValue(it, site.signedInCookie) != null }
    }
}

/**
 * Spotify's token, as the app's hidden WebView gets it: the real web player runs in the browser with
 * the session's cookies, and its own requests are read on the way (the access token it asks for at
 * start-up, the bearer and client token its API calls carry). Nothing here asks Spotify for a token
 * itself: the player does, with the parameters its own JavaScript computes.
 */
internal object SpotifyPlayerToken {
    class Token(val value: String, val expiresAt: Long)

    /** What the player's requests showed. */
    class Seen {
        var token: Token? = null
        var anonymous = false
        var clientToken: String? = null
        var appVersion: String? = null
        /** The token requests whose answers are waited for. */
        val tokenRequests = HashSet<String>()
    }

    private val TOKEN_URL = Regex("""^https://open\.spotify\.com/(?:api/token|get_access_token)(?:[?#]|$)""")
    private val API_HOSTS = listOf("api-partner.spotify.com", "spclient.wg.spotify.com", "api.spotify.com")

    fun isTokenRequest(url: String): Boolean = TOKEN_URL.containsMatchIn(url)

    /** One request of the player: the bearer and client token of its API calls; a token request is noted. */
    fun request(requestId: String, url: String, headers: JsonObject, seen: Seen, now: Long = System.currentTimeMillis()) {
        if (isTokenRequest(url)) { seen.tokenRequests += requestId; return }
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return
        if (host !in API_HOSTS && !host.endsWith(".spclient.spotify.com")) return
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.let { (it as? JsonPrimitive)?.content }
        header("client-token")?.takeIf { it.isNotBlank() }?.let { seen.clientToken = it }
        header("spotify-app-version")?.takeIf { it.isNotBlank() }?.let { seen.appVersion = it }
        val bearer = header("authorization")?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        // A bearer seen on a call: its end is not said, so it is kept for half its usual hour.
        if (!bearer.isNullOrEmpty() && seen.token == null) seen.token = Token(bearer, now + 30 * 60_000)
    }

    /** The answer to the player's token request: its token and end, or a signed-out visitor. */
    fun tokenAnswer(body: String, seen: Seen, now: Long = System.currentTimeMillis()) {
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return
        if ((o["isAnonymous"] as? JsonPrimitive)?.booleanOrNull == true) { seen.anonymous = true; return }
        val value = o.text("accessToken")?.takeIf { it.isNotBlank() } ?: return
        val exp = (o["accessTokenExpirationTimestampMs"] as? JsonPrimitive)?.longOrNull ?: (now + 50 * 60_000)
        seen.token = Token(value, exp)
    }

    /**
     * The player's requests, as the browser reports them ([Cdp.Event]s of its tab): the [Seen] once a
     * token or a signed-out answer is there, null to keep watching.
     */
    fun watch(b: BrowserSession, session: String, e: Cdp.Event, seen: Seen): Seen? {
        when (e.method) {
            "Network.requestWillBeSent" -> {
                val req = e.params.obj("request") ?: return null
                request(e.params.text("requestId").orEmpty(), req.text("url").orEmpty(), req.obj("headers") ?: Cdp.EMPTY, seen)
            }
            "Network.loadingFinished" -> {
                val id = e.params.text("requestId") ?: return null
                if (id in seen.tokenRequests) b.responseBody(session, id)?.let { tokenAnswer(it, seen) }
            }
        }
        return seen.takeIf { it.token != null || it.anonymous }
    }

    /** The token from the player run on connector [id]'s profile with [cookies]; null when the engine is not there. */
    fun capture(dataDir: File, id: String, cookies: String, userAgent: String?): Seen? {
        if (!BrowserEngine.available) return null
        val seen = Seen()
        runCatching {
            EngineSessions.visit(dataDir, id, WebSites.SPOTIFY, cookies, userAgent) { b, s, e -> watch(b, s, e, seen) }
        }.onFailure { Log.add("browser", "spotify: the hidden player did not run (${it.message})") }
        return seen
    }
}
