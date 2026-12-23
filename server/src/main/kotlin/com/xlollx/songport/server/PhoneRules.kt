package com.xlollx.songport.server

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpContext
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpPrincipal
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.URI

/** A request that came in by the phones' door (PhoneDoor.kt), already let in: what tells [Web] it is not the computer's own. */
internal class PhoneExchange(private val ex: HttpExchange, val phone: PhoneAccess.Phone) : HttpExchange() {
    override fun getRequestHeaders(): Headers = ex.requestHeaders
    override fun getResponseHeaders(): Headers = ex.responseHeaders
    override fun getRequestURI(): URI = ex.requestURI
    override fun getRequestMethod(): String = ex.requestMethod
    override fun getHttpContext(): HttpContext = ex.httpContext
    override fun close() = ex.close()
    override fun getRequestBody(): InputStream = ex.requestBody
    override fun getResponseBody(): OutputStream = ex.responseBody
    override fun sendResponseHeaders(code: Int, length: Long) = ex.sendResponseHeaders(code, length)
    override fun getRemoteAddress(): InetSocketAddress? = ex.remoteAddress
    override fun getResponseCode(): Int = ex.responseCode
    override fun getLocalAddress(): InetSocketAddress = ex.localAddress
    override fun getProtocol(): String = ex.protocol
    override fun getAttribute(name: String): Any? = ex.getAttribute(name)
    override fun setAttribute(name: String, value: Any?) = ex.setAttribute(name, value)
    override fun setStreams(i: InputStream?, o: OutputStream?) = ex.setStreams(i, o)
    override fun getPrincipal(): HttpPrincipal? = ex.principal
}

/**
 * What a phone may not do on Trackhop Desktop (docs-dev/phone-access.md): whatever would turn a phone
 * somebody else picked up into the owner's sign-ins, or into the owner's computer. Lists of what is
 * allowed, so a page added tomorrow is refused until somebody thinks about it (PhoneRulesTest).
 */
internal object PhoneRules {
    const val TITLE = "On the computer only"
    const val SIGN_INS = "Signing in to a service, and changing its keys or its address, is done on the computer."
    const val BACKUP = "Backups, the set-up file and starting from scratch stay on the computer: they hold, or replace, everything Trackhop knows."
    const val SECRETS = "Addresses and keys that Trackhop keeps (notifications, Lidarr, the AI, the API) are changed on the computer."
    const val FOLDERS = "The computer's folders are chosen on the computer."
    const val CODE = "Plugins and updates are installed on the computer."
    const val PROGRAM = "This belongs to the computer Trackhop runs on."
    const val API = "The API and the AI assistants' connection answer on the computer only, not on the phones' address."

    const val SERVICES = "Services and radio stations are added on the computer."
    const val STATION = "From a phone a radio sync listens to a station that is already among the services. New stations are added on the computer."
    const val GROUPS = "Joining a shared playlist is done on the computer: the invite says which server Trackhop then speaks to."

    private val PAGES = Pwa.files + setOf("style.css", "hopback", "log", "files", "connectors", "tools", "settings", "notifications", "tofix", "playlists", "syncs", "multi", "health")

    /** The tools a phone has; every other one is in [TOOLS_REFUSED], or unknown and refused. */
    internal val TOOLS = setOf(
        "export", "task", "interrupted", "halfmade", "dedupe", "unplayable", "mbtags", "ai", "stats", "statistics", "releases", "wanted", "devicelogs",
        "notfound", "plex", "concerts", "setlists", "records", "transfers", "copies", "scan", "twins", "addlink", "roast", "vanished", "overlap",
        "compat", "listened", "lifetime", "myrecords", "venues", "shared", "diary", "hopback", "wrapped", "poster", "alerts", "nolyrics", "matches",
    )
    internal val TOOLS_REFUSED = mapOf("backup" to BACKUP, "config" to BACKUP, "api" to API, "lyrics" to FOLDERS)

    private val SETTINGS = setOf("phone", "schedules", "blocklist")
    private val SETTINGS_REFUSED = mapOf("reset" to BACKUP, "notifications" to SECRETS, "plugins" to CODE)

    /** The buttons of a service's page a phone has: nothing that signs in, signs out, or says where a server is. */
    private val SERVICE_ACTIONS = setOf("test", "rename", "color", "channel", "profile", "forget-matches", "youtube-empty-keep")

    /**
     * Every form a phone may send: its address ("*" is any one piece) and the values of its "action" field
     * ("" is none). What is not here is refused, so a form added tomorrow is too until somebody thinks about it.
     */
    internal val FORMS: Map<String, Set<String>> = buildMap {
        fun form(at: String, vararg actions: String) { put(at, if (actions.isEmpty()) setOf("") else actions.toSet()) }
        // The syncs.
        form("syncs")
        for (a in listOf("radio", "shazam", "crowd", "spread", "all")) form("syncs/$a")
        form("syncs/bulk", "run", "on", "off", "edit", "edit-apply", "delete", "delete-confirmed")
        for (a in listOf("run", "retry-not-found", "preview", "run-anyway", "stop", "pause", "resume", "continue", "toggle", "schedule", "radio", "delete", "move", "removals")) form("syncs/*/$a")
        for (a in listOf("resolve", "replace", "confirm", "discard", "discard-many", "ignore", "ignore-many", "keep-many", "restore")) form("syncs/*/review/*/$a")
        form("multi")
        for (a in listOf("add", "remove", "allmain", "way", "source", "schedule", "run", "stop", "continue", "delete")) form("multi/*/$a")
        form("tofix", "back", "ignore", "later", "use", "pick")
        // The playlists.
        form("playlists/*/transfer")
        form("playlists/*/*", "make", "cover", "coverimage", "rename", "delete", "remove")
        form("files")
        for (a in listOf("try", "text", "stars", "library", "library/filter")) form("files/$a")
        form("files/bulk", "zip", "delete")
        form("files/*", "delete")
        // The rest of the pages.
        form("notifications", "read", "clear")
        form("settings", "theme", "style", "home", "isrc", "signature", "signature-remove")
        form("settings/schedules", "", "delete")
        form("settings/blocklist", "", "add", "ai", "notai", "notai-rm", "remove")
        for (a in SERVICE_ACTIONS) form("connectors/*/$a")
        // The tools.
        for (t in listOf("export", "interrupted", "dedupe", "mbtags", "notfound", "plex/save", "plex/copy", "concerts", "records", "copies", "addlink", "roast", "hopback", "hopback/*/delete", "wrapped", "matches")) form("tools/$t")
        form("tools/halfmade", "continue", "dismiss")
        form("tools/unplayable", "weekly", "scan", "apply", "undo")
        form("tools/ai", "generate", "mix", "extend")
        form("tools/releases", "weekly", "file")
        form("tools/wanted", "tick", "untick")
        form("tools/devicelogs", "retention", "rename", "delete")
        form("tools/setlists", "", "file", "transfer")
        form("tools/transfers", "transfer", "delete")
        form("tools/copies/*", "", "delete")
        form("tools/scan", "", "save")
        form("tools/twins", "", "delete")
        form("tools/vanished", "hide", "show", "save")
        form("tools/overlap", "", "save")
        form("tools/compat", "", "make")
        form("tools/listened", "", "send")
        form("tools/lifetime", "", "forget", "playlist", "listenbrainz")
        form("tools/myrecords", "", "add", "bought", "playlist", "remove", "remove-ask")
        form("tools/venues", "follow", "city")
        form("tools/diary", "user", "playlist", "heard", "read")
        form("tools/shared", "leave", "run")
        form("tools/alerts", "follow", "unfollow", "mute", "unmute", "kinds", "settings", "check")
        form("tools/nolyrics", "check", "lookup", "save")
    }

    /** The forms refused on pages a phone has, with the reason to show; any other one not in [FORMS] gets [PROGRAM]. */
    internal val FORMS_REFUSED: Map<String, Map<String, String>> = mapOf(
        "connectors/add" to mapOf("" to SERVICES), "connectors/station" to mapOf("" to SERVICES),
        "settings" to mapOf("ticketmaster" to SECRETS, "setlistfm" to SECRETS, "discogs" to SECRETS, "updates" to CODE, "check" to CODE, "updater" to CODE, "updater-remove" to CODE, "update-now" to CODE),
        "tools/ai" to mapOf("settings" to SECRETS, "forget" to SECRETS),
        "tools/wanted" to mapOf("folder" to FOLDERS, "lidarr-save" to SECRETS, "lidarr-test" to SECRETS, "lidarr-preview" to SECRETS, "lidarr-send" to SECRETS),
        "tools/nolyrics" to mapOf("folder" to FOLDERS),
        "tools/alerts" to mapOf("calendar-new" to SECRETS),
        "tools/shared" to mapOf("join" to GROUPS),
    )

    /** The entry of [table] for [path]: the exact address before one with "*". */
    private fun <T> at(table: Map<String, T>, path: List<String>): T? = table[path.joinToString("/")]
        ?: table.entries.firstOrNull { (k, _) -> k.split('/').let { k2 -> k2.size == path.size && k2.indices.all { k2[it] == "*" && path[it].isNotEmpty() || k2[it] == path[it] } } }?.value

    /** Why a phone may not have [path] (its decoded pieces), or null when it may. Asked before the request's body is read. */
    fun path(method: String, path: List<String>): String? {
        val top = path.firstOrNull() ?: return if (method == "POST") PROGRAM else null
        val second = path.getOrNull(1)
        return when {
            top in setOf("api", "mcp", "oauth", "cal", ".well-known") -> API
            top == "callback" -> SIGN_INS
            top !in PAGES -> PROGRAM
            top == "tools" && second != null && second !in TOOLS -> TOOLS_REFUSED[second] ?: PROGRAM
            top == "settings" && second != null && second !in SETTINGS -> SETTINGS_REFUSED[second] ?: PROGRAM
            top == "connectors" && path.size == 2 && second in setOf("add", "station") -> SERVICES
            top == "connectors" && path.size > 2 && (path.size > 3 || path[2] !in SERVICE_ACTIONS) -> SIGN_INS
            method == "POST" && at(FORMS, path) == null -> PROGRAM
            else -> null
        }
    }

    /** Why a phone may not send [form] to [path], or null when it may. */
    fun form(path: List<String>, form: Map<String, String>): String? {
        val action = form["action"].orEmpty()
        if (at(FORMS, path)?.contains(action) == true) return null
        return at(FORMS_REFUSED, path)?.get(action) ?: PROGRAM
    }

    /** True for a tile of the Tools page a phone can use. */
    fun shows(href: String): Boolean = path("GET", href.trim('/').split('/').filter { it.isNotEmpty() }) == null

    /** The page that says no. */
    fun page(reason: String): String =
        """<div class="card"><p>${Html.h(reason)}</p><p class="muted">A phone can be lost or borrowed: what could give away your sign-ins, or change the computer itself, needs Trackhop's own window there.</p><p><a class="button" href="/">Back to Trackhop</a></p></div>"""
}
