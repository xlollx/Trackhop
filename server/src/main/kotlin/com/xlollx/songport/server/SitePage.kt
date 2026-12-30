package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.diy.RecipeAnswer
import com.xlollx.songport.diy.RecipeCall
import com.xlollx.songport.diy.RecipeException
import com.xlollx.songport.diy.RecipeTransport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.PluginNet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A do-it-yourself service's site ([com.xlollx.songport.diy]), open out of sight in the profile its user
 * signed in with. A recipe's calls are made from that page, with its cookies and with the headers the
 * site's own script last sent to the same host: read as they pass, kept in memory only, never said.
 */
internal class SitePage(place: BrowserPlace, profile: String, signedIn: BrowserIdentity?, private val address: String, private val who: (BrowserIdentity) -> Unit) : HeldPage(place, profile, signedIn) {
    /** Host, then a header's name in small letters: its value. */
    private val sent = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    /** The hosts of requests whose address came before their headers; the headers of those that came first. */
    private val hosts = object : LinkedHashMap<String, String>() { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 500 }
    private val early = object : LinkedHashMap<String, Map<String, String>>() { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, String>>) = size > 100 }
    /** How the network answered the address a call waits for; of the others nothing is kept. */
    private class Heard(val from: String?, val checks: Boolean)
    @Volatile private var awaited: String? = null
    @Volatile private var heard: Heard? = null
    private val loaded = CountDownLatch(1)
    private val ready = CountDownLatch(1)
    /** The site's own page came from an address of the internet: then so must everything else (a proxy of the computer's hides them all). */
    @Volatile private var public = false
    @Volatile private var failed: String? = null
    @Volatile private var calling = false

    fun start() = apply { run("browser-site") }

    override val idle: Boolean get() = !calling
    override fun prepare(b: BrowserSession, page: String, identity: BrowserIdentity?) { identity?.let(who); b.watchNetwork(page) }
    override fun visit(b: BrowserSession, page: String) {
        failed = b.cdp.call("Page.navigate", jsonOf("url" to address), page, timeoutMs = 60_000).text("errorText")
        ready.countDown()
    }
    override fun gone(e: Exception?) { ready.countDown(); loaded.countDown() }

    override fun event(b: BrowserSession, page: String, e: Cdp.Event) {
        val id = e.params.text("requestId")
        when (e.method) {
            "Page.loadEventFired" -> loaded.countDown()
            "Network.requestWillBeSent" -> {
                val request = e.params.obj("request") ?: return
                val host = runCatching { URI(request.text("url").orEmpty()).host }.getOrNull()?.lowercase() ?: return
                note(host, EngineSessions.headers(request))
                if (id != null) { hosts[id] = host; early.remove(id)?.let { note(host, it) } }
            }
            "Network.requestWillBeSentExtraInfo" -> if (id != null) hosts[id]?.let { note(it, EngineSessions.headers(e.params)) } ?: run { early[id] = EngineSessions.headers(e.params) }
            "Network.responseReceived" -> {
                val r = e.params.obj("response") ?: return
                val from = r.text("remoteIPAddress")
                if (e.params.text("type") == "Document" && r.text("url")?.substringBefore('#') == address.substringBefore('#')) public = isPublic(from)
                if (r.text("url") == awaited) heard = Heard(from, EngineSessions.headers(r).any { (n, v) -> n.equals("cf-mitigated", ignoreCase = true) && v.equals("challenge", ignoreCase = true) })
            }
        }
    }
    private fun isPublic(address: String?): Boolean = address != null && runCatching { PluginNet.isPublicAddress(InetAddress.getByName(address.trim('[', ']'))) }.getOrDefault(false)

    private fun note(host: String, headers: Map<String, String>) {
        // As much as a site needs: its page decides how many it asks, not how much is kept here.
        val kept = sent[host] ?: if (sent.size < MAX_HOSTS) sent.getOrPut(host) { ConcurrentHashMap() } else return
        for ((n, v) in headers) if (!n.startsWith(":") && v.length <= 8 * 1024 && (kept.size < MAX_HEADERS || kept.containsKey(n.lowercase()))) kept[n.lowercase()] = v
    }

    /** One call, from the page; [RecipeException] or an [IOException] with nothing of the site in its words. */
    fun send(call: RecipeCall): RecipeAnswer {
        calling = true
        try {
            val until = System.currentTimeMillis() + call.timeoutMs
            fun left() = (until - System.currentTimeMillis()).coerceAtLeast(1)
            if (!ready.await(left(), TimeUnit.MILLISECONDS)) throw IOException("the site's page did not open in time")
            if (!open || failed != null) throw IOException("the site's page did not open")
            val host = URI(call.url).host!!.lowercase()
            val wanted = call.headers.map { it.lowercase() }.filter { it !in THE_BROWSERS }
            while (wanted.any { sent[host]?.get(it) == null }) {
                if (System.currentTimeMillis() < until && open) { Thread.sleep(100); continue }
                if (loaded.count > 0) throw IOException("the site's page did not load")
                throw RecipeException(RecipeException.Kind.SIGN_IN, "the site's page did not send its sign-in header")
            }
            heard = null; awaited = call.url
            val r = ask(call, wanted.associateWith { sent[host]!!.getValue(it) }, left())
            val how = until(1_000) { heard }
            // The name was looked up before the call ([BrowserRecipeTransport]); if the browser was led elsewhere, what it got is not read.
            if (!place.shown && public && how?.from != null && !isPublic(how.from)) throw RecipeException(RecipeException.Kind.ADDRESS, "an address that is not on the internet")
            if (r.flag("long") == true) throw RecipeException(RecipeException.Kind.TOO_LONG, "an answer of more than ${call.maxBytes / 1024} KB")
            val code = (r["code"] as? JsonPrimitive)?.intOrNull ?: throw IOException("no answer")
            return RecipeAnswer(code, (r["text"] as? JsonPrimitive)?.content.orEmpty(), call.url, checks = how?.checks == true)
        } finally { calling = false; awaited = null; usedAt = System.currentTimeMillis() }
    }

    private fun <T> until(ms: Long, look: () -> T?): T? {
        val end = System.currentTimeMillis() + ms
        while (true) { look()?.let { return it }; if (System.currentTimeMillis() > end) return null; Thread.sleep(20) }
    }

    /**
     * In a world of its own beside the page's: the site's script does not see the call, and what it may have
     * put in the place of the browser's own functions is not used. Nothing of the answer runs.
     */
    private fun ask(call: RecipeCall, headers: Map<String, String>, timeoutMs: Long): JsonObject {
        val b = browser ?: throw IOException("the site's page is closed")
        val page = tab ?: throw IOException("the site's page is closed")
        val frame = b.cdp.call("Page.getFrameTree", session = page).obj("frameTree")?.obj("frame")?.text("id") ?: throw IOException("the site's page is closed")
        val world = b.cdp.call("Page.createIsolatedWorld", jsonOf("frameId" to frame, "worldName" to "trackhop"), page)["executionContextId"]
        val how = jsonOf(
            "method" to call.method, "headers" to JsonObject((headers + listOfNotNull(call.contentType?.takeIf { call.body != null }?.let { "content-type" to it })).mapValues { JsonPrimitive(it.value) }),
            "body" to call.body, "credentials" to if (call.cookies) "include" else "omit", "redirect" to "manual", "cache" to "no-store",
        )
        val r = b.cdp.call("Runtime.evaluate", jsonOf("expression" to "($FETCH)(${JsonPrimitive(call.url)}, $how, ${call.maxBytes}, $timeoutMs)", "contextId" to world, "awaitPromise" to true, "returnByValue" to true), page, timeoutMs = timeoutMs + 5_000)
        return r.obj("result")?.obj("value") ?: throw IOException("no answer")
    }

    companion object {
        private const val MAX_HOSTS = 60
        private const val MAX_HEADERS = 80
        /** What the browser writes itself, and lets no page write. */
        private val THE_BROWSERS = setOf("cookie", "host", "origin", "referer", "user-agent", "content-length", "connection", "accept-encoding", "content-type")

        private val FETCH = """
            async (url, how, max, ms) => {
              const stop = new AbortController(), late = setTimeout(() => stop.abort(), ms);
              try {
                const r = await fetch(url, Object.assign(how, {signal: stop.signal}));
                if (r.type === 'opaqueredirect') return {code: 302, text: ''};
                const from = r.body ? r.body.getReader() : null, parts = [];
                let size = 0;
                while (from) {
                  const {done, value} = await from.read();
                  if (done) break;
                  size += value.length;
                  if (size > max) { stop.abort(); return {long: true}; }
                  parts.push(value);
                }
                const all = new Uint8Array(size); let at = 0;
                for (const p of parts) { all.set(p, at); at += p.length; }
                return {code: r.status, text: new TextDecoder().decode(all)};
              } catch (e) { return {}; } finally { clearTimeout(late); }
            }""".trimIndent()

        /** The open page of each profile. */
        private val pages = ConcurrentHashMap<String, SitePage>()
        fun at(profile: String, make: () -> SitePage): SitePage = synchronized(pages) { pages[profile]?.takeIf { !it.ended && it.problem == null } ?: make().also { pages[profile] = it; it.start() } }
        fun close(profile: String) { pages.remove(profile)?.close() }
    }
}

/**
 * The calls of the do-it-yourself services, whose user signed in in the browser here ([SitePage]). There is no
 * other way: no browser, no call. In the vault there is only which
 * profile it is and the site's first page: the sign-in itself never leaves the browser.
 */
internal class BrowserRecipeTransport(private val env: Env) : RecipeTransport {
    private fun kept(service: String): Tokens? = env.tokens.get(service)?.takeIf { it.extra[PROFILE] != null }

    override fun signedIn(service: String): Boolean = kept(service) != null && BrowserEngine.on(env)

    override suspend fun send(call: RecipeCall): RecipeAnswer {
        val t = kept(call.service) ?: throw RecipeException(RecipeException.Kind.SIGN_IN, "no sign-in here")
        val host = runCatching { URI(call.url).takeIf { it.scheme == "https" || TESTS.contains(it.host) }?.host?.lowercase() }.getOrNull()
        if (host == null || host !in call.hosts) throw RecipeException(RecipeException.Kind.ADDRESS, "a call to a host that is not the recipe's")
        if (!BrowserEngine.on(env)) throw RecipeException(RecipeException.Kind.SIGN_IN, "no browser here")
        val place = BrowserEngine.place!!
        // In the container the gate looks at every connection; on the user's own computer the browser goes by itself.
        if (!place.shown && host !in TESTS && withContext(Dispatchers.IO) { leadsHome(host) }) throw RecipeException(RecipeException.Kind.ADDRESS, "an address that is not on the internet")
        val profile = profileOf(env, t) ?: throw RecipeException(RecipeException.Kind.SIGN_IN, "no sign-in here")
        return withContext(Dispatchers.IO) {
            // One at a time in a page, and the engine asks them one at a time.
            synchronized(TURNS.getOrPut(profile) { Any() }) {
                try {
                    val page = SitePage.at(profile) { SitePage(place, profile, BrowserIdentity.from(t.extra), t.extra.getValue(START)) { who -> env.tokens.get(call.service)?.let { now -> env.tokens.set(call.service, BrowserIdentity.into(now, who)) } } }
                    page.send(call).also { page.problem?.let { p -> throw p } }
                } catch (e: BrowserException) { throw IOException("the browser did not open") }
            }
        }
    }

    override fun move(from: String, to: String) {
        val t = kept(from) ?: return
        kept(to)?.takeIf { it.extra[PROFILE] != t.extra[PROFILE] }?.let { profileOf(env, it) }?.let { drop(it) }
        env.tokens.set(to, t)
        env.tokens.clear(from)
    }

    override fun forget(service: String) {
        val t = kept(service)
        env.tokens.clear(service)
        t?.let { profileOf(env, it) }?.let { drop(it) }
    }

    private fun drop(profile: String) { SitePage.close(profile); BrowserEngine.forgetProfile(profile, "custom") }

    companion object {
        private const val PROFILE = "siteProfile"
        private const val START = "siteStart"
        private val TURNS = ConcurrentHashMap<String, Any>()
        /** Made-up sites without https, served on this computer. */
        internal val TESTS = HashSet<String>()

        /** The name of a profile of its own for each guide: a service taught again keeps the old one until the new one is good. */
        fun newProfile(): String = java.math.BigInteger(96, java.security.SecureRandom()).toString(16).padStart(24, '0')

        fun nameOf(t: Tokens): String? = t.extra[PROFILE]?.takeIf { NAME.matches(it) }
        /** The same sign-in, whose hidden page opens at [start] from now on: where the site asks for the user's playlists by itself. */
        fun at(t: Tokens, start: String): Tokens = t.copy(extra = t.extra + (START to start))
        /**
         * The browser's profile behind the name in the vault, always one of [env]'s own person: the browser
         * container is the same for everybody on a server, and a vault can come from a file made by hand.
         */
        fun profileOf(env: Env, t: Tokens): String? = t.extra[PROFILE]?.takeIf { NAME.matches(it) }?.let { profile(env, it) }
        fun profile(env: Env, name: String): String = BrowserEngine.profile(env.dataDir, "custom:$name")
        private val NAME = Regex("[0-9a-f]{24}")

        /** A name or a number of this computer or of the home; false when only the browser can tell (a proxy, a name nobody here knows). */
        private fun leadsHome(host: String): Boolean {
            val all = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return false
            return all.any { !PluginNet.isPublicAddress(it) || it is Inet6Address && neighbour(it) }
        }
        /** With IPv6 a device of the home has an address like the internet's: one that begins as this computer's own. */
        private fun neighbour(a: Inet6Address): Boolean = runCatching {
            java.net.NetworkInterface.networkInterfaces().flatMap { it.inetAddresses() }.anyMatch { it is Inet6Address && !it.isLinkLocalAddress && !it.isLoopbackAddress && it.address.take(8) == a.address.take(8) }
        }.getOrDefault(false)

        /** What the vault holds of a sign-in made in the profile [name] at [start], by the browser that said [who]. */
        fun tokens(name: String, start: String, who: BrowserIdentity): Tokens = Tokens(accessToken = "", extra = who.extra() + mapOf(PROFILE to name, START to start, EngineSessions.BROWSER to "1"))
    }
}
