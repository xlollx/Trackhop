package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.OAuthProvider
import com.xlollx.songport.plugins.PluginSources
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.providers.brand
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.JobConflicts
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.SoundCloudPublic
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.SyncFilter
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.WrongSource
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/** A page this person's permissions on a shared server leave out (Permissions.kt). */
/**
 * The threads that answer the pages: up to [max] at once (a page that waits for a slow service holds
 * one), the rest queued; idle ones end after a minute. It was 8 fixed: a few slow pages and every
 * other one, /health too, waited.
 */
internal fun pagesExecutor(max: Int): java.util.concurrent.ExecutorService =
    java.util.concurrent.ThreadPoolExecutor(max, max, 60, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue())
        .apply { allowCoreThreadTimeOut(true) }

/**
 * "The server's time: 14:05 (Europe/Rome)": the clock the schedules run on. In Docker without TZ it
 * is UTC, and a sync set for 07:30 would run at another hour than the person meant.
 */
internal fun serverClock(now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): String =
    now.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")).let { at ->
        if (now.offset.totalSeconds == 0 && now.zone.normalized() is java.time.ZoneOffset) tx("web_the_servers_time_another_zone_set", at, now.zone.id)
        else tx("web_the_servers_time", at, now.zone.id)
    }

internal val NOT_ALLOWED get() = """<div class="card"><p>${th("web_this_is_not_turned_on_for")}</p><p><a href="/">${th("nav_back")}</a></p></div>"""

/** The largest request body accepted: a playlist file is far smaller. */
private const val MAX_BODY = 20_000_000

/** Headers a reverse proxy or a tunnel adds: Desktop's own window and browser never send them. */
private val PROXY_HEADERS = listOf("X-Forwarded-For", "X-Forwarded-Host", "X-Real-IP", "Forwarded", "CF-Connecting-IP", "Tailscale-User-Login")

/** Desktop's addresses that carry their own proof (a code, a token, a secret address), only bring its window up, or say nothing private: never asked for the browser Trackhop opened ([LocalOwner]). */
private fun ownProof(path: List<String>): Boolean = path.size == 1 && (path[0] in setOf("unlock", "show", "callback") || path[0] in Pwa.files) ||
    path.size >= 2 && path[0] == "api" && path[1] == "v1" || path.size == 2 && path[0] == "cal"

/**
 * True when a POST comes from this server's own pages: its Origin is the address the browser used
 * (Host) or [baseUrl] (SONGPORT_URL, for a reverse proxy that rewrites Host). "Origin: null" is
 * refused. Without an Origin (older browsers), the fetch metadata or the Referer decide; with none of
 * them it is not a browser's cross-site form, and the password is still asked.
 */
internal fun sameOrigin(header: (String) -> String?, baseUrl: String): Boolean {
    fun hostOf(url: String) = url.substringAfter("://", "").substringBefore('/').lowercase()
    val allowed = setOfNotNull(header("Host")?.lowercase(), hostOf(baseUrl).ifEmpty { null })
    header("Origin")?.let { return hostOf(it) in allowed }
    header("Sec-Fetch-Site")?.let { return it == "same-origin" || it == "none" }
    header("Referer")?.let { return hostOf(it) in allowed }
    return true
}

/**
 * True when [host] (a Host header, with or without its port) is a name a web page cannot point at
 * this server through DNS rebinding: an IP address, localhost, a name without dots (the container's,
 * the NAS's), a name of a local domain (.local, .lan, .home.arpa, .internal), or one of [extra].
 * No Host at all is not a browser's request.
 */
internal fun localName(host: String?, extra: Set<String> = emptySet()): Boolean {
    val h = host?.trim()?.lowercase() ?: return true
    val name = (if (h.startsWith("[")) h.substringBefore(']') + "]" else h.substringBefore(':')).trimEnd('.')
    if (name.isEmpty()) return true
    if (name.startsWith("[")) return name.drop(1).dropLast(1).let { it.isNotEmpty() && it.all { c -> c.isDigit() || c in "abcdef:." } }
    if (Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(name)) return true
    return '.' !in name || name == "localhost" || listOf(".localhost", ".local", ".lan", ".home.arpa", ".internal").any { name.endsWith(it) } ||
        extra.any { it.trim().lowercase().substringBefore(':').trimEnd('.') == name }
}

/**
 * The web interface: services, syncs, runs and the log, as plain pages and forms. Served by the
 * JDK's own HTTP server; with SONGPORT_PASSWORD every page asks for it (HTTP basic auth).
 */
class Web(
    internal val env: ServerEnv,
    internal val runner: Runner,
    private val auth: Auth,
    private val password: String?,
    internal val version: String,
    internal val edition: Html.Edition = Html.Edition.SERVER,
    /** Desktop: stops the app (the page's "Quit" button). */
    private val onQuit: (() -> Unit)? = null,
    /** Desktop: brings its window up (a second start asks the running one). */
    private val onShow: (() -> Unit)? = null,
    /** Several people on one server (MultiUser.kt): whose pages these are; null on a single-user one. */
    internal val account: Html.Account? = null,
    /**
     * Several people: the data volume shared by everyone, which this user's folders (a backup's) may
     * not point into except their own part. Null for the admin and on a single-user server.
     */
    internal val sharedRoot: java.io.File? = null,
    /** SONGPORT_USER: the only user name the sign-in takes with [password]; null, any name. */
    private val user: String? = null,
) {
    /** The services' playlists read a moment ago, while someone chooses one (PlaylistShelf.kt). */
    internal val shelf = PlaylistShelf()

    /** The playlists read whole for a sync's Matches (MatchViewWeb.kt). */
    internal val matchReads = MatchReads()

    /** Jellyfin Quick Connect codes waiting for their approval (AccountsWeb.kt). */
    internal val quickConnects = QuickConnects()
    internal val signInDrafts = SignInDrafts()

    /** Back to [p]'s page with [error], its sign-in form filled in again with [draft] ([SignInDrafts]). */
    internal fun signInAgain(ex: HttpExchange, p: MusicProvider, error: String, draft: SignInDraft) =
        redirect(ex, "/connectors/${q(p.id)}?err=${q(error)}" + if (draft == SignInDraft.NONE) "" else "&again=${signInDrafts.put(p.id, draft)}")

    /** The AI assistants' sign-in (OAuth.kt); its client key lives at the data volume's root. */
    internal val oauth = OAuth(env, edition == Html.Edition.DESKTOP, sharedRoot ?: env.dataDir)

    /** Who allows an assistant on the consent page: the signed-in person of a shared server, SONGPORT_USER, or "you". */
    internal val signedInName: String get() = account?.name ?: user ?: "you"

    /** Plex "Sign in with Plex" PINs waiting for their approval (PlexSignInWeb.kt). */
    internal val plexSignIns = PlexSignIns()

    /** The addresses a desktop install answers to; null (a server) answers to any. */
    @Volatile private var localHosts: Set<String>? = null

    /**
     * A server without a password that the network can reach (not Desktop, which answers this
     * computer only): anyone there opens its pages. It does not hand out the sign-ins, sealed or not.
     */
    internal val unprotected: Boolean get() = password == null && localHosts == null && account == null

    /** False on Desktop for a browser Trackhop did not open itself (LocalOwner): another user or program of the computer. */
    internal fun ownerHere(r: Req): Boolean = localHosts == null || LocalOwner.isOwner(r.ex.requestHeaders["Cookie"])

    /** Without a password: the names this server answers to besides IP addresses and local ones (SONGPORT_URL's host, SONGPORT_HOSTS). */
    @Volatile internal var extraHosts: Set<String> = emptySet()

    /**
     * Serves the pages on [port] (0: any free port, for tests); returns the running server.
     * [loopbackOnly] (desktop): listens on 127.0.0.1 only and answers only requests addressed to it
     * by that name or as localhost, so a web page that points its own domain at 127.0.0.1 (DNS
     * rebinding) cannot reach it.
     */
    fun start(port: Int, loopbackOnly: Boolean = false): HttpServer {
        val address = if (loopbackOnly) InetSocketAddress(InetAddress.getLoopbackAddress(), port) else InetSocketAddress(port)
        val server = HttpServer.create(address, 0)
        if (loopbackOnly) server.address.port.let { p -> localHosts = setOf("127.0.0.1:$p", "localhost:$p") }
        server.executor = pagesExecutor(32)
        server.createContext("/", handler())
        server.start()
        env.log("web", "listening on port ${server.address.port}, reachable as ${env.baseUrl}")
        return server
    }

    /** Every request, answered and closed: what [start] serves, and what a shared server hands each user's requests to. */
    fun handler(): HttpHandler = HttpHandler { ex ->
        Texts.speaking.set(Language.page(env, ex.requestHeaders.getFirst("Accept-Language")))
        try {
            handle(ex)
        } catch (e: Throwable) {
            // An Error too (memory finished, a stack overflowed): Desktop goes on after it, so the page and the log say it.
            env.log("web", "${ex.requestMethod} ${ex.requestURI.path}: ${e.javaClass.simpleName}: ${e.message}")
            runCatching { send(ex, 500, errorPage(500, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")) }
        } finally {
            Texts.speaking.set(null)
            ex.close()
        }
    }

    /** True when this server's API would take [header] from [from]: its token, the command line's key, or the key of one of its group mailboxes. */
    fun acceptsApi(header: String?, from: InetAddress?): Boolean = calendarIs(header) || env.may(Permissions.API) && (LocalKey.matches(header, from) || Api.authorized(env, header) ||
        Api.listKeyMatches(env, header) || GroupMailboxes.capabilityOf(header)?.let { GroupMailboxes.knows(env, it) } == true ||
        // An assistant's OAuth token (or code, refresh token, internal key) this person's Trackhop gave: a shared server routes by it.
        oauth.knows(header))

    /** A shared server asking whose calendar address it is ("Calendar <token>", never a request's own header). */
    private fun calendarIs(header: String?): Boolean =
        Features.v2 && header?.startsWith(ServerCalendar.HEADER) == true && ServerCalendar.matches(env, header.removePrefix(ServerCalendar.HEADER))

    // ------------------------------------------------------------------ plumbing

    internal class Req(
        val ex: HttpExchange, val method: String, val path: List<String>, val query: Map<String, String>, val form: Map<String, String>,
        /** Uploaded files (multipart forms): field name to file name and content. */
        val files: Map<String, Multipart.File> = emptyMap(),
        /** The urlencoded form as sent, with repeated names (several ticked checkboxes). */
        val rawForm: List<Pair<String, String>> = emptyList(),
        /** The set-up brought back in (ConfigWeb.kt), read already. */
        val setUp: SetUpForm? = null,
    )

    private fun handle(ex: HttpExchange) {
        // An encrypted set-up waiting for its password or its confirmation does not outlive its minutes (ConfigWeb.kt).
        Pending.expire()
        // Split as sent, then each piece decoded once: "%2F" stays inside its piece, "%252F" is never a "/".
        val path = ex.requestURI.rawPath.trim('/').split('/').filter { it.isNotEmpty() }.map { decode(it) }.let { p ->
            // Behind a sub-path (SONGPORT_URL=https://host/trackhop): a proxy that keeps the prefix is fine too.
            if (prefixSegments.isNotEmpty() && p.take(prefixSegments.size) == prefixSegments) p.drop(prefixSegments.size) else p
        }
        // Health checks (Docker, a reverse proxy) need no password.
        localHosts?.let { hosts ->
            val host = ex.requestHeaders.getFirst("Host")?.lowercase()
            // Desktop's public address (a tunnel to this computer): the assistants' sign-in and /mcp only.
            val publicOk = host != null && host == oauth.publicHost() && oauthPublicPath(path)
            if (host !in hosts && !publicOk) return send(ex, 403, "Unknown host", "text/plain")
            // A tunnel or proxy that names this computer's own address still says it forwarded the request: the same paths only.
            if (!oauthPublicPath(path) && PROXY_HEADERS.any { ex.requestHeaders.getFirst(it) != null }) return send(ex, 403, "Trackhop Desktop's pages answer this computer only.", "text/plain")
            // One that adds nothing (nginx with proxy_pass alone) looks like a browser of this computer. With a public address
            // something does lead here from outside: the other pages open only where Trackhop itself opened them.
            if (oauth.publicUrl() != null && !oauthPublicPath(path) && !ownProof(path) && !LocalOwner.isOwner(ex.requestHeaders["Cookie"])) {
                val here = if (ex.requestMethod.uppercase() == "GET") "/" + ex.requestURI.rawPath.trimStart('/') + (ex.requestURI.rawQuery?.let { "?$it" } ?: "") else "/"
                // Back from a service's sign-in, or from a link on another site, the browser leaves the cookie out (SameSite=Strict):
                // the page leads on to the same address by itself, once, and with the cookie it opens.
                if (ex.requestHeaders.getFirst("Sec-Fetch-Site") == "cross-site") ex.responseHeaders.add("Refresh", "0; url=$here")
                return sendSignInEnded(ex, tx("web_open_trackhop_from_its_icon"), "${tx("web_this_trackhop_has_a_public_address")} " +
                    tx("web_use_its_icon_or_open_trackhop"), here, tx("browser_http_continue"), 403)
            }
        }
        // Inside the iPhone app the pages are for its own window only: any other app of the phone could ask for them. A
        // sign-in that came back in the system's browser goes on to the app, which opens /callback itself.
        Auth.appRedirect?.let { app ->
            if (path != listOf("unlock") && !LocalOwner.isOwner(ex.requestHeaders["Cookie"])) {
                if (path != listOf("callback")) return send(ex, 403, "Trackhop's own window only", "text/plain")
                ex.responseHeaders.set("Location", app + (ex.requestURI.rawQuery?.let { "?$it" } ?: ""))
                return ex.sendResponseHeaders(302, -1)
            }
        }
        // "ok" as always; 503 only when the minute loop has stopped turning (Runner.lastTick): the
        // pages still answer, but nothing scheduled would run until a restart.
        if (path == listOf("health")) return if (runner.schedulerHealthy()) send(ex, 200, "ok", "text/plain")
            else send(ex, 503, "scheduler stalled: no turn of the minute loop since ${runner.lastTick?.let { java.time.Instant.ofEpochMilli(it) }}", "text/plain")
        // The installable app's manifest, icons and service worker (Pwa.kt): nothing private, and the
        // browser fetches them on its own, without the password.
        if (path.size == 1 && path[0] in Pwa.files && ex.requestMethod.uppercase() == "GET") {
            val (bytes0, type) = Pwa.file(path[0]) ?: return send(ex, 404, "Not found", "text/plain")
            ex.responseHeaders.set("Content-Type", type)
            val bytes = if (type.startsWith("image/") || urlPrefix.isEmpty()) bytes0 else String(bytes0, Charsets.UTF_8).replace("\"/", "\"$urlPrefix/").replace("href=\"/\"", "href=\"$urlPrefix/\"").toByteArray()
            ex.responseHeaders.set("Cache-Control", if (path[0] == "sw.js") "no-cache" else "max-age=86400")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            return ex.responseBody.use { it.write(bytes) }
        }
        // The concerts' calendar (AlertsWeb.kt): a calendar app cannot sign in, the secret is in the address.
        if (Features.v2 && path.size == 2 && path[0] == "cal" && ex.requestMethod.uppercase() == "GET") {
            if (!ServerCalendar.matches(env, ServerCalendar.tokenOf(path[1]))) return send(ex, 404, "Not found", "text/plain")
            return send(ex, 200, ServerCalendar.ics(env), "text/calendar")
        }
        // The API has its own token (Tools › API) instead of the page's password, and no cookies to forge.
        // Nor does it speak the browser's language: its answers read the same whoever asks.
        if (path.size >= 2 && path[0] == "api" && path[1] == "v1" || path == listOf("mcp")) Texts.speaking.set(null)
        if (path.size >= 2 && path[0] == "api" && path[1] == "v1") return api(ex, ex.requestMethod.uppercase(), path, parseForm(ex.requestURI.rawQuery ?: ""))
        // The MCP tools for AI assistants (McpWeb.kt): the API's token too, or an assistant's OAuth sign-in.
        if (path == listOf("mcp")) return mcp(ex)
        // That sign-in's metadata, registration and token endpoints (OAuthWeb.kt): they carry their own proof.
        if (oauthOpenPath(path)) return oauthOpen(ex, path)
        // The pages of a server without a password answer only to the names a home network uses: a web
        // page pointing its own domain at this server (DNS rebinding) is refused. The API above has its token.
        if (password == null && localHosts == null && account == null && !localName(ex.requestHeaders.getFirst("Host"), extraHosts)) {
            return send(ex, 403, "Unknown host. Without SONGPORT_PASSWORD, Trackhop answers only to an IP address, localhost or a local name: set SONGPORT_PASSWORD, or add this name to SONGPORT_HOSTS.", "text/plain")
        }
        // After too many wrong passwords not even the right one is looked at for a while: said, and for how long.
        passwordWaitMs(ex).takeIf { it > 0 }?.let { wait ->
            ex.responseHeaders.set("Retry-After", ((wait + 999) / 1000).toString())
            return sendSignInEnded(ex, tx("web_too_many_wrong_passwords_wait", MultiUser.waitText(wait)), tx("web_then_try_again_until_then_not"), "/", tx("ai_nano_retry"), 429)
        }
        if (!authorized(ex)) {
            ex.responseHeaders.add("WWW-Authenticate", "Basic realm=\"Trackhop\", charset=\"UTF-8\"")
            return sendSignInEnded(ex, tx("web_password_required"), tx("web_trackhop_did_not_get_your_password"), "/", tx("ai_nano_retry"))
        }
        val method = ex.requestMethod.uppercase()
        // A form posted from another site is refused: every change comes from these pages.
        if (method == "POST" && !sameOrigin({ ex.requestHeaders.getFirst(it) }, env.baseUrl)) return otherOrigin(ex)
        val type = ex.requestHeaders.getFirst("Content-Type").orEmpty()
        // A playlist file goes to disk as it arrives, never whole into memory (#67): a library can be big.
        if (method == "POST" && path == listOf("files") && type.startsWith("multipart/form-data")) return uploadToDisk(ex, type)
        // A listening history export: big too (Discover › Lifetime stats).
        if (method == "POST" && path == listOf("tools", "lifetime") && type.startsWith("multipart/form-data")) return lifetimeUpload(ex, type)
        // An exported chat: read as it arrives, kept nowhere (Tools › Songs from a text).
        if (method == "POST" && path == listOf("tools", "chat") && type.startsWith("multipart/form-data")) return chatUpload(ex, type)
        // A browser's recording of a site, for a service made by the user: read as it arrives, never on disk (DiyWeb.kt).
        if (method == "POST" && type.startsWith("multipart/form-data") && diyUpload(ex, path, type)) return
        // A set-up holds every File playlist, so it has a limit of its own, and goes through the disk too.
        val setUp = if (method == "POST" && path == listOf("tools", "config") && type.startsWith("multipart/form-data")) setUpUpload(ex, type) ?: return else null
        val bytes = if (method == "POST" && setUp == null) ex.requestBody.readNBytes(MAX_BODY + 1) else ByteArray(0)
        if (bytes.size > MAX_BODY) return send(ex, 413, page(tx("web_too_large"), "<p>${th("web_files_up_to_mb", MAX_BODY / 1_000_000)}</p>"))
        val parts = if (setUp == null && type.startsWith("multipart/form-data")) Multipart.parse(type, bytes) else null
        val raw = if (method == "POST" && setUp == null && parts == null) NewSyncForm.settled(parsePairs(String(bytes, StandardCharsets.UTF_8))) else emptyList()
        val form = setUp?.fields ?: parts?.fields ?: raw.toMap()
        val r = Req(ex, method, path, parseForm(ex.requestURI.rawQuery ?: ""), form, parts?.files.orEmpty(), raw, setUp)
        currentPath.set(path.joinToString("/"))
        Look.current.set(Look.style(env))
        // An account, a file or a playlist changed from these pages: what was read before is read again.
        if (method == "POST" && path.firstOrNull() in setOf("connectors", "files", "playlists", "tools")) shelf.clear()
        when {
            path.isEmpty() -> home(r)
            path == listOf("style.css") -> send(ex, 200, Html.CSS, "text/css")
            // Hopback's story: its script, style and font (HopbackStory).
            path.size == 2 && path[0] == "hopback" && method == "GET" -> HopbackStory.sendAsset(this, ex, path[1])
            path == listOf("log") -> log(r)
            path == listOf("callback") -> callback(r)
            path == listOf("quit") && onQuit != null && method == "POST" -> quit(r, onQuit)
            path == listOf("show") && onShow != null && method == "POST" -> { onShow(); send(ex, 200, "ok", "text/plain") }
            // Desktop: the window or the browser Trackhop opened itself, made the owner's for this run (LocalOwner).
            path == listOf("unlock") && localHosts != null && method == "GET" -> {
                LocalOwner.redeem(r.query["c"])?.let { ex.responseHeaders.add("Set-Cookie", it) }
                redirect(ex, "/")
            }
            path[0] == "connectors" -> connectors(r, path.drop(1))
            // An assistant asking to be allowed (OAuthWeb.kt), after the page's own sign-in.
            path.size == 2 && path[0] == "oauth" && path[1] in setOf("authorize", "wait") -> oauthAuthorize(r)
            // Before files/<name>: the playlist files all end in .csv, so "try" is never one.
            path == listOf("files", "try") && method == "POST" -> tryPatterns(r)
            path == listOf("files", "bulk") && method == "POST" -> bulkFiles(r)
            path == listOf("files", "text") && method == "POST" -> pasteText(r)
            path == listOf("files", "stars") && method == "POST" -> libraryStars(r)
            path == listOf("files", "library") && method == "GET" -> libraryPage(r)
            path == listOf("files", "watched") -> if (method == "POST") watchedFolderGo(r) else watchedFilePage(r)
            path == listOf("files", "update") -> if (method == "POST") fileUpdateGo(r) else fileUpdatePage(r)
            path == listOf("files", "library") && method == "POST" -> libraryAdd(r)
            path == listOf("files", "library", "filter") && method == "POST" -> libraryFilter(r)
            path.size == 2 && path[0] == "files" && method == "GET" -> download(r, path[1])
            path.size == 2 && path[0] == "files" && method == "POST" -> fileAction(r, path[1])
            path == listOf("files") && method == "POST" -> upload(r)
            path == listOf("discover") -> discoverPage(r)
            path[0] == "tools" -> tools(r, path.drop(1))
            path == listOf("folder") -> folderPick(r)
            path == listOf("settings") -> settingsPage(r)
            path == listOf("settings", "reset") && edition == Html.Edition.DESKTOP -> resetPage(r)
            path == listOf("settings", "notifications") -> notificationsPage(r)
            path == listOf("notifications") -> notificationHistoryPage(r)
            path == listOf("settings", "schedules") -> schedulesPage(r)
            path == listOf("settings", "profiles") -> profilesPage(r)
            path == listOf("settings", "blocklist") -> blocklistPage(r)
            path == listOf("settings", "plugins") && com.xlollx.songport.plugins.PluginsSwitch.shown -> pluginsPage(r)
            path.take(3) == listOf("settings", "plugins", "community") && communityPages(r, path.drop(3)) -> Unit
            path == listOf("settings", "whats-new") -> whatsNewPage(r)
            path.take(2) == listOf("settings", "howto") && path.size <= 3 -> howToPage(r, path.getOrNull(2))
            path == listOf("welcome") && method == "POST" -> welcomeAction(r)
            path == listOf("tofix") -> toFixPage(r)
            path == listOf("playlists", "news") -> playlistNewsPage(r)
            path[0] == "playlists" -> playlists(r, path.drop(1))
            path.size == 3 && path[0] == "cover" && method == "GET" -> smallCover(r, path[1], path[2])
            path[0] == "syncs" -> syncs(r, path.drop(1))
            // Multi syncs: one playlist on several services (MultiWeb.kt).
            path[0] == "multi" -> multiPages(r, path.drop(1))
            else -> send(ex, 404, errorPage(404))
        }
    }

    /** Wrong passwords, per client and account, with a wait that grows (LoginLimit.kt, #17). */
    private val failures = LoginLimit()

    /** How long the password that came with this request is not looked at, right or wrong; 0 when none came. */
    private fun passwordWaitMs(ex: HttpExchange): Long {
        val pw = password ?: return 0
        if (ex.requestHeaders.getFirst("Authorization")?.startsWith("Basic ") != true) return 0
        return failures.waitMs(KnownBrowser.client(ex, pw, user.orEmpty()), user.orEmpty())
    }

    private fun authorized(ex: HttpExchange): Boolean {
        val pw = password ?: return true
        val header = ex.requestHeaders.getFirst("Authorization") ?: return false
        if (!header.startsWith("Basic ")) return false
        val account = user.orEmpty()
        // A browser that signed in before has its own count: a guesser on the same address does not keep it waiting.
        val client = KnownBrowser.client(ex, pw, account)
        if (failures.waitMs(client, account) > 0) return false
        val decoded = runCatching { String(Base64.getDecoder().decode(header.substring(6)), StandardCharsets.UTF_8) }.getOrNull() ?: return false
        val given = decoded.substringAfter(':', "")
        val nameOk = user == null || decoded.substringBefore(':').trim().equals(user, ignoreCase = true)
        val ok = MessageDigest.isEqual(given.toByteArray(), pw.toByteArray()) && nameOk
        if (ok) {
            failures.succeeded(client, account)
            KnownBrowser.issue(ex, pw, account, env.baseUrl.startsWith("https://"))?.let { ex.responseHeaders.add("Set-Cookie", it) }
        } else failures.failed(client, account, decoded)
        return ok
    }


    private fun decode(s: String) = URLDecoder.decode(s, StandardCharsets.UTF_8)

    internal fun parsePairs(body: String): List<Pair<String, String>> = body.split('&').filter { it.isNotEmpty() }.map {
        decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
    }

    private fun parseForm(body: String): Map<String, String> = parsePairs(body).toMap()

    internal fun send(ex: HttpExchange, code: Int, body: String, type: String = "text/html") {
        val bytes = (if (type == "text/html") withPrefix(body) else body).toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "$type; charset=utf-8")
        ex.responseHeaders.set("Cache-Control", "no-store")
        ex.responseHeaders.set("X-Frame-Options", "DENY")
        // Not "no-referrer": with it browsers send "Origin: null" on this page's own forms, which
        // [sameOrigin] must refuse. "same-origin" still tells other sites nothing.
        ex.responseHeaders.set("Referrer-Policy", "same-origin")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    /** A download that is not text (a .zip): the same headers as [send], without a charset. */
    internal fun sendBytes(ex: HttpExchange, code: Int, bytes: ByteArray, type: String, cache: String = "no-store") = sendStream(ex, code, bytes.inputStream(), bytes.size.toLong(), type, cache)

    /** A download made on disk, deleted once sent. */
    internal fun sendFile(ex: HttpExchange, file: java.io.File, type: String) = try { sendStream(ex, 200, file.inputStream(), file.length(), type) } finally { file.delete() }

    private fun sendStream(ex: HttpExchange, code: Int, from: java.io.InputStream, size: Long, type: String, cache: String = "no-store") = from.use { s ->
        ex.responseHeaders.set("Content-Type", type)
        ex.responseHeaders.set("Cache-Control", cache)
        ex.responseHeaders.set("X-Frame-Options", "DENY")
        ex.responseHeaders.set("Referrer-Policy", "same-origin")
        ex.sendResponseHeaders(code, size)
        ex.responseBody.use { s.copyTo(it, 64 * 1024) }
        Unit
    }

    /**
     * A 401: [plain] for scripts, as always; for a browser a small page with a way on, since an app on an
     * iPhone's home screen has no address bar and no Back to leave a bare line of text. Its style is its own:
     * asking for /style.css would ask for the password again.
     */
    internal fun sendSignInEnded(ex: HttpExchange, plain: String, text: String, href: String, label: String, code: Int = 401) {
        if (ex.requestHeaders.getFirst("Accept")?.contains("text/html") != true) return send(ex, code, plain, "text/plain")
        send(ex, code, """<!doctype html><html lang="${Language.tag}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>${h(plain)} · Trackhop</title></head>
<body style="font:16px/1.5 system-ui,sans-serif;background:#09090A;color:#EEEBE5;margin:0;padding:24px"><h1 style="font-size:24px">${h(plain)}</h1><p>${h(text)}</p>
<p><a href="${h(href)}" style="display:inline-block;padding:12px 20px;border-radius:22px;background:#E9C27A;color:#241904;text-decoration:none;font-weight:600">${h(label)}</a></p></body></html>""")
    }

    internal fun redirect(ex: HttpExchange, to: String, code: Int = 303) {
        ex.responseHeaders.set("Location", subPath.location(to))
        ex.sendResponseHeaders(code, -1)
    }

    /** The path of SONGPORT_URL ("/trackhop"), or "" when Trackhop is at the root of its address. */
    private val subPath: SubPath get() = SubPath(env.baseUrl)
    private val urlPrefix: String get() = subPath.prefix
    private val prefixSegments: List<String> get() = urlPrefix.split('/').filter { it.isNotEmpty() }

    /** Root-relative links, forms and images of a page get the sub-path in front. */
    internal fun withPrefix(html: String): String = subPath.html(html)

    /** "Trackhop server" or "Trackhop Desktop". */
    internal val productName: String get() = edition.product

    internal fun page(title: String, body: String, refresh: Int? = null, wide: Boolean = false, heading: String? = null, buttons: String = "", /** Where Back leads when it is not the level above: to a form with what was typed in it. */ back: String? = null, line: String = "") =
        Html.page(title, if (env.store.data.settings.helpButtons) body else Help.without(body), version, refresh, edition, currentPath.get().orEmpty(), account, theme = Theme.of(env), look = Look.attrs(env), banner = updateBanner() + line + storageBanner() + offlineBanner(), wide = wide, heading = heading, buttons = if (env.store.data.settings.helpButtons) buttons else Help.without(buttons), back = back)

    /** A change that did not come from these pages ([sameOrigin]): refused, and a browser is told why. */
    private fun otherOrigin(ex: HttpExchange) {
        val header = { name: String -> ex.requestHeaders.getFirst(name) }
        if (!OriginRefused.isPage(header)) return send(ex, 403, OriginRefused.PLAIN, "text/plain")
        val (title, body) = OriginRefused.page(header, env.baseUrl, env)
        send(ex, 403, page(title, body))
    }

    /**
     * A friendly error page, in the server's language: what happened in plain words and where to go
     * from here (home; for an error of ours, the log too). The technical detail, if any, stays folded
     * away for whoever wants it, and in the log.
     */
    internal fun errorPage(code: Int, detail: String? = null): String {
        val missing = code == 404
        val title = env.text(if (missing) "web_err_404_title" else "web_err_500_title")
        val text = env.text(if (missing) "web_err_404_text" else "web_err_500_text")
        val log = if (missing) "" else """ <a class="button secondary" href="/log">${h(env.text("web_err_log"))}</a>"""
        val more = detail?.takeIf { it.isNotBlank() }?.let {
            """<details style="margin-top:18px;text-align:left"><summary>${h(env.text("web_err_details"))}</summary><pre style="white-space:pre-wrap">${h(it)}</pre></details>"""
        }.orEmpty()
        return page(title, """<div class="card" style="text-align:center;padding:32px 20px">
<p style="font-size:56px;font-weight:800;line-height:1;margin:0 0 8px" aria-hidden="true">$code</p>
<p style="margin:0 0 20px">${h(text)}</p>
<p><a class="button" href="/">${h(env.text("web_err_home"))}</a>$log</p>$more</div>""")
    }

    /** The path being answered, for the header's current tab. */
    private val currentPath = ThreadLocal<String>()

    /** A service's mark, as the app shows it. */
    internal fun logo(id: String, size: Int = 32): String {
        val p = Providers.byId(id)
        val ring = com.xlollx.songport.data.AccountColors.hex(env.store.data.settings.connectorColors[p?.id ?: id])
        return Html.logo(p?.serviceId ?: id, p?.brandColor, p?.label(env) ?: id, size, ring)
    }

    private fun quit(r: Req, stop: () -> Unit) {
        send(r.ex, 200, page(tx("web_trackhop_has_stopped"), """<p>${th("web_scheduled_syncs_wait_until_you_open")}</p>"""))
        // After the answer has left: stopping closes this server.
        Thread { Thread.sleep(300); stop() }.apply { isDaemon = false }.start()
    }

    internal fun notice(r: Req): String =
        (r.query["ok"]?.let { """<div class="card ok">${h(it).replace("\n", "<br>")}${if (r.query["fix"] == "backups") """<p><a class="button" href="/tools/backup#automatic">${th("web_choose_when_and_where")}</a></p>""" else ""}</div>""" } ?: "") +
            (r.query["err"]?.let {
                """<div class="card err">${h(it)}""" +
                    (if (r.query["fix"] == "google-test-users") """<p><a class="button" href="${h(com.xlollx.songport.providers.GoogleSignIn.chooseAccount(com.xlollx.songport.providers.GoogleSignIn.audienceUrl(r.query["project"]?.takeIf { p -> p.all(Char::isDigit) }?.let { p -> "$p-" })))}" target="_blank" rel="noopener">${th("web_open_googles_audience_page")}</a></p>""" else "") + "</div>"
            } ?: "")

    internal fun q(s: String) = java.net.URLEncoder.encode(s, StandardCharsets.UTF_8)

    // ------------------------------------------------------------------ home: the syncs

    private fun home(r: Req) {
        // Or asked for: Settings › Show the introduction again.
        if (Welcome.due(env) || r.query["welcome"] != null) return welcomePage(r)
        val jobs = env.store.data.jobs
        val running = SyncState.running.value
        val connected = Providers.connectors().filter { it.isConnected(env) || !it.requiresAuth }
        val body = StringBuilder(notice(r))
        // Find and filter as in the app: a search (genre:metal asks for exactly that tag) and chips for
        // the favourites, the labels and the tags. The starred syncs come first.
        val listedIds = com.xlollx.songport.shared.Nway.listedSyncs(env.store.data).mapTo(HashSet()) { it.id }
        val listed = jobs.filter { it.id in listedIds }
        val standsFor = standsFor(env.store.data)
        val filter = homeFilter(r.query).pruned(listed, standsFor)
        val find = finder(listed, standsFor, running.keys, filter)
        val lastRun = jobs.maxOfOrNull { it.lastRunEpoch } ?: 0
        // As the app counts them: a multi sync is one.
        val listedCount = listed.size
        body.append(
            """<div class="hero"><h2>${th("web_your_playlists_everywhere")}</h2>${if (listed.isEmpty()) "" else statusLine(listed, standsFor, running.keys, filter, lastRun)}<p class="muted${if (listed.isEmpty()) "" else " wd"}">${thp("stats_n_syncs", listedCount, listedCount)}<span class="more"> · ${thp("sched_services", connected.size, connected.size)}${if (lastRun > 0) " · ${th("status_last", h(Html.date(lastRun)))}" else ""}</span></p>
<div class="actions">${if (jobs.any { it.enabled }) Html.postButton("/syncs/all", if (running.isNotEmpty()) tx("running") else tx("sync_all")) else ""}${allButtons()} ${PhoneLook.homeLinks(find.startsWith("<form"), if (jobs.isEmpty() || r.query["select"] == "1") "" else listMenu(homeLink(filter)))}<a class="hero-link" href="/tools/stats">${th("stats_hero_link")} ›</a>${com.xlollx.songport.sync.ToFix.count(env.store.data).takeIf { it > 0 }?.let { """ <a class="hero-link wd" href="/tofix">${th("web_to_fix", it)} ›</a>""" } ?: ""}</div></div>""",
        )
        if (connected.size < 1) {
            body.append("""<div class="card${if (jobs.isEmpty()) " wd" else ""}">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        }
        val side = homeSide()
        body.append("""<div class="dash${if (side.isEmpty()) " no-side" else if (HomeSide.place(env) == HomeSide.RIGHT) " side-right" else ""}"><div class="dash-main">""")
        body.append("""<p class="actions new-syncs"><a class="button" href="/syncs/new">${th("new_sync")}</a> ${if (env.may(Permissions.RADIO)) """<a class="button secondary" href="/syncs/radio">${th("web_new_radio_sync", RADIO_ICON)}</a> """ else ""}<a class="button secondary" href="/syncs/shazam">${th("web_new_shazam_sync", SHAZAM_ICON)}</a></p>${PhoneLook.newSync(env.may(Permissions.RADIO)) { env.text(it) }}""")
        if (jobs.isEmpty()) body.append("""<p class="muted wd">${th("web_no_syncs_yet")}</p>${PhoneLook.empty(connected.isEmpty()) { env.text(it) }}""")
        // Many syncs reaching one service at once (issue #56): said once, until the group changes.
        body.append(crowdCard())
        body.append(sessionEndedCards())
        body.append(playlistCheckOffer())
        body.append(interruptedCards("/"))
        body.append(pausedForUndoCards())
        body.append(find)
        // A multi sync is one card, standing on its source's sync; its other syncs are behind it (as the app's list).
        val anchors = com.xlollx.songport.shared.Nway.anchors(env.store.data)
        val shown = Labels.favoritesFirst(filter.select(listed, countedRuns(), running.keys, env.store.data.settings.labels, standsFor) { label(it) }, env.store.data.settings.favoritesOnTop)
        // "Up to date", checked in the background: the next load (or the refresh while syncing) shows it.
        FreshnessServer.refresh(env, shown)
        multiWithoutSource().forEach { body.append(multiCardWithoutSource(it)) }
        if (listed.isNotEmpty() && shown.isEmpty()) body.append("""<p class="muted">${th("web_no_sync_matches_show_them_all", """<a href="/">""")}</p>""")
        // Several syncs at once: "Select" ticks them (plain links and a form, no JavaScript needed).
        val selecting = r.query["select"] == "1"
        if (filter.isActive && shown.isNotEmpty()) body.append("""<p class="muted ph shown">${h(tp("filter_shown", listed.size, shown.size, listed.size))} <a href="/">${th("filter_clear")}</a></p>""")
        if (shown.isNotEmpty()) body.append(bulkSyncsBar(homeLink(filter), shown.size, selecting))
        val tickAll = selecting && r.query["all"] == "1"
        val view = cardView(env)
        val home = homeLink(filter)
        if (view.tiles) body.append("""<div class="tiles">""")
        for (job in shown) body.append(anchors[job.id]?.let { multiCard(it, view, home) } ?: jobCard(job, running.containsKey(job.id), view, home, if (selecting) bulkSyncTick(job, tickAll || r.query["pick"] == job.id) else ""))
        if (view.tiles) body.append("</div>")
        body.append("</div>").append(side).append("</div>").append(whatsNewSheet())
        val buttons = PhoneLook.homeButtons(
            jobs.any { it.enabled }, running.isNotEmpty(), com.xlollx.songport.notify.NotifyHistory.let { it.unread(it.of(env).entries.value) },
            Html.supportMenu("""<span class="sr">${th("web_support")}</span>${PhoneLook.icon("cup")}"""),
        )
        send(r.ex, 200, page(tx("tab_syncs"), body.toString(), refresh = if (running.isNotEmpty()) 5 else null, wide = side.isNotEmpty(), buttons = buttons, line = iphoneLine()))
    }

    internal fun label(id: String): String = Providers.byId(id)?.label(env) ?: id

    private fun jobCard(job: SyncJob, isRunning: Boolean, view: CardView, home: String, tick: String = ""): String {
        val last = job.lastReportId?.let { env.store.report(it) }
        val stopped = pausedOnPhone(job)
        val status = when {
            isRunning -> progressText(job.id)
            stopped != null -> """<span>${pausedSaid(stopped)}</span>"""
            last == null -> """<span class="muted">${th("last_run_never")}</span>"""
            // Turned off, it asks for nothing: how it ended, without the alarm.
            last.error != null && !job.enabled -> """<span class="muted">${h(last.error)}</span>"""
            // The connection's failure in plain words, calmly: it runs again by itself.
            last.error != null && last.netError != null -> """<span class="net">☁︎ ${h(last.error)}</span>"""
            last.error != null -> """<span class="err">${h(last.error)}</span> """ + communityButton(job.id)
            else -> """<span class="ok">+${last.added} −${last.removed}</span>""" + ratingsSet(last.ratingsSet) + FreshnessServer.badge(env, job) +
                (if (last.unmatched.isNotEmpty()) """ <span class="muted">· ${notFoundLabel(job, last.unmatched.size)}</span>""" else "") +
                // Songs the target did not list this time, not added again yet: why is on the sync's page.
                (if (last.addsWaiting > 0) """ <span class="muted">· ${h(env.text("adds_waiting", last.addsWaiting))}</span>""" else "") +
                (if (last.sourceEmpty && job.radio == null) """ <span class="err">· ${th("web_the_source_is_empty")}</span>""" else "") +
                (if (last.hasReview()) """ · <a href="/syncs/${q(job.id)}/review/${q(last.id)}">${th("review_open")}</a>""" else "") +
                // Removals the last run held back: seen and confirmed on their own page, for one run.
                (if (last.heldBack > 0 && job.enabled) """ · <a href="/syncs/${q(job.id)}/removals">${thp("web_removals_held_back", last.heldBack, last.heldBack)}</a>""" else "")
        }
        val next = Runner.nextRun(env.store.data, job)?.let { " · ${th("web_next", h(Html.date(it)))}" } ?: ""
        val radio = job.radio
        val onAir = radio?.let { runner.radio.status[job.id] }?.let { st ->
            if (st.error != null) """<br><span class="err">${h(st.error)}</span>""" else """<br><span class="ok">${th("web_on_air")} ${h(st.lastTitle ?: tx("web_listening"))}</span>"""
        } ?: ""
        // A playlist written to File: its CSV, a click away.
        val file = if (Providers.byId(job.target.provider) is LocalFilesProvider) csvFiles().firstOrNull { it.nameWithoutExtension == job.target.playlistId } else null
        val download = file?.let { """ <a class="button secondary" href="/files/${q(it.name)}" download>${th("web_download_csv")}</a>""" } ?: ""
        // Up and down in the list: the order Run all and the app's widgets follow.
        val all = shownOrder(env.store.data)
        val at = all.indexOfFirst { it.id == job.id }
        val groups = (listOf(Labels.name(job, env.store.data.settings.labels)) + job.tags.map { (k, v) -> if (v.isEmpty()) k else "$k: $v" }).filter { it.isNotEmpty() }
            .joinToString("") { """ <span class="badge">${h(it)}</span>""" }
        val moves = (if (at > 0) " " + Html.postButton("/syncs/${q(job.id)}/move", "↑", "secondary", mapOf("to" to "up")) else "") +
            (if (at in 0 until all.size - 1) " " + Html.postButton("/syncs/${q(job.id)}/move", "↓", "secondary", mapOf("to" to "down")) else "")
        val marks = """${if (radio != null) "$RADIO_ICON " else ""}${if (job.shazam) "$SHAZAM_ICON " else ""}${if (job.aiPrompt != null) "$AI_ICON " else ""}${if (job.favorite) """<span title="${th("favorite_badge_desc")}" aria-label="${th("favorite_badge_desc")}">★</span> """ else ""}"""
        val route = (if (radio != null) "${job.via?.let { label(it) }?.takeIf { it != radio.station } ?: tx("editor_source_radio")}: ${radio.station}" else "${label(job.source.provider)}: ${job.source.playlistName}") +
            " → ${label(job.target.provider)}: ${job.target.playlistName.ifBlank { tx("web_new_playlist") }}"
        val continues = if (isRunning) "" else continuesLine(listOf(job), "/syncs/${q(job.id)}/continue")
        val anyway = (if (!isRunning && job.enabled && last?.targetShrunkFrom?.let { it > 0 } == true) " " + Html.postButton("/syncs/${q(job.id)}/run-anyway", if (last?.targetEmptied == true) tx("web_rebuild") else tx("web_sync_anyway"), "secondary") else "") +
            (if (!isRunning && job.enabled && last?.copyFailed == true) " " + Html.postButton("/syncs/${q(job.id)}/run-anyway", env.text("preview_copy_failed_confirm", label(job.target.provider)), "secondary") else "")
        // From the list, not from the sync's own page, which has them already.
        val turnOn = if (job.enabled || isRunning || home.isEmpty()) "" else " " + cardButton("/syncs/${q(job.id)}/toggle", home, tx("bell_turn_on"), "play", "secondary")
        val asides = if (isRunning || home.isEmpty()) "" else " " + Html.postButton("/syncs/${q(job.id)}/preview", tx("preview"), "secondary") + """ <a class="button secondary" href="/syncs/${q(job.id)}#edit">${th("edit")}</a>"""
        val face = cardFace(jobFace(job, home, if (isRunning) status else null, route, marks, onAir.removePrefix("<br>") + continues + anyway + (if (last?.error != null && last.netError == null && !isRunning) communityButton(job.id) else "") + download), view)
        val history = if (view.size == CardSize.LARGE && !isRunning && last?.ok == true) runHistory(env.store.data.reports.filter { it.jobId == job.id && !it.partial }.sortedBy { it.startedEpoch }.takeLast(10), view.history) else ""
        if (view.everywhere) return syncCard("sync-${job.id}", job.color, view, tick, "", face)
        return syncCard("sync-${job.id}", job.color, view, tick, """<div class="row"><div class="who"><span class="pair">${logo(job.via ?: job.source.provider, 36)}${logo(job.target.provider, 36)}</span><div><a href="/syncs/${q(job.id)}">$marks<b>${h(job.name)}</b></a><br>
<span class="muted">${h(route)}</span></div></div></div>
<div>
<span class="badge">${h(if (radio != null) timingSaid(radio) else timingSaid(job))}</span>${if (job.archive) " <span class=\"badge\">${th("job_archive_badge")}</span>" else if (job.mirrorRemovals) " <span class=\"badge\">${th("web_mirror")}</span>" else ""}${if (job.linkedJobId?.let { env.store.job(it) } != null) " <span class=\"badge\">${th("web_two_way")}${if (job.twoWayRemovals) ", ${th("web_removals_too")}" else ""}</span>" else ""}${if (job.enabled && com.xlollx.songport.plugins.PluginNeeds.held(env, job)) " <span class=\"badge\">${th("web_waits_for_a_plugin")}</span>" else ""}${if (!job.enabled) " <span class=\"badge\">${job.scheduledOn?.let { th("web_off_scheduled_on", h(it)) } ?: "off"}</span>" else ""}$groups
<span class="muted">${th("web_last_run", h(Html.date(job.lastRunEpoch)), next)}</span>$onAir$continues
<div class="row"><div>$status</div><div class="actions">${if (isRunning) Html.postButton("/syncs/${q(job.id)}/stop", tx("backup_folder_forget"), "secondary") else Html.postButton("/syncs/${q(job.id)}/run", if (stopped != null) tx("ios_go_on") else if (env.marks.interrupted(RunMarks.SYNC, job.id) != null) tx("web_retry") else tx("run_now"))}$turnOn$anyway$asides$download$moves</div></div>$history</div>""", face)
    }

    /**
     * For syncs the day's limit stopped (core's DailyResume): that they go on by themselves and when, with the
     * button to say no; or the button to let them. "" for any other. The app's words and choices, on its card.
     */
    internal fun continuesLine(jobs: List<SyncJob>, action: String): String {
        val d = env.store.data
        val states = jobs.mapNotNull { DailyResume.state(d, it) }.ifEmpty { return "" }
        val at = states.filter { it.on }.minOfOrNull { it.at }
        val text = if (at != null) env.text("resume_line", Html.date(at)) else env.text("resume_off_line")
        return """<div class="row"><span class="muted">${h(text)}</span>${Html.postButton(action, env.text(if (at != null) "resume_stop" else "resume_on"), "secondary", mapOf("on" to (at == null).toString()))}</div>"""
    }

    /** The answer to [continuesLine]; false when none of [jobs] was stopped by the day's limit. */
    internal fun setContinues(jobs: List<SyncJob>, on: Boolean): Boolean {
        val stopped = jobs.filter { DailyResume.state(env.store.data, it) != null }
        env.store.update { d -> stopped.fold(d) { acc, j -> DailyResume.set(acc, j.id, on) } }
        return stopped.isNotEmpty()
    }

    private fun progressText(jobId: String): String {
        val p = SyncState.running.value[jobId] ?: return """<span class="muted">${th("web_starting")}</span>"""
        // The connection, not the service's limit: said in words, the countdown with it.
        if (p.step == com.xlollx.songport.model.Progress.Step.NETWORK_RETRY) {
            return """<span>${h(env.text("progress_network_retry", p.label.orEmpty(), (p.total - p.done).coerceAtLeast(0), p.attempt, p.attempts))}</span>"""
        }
        val said = progressSaid(p)
        val step = said ?: p.step.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
        val count = if (said == null && p.total > 0) " ${p.done}/${p.total}" else ""
        val paused = when (SyncState.run(jobId)) {
            SyncState.Run.PAUSING -> " ${tx("web_pausing_after_this_step")}"
            SyncState.Run.PAUSED -> " ${tx("web_paused_in_brackets")}"
            else -> ""
        }
        val bar = p.percent?.let { """<progress max="100" value="$it"></progress>""" } ?: ""
        return """<span>${h(step)}$count$paused${p.label?.let { " · " + h(it) } ?: ""}</span>$bar"""
    }

    /** The timing fields of a sync's form: how often, at what time, on which days (sync/Timing). */
    internal fun timingFields(job: SyncJob?, manual: Boolean = true, every: Int = 1440): String {
        val current = job?.let { com.xlollx.songport.sync.Timing.interval(it) } ?: if (Auth.appRedirect != null && manual) 0 else every
        val steps = com.xlollx.songport.sync.Timing.STEPS.filter { manual || it > 0 }.joinToString("") { m ->
            """<option value="$m"${if (m == current) " selected" else ""}>${h(stepSaid(m))}</option>"""
        }
        // A weekly sync from before days could be chosen shows the day it last ran on.
        val ticked = job?.days?.ifEmpty { listOfNotNull(job.let(::weeklyDay)) }.orEmpty()
        val days = java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, Language.locale) }.mapIndexed { i, d ->
            """<label class="check day" style="display:inline-flex;margin-right:10px"><input type="checkbox" name="day" value="${i + 1}"${if ((i + 1) in ticked) " checked" else ""}> <span>$d</span></label>"""
        }.joinToString("")
        // On a phone the app's chips, and its slider for the steps between them (WhenScript); without a script the menu stays under the chips.
        return """<div class="when">${whenChips(current, ticked, manual)}<p class="ph w-said" role="status" hidden></p><input type="range" class="ph w-range" aria-label="${th("web_stats_runs")}" hidden><div class="w-every"><label>${th("web_stats_runs")}</label><select name="every">$steps</select></div>
<div class="w-at"><label><span class="wd">${th("web_at_for_daily_or_longer_or")}</span><span class="ph">${h(tx("timing_at_label", "").trim())}</span></label><input type="time" name="at" value="${h(job?.at ?: "09:00")}"><p class="muted">${h(serverClock())}</p></div>
<div class="w-days"><label class="wd">${th("web_on_these_days_weekly_the_day")}</label><div role="group" aria-label="${th("timing_custom_days")}">$days</div></div></div>"""
    }

    /** The day of the week a weekly sync without days runs on: the day of its last run; null when it never ran or isn't weekly. */
    private fun weeklyDay(job: SyncJob): Int? =
        if (job.days.isEmpty() && com.xlollx.songport.sync.Timing.interval(job) >= 10080 && job.lastRunEpoch > 0)
            java.time.Instant.ofEpochMilli(job.lastRunEpoch).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.value else null

    /**
     * What the destination does when the source changes, as three choices: only add (the default),
     * copy the latest version (Mirror removals), or keep every track (an archive, for a Discover
     * Weekly, a daylist or a chart). "The source changes by itself" goes with the latest version.
     */
    internal fun changesFields(job: SyncJob?, first: String = "add"): String {
        val mode = when { job?.archive == true -> "archive"; job?.mirrorRemovals == true -> "mirror"; job == null -> first; else -> "add" }
        fun choice(value: String, text: String) =
            """<label class="check"><input type="radio" name="changes" value="$value"${if (value == mode) " checked" else ""}> ${h(text)}</label>"""
        // A phone has the app's two switches in their place ([NewSyncForm.settled]).
        fun switch(value: String, title: String, about: String, help: String = "") =
            """<label class="check"><input type="checkbox" name="${NewSyncForm.PHONE}$value"${if (value == mode) " checked" else ""}> <span class="tt">${th(title)}<small>${th(about)}</small></span>$help</label>"""
        return """<div class="chg"><div class="wd"><label>${th("web_when_the_source_changes")}</label>
${choice("add", tx("web_only_add_new_tracks_what_the"))}
${choice("mirror", tx("web_copy_the_latest_version_replace"))}
${choice("archive", tx("web_keep_every_track_archive_nothing_is"))}</div><div class="ph"><input type="hidden" name="${NewSyncForm.WAS}changes" value="$mode">${switch("archive", "editor_changes_archive", "editor_archive_desc")}<div class="c-mirror">${switch("mirror", "editor_mirror", "editor_mirror_desc", Help.button("mirror"))}</div></div>
<div class="c-follows"><label class="check"><input type="checkbox" name="follows"${if (job?.followsChanges == true) " checked" else ""}> ${words(th("web_the_source_renews_itself_daylist"), tx("editor_follows"), tx("editor_follows_desc"))}</label></div></div>"""
    }

    /**
     * Two-way on a sync's form, as the app's editor: the tick makes (or deletes) the "↔" half, and
     * removals can travel too. The "↔" half is unpaired from the other sync's page: here it only
     * says whose half it is. Nothing for a sync that cannot be two-way; [job] null for a new one,
     * whose form, shown again after a refusal, has the two boxes as they were [ticked].
     */
    internal fun pairFields(job: SyncJob?, ticked: Pair<Boolean, Boolean>? = null): String {
        val other = job?.linkedJobId?.let { env.store.job(it) }
        val removals = """<label class="check"><input type="checkbox" name="twoWayRemovals"${if (ticked?.second ?: (other != null && job.twoWayRemovals && other.twoWayRemovals)) " checked" else ""}> ${words((if (other != null) th("web_two_way_with_removals_too", h(other.name)) else th("web_with_two_way_removals_too")) + " " + th("web_a_track_you_remove_on_one"), tx("editor_two_way_removals"), tx("editor_two_way_removals_desc"))}</label>"""
        if (job != null && other != null && twinOriginal(job) != null) {
            return """
<p class="muted">${th("web_the_half_of_the_two_way", """<a href="/syncs/${q(other.id)}">""", h(other.name))}</p>
$removals"""
        }
        if (job != null && other == null) twoWayProblem(job, listed = false)?.let { return if (job.radio != null || job.shazam) "" else """
<p class="muted">${h(it)}</p>""" }
        return """
<input type="hidden" name="pair" value="1"><label class="check"><input type="checkbox" name="twoWay"${if (ticked?.first ?: (other != null)) " checked" else ""}> ${words(if (other != null) th("web_two_way_also_keeps_the_reverse") + " " + th("web_unticked_the_reverse_sync_is") else th("web_two_way_also_creates_the_reverse") + " " + th("web_for_two_existing_playlists_of_yours"), tx("editor_bidirectional"), tx("editor_bidirectional_desc"))}${Help.button("two-way")}</label>
<div class="c-removals">$removals</div>"""
    }

    /**
     * "Copy star ratings" on a sync's form, where the sync offers it ([RatingWriter.offered]: a
     * playlist file towards a server that takes ratings); nothing otherwise.
     */
    internal fun ratingsField(job: SyncJob?, src: MusicProvider?, dst: MusicProvider?, sent: Map<String, String> = emptyMap()): String =
        if (!RatingWriter.offered(src, dst)) "" else """
<input type="hidden" name="ratings" value="1"><label class="check"><input type="checkbox" name="copyRatings"${if (job?.copyRatings == true) " checked" else ""}> ${words("${th("editor_copy_ratings")} <span class=\"muted\">${th("web_songs_and_albums_rated_in_itunes")}</span>", tx("editor_copy_ratings"), tx("editor_copy_ratings_desc", dst?.label(env)))}</label>
<label class="check"><input type="checkbox" name="copyComputedRatings"${if (job?.copyComputedRatings == true) " checked" else ""}> ${words("${th("editor_copy_computed_ratings")} <span class=\"muted\">${th("web_with_the_one_above_a_song")}</span>", tx("editor_copy_computed_ratings"), tx("editor_copy_computed_ratings_desc"))}</label>${starsKept(listOfNotNull(dst), setOfNotNull(job?.id), sent)}"""

    /** On the home page while syncs run: Pause all (or Resume all, or both when only some wait) and Stop all. */
    private fun allButtons(): String {
        val all = runner.underWay().size
        if (all == 0) return ""
        val paused = runner.pausedNow()
        return (if (paused < all) " " + Html.postButton("/syncs/pause-all", tx("sync_pause_all"), "secondary") else "") +
            (if (paused > 0) " " + Html.postButton("/syncs/resume-all", tx("sync_resume_all"), "secondary") else "") +
            " " + Html.postButton("/syncs/stop-all", tx("sync_stop_all"), "secondary")
    }

    /**
     * "Copy the cover" on a sync's form, where the target takes a cover ([com.xlollx.songport.Features.coversOn]); elsewhere, for a sync that
     * is there already, a line that says so, with the source's picture to save (#32).
     */
    internal fun coverField(job: SyncJob?, dst: MusicProvider?, /** The same sync as the form has it, when that is not saved. */ was: SyncJob? = job): String =
        if (dst == null) "" else if (!com.xlollx.songport.Features.coversOn(dst)) pictureToSave(job, dst) else
            """<input type="hidden" name="cover" value="1"><label class="check"><input type="checkbox" name="copyCover"${if (was?.copyCover != false) " checked" else ""}> ${words("${th("editor_copy_cover")} <span class=\"muted\">${th("web_the_sources_picture_goes_to_the")}</span>", tx("editor_copy_cover"), tx("editor_copy_cover_desc", dst.label(env)))}</label>"""

    private fun pictureToSave(job: SyncJob?, dst: MusicProvider): String {
        val list = job?.source?.playlistId?.takeIf { it.isNotEmpty() && !MusicProvider.isLibrary(it) } ?: return ""
        val src = Providers.byId(job.source.provider)?.takeIf { !it.linkOnly && (!it.requiresAuth || it.isConnected(env)) } ?: return ""
        if (dst.canSetCover || dst.serviceId == com.xlollx.songport.providers.LocalFilesProvider.serviceId || job.target.playlistId?.let(MusicProvider::isLibrary) == true) return ""
        return """<p class="muted">${th("web_trackhop_cannot_put_the_playlists", h(dst.label(env)), """<a href="/playlists/${q(src.id)}/${q(list)}/picture.jpg">""")}</p>"""
    }

    /** "Your own files too" on a sync's form, where one side is Spotify ([com.xlollx.songport.sync.OwnFiles.offered]); the "↔" half has the first one's. [new]: a sync still to be made, whose form comes back with what was ticked. */
    internal fun ownFilesField(job: SyncJob?, src: MusicProvider?, dst: MusicProvider?, new: Boolean = false): String {
        if (src == null || dst == null || (job != null && !new && twinOriginal(job) != null) || !com.xlollx.songport.sync.OwnFiles.offered(src.id, dst.id, job == null || new || job.linkedJobId != null)) return ""
        val other = if (com.xlollx.songport.data.FileStore.service(src.id) == "spotify") dst else src
        return """
<input type="hidden" name="files" value="1"><label class="check"><input type="checkbox" name="ownFiles"${if (job?.ownFiles == true) " checked" else ""}> ${words("${h(env.text("editor_own_files"))} <span class=\"muted\">${h(env.text("editor_own_files_desc", other.label(env)))}</span>", tx("editor_own_files"), tx("editor_own_files_desc", other.label(env)))}</label>"""
    }

    /** "Keep the description up to date" on a sync's form, where both are playlists and the target's service lets it be changed ([com.xlollx.songport.sync.DescriptionFollow]); not on the "↔" half: the first leads. */
    internal fun descriptionField(job: SyncJob?, src: MusicProvider?, dst: MusicProvider?): String =
        if (job != null && (twinOriginal(job) != null || job.radio != null || job.starsOnly || com.xlollx.songport.shared.SharedGroups.sharedSide(job) != null) ||
            !com.xlollx.songport.sync.DescriptionFollow.offered(src, job?.source?.playlistId, dst, job?.target?.playlistId)) "" else
            """<input type="hidden" name="description" value="1"><label class="check"><input type="checkbox" name="followDescription"${if (job?.followDescription == true) " checked" else ""}> ${words("${th("editor_follow_description")} <span class=\"muted\">${th("editor_follow_description_desc")}</span>", tx("editor_follow_description"), tx("editor_follow_description_desc"))}</label>"""

    internal fun withDescription(job: SyncJob, r: Req): SyncJob =
        if (r.form["description"] == "1") job.copy(followDescription = r.form["followDescription"] == "on") else job

    internal fun withOwnFiles(job: SyncJob, r: Req): SyncJob =
        if (r.form["files"] == "1") job.copy(ownFiles = r.form["ownFiles"] == "on") else job

    internal fun withCover(job: SyncJob, r: Req): SyncJob =
        if (r.form["cover"] == "1") job.copy(copyCover = r.form["copyCover"] == "on") else job

    /** [job] with "Copy star ratings" as its form says, when the form offered it ([ratingsField]). */
    internal fun withRatings(job: SyncJob, r: Req): SyncJob =
        if (r.form["ratings"] == "1") job.copy(copyRatings = r.form["copyRatings"] == "on", copyComputedRatings = r.form["copyRatings"] == "on" && r.form["copyComputedRatings"] == "on") else job

    /**
     * "Search again the N not found" (#103), as the app's "Retry the N": on the latest finished run
     * of [job] with songs not found, when it is not running. A miss is otherwise remembered for a month.
     */
    internal fun retryNotFoundButton(job: SyncJob, rep: com.xlollx.songport.model.SyncReport, running: Boolean): String {
        val n = rep.unmatchedTracks.size
        if (n == 0 || running || job.radio != null) return ""
        val latest = env.store.data.reports.filter { it.jobId == job.id && !it.partial && !it.stopped }.maxByOrNull { it.startedEpoch }
        if (latest?.id != rep.id) return ""
        return " " + Html.postButton("/syncs/${q(job.id)}/retry-not-found", tp("web_search_again_the_not_found", n, n), "secondary")
    }

    /**
     * "N not found" of a run: towards the user's own server the figure links to Tools › Missing on my
     * server, on that sync (what the run could not find is that list's content); plain text otherwise.
     */
    internal fun notFoundLabel(job: SyncJob, n: Int): String =
        if (com.xlollx.songport.sync.Wanted.isServer(job.target.provider)) """<a href="/tools/wanted?sync=${q(job.id)}">${thp("group_not_found_count", n, n)}</a>""" else thp("group_not_found_count", n, n)

    /** A run's ratings set, after its added and removed figures; nothing when none. */
    internal fun ratingsSet(n: Int): String = if (n > 0) """ <span class="muted">· ★ ${thp("web_ratings_set", n, n)}</span>""" else ""

    /** A sync with the choice of [changesFields] read from its form; the older "mirror" and "archive" checkboxes still count. */
    internal fun withChanges(job: SyncJob, r: Req): SyncJob {
        val mode = r.form["changes"] ?: when { r.form["archive"] == "on" -> "archive"; r.form["mirror"] == "on" -> "mirror"; else -> "add" }
        val mirror = mode == "mirror"
        return job.copy(mirrorRemovals = mirror, followsChanges = mirror && r.form["follows"] == "on", archive = mode == "archive")
    }

    /**
     * A new sync that mirrors a Spotify-made playlist or a chart starts with "The source renews itself" on
     * ([com.xlollx.songport.sync.ChangingPlaylists.autoFollows]), unless the form said "follows" itself.
     */
    internal fun withAutoFollows(job: SyncJob, form: Map<String, String> = emptyMap()): SyncJob =
        if ("follows" !in form && job.mirrorRemovals && !job.archive && !job.followsChanges && job.linkedJobId == null &&
            (com.xlollx.songport.sync.ChangingPlaylists.autoFollows(job.source.provider.substringBefore('@'), job.source.playlistId) || com.xlollx.songport.sync.RuleRecipes.renews(env, job.source))) job.copy(followsChanges = true) else job

    internal fun sourceRenews(job: SyncJob): Boolean =
        com.xlollx.songport.sync.ChangingPlaylists.renewsItself(job.source.provider.substringBefore('@'), job.source.playlistId, job.source.playlistName)

    /** A sync with the timing read from its form. */
    internal fun withTiming(job: SyncJob, r: Req): SyncJob {
        val every = r.form["every"]?.toIntOrNull() ?: return job
        val ticked = r.rawForm.filter { it.first == "day" }.mapNotNull { it.second.toIntOrNull() }
        // Weekly runs on a day of the week ("every Saturday at 09:00"): the one ticked, else today.
        val days = if (every >= 10080 && ticked.isEmpty()) listOf(weeklyDay(job) ?: java.time.LocalDate.now().dayOfWeek.value) else ticked
        return com.xlollx.songport.sync.Timing.apply(job, every, r.form["at"], days)
    }

    internal fun scheduleName(s: Schedule) = when (s) {
        Schedule.MANUAL -> said("manual", "schedule_manual")
        Schedule.HOURLY -> said("hourly", "schedule_hourly")
        Schedule.EVERY_6H -> tx("web_every_6_h")
        Schedule.DAILY -> said("daily", "schedule_daily")
        Schedule.WEEKLY -> said("weekly", "schedule_weekly")
    }

    // ------------------------------------------------------------------ services

    private fun connectors(r: Req, rest: List<String>) {
        val store = env.store
        if (rest.isEmpty()) return connectorList(r)
        // "Which service?": the chooser, or one service's ways in.
        if (rest == listOf("add") && r.method == "GET") return serviceChooser(r)
        // A radio station (one service per station) is added with its station (RadioWeb.kt).
        if (rest == listOf("station")) return radioConnectorAdd(r)
        // A service made by the user, and the way to make one (DiyWeb.kt).
        if (diyPages(r, rest)) return
        if (rest == listOf("add") && r.method == "POST") {
            val service = r.form["service"].orEmpty()
            // "jellyfin@new" (or another=on): one more account of a service already on the list.
            val another = service.endsWith(Accounts.ANOTHER) || r.form["another"] == "on"
            val serviceId = service.removeSuffix(Accounts.ANOTHER)
            // A radio: its station first. Shazam: one, added at once.
            if (serviceId == com.xlollx.songport.sync.RadioConnectors.SERVICE) return redirect(r.ex, "/connectors/station")
            if (serviceId == com.xlollx.songport.sync.RadioConnectors.SHAZAM) {
                store.updateSettings { com.xlollx.songport.sync.RadioConnectors.addShazam(it).copy(connectorsInit = true) }
                return redirect(r.ex, "/connectors/shazam")
            }
            if (!another) {
                // As it always was: the service's main connector, added once.
                if (Providers.byId(service) != null && service !in store.data.settings.connectors) {
                    store.updateSettings { it.copy(connectors = it.connectors + service, connectorsInit = true) }
                    r.form["name"]?.trim()?.takeIf { it.isNotEmpty() }?.let { n -> Providers.byId(service)?.let { Accounts.rename(store, it, n) } }
                }
                return redirect(r.ex, "/connectors/${q(service)}")
            }
            val id = Accounts.add(store, serviceId, another = true, name = r.form["name"])
                ?: return redirect(r.ex, "/connectors?err=${q(tx("web_unknown_service"))}")
            return redirect(r.ex, "/connectors/${q(id)}")
        }
        val provider = Providers.byId(rest[0]) ?: return send(r.ex, 404, page(tx("web_unknown_service_2"), "<p><a href=\"/connectors\">${th("nav_back")}</a></p>"))
        val back = "/connectors/${q(provider.id)}"
        // The Quick Connect code's page only shows what was asked for: the POST that asked changed things.
        if (rest.drop(1) == listOf("quickconnect") && r.method == "GET") return quickConnectPage(r, provider)
        if (rest.drop(1) == listOf("plexsignin") && r.method == "GET") return plexSignInPage(r, provider)
        // Signing in with the browser (BrowserWeb.kt): its page and its pictures are read with GET.
        if (rest.getOrNull(1) == "browser-state" && r.method == "GET" && appleKey(provider)) return browserState(r, provider.id)
        if (provider is CookieConnector && browserRoutes(r, provider, rest.drop(1))) return
        // Every action changes something: POST only, so a link or an image on another site can't.
        if (rest.size > 1 && r.method != "POST") return send(r.ex, 405, page(tx("web_not_allowed"), "<p><a href=\"$back\">${th("nav_back")}</a></p>"))
        if (rest.size == 3 && rest[1] == "quickconnect" && rest[2] == "poll") return quickConnectPoll(r, provider)
        if (rest.size == 3 && rest[1] == "plexsignin" && rest[2] == "poll") return plexSignInPoll(r, provider)
        if (rest.size == 3 && rest[1] == "plexsignin" && rest[2] == "pick") return plexSignInPick(r, provider)
        when (rest.getOrNull(1)) {
            null -> connectorPage(r, provider)
            // Test the connection (ConnectionTestWeb.kt): three calls, read only.
            "test" -> if (!provider.requiresAuth || provider.isConnected(env)) connectionTestPage(r, provider) else redirect(r.ex, back)
            "settings" -> {
                val id = provider.serviceId
                // The app's check: a secret or an address in the Client ID's place is said, and nothing is saved.
                val typed = r.form["clientId"]?.let { com.xlollx.songport.providers.KeyId.read(id, provider.setupGuide, it) }
                typed?.refusal?.let { return redirect(r.ex, "$back?err=${q(env.text(it))}") }
                val before = store.data.settings
                // Never shown back, so an empty field is not a wish: only the box takes the saved secret away.
                val secret = r.form["clientSecret"]?.trim().orEmpty().ifEmpty { if (r.form["clearsecret"] != null) "" else null }
                store.updateSettings { s ->
                    var n = s
                    typed?.let { n = n.copy(clientIds = it.id?.let { key -> n.clientIds + (id to key) } ?: (n.clientIds - id)) }
                    secret?.let { v -> n = n.copy(clientSecrets = if (v.isEmpty()) n.clientSecrets - id else n.clientSecrets + (id to v)) }
                    r.form["redirect"]?.let { v -> n = n.copy(deezerRedirectUrl = v.trim()) }
                    n
                }
                val had = !before.clientSecrets[id].isNullOrBlank()
                val note = when {
                    had && secret == "" -> " ${tx("web_the_client_secret_was_removed")}"
                    had && secret == null && before.clientIds[id] != null && store.data.settings.clientIds[id] == null ->
                        " ${tx("web_the_client_secret_is_still_saved")}"
                    // It may belong to the old Client ID.
                    had && secret == null && r.form["clientSecret"] != null && store.data.settings.clientIds[id] != before.clientIds[id] ->
                        " ${tx("web_the_saved_client_secret_was_kept")}"
                    else -> ""
                }
                redirect(r.ex, "$back?ok=${q("Saved.$note")}")
            }
            "client-file" -> {
                if (provider.serviceId != com.xlollx.songport.providers.YouTubeProvider.SERVICE) return redirect(r.ex, back)
                val client = r.files["file"]?.let { com.xlollx.songport.providers.GoogleClientFile.parse(it.bytes.toString(Charsets.UTF_8)) }
                    ?: return redirect(r.ex, "$back?err=${q(env.text("setup_import_google_bad"))}")
                store.updateSettings { s ->
                    s.copy(clientIds = s.clientIds + (provider.serviceId to client.id), clientSecrets = if (client.secret.isEmpty()) s.clientSecrets else s.clientSecrets + (provider.serviceId to client.secret))
                }
                redirect(r.ex, "$back?ok=${q(env.text("setup_import_google_ok"))}")
            }
            "connect" -> {
                if (provider is CookieConnector) {
                    if (!provider.pastes) return redirect(r.ex, back)
                    val result = runCatching { runBlocking { provider.connect(env, r.form["cookies"].orEmpty(), pastedFrom(r)) } }
                    result.exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
                    env.log("auth", "${provider.id} connected (pasted session)")
                    // A Deezer Family account: the profile is chosen on the page it lands on (#82).
                    val family = provider is DeezerWebServerProvider && provider.isFamily(env) && runCatching { runBlocking { provider.profiles(env) }.none { it.selected && !it.holder } }.getOrDefault(false)
                    return redirect(r.ex, "$back?ok=${q(if (family) tx("web_connected_this_is_a_deezer_family") else tx("web_connected"))}")
                }
                if (provider is CredentialsProvider) {
                    // The API key form (OpenSubsonic) posts mode=apikey: the key, no user or password.
                    val byKey = r.form["mode"] == "apikey" && provider.loginForm.offersApiKey
                    (internalAddressProblem(r.form["url"]) ?: internalAddressProblem(r.form["url2"]))?.let { return signInAgain(r.ex, provider, it, SignInDraft.of(r.form)) }
                    val result = runCatching {
                        runBlocking {
                            if (provider.loginForm.needsUrl && provider.offersSecondAddress)
                                provider.loginWithAddresses(env, r.form["url"].orEmpty(), r.form["url2"], r.form["user"].orEmpty(), r.form["secret"].orEmpty(), apiKey = if (byKey) r.form["apiKey"].orEmpty() else null, headers = r.form["headers"])
                            else if (byKey) provider.loginWithApiKey(env, r.form["url"].orEmpty(), r.form["apiKey"].orEmpty())
                            else provider.login(env, r.form["url"].orEmpty(), r.form["user"].orEmpty(), r.form["secret"].orEmpty())
                        }
                    }
                    result.exceptionOrNull()?.let { return signInAgain(r.ex, provider, signInError(r.form, it), SignInDraft.of(r.form)) }
                    env.log("auth", "${provider.id} connected")
                    return redirect(r.ex, "$back?ok=${q(tx("web_connected"))}")
                }
                if (appleKey(provider)) return redirect(r.ex, back + (appleKeyConnect(provider as com.xlollx.songport.providers.AppleMusicProvider)?.let { "?err=${q(it)}" } ?: ""))
                val url = runCatching { auth.begin(provider, r.ex.requestHeaders.getFirst("Host")) }.getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: "")}") }
                    ?: return redirect(r.ex, "$back?err=${q(tx("web_this_service_cant_sign_in_from"))}")
                redirect(r.ex, url)
            }
            // Last.fm without an API key (#134): the pasted last.fm web session, to love tracks.
            "lastfm-web" -> {
                if (provider !is LastFmProvider) return redirect(r.ex, back)
                val pasted = r.form["cookies"].orEmpty()
                val header = com.xlollx.songport.ytmbridge.YtmCookies.header(pasted, listOf("last.fm")).orEmpty()
                val result = runCatching { provider.saveWebSession(env, header) }
                result.exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
                env.log("auth", "${provider.id}: web session saved (pasted)")
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // osu! and Beat Saber as targets: the folder of the server their files go to.
            "games-folder" -> {
                if (provider.category != com.xlollx.songport.providers.ServiceCatalog.Category.GAMES) return redirect(r.ex, back)
                val folder = r.form["folder"].orEmpty().trim()
                if (folder.isNotEmpty()) wantedFolderProblem(folder, store.data.settings.gamesFolder)?.let { return redirect(r.ex, "$back?err=${q(it)}") }
                if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
                store.updateSettings { it.copy(gamesFolder = folder) }
                redirect(r.ex, "$back?ok=${q(if (folder.isEmpty()) tx("web_saved_no_folder") else tx("web_saved_the_playlists_are_written_to", FolderPick.label(folder)))}")
            }
            // Kodi: the folder of the server its playlists (.m3u) are written to: Kodi's playlists/music folder.
            "kodi-folder" -> {
                if (provider !is com.xlollx.songport.providers.KodiProvider) return redirect(r.ex, back)
                val folder = r.form["folder"].orEmpty().trim()
                if (folder.isNotEmpty()) wantedFolderProblem(folder, store.data.settings.kodiFolder)?.let { return redirect(r.ex, "$back?err=${q(it)}") }
                if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
                store.updateSettings { it.copy(kodiFolder = folder) }
                redirect(r.ex, "$back?ok=${q(if (folder.isEmpty()) tx("web_saved_no_folder") else tx("web_saved_the_playlists_are_written_to", FolderPick.label(folder)))}")
            }
            // Clone Hero / YARG: the folder of the server the songs are read from.
            "clonehero-folder" -> {
                if (provider !is com.xlollx.songport.providers.CloneHeroProvider) return redirect(r.ex, back)
                if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
                val folder = r.form["folder"].orEmpty().trim()
                if (folder.isNotEmpty()) WatchedFolderServer.outside(env, folder, store.data.settings.cloneHeroFolder)?.let { return redirect(r.ex, "$back?err=${q(it)}") }
                if (folder.isNotEmpty() && !java.io.File(folder).isDirectory) return redirect(r.ex, "$back?err=${q(tx("web_is_not_a_folder_here_create", folder))}")
                // As the other folders: never into the others' part of a shared server.
                if (folder.isNotEmpty()) backupFolderProblem(folder, store.data.settings.cloneHeroFolder)?.let { return redirect(r.ex, "$back?err=${q(it)}") }
                store.updateSettings { it.copy(cloneHeroFolder = folder) }
                redirect(r.ex, "$back?ok=${q(if (folder.isEmpty()) tx("web_saved_no_folder") else tx("web_saved_the_songs_are_read_from", FolderPick.label(folder)))}")
            }
            // Radio for Euro Truck Simulator 2 / American Truck Simulator: live_streams.sii into the games folder.
            "truck-radio" -> {
                if (provider !is com.xlollx.songport.providers.RadioProvider) return redirect(r.ex, back)
                if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_not_allowed"), NOT_ALLOWED))
                val sink = env.gamesSink() ?: return redirect(r.ex, "$back?err=${q(env.text("games_folder_missing"))}")
                val name = com.xlollx.songport.sync.TruckRadio.write(sink, store.data.settings.radioStations.values)
                redirect(r.ex, "$back?${if (name == null) "err=${q(env.text("truck_radio_none"))}" else "ok=${q(env.text("truck_radio_done", name))}"}")
            }
            "disconnect" -> { provider.disconnect(env); redirect(r.ex, "$back?ok=${q(tx("web_disconnected"))}") }
            // Every saved match to this service (#95: its library imported anew, the ids changed).
            // Spotify's own charts in the Charts source: turned on after the site's terms are shown, off, and the country.
            "spotify-charts" -> {
                if (provider !== com.xlollx.songport.providers.ChartsProvider) return redirect(r.ex, back)
                val sc = com.xlollx.songport.providers.SpotifyCharts
                when (r.form["do"]) {
                    "on" -> if (r.form["agree"] == "on") sc.acceptTerms(env) else return redirect(r.ex, "$back?err=${q(env.text("charts_spotify_needs_terms"))}")
                    "off" -> sc.setEnabled(env, false)
                    "country" -> r.form["country"]?.takeIf { it == sc.GLOBAL || it.matches(Regex("[A-Z]{2}")) }?.let { sc.setCountry(env, it) }
                }
                redirect(r.ex, back)
            }
            "forget-matches" -> {
                val n = com.xlollx.songport.sync.SavedMatches.forgetAllTo(store, com.xlollx.songport.data.FileStore.family(provider.id))
                env.log("matches", "every saved match to ${provider.id} forgotten ($n)")
                redirect(r.ex, "$back?ok=${q(tp("web_saved_matches_forgotten_the_next", n, n))}")
            }
            // "Reconnect": the session renewed on its own; when it cannot be, signed out and straight to its sign-in.
            "reconnect" -> {
                val done = runBlocking { SessionsKeepAlive.reconnect(env, provider) }
                when {
                    done.renewed -> redirect(r.ex, "$back?ok=${q(done.message)}")
                    !done.signedOut -> redirect(r.ex, "$back?err=${q(done.message)}")
                    // A sign-in in the service's own page: there at once. A pasted session or a password: its form, on the service's page.
                    provider !is CookieConnector && provider !is CredentialsProvider ->
                        runCatching { auth.begin(provider, r.ex.requestHeaders.getFirst("Host")) }.getOrNull()?.let { redirect(r.ex, it) } ?: redirect(r.ex, "$back?err=${q(done.message)}")
                    else -> signInAgain(r.ex, provider, done.message, done.draft)
                }
            }
            // A personal server's second address, set or taken away on a connected account (2.2).
            "address" -> {
                val c = provider as? CredentialsProvider
                if (c == null || !c.offersSecondAddress || !c.isConnected(env)) return redirect(r.ex, "$back?err=${q(tx("web_only_a_connected_personal_server"))}")
                c.setAwayAddress(env, r.form["url2"])
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // A server behind an authenticating proxy: its extra headers replaced, or taken away (#135).
            "headers" -> {
                val c = provider as? CredentialsProvider
                if (c == null || !c.offersExtraHeaders || !c.isConnected(env)) return redirect(r.ex, "$back?err=${q(tx("web_only_a_connected_personal_server_2"))}")
                runCatching { c.setExtraHeaders(env, if (r.form["remove"] == "1") null else r.form["headers"]) }
                    .exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
                env.log("auth", "${c.id}: extra headers ${if (c.extraHeaders(env) == null) "taken away" else "set"}")
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // A personal server's two addresses tried one after the other: what each did.
            "tryaddresses" -> {
                val c = provider as? CredentialsProvider
                if (c == null || !c.offersSecondAddress || !c.isConnected(env)) return redirect(r.ex, "$back?err=${q(tx("web_only_a_connected_personal_server"))}")
                val lines = c.tryAddresses(env).map { com.xlollx.songport.net.ServerAddresses.line(it) { n, a -> env.text(n, *a) } }
                redirect(r.ex, "$back?${if (lines.isEmpty()) "err" else "ok"}=${q(if (lines.isEmpty()) tx("web_no_second_address") else lines.joinToString(" · "))}")
            }
            // YouTube Music: the channel the account acts as (its own, or one of its brand accounts).
            "channel" -> {
                val ytm = provider as? YtmServerProvider ?: return send(r.ex, 404, errorPage(404))
                val id = r.form["channel"].orEmpty().trim()
                // The profile's name from Google's list, so the form needs no script to send it.
                val name = r.form["name"]?.takeIf { it.isNotBlank() }
                    ?: runCatching { runBlocking { ytm.channels(env) } }.getOrNull()?.firstOrNull { it.id == id }?.name
                ytmProfiles.remove(ytm.id)
                val result = runCatching { runBlocking { ytm.setChannel(env, id, name) } }
                result.exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // Deezer (web): the Family profile the account acts as (#82).
            "profile" -> {
                val dz = provider as? DeezerWebServerProvider ?: return send(r.ex, 404, errorPage(404))
                val result = runCatching { runBlocking { dz.setProfile(env, r.form["profile"].orEmpty()) } }
                result.exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // YouTube (Google API): the note on an empty channel, kept as it is.
            "youtube-empty-keep" -> { youtubeEmpty[provider.id + "\n" + provider.accountName(env).orEmpty()] = false; redirect(r.ex, back) }
            "quickconnect" -> quickConnectStart(r, provider)
            "plexsignin" -> plexSignInStart(r, provider)
            "rename" -> {
                Accounts.rename(store, provider, r.form["name"].orEmpty())
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            // The ring round the account's logo (AccountsWeb.accountCard): one of the seven colours, or none.
            "color" -> {
                if (!Accounts.setColor(store, provider, r.form["color"])) return redirect(r.ex, "$back?err=${q(tx("web_unknown_colour"))}")
                redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
            }
            "remove" -> {
                // An extra account that a sync uses is kept, as in the app: its syncs would stop finding it.
                if (!Accounts.remove(env, provider)) return redirect(r.ex, "$back?err=${q(env.text("account_remove_blocked"))}")
                redirect(r.ex, "/connectors")
            }
            else -> send(r.ex, 404, errorPage(404))
        }
    }

    private fun connectorList(r: Req) {
        val added = Providers.connectors()
        val body = StringBuilder(notice(r))
        // Find and filter as the app's Accounts: a search and one chip at a time (ServicesFilter).
        val chip = ServicesFilter.chip(r.query["kind"]) ?: ServicesFilter.Chip.ALL
        val find = r.query["q"].orEmpty()
        body.append(PhoneLook.note(env.text("accounts_intro")))
        body.append(servicesFinder(find, chip, added.size))
        val shown = ServicesFilter.shown(env, added, find, chip)
        if (added.isNotEmpty() && shown.isEmpty()) body.append("""<p class="muted">${th("web_no_service_matches_show_them_all", """<a href="/connectors">""")}</p>""")
        for (p in shown) {
            val state = when {
                !p.requiresAuth -> """<span class="ok">${th("diy_state_ready")}</span>"""
                SessionsKeepAlive.ended(env, p) -> """<span class="err">${h(env.text("session_expired"))}</span>""" + (p.accountName(env)?.let { " · " + h(it) } ?: "")
                p.isConnected(env) -> """<span class="ok">${th("web_connected_2")}</span>""" + (p.accountName(env)?.let { " · " + h(it) } ?: "")
                !p.isConfigured(env) -> """<span class="muted">${th("web_needs_your_key")}</span>"""
                else -> """<span class="muted">${th("web_not_connected")}</span>"""
            }
            body.append("""<div class="card"><div class="who">${logo(p.id, 40)}<div><a href="/connectors/${q(p.id)}"><b>${h(p.label(env))}</b></a>${unofficialBadges(p)}<br>$state</div></div>${ServerNotices.cards(env, p)}</div>""")
        }
        if (find.isEmpty() && chip == ServicesFilter.Chip.ALL) body.append(diyList())
        // Adding one: "Which service?", with search and categories, as in the app (ServiceChooserWeb).
        body.append("""<p><a class="button fab" href="/connectors/add">${h(env.text("connector_add"))}</a></p>""")
        body.append(diyRow())
        send(r.ex, 200, page(tx("discover_wrapped_services"), body.toString()))
    }

    /** The web connectors are not an official API: said next to their name wherever they are listed. */
    private fun unofficialBadges(p: MusicProvider): String = when {
        p is CookieConnector -> """ <span class="badge">${th("web_unofficial")}</span>""" + if (p.alpha) """ <span class="alpha">${th("alpha")}</span>""" else ""
        p.unofficial || p.linkOnly && p !is com.xlollx.songport.providers.PlaylistUrlProvider -> """ <span class="badge">${th("web_unofficial")}</span>"""
        else -> ""
    }

    /**
     * The saved matches to [p]'s service, with a way to forget every one at once: a personal server
     * whose library was scanned anew gives its songs new ids (#95). Null when none are saved.
     */
    private fun savedMatchesCard(p: MusicProvider): String? {
        val service = com.xlollx.songport.data.FileStore.family(p.id)
        val n = com.xlollx.songport.sync.SavedMatches.countTo(env.store.data, service)
        if (n == 0) return null
        val list = if (com.xlollx.songport.Features.v2) """ <a href="/tools/matches?to=${q(service)}">${th("web_see_them")}</a>""" else ""
        return """<div class="card"><h3>${th("saved_matches_title")}</h3><p class="muted">${th("web_songs_of_your_syncs_are_matched", n, h(p.displayName), list)}""" +
            (if (p.losesIds) " ${tx("web_after_its_library_is_scanned_anew")}" else "") +
            "</p><p>" + Html.postButton("/connectors/${q(p.id)}/forget-matches", tx("web_forget_every_saved_match_to", p.displayName), "secondary",
                confirm = tx("web_forget_the_saved_matches_to_the", n, p.displayName)) + "</p></div>"
    }

    /**
     * Spotify's own charts (charts.spotify.com) on the Charts page, where this server has the Spotify (web)
     * session for them: what it is, the site's terms said before anything is accepted in the person's name, the
     * country of the charts. Nothing where the server cannot (official routes only).
     */
    private fun spotifyChartsCard(p: MusicProvider): String {
        val sc = com.xlollx.songport.providers.SpotifyCharts
        val reader = sc.reader ?: return ""
        val sb = StringBuilder("""<div class="card"><h3>${h(env.text("charts_spotify_title"))}</h3><p class="muted">${h(env.text("charts_spotify_hint"))}</p>""")
        val action = "/connectors/${q(p.id)}/spotify-charts"
        when {
            !reader.available(env) -> sb.append("""<p class="muted">${h(env.text("charts_spotify_no_account"))}</p>""")
            sc.enabled(env) -> {
                val countries = runCatching { runBlocking { sc.countries(env) } }.getOrDefault(emptyList())
                val current = runBlocking { sc.chosenCountry(env, com.xlollx.songport.providers.ChartsProvider.country()) }
                if (countries.isNotEmpty()) {
                    val opts = (listOf(sc.GLOBAL to env.text("charts_spotify_global")) + countries.filter { it.first != sc.GLOBAL })
                        .joinToString("") { (code, name) -> """<option value="${h(code)}"${if (code == current) " selected" else ""}>${h(name)}</option>""" }
                    sb.append("""<form method="post" action="$action"><input type="hidden" name="do" value="country"><label>${h(env.text("charts_spotify_country"))}</label><select name="country">$opts</select> <button class="secondary">${h(env.text("save"))}</button></form>""")
                }
                sb.append("<p>" + Html.postButton(action, env.text("charts_spotify_off"), "secondary", mapOf("do" to "off")) + "</p>")
            }
            else -> sb.append(
                """<form method="post" action="$action"><input type="hidden" name="do" value="on"><p><b>${h(env.text("charts_spotify_terms_title"))}</b></p><p class="muted">${h(env.text("charts_spotify_terms_body"))}</p>""" +
                    """<p><label><input type="checkbox" name="agree" value="on"> ${h(env.text("charts_spotify_terms_accept"))}</label></p><p><button>${h(env.text("charts_spotify_switch"))}</button></p></form>""",
            )
        }
        return sb.append("</div>").toString()
    }

    /** What a folder is for, and how to stop: on a phone there is a button for it. */
    private fun folderAbout(name: String): String = h(env.text(name)) + when {
        FolderPick.chooser != null -> ""
        edition == Html.Edition.DESKTOP -> " " + th("web_leave_it_empty_to_stop")
        else -> " " + th("web_with_docker_mount_a_volume_for")
    }

    /** Where the playlists made for this game go: a folder of the server (with Docker, a mounted volume). */
    private fun gamesFolderCard(p: MusicProvider): String =
        folderForm("/connectors/${q(p.id)}/games-folder", if (FolderPick.chooser == null) th("web_playlists_made_here") else h(env.text("games_folder_title")), folderAbout("games_folder_desc"),
            env.store.data.settings.gamesFolder, "/lists", "games_folder_hint")

    /** Where Kodi's playlists are written as .m3u: its playlists/music folder, as a folder of the server (with Docker, a mounted volume). */
    private fun kodiFolderCard(p: MusicProvider): String =
        folderForm("/connectors/${q(p.id)}/kodi-folder", h(env.text("kodi_folder_title")), folderAbout("kodi_folder_desc"),
            env.store.data.settings.kodiFolder, "/kodi/playlists/music", "kodi_folder_hint")

    /** Where the Clone Hero / YARG songs are read from: a folder of the server (with Docker, a mounted volume). */
    private fun cloneHeroFolderCard(p: MusicProvider): String =
        folderForm("/connectors/${q(p.id)}/clonehero-folder", h(env.text("clonehero_folder_title")), folderAbout("clonehero_folder_desc"),
            env.store.data.settings.cloneHeroFolder, "/songs", "clonehero_folder_hint")

    /** Apple Music with one's own developer token ([appleKeyCard]). */
    private fun appleKey(p: MusicProvider) = p.serviceId == com.xlollx.songport.providers.AppleMusicProvider.SERVICE && p !is CookieConnector && appleKeyOffered()

    private fun connectorPage(r: Req, p: MusicProvider) {
        val body = StringBuilder(notice(r))
        body.append(ServerNotices.cards(env, p))
        body.append(notWorkingHere(p))
        // How the last browser sign-in ended, said once.
        if (p is CookieConnector || appleKey(p)) EngineSessions.takeEnded(env, p.id)?.let { s ->
            body.append("""<div class="card ${if (s.step == EngineSessions.Step.DONE) "ok" else "err"}">${h(s.message ?: env.text("browser_done_ok", s.site.name))}</div>""")
        }
        if (p is CookieConnector) {
            // With a browser to sign in with, how to copy a session is said where one is pasted, further down.
            body.append(webNote(p, steps = !offersBrowser(p) && Auth.appRedirect == null)).append(amazonNotice(p))
            if (p is AmazonWebServerProvider && p.isConnected(env)) p.stopped(env)?.let { body.append("""<div class="card err">${h(it)}</div>""") }
        }
        // The app's note for File points to its own screens ("Save as file", Tools): here the list below says it.
        else if (p !is LocalFilesProvider) {
            body.append("""<div class="card"><p>${h(env.text(p.noteName))}</p>""")
            if (p.experimental) body.append("""<p><span class="badge">${th("alpha")}</span></p><p class="muted">${h(env.text(p.experimentalNoteName))}</p>""")
            else if (p.beta) body.append("""<p><span class="badge">${th("web_lidarr_badge")}</span></p>""")
            body.append("</div>")
            if (p is com.xlollx.songport.providers.CloneHeroProvider) { if (env.may(Permissions.FOLDERS)) body.append(cloneHeroFolderCard(p)) }
            else if (p is com.xlollx.songport.providers.KodiProvider) { if (env.may(Permissions.FOLDERS)) body.append(kodiFolderCard(p)) }
            else if ((p.category == com.xlollx.songport.providers.ServiceCatalog.Category.GAMES || p is com.xlollx.songport.providers.RadioProvider) && env.may(Permissions.FOLDERS)) body.append(gamesFolderCard(p))
            if (p is com.xlollx.songport.providers.RadioProvider && env.may(Permissions.FOLDERS)) body.append(
                """<form method="post" action="/connectors/${q(p.id)}/truck-radio" class="card"><h3>${h(env.text("truck_radio_title"))}</h3><p class="muted">${h(env.text("truck_radio_desc"))}</p><p><button>${h(env.text("truck_radio_button"))}</button></p></form>""")
        }
        when {
            p is LocalFilesProvider -> body.append(fileList(r.query["sample"].orEmpty(), all = r.query["all"] == "1", updated = r.query["updated"]))
            p is com.xlollx.songport.providers.RadioProvider -> body.append(radioConnectorCard(p))
            p === com.xlollx.songport.providers.ChartsProvider -> body.append(spotifyChartsCard(p))
            p === com.xlollx.songport.providers.ShazamProvider -> body.append("""<div class="card"><p>${th("web_sync_s_from_shazam", SHAZAM_ICON, com.xlollx.songport.sync.RadioConnectors.syncsOf(env.store.data.jobs, p.id).size)}</p><p><a class="button" href="/syncs/shazam">${th("web_new_sync_from_shazam", SHAZAM_ICON)}</a></p></div>""")
            !p.requiresAuth -> Unit
            p.isConnected(env) -> {
                val ended = SessionsKeepAlive.ended(env, p)
                if (ended) body.append(sessionEndedCard(p))
                body.append(
                    """<div class="card row"><div>${if (ended) """<span class="err">${h(env.text("session_expired"))}</span>""" else """<span class="ok">${th("accounts_filter_connected")}</span>"""}${p.accountName(env)?.let { " ${th("web_as")} <b>" + h(it) + "</b>" } ?: ""}</div><div class="actions">""" +
                        Html.postButton("/connectors/${q(p.id)}/test", tx("account_test"), "secondary") + " " +
                        // Renewed on its own; when it cannot be, signed out and on to its sign-in.
                        (if (ended) "" else Html.postButton("/connectors/${q(p.id)}/reconnect", h(env.text("account_reconnect")), "secondary") + " ") +
                        Html.postButton("/connectors/${q(p.id)}/disconnect", tx("disconnect"), "secondary", confirm = tx("web_disconnect_its_syncs_stop_until_you", p.label(env))) + "</div></div>" + quotaCard(p),
                )
                if (p is CredentialsProvider && p.loginForm.needsUrl && p.offersSecondAddress) body.append(addressCard(p))
                if (p is CredentialsProvider && p.loginForm.needsUrl && p.offersExtraHeaders) body.append(headersCard(p))
            }
            AmazonNotice.asks(env, p) -> Unit
            p is CookieConnector && PhoneNotice.asks(env, p) -> body.append(phoneNotice(p))
            p is CookieConnector -> body.append(browserCard(p, r.ex.requestHeaders.getFirst("Accept-Language"))).append(if (p.pastes) cookieForm(p, folded = offersBrowser(p)) else "")
            p is CredentialsProvider -> {
                val f = p.loginForm
                // A sign-in that failed, or one that ended: the form as it was, without the secrets.
                val again = signInDrafts.take(r.query["again"], p.id)
                // Plex: "Sign in with Plex" first, the pasted token (and the address) below, for those who prefer it.
                if (p is PlexProvider) body.append(plexSignInCard(p, again)).append("""<details class="card"${if (again.url.isEmpty()) "" else " open"}><summary>${h(env.text("plex_token_instead"))}</summary>""")
                body.append("""<form method="post" action="/connectors/${q(p.id)}/connect" class="card">""")
                body.append("""<p class="muted">${h(env.text(f.hintName))}</p>""")
                if (f.needsUrl) body.append("""<label>${h(env.text("login_url"))}</label><input type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" value="${h(again.url)}" name="url" required>""")
                if (f.needsUrl && p.offersSecondAddress) body.append(awayField(again.away))
                if (f.needsUser) body.append("""<label>${h(env.text("login_user"))}</label><input type="text" value="${h(again.user)}" name="user" autocomplete="off"${if (f.userOptional) "" else " required"}>""")
                if (f.needsSecret) body.append(
                    """<label>${h(env.text(f.secretLabelName))}</label><input type="password" name="secret" autocomplete="new-password"${if (f.secretOptional) "" else " required"}>""",
                )
                if (f.needsUrl) body.append(headersField(p, again = again))
                body.append("""<p><button>${h(env.text("login_submit"))}</button></p></form>""")
                if (p is PlexProvider) body.append("</details>")
                // Jellyfin without a password (single sign-on): a code approved from a device already signed in.
                if (p is JellyfinProvider && p.supportsQuickConnect) body.append(quickConnectForm(p, again))
                // OpenSubsonic: an API key in place of the user and password.
                if (f.offersApiKey) body.append(apiKeyForm(p, again))
            }
            p is OAuthProvider -> body.append(oauthSetup(p, r.ex.requestHeaders.getFirst("Host")))
            appleKey(p) -> body.append(appleKeyCard(p as com.xlollx.songport.providers.AppleMusicProvider))
            else -> body.append("""<div class="card muted">${th("web_this_service_cant_sign_in_from")}</div>""")
        }
        if (p is YtmServerProvider && p.isConnected(env)) body.append(ytmChannelCard(p))
        if (p is DeezerWebServerProvider && p.isConnected(env)) body.append(deezerProfileCard(p))
        if (p is YouTubeProvider && p.isConnected(env)) body.append(youtubeEmptyNote(p))
        // Last.fm read with the user name only: the password, once, makes Loved tracks a target (#51).
        if (p is com.xlollx.songport.providers.AudioscrobblerProvider && p.isConnected(env) && !p.canLove(env)) body.append(
            """<form method="post" action="/connectors/${q(p.id)}/connect" class="card"><h3>${h(env.text("lastfm_love_title"))}</h3>
<p class="muted">${h(env.text(if (p is com.xlollx.songport.providers.LibreFmProvider) "librefm_needs_password" else "lastfm_needs_password"))} ${h(env.text(if (p is com.xlollx.songport.providers.LibreFmProvider) "librefm_password_note" else "lastfm_password_note"))}</p>
<input type="hidden" name="user" value="${h(p.accountName(env).orEmpty())}">
<label>${h(env.text("login_password"))}</label><input type="password" name="secret" autocomplete="current-password" required>
<p><button class="secondary">${h(env.text("login_submit"))}</button></p></form>""",
        )
        if (p is LastFmProvider && p.isConnected(env) && com.xlollx.songport.providers.LastFmWeb.enabled) body.append(lastFmWebSessionCard(p))
        savedMatchesCard(p)?.let(body::append)
        body.append(accountCard(p))
        body.append("""<p>${Html.postButton("/connectors/${q(p.id)}/remove", if (p.slot.isEmpty()) tx("web_remove_from_the_list") else env.text("account_remove"), "danger",
            confirm = if (p.slot.isEmpty()) tx("web_remove_this_service_from_the_list") else "${env.text("account_remove")}?")}</p>""")
        // A sign-in in the browser's window: the page looks again every few seconds until it ends.
        val signingIn = p is CookieConnector && EngineSessions.signIn(env, p.id)?.running == true
        send(r.ex, 200, page(p.label(env), body.toString(), refresh = if (signingIn) 3 else null))
    }

    /** Each YouTube Music account's profiles with their counts, read at most every ten minutes (two reads per profile). */
    private val ytmProfiles = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<com.xlollx.songport.ytmbridge.ChannelDto>>>()

    /** YouTube (Google API), per account: whether its channel was found empty after sign-in (false once kept). */
    private val youtubeEmpty = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * The profile the YouTube Music account acts as: its own channel, or a brand account where the
     * playlists and liked songs may live (issue #41, and the Reddit case of likes on the wrong one).
     * Each with how much music it holds; when the one in use is empty and another is not, a warning.
     * Read from Google when the page opens; a refusal is said, not fatal. No script: the server
     * finds the chosen profile's name itself.
     */
    private fun ytmChannelCard(p: YtmServerProvider): String {
        val sb = StringBuilder("""<form method="post" action="/connectors/${q(p.id)}/channel" class="card"><h3>${th("web_profile")}</h3>
<p class="muted">${th("web_playlists_and_liked_songs_are_read")}</p>""")
        val cached = ytmProfiles[p.id]?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000L }?.second
        val channels = if (cached != null) Result.success(cached)
            else runCatching { runBlocking { p.channels(env, library = true) } }.onSuccess { ytmProfiles[p.id] = System.currentTimeMillis() to it }
        channels.exceptionOrNull()?.let { e ->
            sb.append("""<p class="muted">${th("web_the_profiles_could_not_be_read", h(e.message ?: e.javaClass.simpleName))}</p>""")
            p.channelName(env)?.let { sb.append("""<p>${th("web_current", h(it))}</p>""") }
            return sb.append("</form>").toString()
        }
        val chosen = p.channel(env).orEmpty()
        val list = channels.getOrThrow().map { it.copy(selected = it.id == chosen) }
        val current = list.firstOrNull { it.selected } ?: list.firstOrNull { it.id.isEmpty() }
        val better = p.betterChannel(env, list)
        if (current != null && better != null) sb.append(
            """<p class="warn">${th("web_trackhop_is_using_which_has_no", h(current.name), h(better.name))}</p>""",
        )
        fun counts(c: com.xlollx.songport.ytmbridge.ChannelDto): String? {
            if (c.playlists < 0 && c.likedSongs < 0) return null
            if (c.playlists == 0 && c.likedSongs == 0) return tx("ytm_profile_nothing")
            return listOfNotNull(
                when { c.playlists < 0 -> null; c.playlists == 0 -> tx("ytm_profile_no_playlists"); else -> tp("ytm_profile_playlists", c.playlists, c.playlists) },
                when { c.likedSongs < 0 -> null; c.likedSongs == 0 -> tx("ytm_profile_no_liked"); else -> tp("ytm_profile_liked", c.likedSongs, c.likedSongs) },
            ).joinToString(" · ")
        }
        list.forEach { c ->
            val checked = if (c.id.isEmpty()) chosen.isEmpty() else c.selected
            sb.append("""<label class="row"><input type="radio" name="channel" value="${h(c.id)}"${if (checked) " checked" else ""}> ${h(c.name)}""")
            val sub = listOfNotNull(if (c.id.isEmpty()) tx("web_the_accounts_own_channel") else c.byline, counts(c)).joinToString(" · ")
            if (sub.isNotEmpty()) sb.append(""" <span class="muted">${h(sub)}</span>""")
            if (c.id == better?.id) sb.append(""" <span class="ok">${th("ytm_profile_here")}</span>""")
            sb.append("</label>")
        }
        if (list.none { it.id.isEmpty() }) sb.append("""<label class="row"><input type="radio" name="channel" value=""${if (chosen.isEmpty()) " checked" else ""}> ${th("web_the_accounts_own_channel_2")}</label>""")
        sb.append("""<p><button class="secondary">${th("deezer_profile_use")}</button></p></form>""")
        return sb.toString()
    }

    /**
     * The profile of a Deezer Family account the calls are made as (#82): its profiles with their
     * pictures, read from Deezer when the page opens; nothing for an account that is not a Family one.
     */
    private fun deezerProfileCard(p: DeezerWebServerProvider): String {
        val list = runCatching { runBlocking { p.profiles(env) } }
        list.exceptionOrNull()?.let { e ->
            return if (!p.isFamily(env)) "" else """<div class="card"><h3>${th("web_profile")}</h3><p class="muted">${th("web_the_profiles_could_not_be_read", h(e.message ?: e.javaClass.simpleName))}</p></div>"""
        }
        val profiles = list.getOrThrow()
        if (profiles.isEmpty()) return ""
        val sb = StringBuilder("""<form method="post" action="/connectors/${q(p.id)}/profile" class="card"><h3>${th("web_profile")}</h3>
<p class="muted">${th("web_a_deezer_family_account_playlists")}</p>""")
        profiles.forEach { pr ->
            val pic = pr.picture?.let { """<img src="${h(it)}" alt="" width="32" height="32" style="border-radius:50%;vertical-align:middle" loading="lazy" referrerpolicy="no-referrer">""" }
                ?: """<span style="display:inline-grid;place-items:center;width:32px;height:32px;border-radius:50%;background:#a238ff;color:#fff;font-weight:600;vertical-align:middle">${h(pr.name.trim().take(1).uppercase())}</span>"""
            sb.append("""<label class="row"><input type="radio" name="profile" value="${h(pr.id)}"${if (pr.selected) " checked" else ""}> $pic ${h(pr.name)}""")
            if (pr.holder) sb.append(""" <span class="muted">${th("web_account_holder")}</span>""")
            sb.append("</label>")
        }
        return sb.append("""<p><button class="secondary">${th("deezer_profile_use")}</button></p></form>""").toString()
    }

    /**
     * YouTube (Google API): a channel with neither playlists nor liked videos, said once per account
     * (two quota units). Only Google's chooser picks another profile, so the way out is a new sign-in.
     */
    private fun youtubeEmptyNote(p: YouTubeProvider): String {
        val key = p.id + "\n" + p.accountName(env).orEmpty()
        val empty = youtubeEmpty.getOrPut(key) { runBlocking { p.looksEmpty(env) } }
        if (!empty) return ""
        return """<div class="card"><p class="warn">${th("youtube_empty_channel")}</p>
<div class="row">${Html.postButton("/connectors/${q(p.id)}/youtube-empty-keep", tx("youtube_empty_keep"), "secondary")} ${Html.postButton("/connectors/${q(p.id)}/connect", tx("sign_in_again"))}</div></div>"""
    }

    /** What a web connector is; [steps]: and how to copy its session. */
    private fun webNote(p: CookieConnector, steps: Boolean): String = googleCheckCard(p) + (if (p is YtmServerProvider) ytmNote(steps) else webPlayerNote(p, steps)) + (if (steps) pasteSteps(p) else "") + "</div>"

    private fun ytmNote(steps: Boolean): String = """<div class="card"><p><span class="badge">${th("web_unofficial")}</span> <span class="alpha">${th("alpha")}</span></p>
<p>${if (steps) th("web_ytm_note_steps") else th("web_ytm_note")} ${th("web_not_an_official_api_google_can")}</p>
"""

    /** How to copy the session of a browser for [p], as its form takes it. */
    private fun pasteSteps(p: CookieConnector): String = when {
        p is YtmServerProvider -> """<p class="muted">${th("web_without_the_apps_hidden_browser", """<a href="https://trackhop.org/guide/docker#youtube-music-unofficial">""")}</p>"""
        p.pasteHelp != null -> p.pasteHelp!!
        !p.pastes -> ""
        else -> {
            val cookie = when (p) {
                is AppleWebServerProvider -> "<code>media-user-token</code>"
                is SoundCloudWebServerProvider -> "<code>oauth_token</code>"
                is SpotifyWebServerProvider -> th("web_cookie_and_when_listed", "<code>sp_dc</code>", "<code>sp_key</code>", "<code>sp_t</code>")
                is DeezerWebServerProvider -> "<code>arl</code>"
                // Tunefind: the names of its cookies are not known, the whole header is taken.
                else -> "<code>cookie:</code>"
            }
            """<p class="muted">${th("web_in_a_desktop_browser_signed_in", h(p.cookieSite), cookie, """<a href="https://trackhop.org/guide/docker#spotify-and-deezer-without-a-key-unofficial">""")}</p>"""
        }
    }

    /**
     * Spotify and Deezer without a key: the cookie that names the account is HttpOnly, so it is copied
     * from the developer tools' cookie list (or the Cookie header of a request) rather than from a script.
     */
    private fun webPlayerNote(p: CookieConnector, steps: Boolean): String {
        // Only the connectors still in alpha or beta say so; the stable ones are just "unofficial".
        val stage = if (p.alpha || p.beta) """ <span class="alpha">${th("alpha")}</span>""" else ""
        // In the app, Android's own words about it.
        if (BrowserEngine.place?.phone == true) return """<div class="card"><p><span class="badge">${th("web_unofficial")}</span>$stage</p><p>${h(env.appText(p.noteName))}</p>"""
        if (p is LiveOneWebServerProvider) {
            return """<div class="card"><p><span class="badge">${th("web_unofficial")}</span>$stage</p>
<p>${th("web_through_its_own_web_player_no", h(p.familyName))}</p>
"""
        }
        // Signed in on the service's own page only: nothing to copy. Audiomack's and Tunefind's own notes say all of it too.
        if (!p.pastes || p is AudiomackWebServerProvider || p is TunefindWebServerProvider) return """<div class="card"><p><span class="badge">${th("web_unofficial")}</span>$stage</p><p>${h(env.text(p.noteName))}</p>"""
        val (service, about) = when (p) {
            // The app's own notes, which say all of it.
            is AppleWebServerProvider, is SoundCloudWebServerProvider -> null to env.text(p.noteName)
            is SpotifyWebServerProvider -> "Spotify" to tx("web_spotify_without_a_developer_key")
            is DeezerWebServerProvider -> "Deezer" to tx("web_deezer_without_an_app_id_deezer")
            // Their own notes end with how to copy a session, which here is said below, in the fold.
            else -> null to tx("web_not_an_official_api_against_s", p.familyName)
        }
        return """<div class="card"><p><span class="badge">${th("web_unofficial")}</span>$stage</p>
<p>${h(about)}${if (steps && p.pasteHelp == null) " ${th("web_signed_in_with_the_cookies_of_2")}" else ""}${if (service != null) " ${th("web_not_an_official_api_against_s", service)}" else ""}</p>
"""
    }

    /**
     * The browser a pasted session comes from: the user agent typed beside it, else the browser that
     * sent the form when its user said it is the same one (what it sends with every request).
     */
    private fun pastedFrom(r: Req): BrowserIdentity? = BrowserIdentity.pasted(r.form["userAgent"])
        ?: r.form["samebrowser"]?.let { BrowserIdentity.of({ n -> r.ex.requestHeaders.getFirst(n) }) }?.takeUnless { phone(r) }
    /** A phone's browser: the web players' desktop pages are not for it, and nobody copies cookies from one. */
    private fun phone(r: Req): Boolean = r.ex.requestHeaders.getFirst("User-Agent").orEmpty().contains("Mobi") || r.ex.requestHeaders.getFirst("sec-ch-ua-mobile") == "?1"

    /** The pasted cookies: a Cookie header, cookies.txt or a JSON export, and optionally the browser's user agent; [folded] under the browser's sign-in. */
    private fun cookieForm(p: CookieConnector, folded: Boolean = false): String =
        (if (folded) """<details class="card"><summary>${h(env.text("browser_paste_instead"))}</summary>""" + (if (Auth.appRedirect == null) pasteSteps(p) else "") else "") +
        """<form method="post" action="/connectors/${q(p.id)}/connect" class="card">
<label>${h(p.pasteLabel)}</label>
<textarea name="cookies" rows="6" required autocomplete="off" spellcheck="false" placeholder="${th("web_the_cookie_header_cookies_txt_or", h(p.cookieExample))}"></textarea>
<label>${th("web_your_browsers_user_agent_optional")}</label>
<input type="text" name="userAgent" autocomplete="off" placeholder="Mozilla/5.0 … Chrome/… Safari/537.36">
${if (Auth.appRedirect != null) "" else """<label class="check"><input type="checkbox" name="samebrowser" checked> ${h(env.text("browser_same"))}</label>"""}
<p class="muted">${th("web_stored_only_in_this_servers_data")}</p>
<p><button>${th("connect")}</button></p></form>""" + (if (folded) "</details>" else "")

    /**
     * Last.fm without an API key (#134): the signed-in last.fm web session, pasted as cookies, lets
     * Trackhop love and unlove tracks the way the site does (unofficial: not in the Microsoft Store package).
     */
    private fun lastFmWebSessionCard(p: LastFmProvider): String {
        val saved = p.webCookies(env) != null
        return """<form method="post" action="/connectors/${q(p.id)}/lastfm-web" class="card"><h3>${h(env.text("lastfm_web_cookies_title"))}</h3>
<p class="muted">${h(env.text("lastfm_web_cookies_desc"))}</p>${if (saved) """<p><span class="ok">${th("web_web_session_saved")}</span></p>""" else ""}
<label>${th("web_cookies_of_last_fm")}</label>
<textarea name="cookies" rows="4" required autocomplete="off" spellcheck="false" placeholder="${th("web_sessionid_csrftoken_the_cookie")}"></textarea>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>"""
    }

    /** The way in that needs no key for [p] (Spotify without Premium: Spotify (web)), where this server offers it and it works. */
    internal fun keylessRoute(p: MusicProvider): MusicProvider? =
        if (p.serviceId != com.xlollx.songport.providers.SpotifyProvider.SERVICE || !SpotifyWebServerProvider.worksHere) null
        else Providers.services().firstOrNull { it.serviceId == SpotifyWebServerProvider.SERVICE }

    /** Spotify (web) does not work here for now: said first on its page, before anybody copies cookies. Empty for the others. */
    private fun notWorkingHere(p: MusicProvider): String =
        if (p is SpotifyWebServerProvider && !SpotifyWebServerProvider.worksHere) """<div class="card err">${h(env.text(SpotifyWebServerProvider.UNAVAILABLE))}</div>""" else ""

    /** Your own key for an OAuth service: the setup steps of the app, with this server's redirect address. */
    private fun oauthSetup(p: OAuthProvider, host: String? = null): String {
        val guide = p.setupGuide
        val sb = StringBuilder("""<form method="post" action="/connectors/${q(p.id)}/settings" class="card">""")
        // Spotify without Premium gets no key: its first step names Spotify (web), where this server has it.
        val route = keylessRoute(p)
        if (guide != null) {
            sb.append("""<p>${h(env.text(guide.whyName))}</p><ol>""")
            env.textArray(guide.stepsArrayName).forEachIndexed { i, step ->
                val link = guide.stepUrls.getOrNull(i)?.let { """ <a href="${h(com.xlollx.songport.providers.GoogleSignIn.chooseAccount(it))}" target="_blank" rel="noopener">${th("web_open")}</a>""" } ?: ""
                val text = when {
                    i > 0 -> step
                    route != null -> step + " " + env.text("setup_spotify_no_key_route", route.displayName)
                    // No way round here for now: said at the first step, not after the last.
                    p.serviceId == com.xlollx.songport.providers.SpotifyProvider.SERVICE && !SpotifyWebServerProvider.worksHere -> step + " " + env.text("web_spotify_needs_premium_here")
                    else -> step
                }
                sb.append("<li>${h(text)}$link</li>")
            }
            sb.append("</ol>")
            // The way that worked before a quicker one (kept as a fallback; Docker opened from another computer needs it).
            guide.longStepsArrayName?.let { name ->
                sb.append("""<details><summary>${h(env.text("setup_long_way_show"))}</summary><ol>""")
                env.textArray(name).forEachIndexed { i, step ->
                    val link = guide.longStepUrls.getOrNull(i)?.let { """ <a href="${h(com.xlollx.songport.providers.GoogleSignIn.chooseAccount(it))}" target="_blank" rel="noopener">${th("web_open")}</a>""" } ?: ""
                    sb.append("<li>${h(step)}$link</li>")
                }
                sb.append("</ol></details>")
            }
        }
        val opened = Auth.callbackBase(host, env.baseUrl)
        val base = Auth.callbackBase(p, host, env.baseUrl)
        val relay = guide?.needsRedirectUrl != true && Auth.needsRelay(base)
        val inApp = Auth.appRedirect != null
        val redirect = if (guide?.needsRedirectUrl == true) env.store.data.settings.deezerRedirectUrl.ifBlank { env.redirectUri } else if (inApp) guide?.redirectUri ?: env.redirectUri else Auth.redirectFor(base)
        sb.append("""<p>${th("web_redirect_address_for_this_server", h(redirect))}</p>""")
        if (inApp) Unit else if (base != opened) {
            // localhost, which Spotify refuses: its other name, where the sign-in comes back and so where it starts.
            sb.append("""<p class="warn">${h(env.text("web_spotify_localhost", base)).replace(h(base), """<a href="${h(base)}/connectors/${q(p.id)}" style="color:inherit;text-decoration:underline">${h(base)}</a>""")}</p>""")
        } else if (relay) {
            sb.append("""<p class="muted">${th("web_the_service_only_accepts_https_or", h(base))}</p>""")
        } else {
            sb.append("""<p class="muted">${th("web_this_address_comes_from_songport", h(env.baseUrl))}</p>""")
        }
        if (!inApp && base == opened && base != env.baseUrl.trimEnd('/')) {
            sb.append("""<p class="muted">${th("web_you_opened_this_page_at_not", h(base), h(env.baseUrl))}</p>""")
        }
        val label = guide?.let { env.text(it.fieldLabelName) } ?: tx("setup_field_client_id")
        sb.append("""<label>${h(label)}</label><input type="text" name="clientId" value="${h(p.ownClientId(env).orEmpty())}" autocomplete="off">""")
        if (guide?.needsSecret == true) {
            sb.append(savedSecretField(tx("setup_field_secret"), tx("setup_field_secret"), "clientSecret", p.ownClientSecret(env) != null, "new-password"))
        }
        if (guide?.needsRedirectUrl == true) {
            sb.append("""<label>${th("web_redirect_url_https")}</label><input type="url" name="redirect" value="${h(env.store.data.settings.deezerRedirectUrl)}" placeholder="${h(env.redirectUri)}">""")
        }
        sb.append("""<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        // Google's "Download JSON": both values from the file, nothing to copy by hand, as in the app.
        if (p.serviceId == com.xlollx.songport.providers.YouTubeProvider.SERVICE) sb.append("""<form method="post" action="/connectors/${q(p.id)}/client-file" enctype="multipart/form-data" class="card"><label for="gfile">${h(env.text("setup_import_google_file"))}</label><input type="file" id="gfile" name="file" accept=".json,application/json" required><p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        if (route != null) sb.append("""<div class="card">${Html.postButton("/connectors/add", env.text("setup_use_route", route.displayName), "secondary", mapOf("service" to route.serviceId))}</div>""")
        sb.append(
            if (p.isConfigured(env)) """<div class="card">${Html.postButton("/connectors/${q(p.id)}/connect", tx("connect"))} <span class="muted">${th("web_youll_sign_in_on_and_come", h(p.authDomain ?: p.displayName))}</span></div>"""
            else """<div class="card muted">${th("web_save_your_key_first_then_connect")}</div>""",
        )
        return sb.toString()
    }

    /**
     * The field of a secret that is never shown back: [name], and with one [saved] the box "clearsecret" that
     * removes it, since the empty field keeps it. [empty]: the label with none saved.
     */
    internal fun savedSecretField(label: String, empty: String, name: String, saved: Boolean, autocomplete: String): String =
        """<label>${h(if (saved) tx("web_saved_leave_empty_to_keep_it", label) else empty)}</label><input type="password" name="$name" autocomplete="$autocomplete">""" +
            if (saved) """<label class="check inline"><input type="checkbox" name="clearsecret"> ${th("web_remove_the_saved_secret")}</label>""" else ""

    /** "&project=<number>" from a Google client ID (its project's number), for the Audience page link. */
    private fun projectOf(clientId: String?): String =
        clientId?.trim()?.let { Regex("""^(\d{6,})-""").find(it)?.groupValues?.get(1) }?.let { "&project=$it" } ?: ""

    private fun callback(r: Req) {
        // Deezer puts the token in the fragment, which never reaches a server: the page posts it back
        // (a form of this page, so never in an address a proxy's log keeps, and never from another site).
        val params = if (r.method == "POST") r.form else r.query
        if (params.isEmpty()) {
            return send(
                r.ex, 200,
                page(tx("web_signing_in"), """<p class="muted">${th("web_one_moment")}</p><script>
if (location.hash.length > 1) {
  var f = document.createElement('form'); f.method = 'post'; f.action = location.pathname;
  new URLSearchParams(location.hash.substring(1)).forEach(function (v, k) { var i = document.createElement('input'); i.type = 'hidden'; i.name = k; i.value = v; f.appendChild(i); });
  history.replaceState(null, '', location.pathname); document.body.appendChild(f); f.submit();
} else location.replace('/connectors?err=' + encodeURIComponent(${kotlinx.serialization.json.JsonPrimitive(tx("web_nothing_came_back"))}));
</script>"""),
            )
        }
        // A token in the address: any page could have sent the browser there. Only the posted form is taken.
        if (r.method != "POST" && "access_token" in params) return redirect(r.ex, "/connectors?err=${q(env.text("auth_state_mismatch"))}")
        val result = runCatching { runBlocking { auth.complete(params) } }
        result.onSuccess { p ->
            env.log("auth", "${p.id} connected")
            redirect(r.ex, "/connectors/${q(p.id)}?ok=${q(tx("web_connected"))}")
        }.onFailure { e ->
            env.log("auth", "sign-in failed: ${e.message}")
            redirect(r.ex, "/connectors?err=${q(e.message ?: e.javaClass.simpleName)}" + if (e is GoogleTestUserNeeded) "&fix=google-test-users" + projectOf(env.store.data.settings.clientIds[com.xlollx.songport.providers.YouTubeProvider.SERVICE]) else "")
        }
    }

    // ------------------------------------------------------------------ syncs

    private fun syncs(r: Req, rest: List<String>) {
        when {
            rest == listOf("new") -> newSync(r)
            rest == listOf("new", "pick") && r.method != "POST" -> pickPage(r, null)
            rest == listOf("radio") && !env.may(Permissions.RADIO) -> send(r.ex, 403, page(tx("radio_badge_desc"), NOT_ALLOWED))
            rest == listOf("radio") -> if (r.method == "POST") radioCreate(r) else radioNew(r)
            rest == listOf("shazam") -> if (r.method == "POST") shazamCreate(r) else shazamNew(r)
            rest == listOf("crowd") || rest == listOf("spread") -> crowdPages(r, rest[0])
            rest == listOf("all") && r.method == "POST" -> {
                startSyncs(env.store.data.jobs.filter { it.enabled })
                redirect(r.ex, "/")
            }
            rest == listOf("stop-all") -> { if (r.method == "POST") runner.stopAll(); redirect(r.ex, "/") }
            rest == listOf("paused-for-undo") -> if (r.method == "POST") pausedForUndoAnswer(r) else redirect(r.ex, "/")
            rest == listOf("pause-all") -> { if (r.method == "POST") runner.pauseAll(); redirect(r.ex, "/") }
            rest == listOf("resume-all") -> { if (r.method == "POST") runner.resumeAll(); redirect(r.ex, "/") }
            // The home page's Select: several syncs run, turned on or off, or deleted at once (BulkSyncs.kt).
            rest == listOf("likes-by-date") -> if (r.method == "POST") likesByDatePost(r) else redirect(r.ex, "/syncs/new")
            rest == listOf("bulk") -> if (r.method == "POST") bulkSyncs(r) else redirect(r.ex, "/?select=1")
            rest.isEmpty() && r.method == "POST" -> createSync(r)
            rest.isEmpty() -> redirect(r.ex, "/")
            else -> {
                val job = env.store.job(rest[0]) ?: return send(r.ex, 404, page(tx("web_unknown_sync"), "<p><a href=\"/\">${th("nav_back")}</a></p>"))
                val back = "/syncs/${q(job.id)}"
                if (rest.getOrNull(1) == "review") return review(r, job, rest.drop(2))
                if (rest.getOrNull(1) == "removals") return heldRemovals(r, job)
                if (rest.getOrNull(1) == "matches" && rest.size == 2) return if (r.method == "POST") matchRowAction(r, job) else matchViewPage(r, job)
                if (rest.drop(1) == listOf("matches", "change") && r.method != "POST") return changeMatchPage(r, job)
                // A sync of a multi sync is shown, run and changed with its group.
                // Deleted by itself, it would leave the group's other syncs running without it.
                multiOf(job)?.let { g ->
                    if (r.method != "POST") return redirect(r.ex, "/multi/${q(g.id)}")
                    if (rest.getOrNull(1) == "delete") return redirect(r.ex, "/multi/${q(g.id)}?err=${q(tx("web_is_part_of_the_multi_sync", job.name, g.name))}")
                }
                if (r.method != "POST") return when (rest.drop(1)) {
                    listOf("edit") -> editPage(r, job)
                    listOf("pick") -> pickPage(r, job)
                    listOf("style") -> stylePage(r, job)
                    else -> syncPage(r, job)
                }
                when (rest.getOrNull(1)) {
                    // From a card of the list: back to it, as the list was.
                    "run" -> { runner.start(job); redirect(r.ex, homeBack(r.form, "sync-${job.id}") ?: back) }
                    // "Search again the N not found" (#103): the last run's misses are forgotten, then it runs.
                    "retry-not-found" -> { if (!runner.isRunning(job.id)) { env.store.forgetLastMisses(job); runner.start(job) }; redirect(r.ex, back) }
                    "preview" -> startPreview(r, job)
                    // After a run stopped by the target's size check: the user says the smaller target is real.
                    // Or by a big change whose copy of the destination could not be made: the user goes ahead without it.
                    "run-anyway" -> { Api.confirmAnyway(env, job); runner.start(job); redirect(r.ex, back) }
                    "stop" -> { SyncState.stop(job.id); redirect(r.ex, homeBack(r.form, "sync-${job.id}") ?: back) }
                    "pause" -> { SyncState.pause(job.id); redirect(r.ex, back) }
                    "resume" -> { SyncState.resume(job.id); redirect(r.ex, back) }
                    // Stopped by the day's limit: whether it goes on by itself once that renews (DailyResume).
                    "continue" -> { setContinues(listOf(job), r.form["on"] == "true"); redirect(r.ex, back) }
                    "toggle" -> { enablePair(job, !job.enabled); redirect(r.ex, homeBack(r.form, "sync-${job.id}") ?: back) }
                    // The star, on both halves of a two-way sync, as the app's card menu.
                    "favorite" -> {
                        env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == job.id || it.id == job.linkedJobId || it.linkedJobId == job.id) it.copy(favorite = !job.favorite) else it }) }
                        redirect(r.ex, homeBack(r.form, "sync-${job.id}") ?: back)
                    }
                    "style" -> { saveStyle(r, job, starOnly = false); redirect(r.ex, "/#sync-${q(job.id)}") }
                    "schedule" -> {
                        // The editor's page (editPage) sends the two playlists too; what is refused there goes back to it as it was typed.
                        val editor = "dst" in r.form
                        fun refuse(why: String) = redirect(r.ex, if (editor) "$back/edit?" + NewSyncForm(r.rawForm).query() + "&err=${q(why)}" else "$back?err=${q(why)}")
                        if (job.radio == null && writesToSynology(Providers.byId(r.form["dst"] ?: job.target.provider)) && r.form["synologyAck"] != "on")
                            return refuse(env.text("synology_write_warning_body") + " " + env.text("synology_write_understand") + "?")
                        val ends = if (!editor || twinOriginal(job) != null) job.source to job.target else runCatching { endsOf(r.form, job) }.getOrElse { return refuse(it.message ?: tx("web_error")) }
                        val s = runCatching { Schedule.valueOf(r.form["schedule"].orEmpty()) }.getOrDefault(job.schedule)
                        val name = r.form["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: job.name
                        val pick = pickedColour(r.form)
                        // The page's own form also carries the star, the tags and the colour's name.
                        val grouped = r.form["groups"] == "1"
                        val tags = if (grouped || r.form["tagged"] == "1") tagsOf(r.form["tags"]) else job.tags
                        val on = if (r.form["enabledIs"] == "1") r.form["enabled"] == "on" else job.enabled
                        val timed = withSavedSchedule(withTiming(movedTo(job, ends).copy(name = name, schedule = s, favorite = if (grouped) r.form["favorite"] != null else job.favorite, tags = tags, enabled = on, scheduledOn = if (on && !job.enabled) null else job.scheduledOn), r), r.form)
                        // A radio sync's form has no choice about changes: its source only grows.
                        val changed = if (job.radio != null) timed else withMatching(withDescription(withOwnFiles(withCover(withRatings(withChanges(timed, r), r), r), r), r), r.form)
                        // Two-way and its removals, where the form offers them (see pairFields).
                        val paired = job.linkedJobId?.let { env.store.job(it) } != null
                        val offered = r.form["pair"] == "1"
                        // What the form says of two-way may be refused (someone else's playlist, a service that does not
                        // answer now): the rest of the form is saved all the same, and the page says why that is not.
                        var refused: String? = null
                        val saved = runCatching {
                            val twoWay = if (offered) r.form["twoWay"] == "on" else null
                            pairing(job, changed, twoWay, if (offered) twoWay == true && r.form["twoWayRemovals"] == "on" else if (paired) r.form["twoWayRemovals"] == "on" else null)
                        }.recoverCatching { e -> refused = if (e is MultiSyncPart) tx("web_it_is_part_of_the_multi", multiOf(job)?.name) else e.message ?: e.javaClass.simpleName; pairing(job, changed, null, null) }
                            .getOrElse { return refuse(it.message ?: tx("web_error")) }
                        saveStarsKept(r.form, r.form["copyRatings"] == "on")
                        val warning = conflictWarning(saved)
                        // The colour and its name as the app's "Style" saves them: a name makes or renames a
                        // label for every sync wearing it. A form without the name leaves the labels alone.
                        val labelName = if (grouped) r.form["labelName"].orEmpty() else Labels.find(env.store.data.settings.labels, pick)?.name.orEmpty()
                        env.store.update { d ->
                            Labels.styled(d.copy(jobs = d.jobs.map { if (it.id == saved.id) saved else it }), setOf(saved.id), pick, labelName)
                        }
                        env.store.job(saved.id)?.let { settlePair(job, it) }
                        val rest = warning?.let { " $it" }.orEmpty()
                        val shown = multiOf(job)?.let { "/multi/${q(it.id)}" } ?: back
                        redirect(r.ex, refused?.let { "$shown?err=${q(tx("web_saved_except_two_way", it, rest))}" } ?: "$shown?ok=${q(tx("web_lidarr_saved") + rest)}")
                    }
                    "radio" -> {
                        if (!env.may(Permissions.RADIO)) return send(r.ex, 403, page(tx("radio_badge_desc"), NOT_ALLOWED))
                        val base = job.radio ?: return redirect(r.ex, back)
                        val (radio, problem) = radioWindow(r.form, base)
                        if (radio == null) return redirect(r.ex, "$back?err=${q(problem!!)}")
                        env.store.upsertJob(job.copy(radio = radio))
                        runner.radio.tick(java.time.LocalDateTime.now())
                        redirect(r.ex, "$back?ok=${q(tx("web_saved_2", timingSaid(radio)))}")
                    }
                    "delete" -> { deletePair(job); redirect(r.ex, homeBack(r.form, "syncs") ?: "/") }
                    // The order of the list, of Run all and of the app's widgets, as in the app's card menu.
                    "move" -> {
                        // Positions are those of the list as shown: the starred syncs first.
                        val at = shownOrder(env.store.data).indexOfFirst { it.id == job.id }
                        val wanted = when (val to = r.form["to"]) {
                            "up" -> at - 1
                            "down" -> at + 1
                            "top" -> 0
                            // A position typed as a number, counted from 1.
                            else -> to?.trim()?.toIntOrNull()?.minus(1)
                        }
                        if (wanted != null) env.store.moveJob(job.id, storePlace(env.store.data, job.id, wanted.coerceAtLeast(0)))
                        redirect(r.ex, "/#" + (multiOf(job)?.let { "multi-${it.id}" } ?: "sync-${job.id}"))
                    }
                    else -> send(r.ex, 404, errorPage(404))
                }
            }
        }
    }

    internal fun usable(p: MusicProvider) = !p.requiresAuth || p.isConnected(env)

    /** What a link to a playlist on [src] looks like, for the form's hint. */
    internal fun linkHint(src: MusicProvider): String = when (src.serviceId) {
        com.xlollx.songport.sync.NeteasePublic.SERVICE -> "https://music.163.com/#/playlist?id=…"
        com.xlollx.songport.sync.AnghamiPublic.SERVICE -> "https://play.anghami.com/playlist/…"
        com.xlollx.songport.sync.QqMusicPublic.SERVICE -> "https://y.qq.com/n/ryqq/playlist/…"
        com.xlollx.songport.sync.JioSaavnPublic.SERVICE -> "https://www.jiosaavn.com/featured/…"
        com.xlollx.songport.sync.GaanaPublic.SERVICE -> "https://gaana.com/playlist/…"
        com.xlollx.songport.sync.TunefindPublic.SERVICE -> "https://www.tunefind.com/show/…"
        com.xlollx.songport.providers.PlaylistUrlProvider.SERVICE -> "https://example.org/my-playlist.xspf"
        else -> "https://soundcloud.com/user/sets/…"
    }

    /** The playlist a pasted link names on [src]: the link itself, or where a short link lands. */
    internal suspend fun linkedPlaylist(src: MusicProvider, text: String): String? {
        if (PluginSources.isPlugin(src.id)) return Providers.plugins()?.resolve(env, text, only = src.id)?.playlistId
        PlaylistLinks.parse(text)?.takeIf { it.providerId == src.serviceId }?.let { return it.playlistId }
        if (src.serviceId == SoundCloudPublic.SERVICE) return SoundCloudPublic.pathFromLink(text)
        val url = Regex("""https?://[^\s<>"']+""").find(text)?.value ?: return null
        val landing = runCatching { com.xlollx.songport.net.Http.follow(url) }.getOrNull() ?: return null
        return (PlaylistLinks.parse(landing.url) ?: PlaylistLinks.parseAll(landing.page).firstOrNull())
            ?.takeIf { it.providerId == src.serviceId }?.playlistId
    }

    /**
     * When a link pasted for [src] belongs to another service: a sentence pointing to that service, or null.
     * Which service and what to call it is [WrongSource]'s, which the app words in its own strings (the same
     * sentences: wrong_source_pick, wrong_source_unreadable). A connector answers to its links' id
     * ([WrongSource.linkId]: YouTube Music's "ytm" to "youtube", a web route's "spotify_bridge" to "spotify"),
     * so its own links are never another service's; and a service is called by its plain name ([brand]:
     * "SoundCloud", not the connector's "SoundCloud (public links, unofficial)").
     */
    internal fun wrongSourceHint(src: MusicProvider, text: String): String? {
        val h = WrongSource.hint(text, WrongSource.linkId(src.serviceId)) { id ->
            Providers.services().firstOrNull { WrongSource.linkId(it.serviceId) == id }?.brand
        } ?: return null
        return Texts.t(if (h.available) "wrong_source_pick" else "wrong_source_unreadable", h.name)
    }

    /** Synology Audio Station as a sync's destination: writing to it is experimental, so the form asks for an "I understand". */
    internal fun writesToSynology(dst: MusicProvider?): Boolean = dst?.serviceId == com.xlollx.songport.providers.SynologyProvider.SERVICE

    /** The warning and the required tick of a sync's form with Synology as the destination; nothing for another one. */
    internal fun synologyField(dst: MusicProvider?, acked: Boolean = false, optional: Boolean = false): String = if (!writesToSynology(dst)) "" else """
<div class="card err"><p><b>${h(env.text("synology_write_warning_title"))}</b></p><p>${h(env.text("synology_write_warning_body"))}</p>
<label class="check"><input type="checkbox" name="synologyAck"${if (optional) "" else " required"}${if (acked) " checked" else ""}> ${h(env.text("synology_write_understand"))}</label></div>"""

    /** A new sync's form that was refused: shown again as it was sent, with why, so nothing has to be chosen twice. */
    private class Refused(val form: Map<String, String>, val why: String)

    private fun newSync(r: Req, refused: Refused? = null) {
        // From the switch of a multi sync's form: its two first playlists are the source and the destination here (NewSyncForm).
        val moved = if (refused != null) NewSyncForm(r.rawForm) else typedIn(r)
        val typed = if (refused != null) moved else moved.arrived(NewSyncForm.Kind.CLASSIC, writableServices().map { it.id }.toSet())
        val sent = refused?.form ?: typed.map
        val src = sent["src"]?.let { Providers.byId(it) }
        val connected = multiConnectors().filter(::usable).filter { !com.xlollx.songport.sync.RadioConnectors.isRadio(it.id) || env.may(Permissions.RADIO) }
        // Link-only sources need nothing added or connected: they are always offered as a source, and so
        // are the File playlists (Tools › File playlists works without adding File to the services: #138)
        // and the source a page sent here with ("Send to a service").
        val list = sourceServices(src)
        val dst = sent["dst"]?.let { Providers.byId(it) }
        // Both services known; those a switch brought back as only shown, never chosen, are asked for again.
        val both = src != null && dst != null && (moved.from == null || (typed.chosen("src") && typed.chosen("dst")))
        // A radio station or Shazam as the source: their own page, with the station or Shazam's playlist chosen.
        if (both && src != null && dst != null && com.xlollx.songport.sync.RadioConnectors.isRadio(src.id)) return redirect(r.ex, "/syncs/radio?connector=${q(src.id)}&dst=${q(dst.id)}")
        if (both && src != null && dst != null && src.id == com.xlollx.songport.sync.RadioConnectors.SHAZAM) return redirect(r.ex, "/syncs/shazam?dst=${q(dst.id)}")
        // "Send to a service" from a File playlist: that file is the source, chosen beforehand.
        val srcPlaylist = sent["srcPlaylist"].orEmpty()
        val body = StringBuilder(refused?.let { """<div class="card err">${h(it.why)}</div>""" } ?: notice(r))
        // A file sent to a service goes to a service, not back into File (nor to Last.fm's loved tracks).
        val targets = list.filter { it.canWrite && usable(it) && (src == null || it.id != src.id) && (srcPlaylist.isEmpty() || it.canCreatePlaylists) }
        // Playlists that came from a file are a source of their own, with nothing connected too.
        val files = csvFiles().isNotEmpty()
        if (connected.isEmpty() && list.none { com.xlollx.songport.diy.DiyServices.isDiy(it.id) } && (!files || dst == null && targets.isEmpty())) {
            body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
            return send(r.ex, 200, page(tx("new_sync"), body.toString()))
        }
        val status = if (refused != null) 400 else 200
        if (!both || src == null || dst == null) {
            if (targets.none { it !is LocalFilesProvider }) body.append("""<div class="card">${th("web_to_put_a_files_playlist_on", """<a href="/connectors">""")}</div>""")
            fun options(writable: Boolean) = (if (writable) targets else list)
                .joinToString("") { """<option value="${h(it.id)}"${if (it.id == (if (writable) dst else src)?.id) " selected" else ""}>${h(it.label(env))}</option>""" }
            // A wide window asks for the two services first; a phone has the whole form at once, as the app.
            body.append(
                """<div class="wd"><form method="get" action="/syncs/new">${NewSyncForm.ENTER}${newSyncKinds("classic:" + listOf("src", "dst").filterNot { typed.chosen(it) }.joinToString(","))}<div class="card">${typed.hidden { it == "src" || it == "dst" || it == NewSyncForm.OPEN }}<label>${th("transfer_from")}</label><select name="src">${options(false)}</select>
<label>${th("transfer_to")}</label><select name="dst">${options(true)}</select><p class="pin"><button>${th("diy_next")}</button>${PhoneLook.cancel("/")}</p></div></form></div>""",
            )
            val from = src?.takeIf { typed.chosen("src") }
            // Where there is one place to write to, nothing is left to choose.
            val to = dst?.takeIf { typed.chosen("dst") } ?: targets.singleOrNull()
            body.append("""<div class="ph">${newSyncEditor(r, typed, from, to, "", "")}</div>""")
            return send(r.ex, status, page(tx("new_sync"), body.toString()))
        }
        // Read now; back from the page where one is chosen, what it has just read will do.
        val age = if (r.query[NewSyncForm.KEPT] == "1") PlaylistShelf.KEEP else 0
        // Nothing to list where only a pasted link can be the source (SoundCloud without an account too).
        val onlyLinks = onlyLinks(src)
        val srcLists = runCatching { if (onlyLinks) emptyList() else runBlocking { shelf.lists(env, src, age) }.from }
        val dstLists = runCatching { runBlocking { shelf.lists(env, dst, if (dst.id == src.id) PlaylistShelf.CHOOSING else age) }.to }
        srcLists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(src.label(env))}: ${h(it.message)}</div>""") }
        dstLists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(dst.label(env))}: ${h(it.message)}</div>""") }
        fun opts(ps: List<Playlist>, chosen: String = "") = ps.joinToString("") { p ->
            """<option value="${h(p.id)}"${if (chosen.isNotEmpty() && p.id == chosen) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>"""
        }
        // None is chosen for the person: the first of a list is not what they asked for, and on a phone it would not even show.
        fun none(value: String, chosen: Boolean) = """<option value="$value"${if (chosen) " selected" else ""}>${th("editor_choose_playlist")}</option>"""
        // Only what the services list can be chosen: anything else in the address is not repeated in the page.
        val given = srcPlaylist.takeIf { id -> srcLists.getOrNull()?.any { it.id == id } != false }.orEmpty()
        val to = sent["dstPlaylist"].orEmpty().let { id -> if (id.isEmpty()) (if (dst.canCreatePlaylists) "" else NewSyncForm.NONE) else if (dstLists.getOrNull()?.any { it.id == id } != false) id else NewSyncForm.NONE }
        // A list that did not answer keeps what was chosen from it before.
        fun kept(id: String, read: Result<List<Playlist>>) = if (id.isEmpty() || id == NewSyncForm.NONE || read.isSuccess) "" else """<option value="${h(id)}" selected>${h(id)}</option>"""
        val also = if (alsoLinks(src)) """<label>${th("web_or_a_link_that_opens", h(src.label(env)))}</label><input type="url" name="srcLink" value="${h(sent["srcLink"].orEmpty())}">""" else ""
        val from = """<div class="wd">${if (onlyLinks) """<label>${th("web_public_link_on", h(src.label(env)))}</label><input type="url" name="srcLink" placeholder="${linkHint(src)}" value="${h(sent["srcLink"].orEmpty())}">"""
            else """<label>${th("to_fix_from", h(src.label(env)))}</label><select name="srcPlaylist" data-find>${none("", given.isEmpty())}${kept(given, srcLists)}${opts(srcLists.getOrDefault(emptyList()), given)}</select>$also"""}</div>"""
        val into = """<div class="wd"><label>${th("web_to_service", h(dst.label(env)))}</label><select name="dstPlaylist" data-find>${if (to == NewSyncForm.NONE) none(to, true) else ""}${if (dst.canCreatePlaylists) "<option value=\"\">${th("web_a_new_playlist_with_the_same")}</option>" else ""}${kept(to, dstLists)}${opts(dstLists.getOrDefault(emptyList()), to)}</select></div>${wasTarget(to)}"""
        body.append(newSyncEditor(r, NewSyncForm(typed.fields.filter { it.first != "dstPlaylist" && it.first != "srcPlaylist" } + listOf("dstPlaylist" to to, "srcPlaylist" to given)), src, dst, from, into, before = refused != null || "changes" in sent))
        send(r.ex, status, page(tx("new_sync"), body.toString()))
    }

    /** The form of a new classic sync; [from] and [into]: a wide window's menus, "" where it has another form for the first step. */
    private fun newSyncEditor(r: Req, typed: NewSyncForm, src: MusicProvider?, dst: MusicProvider?, from: String, into: String, before: Boolean = "changes" in typed.map): String {
        val sent = typed.map
        val pick = "/syncs/new/pick"
        // A form shown before, refused or gone and come back: as it was sent. One that only ran as a multi sync's: its timing.
        val started = profileStart(r, typed, if (!before) null else typedJob(r, typed, null, src, dst), src, dst)
        val was = started.job
        val source = sourceEnd(src, typed)
        val none = typed["dstPlaylist"] == NewSyncForm.NONE
        fun hidden(name: String, value: String) = if (value.isEmpty()) "" else """<input type="hidden" name="$name" value="${h(value)}">"""
        val step1 = from.isEmpty() && into.isEmpty()
        val ends = hidden("src", src?.id.orEmpty()) + hidden("dst", dst?.id.orEmpty()) +
            if (step1) hidden("srcPlaylist", source.id) + hidden("srcLink", source.link) + hidden("dstPlaylist", typed["dstPlaylist"]) + (if (dst == null) "" else wasTarget(typed["dstPlaylist"]))
            else if (src != null && !onlyLinks(src) && !alsoLinks(src)) hidden("srcLink", source.link) else ""
        val options = """${started.html}<label><span class="wd">${th("web_name_of_the_sync_optional")}</span><span class="ph">${th("editor_name")}</span></label><input type="text" name="name" value="${h(sent["name"].orEmpty())}" placeholder="${h(source.name.orEmpty())}">
${lookFields(if ("tagged" in sent) typedLook(typed, null) else null)}${scheduleFields(was ?: typedTiming(typed), every = if (src is com.xlollx.songport.providers.ChatProvider) 0 else 1440)}
${optionFields(was, src, dst, new = true, pair = sent.takeIf { before }?.let { (sent["twoWay"] == "on") to (sent["twoWayRemovals"] == "on") }, first = if (src is com.xlollx.songport.providers.RulesProvider) "mirror" else "add", likes = if (step1) bothLikes(typed) else null, sent = sent)}${matchingFields(was, order = false)}"""
        // The one card of a wide window; its three parts are a phone's three cards.
        return """<div class="steps"><form method="post" action="/syncs">${NewSyncForm.ENTER}${newSyncKinds("classic")}<div class="card">${typed.hidden { !NewSyncForm.ofMulti(it) }}
$ends${sourceStep(source, pick, from)}${targetStep(targetEnd(dst, typed), none, pick, typed["newName"], source.name, into)}${synologyField(dst, acked = sent["synologyAck"] == "on")}
${step(3, "editor_step_options", "", options, only = "ph")}
<p class="pin"><span class="wd"><button>${th("tools_make_run")}</button> <a class="button secondary" href="/syncs/new">${th("nav_back")}</a></span><button class="ph">${th("web_lidarr_save")}</button><a class="button secondary ph" href="/">${th("cancel")}</a></p></div></form></div>"""
    }

    private fun createSync(r: Req) {
        // Refused: the form again, as it was sent, with why.
        fun again(why: String) = newSync(r, Refused(r.form, why))
        if (Providers.byId(r.form["src"].orEmpty()) == null) return again(tx("web_pick_a_source"))
        val dst = Providers.byId(r.form["dst"].orEmpty()) ?: return again(tx("web_pick_a_destination"))
        if (writesToSynology(dst) && r.form["synologyAck"] != "on") return again(env.text("synology_write_warning_body") + " " + env.text("synology_write_understand") + "?")
        val (source, target) = runCatching { endsOf(r.form) }.getOrElse { return again(it.message ?: tx("web_error")) }
        val job = SyncJob(
            id = UUID.randomUUID().toString(),
            name = r.form["name"].orEmpty().ifBlank { source.playlistName },
            source = source, target = target, tags = tagsOf(r.form["tags"]),
            schedule = runCatching { Schedule.valueOf(r.form["schedule"].orEmpty()) }.getOrDefault(Schedule.MANUAL),
        ).let { withAutoFollows(withMatching(withDescription(withOwnFiles(withCover(withRatings(withChanges(withSavedSchedule(withTiming(it, r), r.form), r), r), r), r), r), r.form), r.form) }
            .let { j -> runCatching { pairing(j, r.form["twoWay"] == "on", r.form["twoWay"] == "on" && r.form["twoWayRemovals"] == "on") }.getOrElse { return again(it.message ?: tx("web_error")) } }
        val warning = conflictWarning(job)
        val pick = pickedColour(r.form)
        saveStarsKept(r.form, r.form["copyRatings"] == "on")
        env.store.upsertJob(job)
        // The colour as the app's editor saves it: a saved one brings its name along, and gives it none.
        if (pick != null) env.store.update { d -> Labels.styled(d, setOf(job.id), pick, Labels.find(d.settings.labels, pick)?.name.orEmpty()) }
        env.store.job(job.id)?.let { settlePair(null, it) }
        redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(tx("web_sync_created_run_it_now_or") + (warning?.let { " $it" } ?: ""))}")
    }

    /** A sync that repeats another, or shares its target with one that mirrors removals: said once, saved all the same. */
    internal fun conflictWarning(job: SyncJob): String? = when (val c = JobConflicts.of(env.store.data.jobs, job)) {
        is JobConflicts.Conflict.Duplicate -> env.text("conflict_duplicate", c.other.name)
        is JobConflicts.Conflict.SharedTarget -> env.text("conflict_shared_target", c.others.joinToString(", ") { it.name })
        null -> null
    }

    private fun syncPage(r: Req, job: SyncJob) {
        val running = runner.isRunning(job.id)
        val body = StringBuilder(notice(r))
        body.append(jobCard(job, running, cardView(env).let { CardView(CardSize.LARGE, false, it.history, it.badge) }, home = ""))
        body.append(radioPanel(job))
        val id = q(job.id)
        body.append("""<div class="card actions"><a class="button ph" href="/syncs/$id/edit">${th("edit")}</a>""")
        if (running) {
            body.append(if (SyncState.isPaused(job.id)) Html.postButton("/syncs/$id/resume", tx("sync_resume")) else Html.postButton("/syncs/$id/pause", tx("sync_pause"), "secondary"))
        }
        // What a run would do now, changing nothing (the app's Preview).
        if (job.radio == null && !running) body.append(Html.postButton("/syncs/$id/preview", tx("preview"), "secondary"))
        if (job.radio == null) body.append("""<a class="button secondary" href="/syncs/$id/matches">${th("match_view_menu")}</a>""")
        body.append(Html.postButton("/syncs/$id/toggle", if (job.enabled) tx("charts_spotify_off") else tx("bell_turn_on"), "secondary"))
        body.append(Html.postButton("/syncs/$id/delete", tx("delete"), "danger", confirm = if (halves(job).size > 1) tx("web_delete_this_two_way_sync_and") else tx("web_delete_this_sync_the_playlists_stay")))
        body.append("</div>")
        body.append(placeCard(job))
        val schedules = Schedule.values().joinToString("") { """<option value="${it.name}"${if (it == job.schedule) " selected" else ""}>${h(scheduleName(it))}</option>""" }
        body.append(
            // On a phone the form is a page of its own, as the app's editor (editPage).
            """<form method="post" action="/syncs/$id/schedule" class="card wd" id="edit"><label>${th("editor_name")}</label><input type="text" name="name" value="${h(job.name)}">${if (job.radio != null) """<input type="hidden" name="schedule" value="MANUAL">""" else """${savedScheduleField(job)}${timingFields(job)}
${synologyField(Providers.byId(job.target.provider))}${changesFields(job)}${coverField(job, Providers.byId(job.target.provider))}${descriptionField(job, Providers.byId(job.source.provider), Providers.byId(job.target.provider))}${ratingsField(job, Providers.byId(job.source.provider), Providers.byId(job.target.provider))}${ownFilesField(job, Providers.byId(job.source.provider), Providers.byId(job.target.provider))}${pairFields(job)}${matchingFields(job)}"""}
${colourFields(job)}
<label for="tags">${th("help_tags_title")}</label><input type="text" id="tags" name="tags" value="${h(tagsTyped(job.tags))}" placeholder="genre=metal, mood=gym, kids"><p class="muted">${th("web_separated_by_commas_the_value_after", usedTags(job))}</p>
<label><input type="checkbox" name="favorite"${if (job.favorite) " checked" else ""}> ${th("web_favourite_shown_first")}</label>
<p class="pin"><button class="secondary save">${th("web_lidarr_save")}</button></p></form>""",
        )
        val reports = env.store.data.reports.filter { it.jobId == job.id }.take(10)
        if (reports.isNotEmpty()) body.append("<h2>${th("nway_last_runs")}</h2>")
        for (rep in reports) {
            body.append("""<div class="card"><div class="row"><b>${h(Html.date(rep.startedEpoch))}</b><span class="muted">${rep.durationMs / 1000} s · ${th("web_source", rep.sourceCount)} · ${th("web_destination", rep.targetCount)}</span></div>""")
            body.append(if (rep.error != null) """<p class="${if (rep.netError != null) "net" else "err"}">${h(rep.error)}</p>""" else if (rep.stopped) """<p class="muted">${th("web_stopped_before_it_started")}</p>""" else """<p class="ok">+${th("web_added", rep.added)} · ${th("web_removed", rep.removed)}${if (rep.ratingsSet > 0) " · ★ ${thp("web_ratings_set", rep.ratingsSet, rep.ratingsSet)}" else ""}</p>""")
            rep.notes.forEach { body.append("""<p class="muted">${h(it)}</p>""") }
            body.append(undoRunLink(rep, job))
            // Found and refused by the target's service when added (#95): said apart from the not found.
            val refused = rep.unmatchedTracks.filter { it.id in rep.rejected }
            if (rep.hasReview()) {
                val what = listOfNotNull(
                    (rep.unmatchedTracks.size - refused.size).takeIf { it > 0 }?.let { tp("group_not_found_count", it, it) },
                    refused.size.takeIf { it > 0 }?.let { tx("web_rejected", it) },
                    rep.reviewTracks.size.takeIf { it > 0 }?.let { tx("web_to_check_2", it) },
                    rep.removedTracks.size.takeIf { it > 0 }?.let { tx("web_removed_2", it) },
                ).joinToString(", ")
                body.append("""<div class="actions"><a class="button" href="/syncs/${q(job.id)}/review/${q(rep.id)}">${th("web_review", h(what), retryNotFoundButton(job, rep, running))}</div>""")
            }
            if (rep.unmatched.isNotEmpty()) {
                body.append("""<details><summary>${thp("group_not_found_count", rep.unmatched.size, rep.unmatched.size)}</summary>""")
                if (com.xlollx.songport.sync.Wanted.isServer(job.target.provider)) body.append("""<p><a href="/tools/wanted?sync=${q(job.id)}">${th("web_open_them_in_missing_on_my")}</a></p>""")
                body.append("<ul>")
                rep.unmatchedTracks.forEach { t -> if (t.id !in rep.rejected) body.append("<li>${h(t.artistLine)} — ${h(t.title)}</li>") }
                // A run of before listed the ones the destination refused here too, after the tracks (with its error).
                rep.unmatched.drop(rep.unmatchedTracks.size).forEach { body.append("<li>${h(it)}</li>") }
                body.append("</ul></details>")
            }
            if (refused.isNotEmpty()) {
                body.append("""<details><summary>${th("web_rejected_by", refused.size, h(label(job.target.provider)))}</summary><p class="muted">${th("web_found_and_refused_when_added_pick")}</p><ul>""")
                refused.forEach { t -> body.append("""<li>${h(t.artistLine)} — ${h(t.title)}: <span class="muted">${h(rep.rejected[t.id].orEmpty())}</span></li>""") }
                body.append("</ul></details>")
            }
            body.append("</div>")
        }
        send(r.ex, 200, page(job.name, body.toString(), refresh = if (running) 5 else null))
    }

    // ------------------------------------------------------------------ log

    private fun log(r: Req) {
        val lines = Log.recent().takeLast(500).reversed()
        // The iPhone app does both by itself (ios/app-intera, Diary.swift), with what only it knows: the pages only ask.
        val report = if (Auth.appRedirect == null) """<div class="card row"><div><b>${th("web_something_wrong")}</b><br><span class="muted">${th("web_opens_a_report_on_github_with")}</span></div><a class="button" href="${h(issueUrl())}" target="_blank" rel="noopener">${th("web_report_an_issue_on_github", communityButton())}</div>"""
        else """<div class="card"><b>${th("web_something_wrong")}</b><p class="muted">${th("diag_read_first")}</p><div class="actions"><a class="button" href="${PhoneSettings.REPORT_LOG}">${th("report_issue")}</a> <a class="button secondary" href="${PhoneSettings.SHARE_LOG}">${th("ios_share_log")}</a>${communityButton()}</div><p class="muted">${th("ios_log_copied", th("report_issue"))}</p></div>"""
        send(r.ex, 200, page(tx("tab_log"), """<div class="card row"><span class="muted">${th("runs_csv_desc")}</span><a class="button secondary" href="/tools/statistics?export=csv">${th("runs_csv")}</a></div>$report
<p class="muted">${th("web_newest_first_the_full_log_is")}${if (edition == Html.Edition.SERVER) ", ${th("web_and_docker_logs_shows_it_too")}" else ""}.</p><pre>${h(lines.joinToString("\n"))}</pre>"""))
    }

    /** A new GitHub issue with the version, the system and the log's last lines, short enough for a link. */
    internal fun issueUrl(): String {
        if (Auth.appRedirect != null) return PhoneSettings.REPORT_LOG
        val head = "**${edition.product} $version**, ${System.getProperty("os.name")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}\n\n" +
            "What happened, and what you expected:\n\n\n<details><summary>Log (last lines)</summary>\n\n```\n"
        val tail = "\n```\n</details>\n"
        val lines = ArrayList<String>()
        var size = head.length + tail.length
        // Newest last, and no more than fits a link: GitHub refuses addresses past about 8 000 characters.
        val private = com.xlollx.songport.data.PrivateData.of(env)
        for (line in Log.recent().takeLast(80).map(private::clean).asReversed()) {
            val cost = q(line).length + 3
            if (size + cost > 5_500 || lines.size >= 80) break
            lines.add(0, line); size += cost
        }
        val title = "${edition.product} ${version.substringBefore(' ')}: "
        return "https://github.com/xlollx/Trackhop/issues/new?title=${q(title)}&labels=${q("server")}&body=${q(head + lines.joinToString("\n") + tail)}"
    }
}
