package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.diy.Captured
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.RecipeLimits
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * What the site's page asks and gets while its user goes through the guide of the do-it-yourself connector,
 * one [Captured] for each call, in the order they left. In memory only, given on as soon as it is whole;
 * header names and never their values. Only what pages of the site the user opened ask: not what another
 * site asks in the same window.
 */
internal class SiteCapture(start: String, private val on: (GuideStep, Captured) -> Unit) {
    private class Call(val id: String, val step: GuideStep, val method: String, val url: String, val names: MutableSet<String>, val body: String?, val page: String?) {
        var status = 0
        var type: String? = null
        var size = 0L
        var answer: String? = null
        var whole = false
    }

    private val site = siteOf(start)
    @Volatile var step = GuideStep.PLAYLISTS
    /** The calls not given on yet, in their order: the first one that is not whole holds the others back. */
    private val waiting = LinkedHashMap<String, Call>()
    private val names = HashMap<String, Set<String>>()
    private var address: String? = null

    /** [b]'s page: what [e] says of its calls. On the thread that reads the browser's events. */
    fun event(b: BrowserSession, page: String, e: Cdp.Event) {
        val id = e.params.text("requestId").orEmpty()
        when (e.method) {
            "Page.frameNavigated" -> e.params.obj("frame")?.takeIf { it.text("parentId") == null }?.text("url")?.let { address = it }
            "Page.navigatedWithinDocument" -> e.params.text("url")?.let { address = it }
            "Network.requestWillBeSent" -> {
                // Sent on to another address: the call goes on under the same number, and only its end counts.
                waiting.remove(id)
                val request = e.params.obj("request") ?: return
                val url = request.text("url")?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
                val type = e.params.text("type")
                val document = type == "Document" && id == e.params.text("loaderId")
                if (!document && type != "XHR" && type != "Fetch") return
                if (siteOf(if (document) url else e.params.text("documentURL").orEmpty()) != site) return
                val body = request.text("postData") ?: if (request.flag("hasPostData") == true) runCatching { b.cdp.call("Network.getRequestPostData", jsonOf("requestId" to id), page).text("postData") }.getOrNull() else null
                // Whoever signs in again in the middle of the guide does so unseen.
                if (body != null && PASSWORD.containsMatchIn(body)) return
                waiting[id] = Call(id, step, request.text("method") ?: "GET", url, named(EngineSessions.headers(request).keys + names.remove(id).orEmpty()), body, if (document) url else address)
                trim()
            }
            "Network.requestWillBeSentExtraInfo" -> {
                val more = named(EngineSessions.headers(e.params).keys)
                waiting[id]?.names?.addAll(more) ?: run { if (names.size < 200) names[id] = more }
            }
            "Network.responseReceived" -> waiting[id]?.let { c ->
                val r = e.params.obj("response") ?: return
                c.status = (r["status"] as? JsonPrimitive)?.intOrNull ?: 0
                c.type = EngineSessions.headers(r).entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value ?: r.text("mimeType")
            }
            "Network.dataReceived" -> waiting[id]?.let { c -> c.size += (e.params["dataLength"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0 }
            "Network.loadingFinished" -> waiting[id]?.let { c ->
                if (c.size <= RecipeLimits.ANSWER_BYTES && TEXT.containsMatchIn(c.type.orEmpty())) c.answer = b.responseBody(page, id)
                c.whole = true
                give()
            }
            "Network.loadingFailed" -> { if (waiting.remove(id) != null) give() }
        }
    }

    /** Small letters, without HTTP/2's own (":path"). */
    private fun named(names: Set<String>): MutableSet<String> = names.filter { !it.startsWith(":") }.mapTo(LinkedHashSet()) { it.lowercase() }

    /** What is whole goes on, in the order it left; a call that never ends does not keep the rest for ever. */
    private fun give() {
        while (true) {
            val first = waiting.values.firstOrNull() ?: return
            if (!first.whole && waiting.size < PATIENCE) return
            waiting.remove(first.id)
            if (first.whole) on(first.step, Captured(first.method, first.url, first.names, first.body, first.status, first.type, first.answer, first.page))
        }
    }
    private fun trim() { if (waiting.size > PATIENCE) give() }

    companion object {
        private const val PATIENCE = 60
        private val TEXT = Regex("json|text|xml|graphql|javascript|x-www-form-urlencoded", RegexOption.IGNORE_CASE)
        private val PASSWORD = Regex("""["&?]?(password|passwd|pwd|passcode|otp)["\]]?\s*[=:]""", RegexOption.IGNORE_CASE)

        /** "example.com" of any of its hosts: the part a site registers. A number or a bare name is its own. */
        fun siteOf(url: String): String? = url.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }
    }
}

/**
 * The browser's part of the guide that makes a do-it-yourself connector: the user signs in to the site in
 * an ordinary window with nothing attached, as for any service; then the same profile is opened again on
 * the site's first page, this time read by Trackhop ([SiteCapture]), while the user opens their playlists.
 * That second window is a browser with a program attached and says so: a site that refuses it there cannot
 * be read this way. Its sign-in stays under a trial's name until the recipe is kept.
 */
internal class SiteGuide(private val env: Env, private val place: BrowserPlace, val start: String, private val look: WindowStart, private val on: (GuideStep, Captured) -> Unit) {
    enum class Step { SIGN_IN, OPENING, WATCHING, OVER, FAILED }

    val profile: String = BrowserRecipeTransport.newProfile()
    @Volatile var step = Step.SIGN_IN
        private set
    @Volatile var problem: String? = null
        private set
    /** The window's picture and input, where it is shown in Trackhop's page; the user's last sign of life there. */
    @Volatile var display: Rfb? = null
        private set
    @Volatile var usedAt = System.currentTimeMillis()
    private val capture = SiteCapture(start, on)
    @Volatile private var signedIn = false
    @Volatile private var asked = false
    @Volatile private var keep = false
    private var who: BrowserIdentity? = null

    fun begin() = apply { Thread({ work() }, "browser-guide").apply { isDaemon = true }.start() }
    /** "I have signed in". */
    fun signedIn() { signedIn = true }
    /** Which page the user is asked to open now. */
    fun show(what: GuideStep) { capture.step = what }
    /** The guide is over; [kept]: the trial's sign-in stays for the recipe being tried. */
    fun finish(kept: Boolean) { keep = kept; asked = true }
    val running: Boolean get() = step != Step.OVER && step != Step.FAILED

    private fun work() {
        val lock = BrowserLocks.of(profile).apply { lock() }
        try {
            place.startPage(start).use { first ->
                place.window(profile, look.copy(url = first.url)).use { w ->
                    display = w.display
                    while (!signedIn && !asked && w.open) pause()
                }
                who = first.identity(500)?.copy(zone = look.timeZone, version = place.version()) ?: throw BrowserException("browser_error_start", "the window did not open")
            }
            display = null
            if (!asked) {
                step = Step.OPENING
                // Without a connection: the cookies that would end with the window that was just closed are kept.
                place.read(profile).close()
                place.guided(profile, look.copy(url = "about:blank")).use { g ->
                    display = g.display
                    val b = g.browser
                    val page = b.page()
                    b.watchNetwork(page)
                    b.cdp.call("Page.navigate", jsonOf("url" to start), page, timeoutMs = 60_000)
                    step = Step.WATCHING
                    while (!asked) {
                        val e = b.cdp.events.poll(300, TimeUnit.MILLISECONDS) ?: run { pause(0); null } ?: continue
                        // Closed by its user: they are done looking, the guide says what it found.
                        if (e.method == Cdp.GONE) break
                        if (e.session == page) runCatching { capture.event(b, page, e) }
                    }
                }
            }
            if (keep || !asked) env.tokens.set(com.xlollx.songport.diy.DiyServices.TRIAL, BrowserRecipeTransport.tokens(profile, start, who!!))
            step = Step.OVER
        } catch (e: Exception) {
            problem = (e as? BrowserException)?.text ?: "browser_error_start"
            step = Step.FAILED
        } finally {
            display = null
            lock.unlock()
            if (env.tokens.get(com.xlollx.songport.diy.DiyServices.TRIAL)?.let { BrowserRecipeTransport.isIn(it, profile) } != true) BrowserEngine.forgetProfile(profile, "custom")
        }
    }

    /** A moment; a window nobody uses, or open for too long, is closed as any other is. */
    private fun pause(ms: Long = 200) {
        if (System.currentTimeMillis() - usedAt > (if (place.shown) EngineSessions.idleMs else EngineSessions.longestMs)) throw BrowserException("browser_error_time", "nobody used the window")
        if (ms > 0) Thread.sleep(ms)
    }
}
