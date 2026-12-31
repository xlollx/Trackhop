package com.xlollx.songport.diy

import android.content.Context
import android.webkit.WebResourceRequest
import com.xlollx.songport.net.Connectivity
import com.xlollx.songport.ytmbridge.WebEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

/**
 * A recipe's calls on Android: a hidden page of the site itself, in the service's own profile ([DiyProfiles]), makes each with the
 * user's cookies ([WebEngine]). The headers a recipe names are read from what that page itself asks the site, as it loads; they stay in memory.
 * One call, one answer: no second try, no redirect followed, nothing said of the site.
 *
 * Nothing goes to an address at home ([DiyReach]): not a call, not the hidden page, not what that page asks. The browser looks a name up again when it connects, a
 * moment after this did; what it then meets has to prove with its certificate that it is that name, since only `https` is ever asked.
 */
class DiyTransport internal constructor(ctx: Context, private val reach: DiyReach, private val open: (WebEngine.Config) -> Browser) : RecipeTransport {
    constructor(ctx: Context) : this(ctx, DiyReach(), { c -> Engine(WebEngine(c)) })

    /** What this needs of [WebEngine]: the tests put their own. */
    internal interface Browser {
        val landed: String?
        fun open(ctx: Context): Boolean
        fun once(ctx: Context, call: RecipeCall, headers: Map<String, String>): WebEngine.Once
        fun reset()
    }

    private class Engine(private val e: WebEngine) : Browser {
        override val landed get() = e.landed
        override fun open(ctx: Context) = e.open(ctx)
        override fun once(ctx: Context, call: RecipeCall, headers: Map<String, String>) =
            e.fetchOnce(ctx, call.hosts, call.method, call.url, headers, call.body, call.contentType, call.cookies, call.maxBytes, call.timeoutMs)
        override fun reset() = e.reset()
    }


    private val app = ctx.applicationContext
    val profiles = DiyProfiles(app)

    /** A hidden page and the headers seen in it, by host. */
    private inner class Page(service: String, val start: String, val desktop: Boolean, val hosts: Set<String>) {
        val place = profiles.of(service)
        val headers = ConcurrentHashMap<String, String>()
        /** Asked for once and never seen: not waited for again by this page. */
        val absent: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val engine = open(WebEngine.Config(
            place.first, place.second, start, start, emptyList(), desktop = false, idleMs = 90_000, dress = { DiyBrowser.dress(it, desktop) }, quiet = true,
            watch = { r -> if (reach.allows(r.url.scheme, r.url.host)) { saw(r); DiyBrowser.site?.invoke(r) } else DiyReach.nothing() },
            // The page of another site is a sign-in, or no longer the user's service: the calls are not made from there.
            stay = { u -> val to = WebEngine.Scripts.hostOf(u); u.startsWith("https://") && (to in hosts || DiyGuide.ofSite(to, start)) && !reach.literal(to) },
        ))

        private fun saw(r: WebResourceRequest) {
            val host = r.url.host?.lowercase() ?: return
            if (r.url.scheme == "https") r.requestHeaders?.forEach { (n, v) -> if (v.isNotEmpty()) headers["$host ${n.lowercase()}"] = v }
        }

        /** As the page sent it to [host], else to another of the recipe's own hosts. */
        fun value(name: String, host: String, hosts: Set<String>): String? = headers["$host $name"] ?: hosts.firstNotNullOfOrNull { headers["$it $name"] }

        fun close() { headers.clear(); absent.clear(); engine.reset() }
    }

    private val pages = ConcurrentHashMap<String, Page>()

    private fun page(call: RecipeCall): Page = synchronized(pages) {
        pages[call.service]?.let { p -> if (p.start == call.start && p.desktop == call.desktop && p.hosts == call.hosts && p.place == profiles.of(call.service)) return p else p.close() }
        Page(call.service, call.start, call.desktop, call.hosts).also { pages[call.service] = it }
    }

    /** The hidden page goes: the next call opens another, with what the site has by then. */
    fun close(service: String) { pages.remove(service)?.close() }

    override fun signedIn(service: String): Boolean = profiles.signedIn(service)

    /** The user signed in on the site's page. */
    fun signed(service: String) { close(service); profiles.signed(service) }

    override suspend fun send(call: RecipeCall): RecipeAnswer = withContext(Dispatchers.IO) {
        if (!profiles.signedIn(call.service)) throw RecipeException(RecipeException.Kind.SIGN_IN, "no sign-in here")
        val host = WebEngine.Scripts.hostOf(call.url)
        if (host !in call.hosts || !call.url.startsWith("https://")) throw RecipeException(RecipeException.Kind.ADDRESS, "a call to a host that is not the recipe's")
        // At the last moment, and of the page the call is made from too.
        for (h in setOf(host, WebEngine.Scripts.hostOf(call.start))) if (!reach.allows("https", h)) throw RecipeException(RecipeException.Kind.ADDRESS, "a name that leads to a private or local address")
        profiles.seen(call.service, call.hosts)
        val p = page(call)
        val headers = if (call.headers.isEmpty()) emptyMap() else {
            if (!p.engine.open(app)) throw noConnection(started = false)
            live(p, call, host)
        }
        when (val a = p.engine.once(app, call, headers)) {
            is WebEngine.Once.Answer -> {
                if (a.url.isNotEmpty() && WebEngine.Scripts.hostOf(a.url) !in call.hosts) throw RecipeException(RecipeException.Kind.SIGN_IN, "sent to another site")
                // The next call starts from a fresh page: the one that was there may hold a sign-in that ran out.
                if (a.code == 401 || a.code == 403) close(call.service)
                RecipeAnswer(a.code, a.body, a.url.ifEmpty { call.url }, a.checks)
            }
            WebEngine.Once.Redirected -> throw RecipeException(RecipeException.Kind.SIGN_IN, "sent to another page")
            WebEngine.Once.TooLong -> throw RecipeException(RecipeException.Kind.TOO_LONG, "an answer of more than ${call.maxBytes / 1024} KB")
            WebEngine.Once.TimedOut -> throw SocketTimeoutException("timeout")
            is WebEngine.Once.Failed -> {
                val landed = p.engine.landed?.let(WebEngine.Scripts::hostOf)
                close(call.service)
                if (a.started && landed != null && landed !in call.hosts) throw RecipeException(RecipeException.Kind.SIGN_IN, "the site's page is another one now")
                throw noConnection(a.started)
            }
        }
    }

    /** What the site's page sends under the names the recipe has: waited for a little, since a page asks for its lists after it is there. */
    private suspend fun live(p: Page, call: RecipeCall, host: String): Map<String, String> {
        val until = System.currentTimeMillis() + HEADERS_MS
        fun missing() = call.headers.filter { it !in p.absent && p.value(it, host, call.hosts) == null }
        while (missing().isNotEmpty() && System.currentTimeMillis() < until) delay(150)
        p.absent += missing()
        return call.headers.mapNotNull { n -> p.value(n, host, call.hosts)?.let { n to it } }.toMap()
    }

    /** The phone is offline as far as it knows, or the page did not even load: the engine waits. Else the call itself is what does not work. */
    private fun noConnection(started: Boolean): Exception =
        if (started && !Connectivity.isOffline) RecipeException(RecipeException.Kind.REFUSED, "the browser could not make the call") else ConnectException("Failed to connect")

    override fun move(from: String, to: String) { close(from); close(to); profiles.move(from, to) }

    /** The guide teaches [service] again: with its sign-in, which stays the service's whatever comes of it. */
    fun lend(service: String) { close(DiyServices.TRIAL); profiles.lend(service, DiyServices.TRIAL) }

    override fun forget(service: String) { close(service); profiles.forget(service) }

    private companion object { const val HEADERS_MS = 12_000L }
}
