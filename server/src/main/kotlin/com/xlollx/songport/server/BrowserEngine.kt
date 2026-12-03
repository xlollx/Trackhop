package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Desktop's and Docker's hidden browser (docs/desktop-webengine.md): the app's WebView for the web
 * connectors, made of a Chromium browser driven over the DevTools Protocol ([Cdp]). On Desktop it is
 * the browser already on the computer (Chrome, Edge, Chromium, Brave): a window of it, with its own
 * profile in Trackhop's data folder, for the sign-in on the service's real page, then the same
 * profile without a window to renew the session and to let the web player hand out its token. On
 * Docker it is a Chromium in a container next to Trackhop (TRACKHOP_BROWSER_CDP), without a window:
 * the session there is still the pasted cookies, which the hidden browser carries.
 */
object BrowserEngine {
    /** Where the browser is: one started here from [exe], or one already running at [url]. */
    sealed interface Where {
        data class Local(val exe: File, val extraArgs: List<String> = emptyList()) : Where
        data class Remote(val url: String) : Where
    }

    @Volatile internal var where: Where? = null
    /** Sign-in windows: Desktop on a screen, with a browser of its own. */
    @Volatile internal var windows: Boolean = false

    val available: Boolean get() = where != null
    val canSignIn: Boolean get() = windows && where is Where.Local

    /**
     * Set once at start: on Desktop the browser found on the computer (TRACKHOP_BROWSER names another,
     * "off" none); on a server TRACKHOP_BROWSER_CDP (a Chromium next to it) or TRACKHOP_BROWSER (one
     * installed in the image), without windows. Never in the Microsoft Store's package ([officialOnly]).
     */
    fun configure(edition: Html.Edition, env: Map<String, String>, officialOnly: Boolean, headless: Boolean, os: String = System.getProperty("os.name")) {
        where = null
        windows = false
        if (officialOnly || env["TRACKHOP_BROWSER"].equals("off", ignoreCase = true)) return
        val extra = env["TRACKHOP_BROWSER_ARGS"]?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
        env["TRACKHOP_BROWSER_CDP"]?.trim()?.takeIf { it.isNotEmpty() }?.let { where = Where.Remote(it); return }
        val exe = if (edition == Html.Edition.DESKTOP) locate(env, os) else env["TRACKHOP_BROWSER"]?.let(::File)?.takeIf { it.isFile }
        if (exe != null) where = Where.Local(exe, extra)
        windows = edition == Html.Edition.DESKTOP && exe != null && !headless
    }

    /** The first browser of [candidates] that is there. */
    fun locate(env: Map<String, String>, os: String, exists: (File) -> Boolean = { it.isFile }): File? =
        candidates(env, os).map(::File).firstOrNull(exists)

    /** Where the Chromium browsers install themselves, Chrome first (the identity the services know best), then Edge. */
    fun candidates(env: Map<String, String>, os: String): List<String> {
        env["TRACKHOP_BROWSER"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return listOf(it) }
        return when {
            os.startsWith("Windows", ignoreCase = true) -> {
                val roots = listOfNotNull(env["ProgramFiles"], env["ProgramFiles(x86)"], env["LOCALAPPDATA"]).ifEmpty { listOf("C:\\Program Files", "C:\\Program Files (x86)") }
                listOf("Google\\Chrome\\Application\\chrome.exe", "Microsoft\\Edge\\Application\\msedge.exe", "BraveSoftware\\Brave-Browser\\Application\\brave.exe", "Chromium\\Application\\chrome.exe")
                    .flatMap { rel -> roots.map { "$it\\$rel" } }
            }
            os.startsWith("Mac", ignoreCase = true) -> listOf("Google Chrome", "Microsoft Edge", "Chromium", "Brave Browser").flatMap { app ->
                listOf("/Applications/$app.app/Contents/MacOS/$app", "${env["HOME"] ?: System.getProperty("user.home")}/Applications/$app.app/Contents/MacOS/$app")
            }
            else -> {
                val path = (env["PATH"] ?: "/usr/local/bin:/usr/bin:/bin").split(':').filter { it.isNotBlank() }
                listOf("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "microsoft-edge-stable", "brave-browser")
                    .flatMap { name -> path.map { "$it/$name" } } + listOf("/opt/google/chrome/chrome", "/opt/microsoft/msedge/msedge")
            }
        }
    }

    /** The browser profile of connector [id] in [dataDir] (one per account, as the app's WebView profiles). */
    fun profileDir(dataDir: File, id: String): File = File(dataDir, "browser/" + id.replace(Regex("[^A-Za-z0-9_.-]"), "_"))

    /** Signing out: the profile goes, so the next sign-in does not slip back into the old account. */
    fun forget(dataDir: File, id: String) {
        val dir = profileDir(dataDir, id)
        synchronized(lockFor(dir)) { dir.deleteRecursively() }
    }

    private val locks = ConcurrentHashMap<String, Any>()
    /** One browser per profile at a time: Chromium refuses a second one on the same profile. */
    internal fun lockFor(profile: File): Any = locks.getOrPut(profile.absolutePath) { Any() }

    /**
     * A browser on [profile]: a window showing [startUrl], or none ([headless]). A browser running
     * elsewhere ([Where.Remote]) gets a fresh context instead, forgotten when closed.
     */
    internal fun open(profile: File, headless: Boolean, startUrl: String? = null): BrowserSession = when (val w = where ?: throw IllegalStateException("no browser engine")) {
        is Where.Remote -> {
            val cdp = Cdp.connect(remoteSocket(w.url))
            val ctx = runCatching { cdp.call("Target.createBrowserContext", jsonOf("disposeOnDetach" to true)).text("browserContextId") }
                .getOrElse { cdp.close(); throw it }
            BrowserSession(cdp, null, ctx)
        }
        is Where.Local -> {
            profile.mkdirs()
            val port = File(profile, "DevToolsActivePort").apply { delete() }
            val args = launchArgs(w.exe.path, profile, headless, startUrl, w.extraArgs)
            val process = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            val deadline = System.currentTimeMillis() + 30_000
            var ws: String? = null
            while (ws == null && System.currentTimeMillis() < deadline && process.isAlive) {
                ws = runCatching { activePort(port.readText()) }.getOrNull()
                if (ws == null) Thread.sleep(200)
            }
            if (ws == null) {
                process.destroy()
                throw IllegalStateException("the browser (${w.exe.name}) did not start" + if (!process.isAlive) " (it closed at once: is it already open on this profile?)" else "")
            }
            val cdp = runCatching { Cdp.connect(ws) }.getOrElse { process.destroy(); throw it }
            BrowserSession(cdp, process, null)
        }
    }

    /** Chromium's command line: its own profile, a debugging port it picks, no first-run pages. */
    internal fun launchArgs(exe: String, profile: File, headless: Boolean, startUrl: String?, extra: List<String> = emptyList()): List<String> =
        listOf(exe, "--user-data-dir=${profile.absolutePath}", "--remote-debugging-port=0", "--no-first-run", "--no-default-browser-check", "--disable-default-apps") +
            (if (headless) listOf("--headless=new", "--mute-audio", "--window-size=1280,900") else emptyList()) + extra + listOf(startUrl ?: "about:blank")

    /** The browser's socket, from the DevToolsActivePort file it writes in its profile (port, then path). */
    internal fun activePort(text: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val port = lines.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val path = lines.getOrNull(1)?.takeIf { it.startsWith("/devtools/browser/") } ?: return null
        return "ws://127.0.0.1:$port$path"
    }

    /**
     * The socket of the browser at [url] (http://chromium:9222). Chromium answers /json/version only
     * when the Host header is an address, so the name is resolved first; the socket it names is
     * rewritten to the address and port reached.
     */
    internal fun remoteSocket(url: String): String {
        if (url.startsWith("ws://") || url.startsWith("wss://")) return url
        val u = URI(url)
        val ip = InetAddress.getByName(u.host).hostAddress.let { if (it.contains(':')) "[$it]" else it }
        val authority = "$ip:${if (u.port > 0) u.port else 9222}"
        val res = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
            .send(HttpRequest.newBuilder(URI("http://$authority/json/version")).timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString())
        val ws = Json.parseToJsonElement(res.body()).jsonObject.text("webSocketDebuggerUrl") ?: throw IllegalStateException("$url: no DevTools socket")
        return "ws://$authority" + URI(ws).rawPath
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

/** A site a web connector signs in to in the browser: its pages, its cookies, the one that says "signed in". */
internal class WebSite(
    val serviceId: String,
    val name: String,
    val loginUrl: String,
    val homeUrl: String,
    /** The cookies the connector's client sends (as the paste form keeps them). */
    val domains: List<String>,
    /** The cookie a signed-in session has, on [signedInDomain]. */
    val signedInCookie: String,
    val signedInDomain: String,
) {
    fun signedIn(cookies: List<BrowserCookie>): Boolean =
        cookies.any { it.name == signedInCookie && it.value.isNotEmpty() && WebCookieJar.under(it.domain, signedInDomain) }
}

/** The web connectors the hidden browser signs in to (phase 1); the others keep the pasted cookies. */
internal object WebSites {
    val SPOTIFY = WebSite(
        SpotifyWebServerProvider.SERVICE, "Spotify", "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F", "https://open.spotify.com/",
        listOf("spotify.com"), "sp_dc", "spotify.com",
    )
    val YTM = WebSite(
        YtmServerProvider.SERVICE, "YouTube Music", "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F", "https://music.youtube.com/",
        listOf("youtube.com", "google.com"), "SAPISID", "youtube.com",
    )
    val DEEZER = WebSite(
        DeezerWebServerProvider.SERVICE, "Deezer", "https://www.deezer.com/login", "https://www.deezer.com/",
        listOf("deezer.com"), "arl", "deezer.com",
    )
    val all = listOf(SPOTIFY, YTM, DEEZER)

    fun of(serviceId: String): WebSite? = all.firstOrNull { it.serviceId == serviceId }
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

    /**
     * The cookies of a stored `Cookie` header, for a browser that does not have them (a fresh context
     * of a browser next to Docker): on the site's [WebSite.signedInDomain] and all its hosts.
     */
    fun seed(header: String, site: WebSite): List<BrowserCookie> = header.split(';').mapNotNull { part ->
        val p = part.trim()
        val eq = p.indexOf('=')
        if (eq <= 0) return@mapNotNull null
        val name = p.substring(0, eq).trim()
        // __Host- cookies may not name a domain: the site's main host keeps them.
        val host = URI(site.homeUrl).host
        if (name.startsWith("__Host-")) BrowserCookie(name, p.substring(eq + 1), host, secure = true)
        else BrowserCookie(name, p.substring(eq + 1), "." + site.signedInDomain, secure = true)
    }
}

/**
 * One browser: its cookies (all of them, HttpOnly too, which a page's script cannot read), its tabs,
 * and pages opened on it whose network the caller reads from [Cdp.events].
 */
internal class BrowserSession(val cdp: Cdp, private val process: Process?, private val context: String?) : AutoCloseable {
    val alive: Boolean get() = !cdp.closed && (process?.isAlive ?: true)

    private fun ctx(): JsonObject = if (context != null) jsonOf("browserContextId" to context) else Cdp.EMPTY

    fun cookies(): List<BrowserCookie> = WebCookieJar.fromCdp(cdp.call("Storage.getCookies", ctx()))

    fun setCookies(cookies: List<BrowserCookie>) {
        if (cookies.isEmpty()) return
        cdp.call("Storage.setCookies", JsonObject(ctx() + ("cookies" to JsonArray(cookies.map { it.toJson() }))))
    }

    /** The browser's own user agent; without a window Chromium calls itself HeadlessChrome, which the sites turn away. */
    fun userAgent(): String = (cdp.call("Browser.getVersion").text("userAgent") ?: ServerWebHost.USER_AGENT).replace("HeadlessChrome", "Chrome")

    /** The addresses of the open tabs. */
    fun pageUrls(): List<String> = (cdp.call("Target.getTargets")["targetInfos"] as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }.filter { it.text("type") == "page" }.mapNotNull { it.text("url") }

    /** A new tab with its network reported; the session id its commands and events go with. */
    fun newPage(userAgent: String?): String {
        val target = cdp.call("Target.createTarget", JsonObject(ctx() + ("url" to JsonPrimitive("about:blank")))).text("targetId")
            ?: throw IllegalStateException("the browser opened no tab")
        val session = cdp.call("Target.attachToTarget", jsonOf("targetId" to target, "flatten" to true)).text("sessionId")
            ?: throw IllegalStateException("the browser's tab could not be reached")
        cdp.call("Network.enable", session = session)
        cdp.call("Page.enable", session = session)
        if (userAgent != null) cdp.call("Network.setUserAgentOverride", jsonOf("userAgent" to userAgent), session)
        return session
    }

    fun navigate(session: String, url: String) { cdp.call("Page.navigate", jsonOf("url" to url), session) }

    /** The body of a finished response; null when the browser no longer has it. */
    fun responseBody(session: String, requestId: String): String? = runCatching {
        val r = cdp.call("Network.getResponseBody", jsonOf("requestId" to requestId), session)
        val body = r.text("body") ?: return null
        if ((r["base64Encoded"] as? JsonPrimitive)?.booleanOrNull == true) String(java.util.Base64.getDecoder().decode(body)) else body
    }.getOrNull()

    override fun close() {
        if (context != null) runCatching { cdp.call("Target.disposeBrowserContext", jsonOf("browserContextId" to context), timeoutMs = 5_000) }
        if (process != null) {
            runCatching { cdp.call("Browser.close", timeoutMs = 5_000) }
            if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        cdp.close()
    }
}
