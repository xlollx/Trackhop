package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What the web connectors do with the browser ([BrowserEngine]), as the app does with its WebView.
 *
 * The sign-in: an ordinary window on the service's own page, with nothing attached to it; when the user
 * says so, or closes it, the window is closed and only then its profile is read, without a connection.
 * What is found goes through the connector's own [CookieConnector.connect], which checks it first, and
 * is kept where pasted sessions always were (tokens.json, readable by its owner only), beside who that
 * browser said it is ([BrowserIdentity]).
 */
internal object EngineSessions {
    enum class Step { OPENING, OPEN, CHECKING, DONE, FAILED }

    /** One sign-in, from the button to its outcome. */
    class SignIn(val site: WebSite) {
        /** Known only to the page that shows the window now. */
        @Volatile private var ticket: String? = null
        /** One page waits for the next picture at a time. */
        val watching = java.util.concurrent.Semaphore(1)
        @Volatile var step = Step.OPENING
        @Volatile var message: String? = null
        @Volatile internal var window: PlainWindow? = null
        /** The user said "I have signed in" (true) or "Close" (false). */
        @Volatile internal var said: Boolean? = null
        /** The last time the page showing the window was there, and the last time the user did something. */
        @Volatile var seenAt = System.currentTimeMillis()
        @Volatile var usedAt = System.currentTimeMillis()
        val running: Boolean get() = step != Step.DONE && step != Step.FAILED
        val display: Rfb? get() = window?.display

        /** The window is the caller's page's from now on: a new ticket, and the page that had it before is told so. */
        fun claim(): String = java.math.BigInteger(200, java.security.SecureRandom()).toString(36).padStart(39, '0').also { ticket = it }
        fun has(given: String?): Boolean { val t = ticket; return t != null && given != null && MessageDigest.isEqual(t.toByteArray(), given.toByteArray()) }
        fun finish(signedIn: Boolean) { said = signedIn }
    }

    private val signIns = ConcurrentHashMap<String, SignIn>()
    private fun key(env: Env, id: String) = "${env.dataDir.absolutePath}:$id"

    fun signIn(env: Env, id: String): SignIn? = signIns[key(env, id)]

    /** The ended sign-in's outcome, said once. */
    fun takeEnded(env: Env, id: String): SignIn? = signIns[key(env, id)]?.takeIf { !it.running }?.also { signIns.remove(key(env, id), it) }

    /** [p] can be signed in to in the browser here, by this person. */
    fun offersSignIn(env: Env, p: CookieConnector): Boolean = BrowserEngine.on(env) && WebSites.of(p.serviceId) != null && !AmazonNotice.asks(env, p) && !PhoneNotice.asks(env, p)

    /** How long a shown window waits for a user who does nothing, or whose page is gone; and the longest a sign-in may take. */
    internal var idleMs = 5 * 60_000L
    internal var goneMs = 60_000L
    internal var longestMs = 30 * 60_000L

    /** Opens the window of [p]'s sign-in, in the background; the one already open when there is one. */
    fun start(env: Env, p: CookieConnector, start: WindowStart, page: WebSite? = null): SignIn? {
        val site = page ?: WebSites.of(p.serviceId) ?: return null
        val place = BrowserEngine.place ?: return null
        return begin(env, p.id, site, { e -> if (e is BrowserException) env.text(if (!p.pastes && e.text in PASTE_INSTEAD) "browser_error_only" else e.text, site.name) else if (e is ProviderException) e.message.orEmpty() else env.text(if (p.pastes) "browser_error_start" else "browser_error_only", site.name) }) { run(env, p, place, it, start) }
    }

    /** One sign-in of connector [id] at a time, in the background; [said]: the sentence for what went wrong. */
    internal fun begin(env: Env, id: String, site: WebSite, said: (Throwable) -> String, work: (SignIn) -> Unit): SignIn {
        var made: SignIn? = null
        val s = signIns.compute(key(env, id)) { _, old -> if (old?.running == true) old else SignIn(site).also { made = it } }!!
        if (made != null) Thread({
            val outcome = runCatching { work(s) }
            outcome.exceptionOrNull()?.let { env.log("browser", "$id: sign-in in the browser: ${plain(it)}") } ?: env.log("auth", "$id connected (signed in in the browser)")
            s.message = outcome.exceptionOrNull()?.let(said)
            s.step = if (outcome.isSuccess) Step.DONE else Step.FAILED
        }, "browser-sign-in").apply { isDaemon = true }.start()
        return s
    }

    /** These say to paste the session, which not every connector takes. */
    private val PASTE_INSTEAD = setOf("browser_error_start", "browser_error_not_signed_in")

    /** For the log: what happened, never an address or a cookie. */
    fun plain(e: Throwable): String = when (e) { is BrowserException, is ProviderException -> e.message.orEmpty(); else -> e.javaClass.simpleName }

    private fun run(env: Env, p: CookieConnector, place: BrowserPlace, s: SignIn, start: WindowStart) {
        val profile = BrowserEngine.profile(env.dataDir, p.id)
        val (found, identity) = locked(profile) {
            // As on Android: an account that is not signed in starts as a new visitor, or what an earlier try left would
            // open that account without asking.
            val fresh = !p.isConnected(env)
            if (place.phone && fresh) place.forget(profile)
            place.startPage(s.site.loginUrl).use { first ->
                val w = place.window(profile, start.copy(url = first.url, site = s.site))
                s.window = w
                s.step = Step.OPEN
                s.seenAt = System.currentTimeMillis(); s.usedAt = s.seenAt
                val opened = s.usedAt
                val before = if (place.phone) place.read(profile).use { b -> mark(s.site, b.cookies()) } else null
                val why = try { wait(w, s, place.shown, opened, before, fresh) } finally { s.step = Step.CHECKING; w.close() }
                if (why != null) throw BrowserException(why, "the window was closed: $why")
                // A window that left at once was never one: another copy of the browser on the same profile, or no screen.
                val identity = first.identity(500)?.copy(zone = start.timeZone, look = start.look()) ?: throw BrowserException("browser_error_start", "the window did not open")
                val found = read(place, profile, s.site) ?: visitFor(place, profile, s.site, identity) ?: throw BrowserException("browser_error_not_signed_in", "no signed-in session in the window's profile")
                // Where the site gets another face for Trackhop's own work than for the sign-in, the session's calls say that one.
                val working = if (!place.phone) null else place.startPage(null).use { page -> place.window(profile, BrowserIdentity.unseen(place, null, page.url, s.site)).use { page.identity(10_000) } }
                found to (working ?: identity)
            }
        }
        // The profile is free again: the connector's own check may need the browser (Spotify's token).
        runBlocking { p.connect(env, found, identity.copy(version = place.version())) }
        env.tokens.get(p.id)?.let { t -> env.tokens.set(p.id, t.copy(extra = t.extra + (BROWSER to "1"))) }
    }

    /** Until the window is closed by its user, or they say they are done; the sentence that says why it was closed otherwise. */
    private fun wait(w: PlainWindow, s: SignIn, shown: Boolean, opened: Long, before: String?, fresh: Boolean): String? {
        var since = 0L
        var looked = 0L
        while (true) {
            when (s.said) { true -> return null; false -> return "browser_error_closed"; null -> Unit }
            if (w.cancelled) return "browser_error_closed"
            // The app looks at the cookies, never at the page, and closes the window by itself. A moment later: the site is still writing them.
            if (w.open && signedIn(w, s.site, before)) { if (since == 0L) since = System.currentTimeMillis(); if (System.currentTimeMillis() - since > SETTLE_MS) return null } else since = 0
            if (!w.open) return if (w.cancelled) "browser_error_closed" else null
            val now = System.currentTimeMillis()
            if (now - opened > longestMs) return "browser_error_time"
            if (shown && (now - s.usedAt > idleMs || now - s.seenAt > goneMs)) return "browser_error_time"
            // A session in no cookie: what the page keeps, now and then. An account signed in already has one there from before.
            if (fresh && now - looked > LOOK_MS) { looked = now; if (keeps(w, s.site)) return null }
            Thread.sleep(200)
        }
    }

    /** Signed in in this window, by what the site's page keeps in its storage or by the addresses it called; read from the page as it is, never on its form. */
    private fun keeps(w: PlainWindow, site: WebSite): Boolean {
        if (site.storage == null && site.request == null) return false
        val at = w.address?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return false
        val home = java.net.URI(site.homeUrl)
        val form = java.net.URI(site.loginUrl).path
        if (at.host != home.host || form != home.path && at.path.orEmpty().startsWith(form.orEmpty())) return false
        fun read(expression: String) = w.ask(expression)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
        site.storage?.let { st ->
            val all = read("(function(){var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=String(localStorage.getItem(k))}return o})()") as? JsonObject
            if (all != null && st.read(all.mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }) != null) return true
        }
        val called = site.request ?: return false
        val urls = read("performance.getEntriesByType('resource').slice(-300).map(function(e){return e.name})") as? JsonArray ?: return false
        return urls.any { u -> called((u as? JsonPrimitive)?.contentOrNull.orEmpty(), emptyMap()) != null }
    }
    private const val LOOK_MS = 3_000L

    /** The cookies that say who is signed in to [site], as one text to compare; null when nobody is, or they cannot tell. */
    private fun mark(site: WebSite, all: List<BrowserCookie>): String? {
        val names = site.cookies?.signedIn.orEmpty()
        if (site.cookies != null && names.isEmpty()) return null
        val h = site.session(all) ?: return null
        return if (names.isEmpty()) h else names.joinToString("; ") { com.xlollx.songport.ytmbridge.WebHost.cookieValue(h, it).orEmpty() }
    }

    /** Signed in in this window: back on the site, with a session that was not there before it opened. */
    private fun signedIn(w: PlainWindow, site: WebSite, before: String?): Boolean {
        val host = w.address?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: return false
        val home = java.net.URI(site.homeUrl).host!!
        if (host != home && site.cookies?.domains?.any { WebCookieJar.under(host, it) } != true) return false
        return mark(site, w.cookies() ?: return false)?.let { it != before } == true
    }
    internal var SETTLE_MS = 1_500L

    /**
     * The session as the closed profile holds it: cookies, then what the page stored. Nobody is asked
     * anything. Done also for a site that has it in neither: a sign-in made of cookies that end with the
     * browser is still there afterwards only because of this ([BrowserSession.close]).
     */
    private fun read(place: BrowserPlace, profile: String, site: WebSite): String? =
        place.read(profile).use { b -> site.session(b.cookies()) ?: site.storage?.let { st -> st.read(b.localStorage(st.origin)) } }

    /** The session as the site's own page sends it: its home opened once in that profile, its requests watched. */
    private fun visitFor(place: BrowserPlace, profile: String, site: WebSite, who: BrowserIdentity): String? {
        val wanted = site.request ?: return null
        val requests = HashMap<String, String>()
        return watch(place, profile, who, site, null, 40_000) { _, e -> requestSession(e, requests, wanted) }.first
    }

    /** The address of a request comes in one event and all of its headers in another; either may be first. */
    private fun requestSession(e: Cdp.Event, urls: HashMap<String, String>, wanted: (String, Map<String, String>) -> String?): String? {
        val id = e.params.text("requestId") ?: return null
        return when (e.method) {
            "Network.requestWillBeSent" -> e.params.obj("request")?.let { r -> r.text("url")?.let { u -> urls[id] = u; wanted(u, headers(r)) } }
            "Network.requestWillBeSentExtraInfo" -> urls[id]?.let { u -> wanted(u, headers(e.params)) }
            else -> null
        }
    }

    internal fun headers(o: JsonObject): Map<String, String> = o.obj("headers").orEmpty().mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }

    /** Trackhop's own window on [url]: [on] reads its network until it has what it wants; who the browser says it is comes with it. */
    private fun <T> watch(
        place: BrowserPlace, profile: String, who: BrowserIdentity?, site: WebSite, prepare: ((BrowserSession) -> Unit)?, timeoutMs: Long, on: (BrowserSession, Cdp.Event) -> T?,
    ): Triple<T?, BrowserIdentity?, List<BrowserCookie>> = place.startPage(site.homeUrl).use { first ->
        place.driven(profile, BrowserIdentity.unseen(place, who, "about:blank", site)).use { b ->
            prepare?.invoke(b)
            val page = b.page()
            b.watchNetwork(page)
            b.navigate(page, first.url)
            val deadline = System.currentTimeMillis() + timeoutMs
            var got: T? = null
            while (got == null && System.currentTimeMillis() < deadline) {
                val e = b.cdp.events.poll(500, TimeUnit.MILLISECONDS) ?: continue
                if (e.method == Cdp.GONE) break
                if (e.session == page) got = on(b, e)
            }
            Triple(got, first.identity(1), runCatching { b.cookies() }.getOrDefault(emptyList()))
        }
    }

    /**
     * Whether a window may be opened for [id] without its user having asked for one: the account was signed
     * in in the browser, or the browser is a container somebody added for this. Never for a session pasted
     * on Desktop: no window opens by itself there.
     */
    fun maySeed(env: Env, id: String): Boolean = BrowserEngine.on(env) &&
        (BrowserEngine.place?.shown == true || env.tokens.get(id)?.extra?.get(BROWSER) != null || signIns[key(env, id)]?.step == Step.CHECKING)

    /**
     * Opens [site]'s page for connector [id] in a window of Trackhop's own, on the profile of its sign-in
     * (given the [stored] cookies when it has no session: a pasted one, a new container). [on] reads the
     * network until it is satisfied or [timeoutMs] passes. The browser's identity is brought up to date.
     */
    fun <T> visit(env: Env, id: String, site: WebSite, stored: String?, timeoutMs: Long = 40_000, on: (BrowserSession, String, Cdp.Event) -> T?): T? {
        val place = BrowserEngine.place ?: return null
        val profile = BrowserEngine.profile(env.dataDir, id)
        return locked(profile) {
            val (got, identity, _) = watch(place, profile, who(env, id), site, { seed(it, site, stored) }, timeoutMs) { b, e -> on(b, e.session!!, e) }
            remember(env, id, identity?.copy(version = place.version()))
            got
        }
    }

    private fun seed(b: BrowserSession, site: WebSite, stored: String?) {
        val c = site.cookies ?: return
        if (stored != null && site.session(b.cookies()) == null) b.setCookies(WebCookieJar.seed(stored, java.net.URI(site.homeUrl).host!!, c.domains.first()))
    }

    /** The site's cookies as the profile had them before its page was opened, and after. */
    class Reopened(val before: List<BrowserCookie>, val after: List<BrowserCookie>)

    /**
     * What a browser left open does by itself: the site's page opened for a while in an ordinary window
     * with nothing attached, on the profile of [id]'s sign-in, then closed; its cookies are read before and
     * after, with the profile closed and without a connection. Null when there is no browser for it.
     */
    fun reopen(env: Env, id: String, site: WebSite, stored: String?): Reopened? {
        if (!maySeed(env, id)) return null
        val place = BrowserEngine.place ?: return null
        val profile = BrowserEngine.profile(env.dataDir, id)
        val domains = site.cookies?.domains ?: return null
        fun of(all: List<BrowserCookie>) = all.filter { c -> domains.any { WebCookieJar.under(c.domain, it) } }.sortedWith(compareBy({ it.domain }, { it.path }, { it.name }))
        return runCatching {
            locked(profile) {
                val before = place.read(profile).use { seed(it, site, stored); of(it.cookies()) }
                place.startPage(site.homeUrl).use { first ->
                    place.window(profile, BrowserIdentity.unseen(place, who(env, id), first.url, site)).use { w ->
                        if (first.identity(20_000) != null) { val until = System.currentTimeMillis() + RENEW_MS; while (w.open && System.currentTimeMillis() < until) Thread.sleep(200) }
                    }
                    first.identity(1)?.let { remember(env, id, it.copy(version = place.version())) }
                }
                Reopened(before, place.read(profile).use { of(it.cookies()) })
            }
        }.getOrElse { Log.add("browser", "$id: no renewal (${plain(it)})"); null }
    }

    /** The session as the site's own page renewed it; null when there is no browser for it, or the site no longer knows it. */
    fun renewCookies(env: Env, id: String, site: WebSite, stored: String?): String? = reopen(env, id, site, stored)?.let { site.session(it.after) }

    /** How long the page stays open to renew its session. */
    internal var RENEW_MS = 12_000L

    /**
     * The browser was updated since [id]'s session wrote down who it is: asked again, with a window on an
     * empty page of ours. The service is not visited. At most once per version.
     */
    fun refreshIdentity(env: Env, id: String) {
        val t = env.tokens.get(id) ?: return
        if (t.extra[BROWSER] == null || !BrowserEngine.on(env)) return
        val place = BrowserEngine.place ?: return
        val version = place.version() ?: return
        if (t.extra[BrowserIdentity.VERSION] == version) return
        val profile = BrowserEngine.profile(env.dataDir, id)
        runCatching {
            locked(profile) {
                place.startPage(null).use { first ->
                    place.window(profile, BrowserIdentity.unseen(place, who(env, id), first.url, com.xlollx.songport.providers.Providers.byId(id)?.let { WebSites.of(it.serviceId) })).use { first.identity(20_000) }?.let { remember(env, id, it.copy(version = version)); env.log("browser", "$id: the browser was updated, its session's calls say so too") }
                }
            }
        }.onFailure { env.log("browser", "$id: the updated browser could not be asked who it is (${plain(it)})") }
    }

    private fun who(env: Env, id: String): BrowserIdentity? = BrowserIdentity.from(env.tokens.get(id)?.extra)

    private fun remember(env: Env, id: String, identity: BrowserIdentity?) {
        val t: Tokens = env.tokens.get(id) ?: return
        val now = BrowserIdentity.into(t, identity ?: return)
        if (now != t) env.tokens.set(id, now)
    }

    internal fun <T> locked(profile: String, work: () -> T): T {
        BrowserLocks.giveUp(profile)
        val lock = BrowserLocks.of(profile)
        if (!lock.tryLock(90, TimeUnit.SECONDS)) throw BrowserException("browser_error_busy", "the profile is in use")
        try { return work() } finally { lock.unlock() }
    }

    /** In Tokens.extra: this session was born in the browser here, so the browser may renew it. */
    const val BROWSER = "browserSignIn"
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

    /** The token from the player run on connector [id]'s profile with [cookies]; null when there is no browser for it. */
    fun capture(env: Env, id: String, cookies: String): Seen? {
        if (!EngineSessions.maySeed(env, id)) return null
        val seen = Seen()
        runCatching {
            EngineSessions.visit(env, id, WebSites.of(SpotifyWebServerProvider.SERVICE)!!, cookies) { b, s, e -> watch(b, s, e, seen) }
        }.onFailure { Log.add("browser", "$id: the player's page did not run (${EngineSessions.plain(it)})") }
        return seen
    }
}
