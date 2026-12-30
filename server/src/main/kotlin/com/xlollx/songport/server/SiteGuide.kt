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
internal class SiteCapture(
    start: String,
    /** The site asks for a password or a code now, on any page the browser shows ([SecretFields]). */
    private val secret: () -> Boolean,
    private val on: (GuideStep, Captured) -> Unit,
) {
    /** A call went out while the site was asking for one: it is not here, and the guide goes back to a window of the user's own. */
    @Volatile var stopped = false
        private set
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
                // What leaves while the site asks for a password may be that password, whatever the site calls it.
                if ((request.flag("hasPostData") == true || request.text("postData") != null) && secret()) { stop(); return }
                val body = request.text("postData") ?: if (request.flag("hasPostData") == true) runCatching { b.cdp.call("Network.getRequestPostData", jsonOf("requestId" to id), page).text("postData") }.getOrNull() else null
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

    /** Nothing that was under way goes on. */
    fun stop() { stopped = true; waiting.clear(); names.clear() }
    /** The user signed in again: from here on as before. */
    fun again() { stopped = false }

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
/** The second net, for a secret sent with no field in sight. */
        private val PASSWORD = Regex("""["'&?{,]?\b(pass|password|passwd|passcode|passphrase|passwort|kennwort|pwd|secret|otp|totp|pin|senha|contrasena|contraseña|parola|mdp|mot_?de_?passe|haslo|hasło)\b["'\]]?\s*[=:]""", RegexOption.IGNORE_CASE)

        /** "example.com" of any of its hosts: the part a site registers. A number or a bare name is its own. */
        fun siteOf(url: String): String? = url.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }
    }
}

/** Whether the site asks its user for something nobody else may see, by what its page shows and not by what it calls it. */
internal object SecretFields {
    /** In sight: a password field, one the page marks for a password, a code, a user name or a card, or one that hides what is typed; in open shadow trees too. */
    private val LOOK = """
        (() => {
          const marked = /(^|\s)(username|current-password|new-password|one-time-code|cc-number|cc-csc)(\s|$)/i;
          const inSight = e => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width > 1 && r.height > 1 && s.visibility !== 'hidden' && s.display !== 'none' && !e.disabled; };
          const secret = e => (e.getAttribute('type') || '').toLowerCase() === 'password' || marked.test(e.getAttribute('autocomplete') || '') || (getComputedStyle(e).webkitTextSecurity || 'none') !== 'none';
          const look = root => {
            for (const e of root.querySelectorAll('input,textarea,[contenteditable]')) if (secret(e) && inSight(e)) return true;
            for (const e of root.querySelectorAll('*')) if (e.shadowRoot && look(e.shadowRoot)) return true;
            return false;
          };
          return look(document);
        })()""".trimIndent()

    /** On any page or frame of [b], asked from beside the page's own script, which does not see it. */
    fun inSight(b: BrowserSession): Boolean = b.pages().any { s -> frames(b, s).any { f -> runCatching { asks(b, s, f) }.getOrDefault(false) } }

    private fun frames(b: BrowserSession, session: String): List<String> {
        fun of(tree: JsonObject?): List<String> = listOfNotNull(tree?.obj("frame")?.text("id")) + (tree?.get("childFrames") as? kotlinx.serialization.json.JsonArray).orEmpty().flatMap { of(it as? JsonObject) }
        return runCatching { of(b.cdp.call("Page.getFrameTree", session = session).obj("frameTree")) }.getOrDefault(emptyList())
    }

    private fun asks(b: BrowserSession, session: String, frame: String): Boolean {
        val world = b.cdp.call("Page.createIsolatedWorld", jsonOf("frameId" to frame, "worldName" to "trackhop"), session)["executionContextId"]
        return (b.cdp.call("Runtime.evaluate", jsonOf("expression" to LOOK, "contextId" to world, "returnByValue" to true), session).obj("result")?.get("value") as? JsonPrimitive)?.booleanOrNull == true
    }
}

/** The site's windows as the guide of the pages sees them ([DiyDraft]). */
internal abstract class GuideWindow : EngineSessions.Shown() {
    enum class Step { SIGN_IN, OPENING, WATCHING, OVER, FAILED }

    abstract val step: Step
    /** The text that says why it failed (browser_error_…). */
    abstract val problem: String?
    /** How many times the site asked for the sign-in again, for the page to say why the other window is back. */
    abstract val again: Int
    override val running: Boolean get() = step != Step.OVER && step != Step.FAILED
    /** "I have signed in". */
    abstract fun signedIn()
    /** Which page the user is asked to open now. */
    abstract fun show(what: GuideStep)
    /** The guide is over; [kept]: the trial's sign-in stays for the recipe being tried. */
    abstract fun finish(kept: Boolean)
}

/**
 * The browser's part of the guide that makes a do-it-yourself connector: the user signs in to the site in
 * an ordinary window with nothing attached, as for any service; then the same profile is opened again on
 * the site's first page, this time read by Trackhop ([SiteCapture]), while the user opens their playlists.
 * That second window is a browser with a program attached and says so: a site that refuses it there cannot
 * be read this way. Should the site ask for a password or a code there, that window closes at once and the
 * first kind opens again: a password is never typed in a window that Trackhop reads. What was read is the
 * user's own until they have seen it: it is in memory only, and in no log. The sign-in stays under a
 * trial's name until the recipe is kept.
 */
internal class SiteGuide(
    private val env: Env, private val place: BrowserPlace, address: String, private val look: WindowStart,
    /** The profile of a sign-in that is there already ([BrowserRecipeTransport.nameOf]): the guide goes on in it, from its first window as always. */
    existing: String? = null,
    /** Only a new sign-in for this service here, which is told once it has it: nothing is read. */
    private val visit: Pair<String, () -> Unit>? = null,
    private val on: (GuideStep, Captured) -> Unit,
) : GuideWindow() {
    /** As a browser writes it: what a user types may have more in it than an address. */
    val start: String = address.trim().toHttpUrlOrNull()?.toString() ?: throw IllegalArgumentException("not an address")
    private val name = existing ?: BrowserRecipeTransport.newProfile()
    /** Whose sign-in it becomes. */
    private val owner = visit?.first ?: com.xlollx.songport.diy.DiyServices.TRIAL
    private val profile = BrowserRecipeTransport.profile(env, name)
    @Volatile override var step = Step.SIGN_IN
        private set
    @Volatile override var problem: String? = null
        private set
    @Volatile override var display: Rfb? = null
        private set
    @Volatile override var again = 0
        private set
    private var browser: BrowserSession? = null
    private val capture = SiteCapture(start, { browser?.let(SecretFields::inSight) == true }, on)
    @Volatile private var signedIn = false
    @Volatile private var asked = false
    @Volatile private var keep = false
    private var who: BrowserIdentity? = null

    fun begin() = apply { Thread({ work() }, "browser-guide").apply { isDaemon = true }.start() }
    override fun signedIn() { signedIn = true }
    override fun show(what: GuideStep) { capture.step = what }
    override fun finish(kept: Boolean) { keep = kept; asked = true }

    private fun work() {
        // The site's hidden page, if it is open in this profile, makes room.
        BrowserLocks.giveUp(profile)
        val lock = BrowserLocks.of(profile).apply { lock() }
        try {
            while (!asked) {
                signIn()
                if (asked || visit != null || watch()) break
                if (++again > MOST) throw BrowserException("browser_error_not_signed_in", "the site asks for the sign-in every time")
            }
            if (keep || !asked) {
                env.tokens.set(owner, BrowserRecipeTransport.tokens(name, start, who!!))
                // Given up in this very moment.
                if (asked && !keep) env.tokens.clear(owner)
            }
            if (visit != null && !asked) visit.second()
            step = Step.OVER
        } catch (e: Exception) {
            problem = (e as? BrowserException)?.text ?: "browser_error_start"
            step = Step.FAILED
        } finally {
            display = null
            lock.unlock()
            if (env.tokens.get(owner)?.let { BrowserRecipeTransport.nameOf(it) } != name) BrowserEngine.forgetProfile(profile, "custom")
        }
    }

    /** The window of the user's own, until they say they are done or close it. */
    private fun signIn() {
        step = Step.SIGN_IN; signedIn = false
        place.startPage(start).use { first ->
            place.window(profile, look.copy(url = first.url)).use { w ->
                display = w.display
                while (!signedIn && !asked && w.open) pause()
            }
            who = first.identity(500)?.copy(zone = look.timeZone, look = look.look(), version = place.version()) ?: throw BrowserException("browser_error_start", "the window did not open")
        }
        display = null
        // Without a connection: the cookies that would end with the window that was just closed are kept.
        if (!asked) place.read(profile).close()
    }

    /** The window Trackhop reads. False when the site asked for a password or a code in it: it is closed already. */
    private fun watch(): Boolean {
        step = Step.OPENING
        capture.again()
        try {
            place.guided(profile, look.copy(url = "about:blank")).use { g ->
                display = g.display
                val b = g.browser.also { browser = it }
                val page = b.page()
                b.watchNetwork(page)
                b.cdp.call("Page.navigate", jsonOf("url" to start), page, timeoutMs = 60_000)
                step = Step.WATCHING
                var looked = 0L
                while (!asked) {
                    val now = System.currentTimeMillis()
                    if (now - looked > LOOK_MS) { looked = now; if (SecretFields.inSight(b)) capture.stop() }
                    if (capture.stopped) return false
                    val e = b.cdp.events.poll(LOOK_MS, TimeUnit.MILLISECONDS) ?: run { pause(0); null } ?: continue
                    // Closed by its user: they are done looking, the guide says what it found.
                    if (e.method == Cdp.GONE) return true
                    if (e.session == page) runCatching { capture.event(b, page, e) }
                }
            }
            return true
        } finally { browser = null; display = null }
    }

    /** A moment; a window nobody uses, or open for too long, is closed as any other is. */
    private fun pause(ms: Long = 200) {
        if (System.currentTimeMillis() - usedAt > (if (place.shown) EngineSessions.idleMs else EngineSessions.longestMs)) throw BrowserException("browser_error_time", "nobody used the window")
        if (ms > 0) Thread.sleep(ms)
    }

    private companion object {
        /** Sooner than anybody types a password. */
        const val LOOK_MS = 250L
        const val MOST = 3
    }
}
