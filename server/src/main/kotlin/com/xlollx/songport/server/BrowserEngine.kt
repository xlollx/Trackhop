package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.net.URI
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Desktop's and Docker's browser (docs/desktop-webengine.md), the app's WebView there: an ordinary
 * Chromium browser with a window and a profile of its own per account. The user signs in on the
 * service's real page with nothing attached to the browser; once its window is closed the session is
 * read from that profile, without a connection. On Desktop it is the browser already on the computer
 * (Chrome, Edge, Chromium, Brave); on Docker a Chromium on a virtual display, in the `browser` image,
 * shown inside Trackhop's page ([BrowserAgent], [ShownBrowser]).
 *
 * The browser is never disguised: its name, version, language and size are its own. What Trackhop's
 * calls say afterwards is what that browser said ([BrowserIdentity]).
 */
object BrowserEngine {
    /** Where the browser is: none, on this computer, or in the browser container. */
    @Volatile internal var place: BrowserPlace? = null
    /** Why there is none, when that can be helped, for the connector's page: "none" found, "package" (Snap, Flatpak), or null. */
    @Volatile internal var missing: String? = null
    /** The browser this program carries in itself (the iPhone app's web views), set before the start; null on Desktop and Docker. */
    @Volatile internal var own: BrowserPlace? = null

    /** There is a browser and this person has not turned it off (Settings). */
    internal fun on(env: com.xlollx.songport.platform.Env): Boolean = place != null && !offFor(env)
    internal fun offFor(env: com.xlollx.songport.platform.Env): Boolean = env.keyValues("ui")[OFF] == "off"
    internal fun turn(env: com.xlollx.songport.platform.Env, on: Boolean) { env.keyValues("ui")[OFF] = if (on) "" else "off" }
    private const val OFF = "browser"

    /** What [service], which works only with a browser, tells who has none here. */
    internal fun needed(env: com.xlollx.songport.platform.Env, service: String): String = if (place != null) env.text("browser_is_off") else env.text(when (missing) {
        "none" -> "browser_needs_none"; "package" -> "browser_needs_package"; else -> "browser_needs_container"
    }, service)

    /**
     * Set once at start: on Desktop the browser found on the computer (TRACKHOP_BROWSER names another,
     * "off" none); on a server the browser container (TRACKHOP_BROWSER_HOST). Never where only the
     * official connectors are ([officialOnly]: the Microsoft Store's package, a person without the others).
     * [sharedDir]: the server's own data folder, where the one key of its browser container is, whoever asks.
     */
    fun configure(edition: Html.Edition, env: Map<String, String>, officialOnly: Boolean, headless: Boolean, dataDir: File, sharedDir: File = dataDir, os: String = System.getProperty("os.name")!!) {
        place = null
        missing = null
        if (officialOnly || env["TRACKHOP_BROWSER"].equals("off", ignoreCase = true)) return
        own?.let { place = it; return }
        if (edition != Html.Edition.DESKTOP) {
            env["TRACKHOP_BROWSER_HOST"]?.trim()?.takeIf { it.isNotEmpty() }?.let { place = RemoteBrowser(it, RemoteBrowser.keyIn(sharedDir, env["TRACKHOP_BROWSER_KEY"])) }
            if (place == null) missing = "container"
            return
        }
        // Snap and Flatpak: closed in their own box, they cannot start the computer's programs.
        if (env["FLATPAK_ID"] != null || env["SNAP_NAME"] != null) { missing = "package"; return }
        if (headless) return
        val exe = BrowserFinder.locate(env, os)
        if (exe == null) { missing = "none"; return }
        // Signing in to Google's site signs in to that site, not the browser itself, and nothing of the profile goes to Google.
        val extra = listOf("--disable-sync", "--allow-browser-signin=false") + env["TRACKHOP_BROWSER_ARGS"]?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
        place = LocalBrowser(BrowserLauncher(exe, BrowserFinder.profilesRoot(exe, dataDir, env), os, extra))
    }

    /** The profile of connector [id] for the person whose data is in [dataDir]: one per account, a name that says neither. */
    internal fun profile(dataDir: File, id: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("${dataDir.absolutePath}\n$id".toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    /** Signing out: the profile goes, so the next sign-in does not slip back into the old account. Never fails a sign-out. */
    fun forget(dataDir: File, id: String) = forgetProfile(profile(dataDir, id), id)

    /** [id]: whose it is, for the log. */
    internal fun forgetProfile(profile: String, id: String) {
        val p = place ?: return
        BrowserLocks.giveUp(profile)
        val lock = BrowserLocks.of(profile)
        // A page still open in it is closing: a folder is not taken away under a browser.
        val free = lock.tryLock(20, TimeUnit.SECONDS)
        runCatching { try { p.forget(profile) } finally { if (free) lock.unlock() } }.onFailure { Log.add("browser", "$id: the browser's profile could not be removed (${it.javaClass.simpleName})") }
    }
}

/** How a window starts: its first address, its size in the page's own pixels, the user's language and time zone. */
internal data class WindowStart(
    val url: String,
    val width: Int = 0, val height: Int = 0, val scale: Int = 1,
    /** "it-IT"; null: the computer's own. */
    val language: String? = null,
    /** "Europe/Rome"; null: the computer's own. */
    val timeZone: String? = null,
    /** Out of the user's way: a page opened for Trackhop's own work. */
    val hidden: Boolean = false,
    /** Which site the window is for, where that decides how the browser shows itself: the iPhone app only. */
    val site: WebSite? = null,
) {
    /** Its size, for the windows that nobody looks at; null: the computer's own way. */
    fun look(): String? = if (width > 0 && height > 0) "${width}x${height}x$scale" else null
}

/** A window with nothing attached to it: open until the user closes it or [close]. */
internal interface PlainWindow : AutoCloseable {
    val open: Boolean
    /** Its picture and input, where the window is on a virtual display; null on the user's own screen. */
    val display: Rfb? get() = null
    /** Its user closed it without having signed in (the app's "Cancel"); a browser's window cannot tell. */
    val cancelled: Boolean get() = false
    /** The address it is at and its cookies, where the app can look at them without touching the page: such a window closes by itself once signed in, as on Android. */
    val address: String? get() = null
    fun cookies(): List<BrowserCookie>? = null
    /** The value of [expression] in its page, as JSON: a read and nothing else, for a session that is in no cookie. */
    fun ask(expression: String): String? = null
    /** Closed as a person closes it, and gone when this returns: a browser writes its last cookies then. */
    override fun close()
}

/** A window its user looks at while Trackhop reads it; [display]: its picture and input, where it is on a virtual display. */
internal class GuidedWindow(val browser: BrowserSession, val display: Rfb?) : AutoCloseable {
    override fun close() { browser.close(); display?.close() }
}

/** The browser could not start or is taken; [text] names the sentence for the user. */
internal class BrowserException(val text: String, detail: String) : Exception(detail)

/** Where browsers run. One browser per profile at a time; the caller takes care of that. */
internal interface BrowserPlace {
    /** For the log and Settings: "Google Chrome", "browser container". */
    val name: String
    /** The user sees the window through Trackhop's page. */
    val shown: Boolean
    /** The browser runs on Linux: the container's always does. */
    val linux: Boolean get() = shown
    /** The iPhone app's own web views: a window over the app, and pages whose calls may go out from inside them, as on Android. */
    val phone: Boolean get() = false
    /** Changes when the browser is updated; null when it cannot be told now. */
    fun version(): String?
    /** False where Chromium runs without its own sandbox, and the container is the only wall; null when it is not known yet. */
    val sandboxed: Boolean? get() = true
    /** An ordinary window, nothing attached. */
    fun window(profile: String, start: WindowStart): PlainWindow
    /** A closed profile, read without any connection: no name resolves in that browser. */
    fun read(profile: String): BrowserSession
    /** A window Trackhop drives (a service's own player, the do-it-yourself connector's calls). */
    fun driven(profile: String, start: WindowStart): BrowserSession
    /** The same, in front of the user: the guide of the do-it-yourself connector. */
    fun guided(profile: String, start: WindowStart): GuidedWindow = GuidedWindow(driven(profile, start), null)
    fun forget(profile: String)
    /** The address of the page that writes down who the browser says it is ([StartPage]) and goes on to [next]. */
    fun startPage(next: String?): StartPage
}

/** Which browsers of a computer can be used, and where their profiles may be. */
internal object BrowserFinder {
    fun locate(env: Map<String, String>, os: String, exists: (File) -> Boolean = { it.isFile }): File? =
        candidates(env, os).map(::File).firstOrNull(exists)

    /** Where the Chromium browsers install themselves: Chrome first, then Edge. */
    fun candidates(env: Map<String, String>, os: String): List<String> {
        env["TRACKHOP_BROWSER"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return listOf(it) }
        return when {
            windows(os) -> {
                val roots = listOfNotNull(env["ProgramFiles"], env["ProgramFiles(x86)"], env["LOCALAPPDATA"]).ifEmpty { listOf("C:\\Program Files", "C:\\Program Files (x86)") }
                listOf("Google\\Chrome\\Application\\chrome.exe", "Microsoft\\Edge\\Application\\msedge.exe", "BraveSoftware\\Brave-Browser\\Application\\brave.exe", "Chromium\\Application\\chrome.exe")
                    .flatMap { rel -> roots.map { "$it\\$rel" } }
            }
            os.startsWith("Mac", ignoreCase = true) -> listOf("Google Chrome", "Microsoft Edge", "Brave Browser", "Chromium").flatMap { app ->
                listOf("/Applications/$app.app/Contents/MacOS/$app", "${env["HOME"] ?: System.getProperty("user.home")}/Applications/$app.app/Contents/MacOS/$app")
            }
            else -> {
                val path = (env["PATH"] ?: "/usr/local/bin:/usr/bin:/bin").split(':').filter { it.isNotBlank() }
                listOf("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "microsoft-edge-stable", "brave-browser")
                    .flatMap { name -> path.map { "$it/$name" } } + listOf("/opt/google/chrome/chrome", "/opt/microsoft/msedge/msedge", "/snap/bin/chromium")
            }
        }
    }

    fun windows(os: String) = os.startsWith("Windows", ignoreCase = true)

    /**
     * The profiles' folder: in Trackhop's data; a browser that is itself a Snap may not open hidden
     * folders of the home, so its profiles go where it may write.
     */
    fun profilesRoot(exe: File, dataDir: File, env: Map<String, String>): File {
        val real = runCatching { exe.toPath().toRealPath().toString() }.getOrDefault(exe.path)
        val snap = Regex("^/snap/(?:bin/)?([a-z0-9-]+)").find(exe.path)?.groupValues?.get(1) ?: exe.name.removeSuffix("-browser").takeIf { real.endsWith("/usr/bin/snap") }
        return if (snap != null) File(env["HOME"] ?: System.getProperty("user.home")!!, "snap/$snap/common/trackhop-browser") else File(dataDir, "browser")
    }

    /** "Google Chrome", for the pages. */
    fun nameOf(exe: File): String = exe.name.lowercase().let {
        when {
            "edge" in it -> "Microsoft Edge"
            "brave" in it -> "Brave"
            "chromium" in it || "Chromium" in exe.path -> "Chromium"
            "chrome" in it -> "Google Chrome"
            else -> exe.name
        }
    }
}

/** A cookie as the browser holds it. */
internal data class BrowserCookie(
    val name: String, val value: String, val domain: String, val path: String = "/",
    val secure: Boolean = true, val httpOnly: Boolean = false, val expires: Double = -1.0,
) {
    /** For Storage.setCookies. */
    fun toJson(): JsonObject = jsonOf("name" to name, "value" to value, "domain" to domain, "path" to path, "secure" to secure, "httpOnly" to httpOnly,
        "expires" to expires.takeIf { it > 0 })
}

/** The browser's cookies, read and written as the connectors keep them (a `Cookie` header). */
internal object WebCookieJar {
    /** [domain] (".spotify.com", "open.spotify.com") is [site] or under it. */
    fun under(domain: String, site: String): Boolean = domain.trimStart('.').let { it == site || it.endsWith(".$site") }

    /** Storage.getCookies' answer. */
    fun fromCdp(result: JsonObject): List<BrowserCookie> = (result["cookies"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        BrowserCookie(
            name = o.text("name") ?: return@mapNotNull null,
            value = o.text("value").orEmpty(),
            domain = o.text("domain").orEmpty(),
            path = o.text("path") ?: "/",
            secure = (o["secure"] as? JsonPrimitive)?.booleanOrNull ?: false,
            httpOnly = (o["httpOnly"] as? JsonPrimitive)?.booleanOrNull ?: false,
            expires = (o["expires"] as? JsonPrimitive)?.doubleOrNull ?: -1.0,
        )
    }

    /**
     * The `Cookie` header of [cookies] on [domains]: one value per name, the most specific domain's
     * (a cookie of open.spotify.com before one of .spotify.com), empty values left out.
     */
    fun header(cookies: List<BrowserCookie>, domains: List<String>): String? = cookies
        .filter { c -> c.value.isNotEmpty() && domains.any { under(c.domain, it) } }
        .sortedByDescending { it.domain.trimStart('.').length }
        .distinctBy { it.name }
        .sortedBy { it.name }
        .joinToString("; ") { "${it.name}=${it.value}" }
        .takeIf { it.isNotEmpty() }

    /** The `Cookie` header the browser would send to https://[host]/: every copy of a name, as it does, the most specific domain's first. */
    fun sentTo(host: String, cookies: List<BrowserCookie>): String? = cookies
        .filter { c -> c.value.isNotEmpty() && c.path == "/" && (c.domain == host || (c.domain.startsWith(".") && ".$host".endsWith(c.domain))) }
        .sortedWith(compareBy({ -it.domain.length }, { it.name }))
        .joinToString("; ") { "${it.name}=${it.value}" }
        .takeIf { it.isNotEmpty() }

    /** [cookie] of Storage.getCookies, for Storage.setCookies, with an end; one of a single host stays that host's. */
    fun lasting(cookie: JsonObject, now: Long): JsonObject {
        val domain = cookie.text("domain").orEmpty()
        val host = if (domain.startsWith(".")) emptyMap() else mapOf("url" to JsonPrimitive((if ((cookie["secure"] as? JsonPrimitive)?.booleanOrNull == true) "https" else "http") + "://$domain" + (cookie.text("path") ?: "/")))
        return JsonObject(cookie.filterKeys { it in KEPT && !(it == "domain" && host.isNotEmpty()) } + host + ("expires" to JsonPrimitive(now / 1000 + 30 * 86_400)))
    }
    private val KEPT = setOf("name", "value", "domain", "path", "secure", "httpOnly", "sameSite", "priority", "sourceScheme", "sourcePort", "partitionKey")

    /** The cookies of a stored `Cookie` header, for a profile that does not have them: on [domain] and all its hosts. */
    fun seed(header: String, host: String, domain: String, now: Long = System.currentTimeMillis()): List<BrowserCookie> = header.split(';').mapNotNull { part ->
        val p = part.trim()
        val eq = p.indexOf('=')
        if (eq <= 0) return@mapNotNull null
        val name = p.substring(0, eq).trim()
        // Given an end, so they are still there when the browser opens again; the site sets its own at its first answer.
        val until = now / 1000.0 + 30 * 86_400
        // A __Host- cookie may not name a domain: the site's main host keeps it.
        if (name.startsWith("__Host-")) BrowserCookie(name, p.substring(eq + 1), host, secure = true, expires = until)
        else BrowserCookie(name, p.substring(eq + 1), ".$domain", secure = true, expires = until)
    }
}

/** A browser Trackhop talks to: its cookies (HttpOnly too), what a site stored, its pages and their network. */
internal class BrowserSession(val cdp: Cdp, private val onClose: () -> Unit) : AutoCloseable {
    val alive: Boolean get() = !cdp.closed

    fun cookies(): List<BrowserCookie> = WebCookieJar.fromCdp(cdp.call("Storage.getCookies"))

    /**
     * A site's cookies that last "until the browser is closed" are given an end, as a phone app's WebView
     * and "Continue where you left off" keep them: this browser is closed after every use, and would forget
     * a sign-in made of them. The rest of each cookie stays as the site wrote it.
     */
    private fun keepSessionCookies(now: Long = System.currentTimeMillis()) {
        val passing = (cdp.call("Storage.getCookies")["cookies"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { (it["session"] as? JsonPrimitive)?.booleanOrNull == true }
        if (passing.isEmpty()) return
        cdp.call("Storage.setCookies", jsonOf("cookies" to JsonArray(passing.map { WebCookieJar.lasting(it, now) })))
    }

    fun setCookies(cookies: List<BrowserCookie>) {
        if (cookies.isNotEmpty()) cdp.call("Storage.setCookies", jsonOf("cookies" to JsonArray(cookies.map { it.toJson() })))
    }

    /** The first page there is (a window opens with one), attached; the session id its commands and events go with. */
    fun page(): String {
        val pages = (cdp.call("Target.getTargets")["targetInfos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("type") == "page" }
        val target = pages.firstOrNull()?.text("targetId") ?: cdp.call("Target.createTarget", jsonOf("url" to "about:blank")).text("targetId")
            ?: throw IllegalStateException("the browser opened no page")
        return attach(target)
    }

    fun newPage(): String = attach(cdp.call("Target.createTarget", jsonOf("url" to "about:blank")).text("targetId") ?: throw IllegalStateException("the browser opened no page"))

    private val attached = HashMap<String, String>()
    /** Every page the browser shows now and every frame that runs apart from its page, each attached once. */
    fun pages(): List<String> {
        val now = (cdp.call("Target.getTargets")["targetInfos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("type") == "page" || it.text("type") == "iframe" }.mapNotNull { it.text("targetId") }
        attached.keys.retainAll(now.toSet())
        return now.mapNotNull { t -> attached[t] ?: runCatching { attach(t) }.getOrNull() }
    }

    private fun attach(target: String): String {
        val session = cdp.call("Target.attachToTarget", jsonOf("targetId" to target, "flatten" to true)).text("sessionId")
            ?: throw IllegalStateException("the browser's page could not be reached")
        cdp.call("Page.enable", session = session)
        attached[target] = session
        return session
    }

    /** The page's requests and answers as events. */
    fun watchNetwork(session: String) {
        cdp.call("Network.enable", jsonOf("maxTotalBufferSize" to 50_000_000, "maxResourceBufferSize" to 10_000_000, "maxPostDataSize" to 1_000_000), session)
    }

    fun navigate(session: String, url: String) { cdp.call("Page.navigate", jsonOf("url" to url), session) }

    /** The body of a finished response; null when the browser no longer has it. */
    fun responseBody(session: String, requestId: String): String? = runCatching {
        val r = cdp.call("Network.getResponseBody", jsonOf("requestId" to requestId), session)
        val body = r.text("body") ?: return null
        if ((r["base64Encoded"] as? JsonPrimitive)?.booleanOrNull == true) String(Base64.getDecoder().decode(body)) else body
    }.getOrNull()

    /**
     * What [origin] (https://www.example.com) keeps in this profile's local storage. The site is not
     * visited: its address is answered here, with an empty page.
     */
    fun localStorage(origin: String, timeoutMs: Long = 10_000): Map<String, String> {
        val s = newPage()
        // Nor by the site's own service worker, which would give back the page it kept.
        cdp.call("Network.enable", session = s)
        cdp.call("Network.setBypassServiceWorker", jsonOf("bypass" to true), s)
        cdp.call("Fetch.enable", jsonOf("patterns" to JsonArray(listOf(jsonOf("urlPattern" to "*")))), s)
        // The navigation's own answer comes only once the request below is answered: not waited for here.
        val going = Thread({ runCatching { navigate(s, "$origin/") } }, "browser-storage").apply { isDaemon = true; start() }
        val deadline = System.currentTimeMillis() + timeoutMs
        var loaded = false
        while (!loaded && System.currentTimeMillis() < deadline) {
            val e = cdp.events.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (e.method == Cdp.GONE) return emptyMap()
            if (e.session != s) continue
            when (e.method) {
                "Fetch.requestPaused" -> cdp.call("Fetch.fulfillRequest", jsonOf(
                    "requestId" to e.params.text("requestId"), "responseCode" to 200,
                    "responseHeaders" to JsonArray(listOf(jsonOf("name" to "Content-Type", "value" to "text/html"))),
                    "body" to Base64.getEncoder().encodeToString("<!doctype html>".toByteArray()),
                ), s)
                "Page.loadEventFired" -> loaded = true
            }
        }
        going.join(1_000)
        if (!loaded) return emptyMap()
        val frame = cdp.call("Page.getFrameTree", session = s).obj("frameTree")?.obj("frame")?.text("id") ?: return emptyMap()
        val key = cdp.call("Storage.getStorageKeyForFrame", jsonOf("frameId" to frame), s).text("storageKey") ?: return emptyMap()
        val items = cdp.call("DOMStorage.getDOMStorageItems", jsonOf("storageId" to jsonOf("storageKey" to key, "isLocalStorage" to true)), s)["entries"] as? JsonArray
        return items.orEmpty().mapNotNull { e -> (e as? JsonArray)?.takeIf { it.size == 2 }?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }?.let { it[0] to it[1] } }.toMap()
    }

    override fun close() {
        if (alive) runCatching { keepSessionCookies() }
        runCatching { cdp.call("Browser.close", timeoutMs = 5_000) }
        onClose()
        cdp.close()
    }
}

/** Starts a browser on this machine: the user's own on Desktop, the container's on its virtual display ([BrowserAgent]). */
internal class BrowserLauncher(
    val exe: File,
    private val root: File,
    private val os: String = System.getProperty("os.name")!!,
    val extra: List<String> = emptyList(),
    /** What every start gets besides: the virtual display's own (DISPLAY, HOME). */
    private val environment: Map<String, String> = emptyMap(),
) {
    enum class Mode { WINDOW, READ, DRIVEN }

    val windows = BrowserFinder.windows(os)
    val linux = !windows && !os.startsWith("Mac", ignoreCase = true)
    fun folder(profile: String): File = File(root, profile.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    /** The command line of [mode]. In a [Mode.WINDOW] nothing listens and nothing drives: a profile, a size, an address. */
    fun arguments(mode: Mode, profile: String, start: WindowStart?, proxy: String? = null): List<String> = buildList {
        add("--user-data-dir=${folder(profile).absolutePath}")
        add("--no-first-run"); add("--no-default-browser-check")
        if (mode != Mode.WINDOW) add(if (windows) "--remote-debugging-port=0" else "--remote-debugging-pipe")
        // The last session is taken up again, or the cookies made to last only as long as it are gone; but none
        // of its pages: one kept by the browser would run here, with no connection, and see who drives it.
        if (mode == Mode.READ) { add("--headless=new"); add("--restore-last-session"); add("--no-startup-window") }
        if (start != null) {
            if (start.hidden) { add("--window-position=-32000,-32000"); add("--window-size=1280,900"); add("--mute-audio") }
            else if (start.width > 0) { add("--window-position=0,0"); add("--window-size=${start.width},${start.height}") }
            if (start.scale > 1) add("--force-device-scale-factor=${start.scale}")
            start.language?.let { add("--lang=$it") }
        }
        // The container's browser: every connection through the gate, the machine's own names too.
        if (proxy != null) {
            add("--proxy-server=$proxy"); add("--proxy-bypass-list=<-loopback>")
            add("--webrtc-ip-handling-policy=disable_non_proxied_udp"); add("--force-webrtc-ip-handling-policy=disable_non_proxied_udp")
        }
        addAll(extra)
        // Nobody is asked anything: no name resolves. The last word, whatever [extra] says.
        if (mode == Mode.READ) { add("--host-resolver-rules=MAP * ~NOTFOUND"); add("--no-proxy-server") }
        if (mode != Mode.READ) add(start?.url ?: "about:blank")
    }

    /** A started browser: its process, and its two pipe ends when it is one Trackhop talks to on Unix. */
    fun start(mode: Mode, profile: String, start: WindowStart?, proxy: String? = null, display: String? = null): Process {
        val dir = folder(profile)
        if (!dir.isDirectory) {
            if (!dir.mkdirs()) throw BrowserException("browser_error_start", "no folder for the browser's profile")
            // A new profile does not offer to keep the password: Trackhop's folder is no place for it.
            runCatching { File(dir, "Default").apply { mkdirs() }.let { File(it, "Preferences") }.writeText("""{"credentials_enable_service":false,"profile":{"password_manager_enabled":false}}""") }
        }
        ownerOnly(dir)
        File(dir, "DevToolsActivePort").delete()
        val args = arguments(mode, profile, start, proxy)
        // The pipe is the browser's file descriptors 3 and 4: a shell moves them there and becomes the browser.
        val command = if (mode != Mode.WINDOW && !windows) listOf("/bin/sh", "-c", "exec \"$0\" \"$@\" 3<&0 4>&1 </dev/null >/dev/null 2>/dev/null", exe.path) + args else listOf(exe.path) + args
        val b = ProcessBuilder(command)
        b.environment().keys.removeAll { it.startsWith("SONGPORT_") || it.startsWith("TRACKHOP_") }
        b.environment().putAll(environment)
        display?.let { b.environment()["DISPLAY"] = it }
        start?.timeZone?.let { b.environment()["TZ"] = it }
        start?.language?.let { l -> b.environment()["LANGUAGE"] = l.replace('-', '_') }
        if (mode == Mode.WINDOW || windows) {
            b.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectInput(ProcessBuilder.Redirect.PIPE)
        } else b.redirectError(ProcessBuilder.Redirect.DISCARD)
        return try { b.start() } catch (e: java.io.IOException) { throw BrowserException("browser_error_start", "the browser did not start") }
    }

    /** The DevTools of a browser started by [start]: its pipe, or on Windows the port it chose, on this computer only. */
    fun connect(process: Process, profile: String): Cdp {
        if (!windows) return Cdp.pipe(process.inputStream, process.outputStream)
        val port = File(folder(profile), "DevToolsActivePort")
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline && process.isAlive) {
            runCatching { activePort(port.readText()) }.getOrNull()?.let { return Cdp.connect(it) }
            Thread.sleep(150)
        }
        throw BrowserException("browser_error_start", "the browser did not answer")
    }

    /**
     * Closes [process] the way its own menu does, and waits. Not Process.destroy(): on Unix that is the
     * signal at which Chromium leaves at once and forgets the cookies of the last half minute.
     */
    fun close(process: Process, waitSeconds: Long = 12, asked: Boolean = false) {
        // [asked]: it was told to close already (Browser.close): it is left the time to.
        if (process.isAlive && !(asked && process.waitFor(8, TimeUnit.SECONDS))) {
            val pid = process.pid().toString()
            runCatching {
                ProcessBuilder(if (windows) listOf("taskkill", "/PID", pid) else listOf("/bin/sh", "-c", "kill -INT $pid"))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor(5, TimeUnit.SECONDS)
            }
            if (!process.waitFor(waitSeconds, TimeUnit.SECONDS)) {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
            }
        }
        runCatching { process.outputStream.close() }
    }

    /** False when something of it is still there. */
    fun forget(profile: String): Boolean {
        val dir = folder(profile)
        repeat(20) { if (dir.deleteRecursively() && !dir.exists()) return true; Thread.sleep(100) }
        return !dir.exists()
    }

    private fun ownerOnly(dir: File) {
        runCatching { java.nio.file.Files.setPosixFilePermissions(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
    }

    companion object {
        /** The browser's socket, from the DevToolsActivePort file it writes in its profile (port, then path). */
        fun activePort(text: String): String? {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val port = lines.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val path = lines.getOrNull(1)?.takeIf { it.startsWith("/devtools/browser/") } ?: return null
            return "ws://127.0.0.1:$port$path"
        }
    }
}

/** Desktop: the computer's own browser, its window on the user's own screen. */
internal class LocalBrowser(private val launcher: BrowserLauncher) : BrowserPlace {
    override val name: String get() = BrowserFinder.nameOf(launcher.exe)
    override val shown: Boolean get() = false
    override val linux: Boolean get() = launcher.linux
    override fun version(): String? = launcher.exe.takeIf { it.isFile }?.let { "${it.length()}-${it.lastModified()}" }

    override fun window(profile: String, start: WindowStart): PlainWindow {
        val process = launcher.start(BrowserLauncher.Mode.WINDOW, profile, start)
        return object : PlainWindow {
            override val open: Boolean get() = process.isAlive
            override fun close() = launcher.close(process)
        }
    }

    override fun read(profile: String): BrowserSession = talk(BrowserLauncher.Mode.READ, profile, null)

    override fun driven(profile: String, start: WindowStart): BrowserSession = talk(BrowserLauncher.Mode.DRIVEN, profile, start).also { b ->
        // Out of the way for good, where the system shows windows even off the screen.
        if (start.hidden) runCatching {
            val target = (b.cdp.call("Target.getTargets")["targetInfos"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.first { it.text("type") == "page" }.text("targetId")
            val id = b.cdp.call("Browser.getWindowForTarget", jsonOf("targetId" to target))["windowId"]
            b.cdp.call("Browser.setWindowBounds", jsonOf("windowId" to id, "bounds" to jsonOf("windowState" to "minimized")))
        }
    }

    private fun talk(mode: BrowserLauncher.Mode, profile: String, start: WindowStart?): BrowserSession {
        val process = launcher.start(mode, profile, start)
        return try {
            BrowserSession(launcher.connect(process, profile)) { launcher.close(process, asked = true) }
        } catch (e: Exception) { launcher.close(process, 2); throw e }
    }

    override fun forget(profile: String) { if (!launcher.forget(profile)) throw java.io.IOException("files of the profile are still there") }
    override fun startPage(next: String?): StartPage = StartPage(next).also { it.listenHere() }
}

/** One browser per profile at a time: Chromium hands a second start over to the first one, or refuses it. */
internal object BrowserLocks {
    private val locks = ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>()
    fun of(profile: String): java.util.concurrent.locks.ReentrantLock = locks.getOrPut(profile) { java.util.concurrent.locks.ReentrantLock() }

    /** A page left open for the calls that may follow (Amazon's player): it goes when somebody else needs the browser. */
    interface Held {
        /** [now]: whatever it is doing; else only when it is doing nothing. Does not wait. */
        fun leave(now: Boolean)
    }
    val held = ConcurrentHashMap<String, Held>()
    fun giveUp(profile: String) { held[profile]?.leave(now = true) }
    /** The container has one browser at a time: the pages open for nothing make room. */
    fun makeRoom() = held.values.forEach { it.leave(now = false) }
}
