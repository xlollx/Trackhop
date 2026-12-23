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

    /** The buttons of the Settings page a phone has. */
    private val SETTINGS_ACTIONS = setOf("theme", "style", "home", "isrc", "signature", "signature-remove")
    /** The buttons of a service's page a phone has: nothing that signs in, signs out, or says where a server is. */
    private val SERVICE_ACTIONS = setOf("test", "rename", "color", "channel", "profile", "forget-matches", "youtube-empty-keep")
    /** On pages a phone has, the forms it has not. */
    private val FORMS_REFUSED = mapOf(
        "ai" to mapOf("settings" to SECRETS, "forget" to SECRETS),
        "wanted" to mapOf("folder" to FOLDERS, "lidarr-save" to SECRETS, "lidarr-test" to SECRETS),
        "nolyrics" to mapOf("folder" to FOLDERS),
        "alerts" to mapOf("calendar-new" to SECRETS),
    )

    /** Why a phone may not have [path] (its decoded pieces), or null when it may. Asked before the request's body is read. */
    fun path(method: String, path: List<String>): String? {
        val top = path.firstOrNull() ?: return null
        val second = path.getOrNull(1)
        return when {
            top in setOf("api", "mcp", "oauth", "cal", ".well-known") -> API
            top == "callback" -> SIGN_INS
            top !in PAGES -> PROGRAM
            top == "tools" && second != null && second !in TOOLS -> TOOLS_REFUSED[second] ?: PROGRAM
            top == "settings" && second != null && second !in SETTINGS -> SETTINGS_REFUSED[second] ?: PROGRAM
            top == "connectors" && path.size > 2 && (path.size > 3 || path[2] !in SERVICE_ACTIONS) -> SIGN_INS
            else -> null
        }
    }

    /** Why a phone may not send [form] to [path], or null when it may. */
    fun form(path: List<String>, form: Map<String, String>): String? {
        val action = form["action"]
        return when {
            path == listOf("settings") && action !in SETTINGS_ACTIONS -> if (action == "ticketmaster" || action == "setlistfm" || action == "discogs") SECRETS else CODE
            path == listOf("settings", "phone") -> PROGRAM
            path.size >= 2 && path[0] == "tools" -> FORMS_REFUSED[path[1]]?.get(action)
            else -> null
        }
    }

    /** True for a tile of the Tools page a phone can use. */
    fun shows(href: String): Boolean = path("GET", href.trim('/').split('/').filter { it.isNotEmpty() }) == null

    /** The page that says no. */
    fun page(reason: String): String =
        """<div class="card"><p>${Html.h(reason)}</p><p class="muted">A phone can be lost or borrowed: what could give away your sign-ins, or change the computer itself, needs Trackhop's own window there.</p><p><a class="button" href="/">Back to Trackhop</a></p></div>"""
}
