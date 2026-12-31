package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.QrCode
import com.xlollx.songport.sync.ServerCode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// Settings › Connect the app ([AppAccess]): its page, the API's /apps calls and `trackhop apps`.

internal const val APP_PAGE = "/settings/app"

/** Desktop answers its own computer only and the iPhone app its own phone: no other device could use a code of theirs. */
internal fun Web.offersApps(): Boolean = edition == Html.Edition.SERVER && Auth.appRedirect == null

/** The row in Settings › Advanced, where the app has "Coordinate with my server"; "" where there is no such page. */
internal fun Web.appRow(): String =
    if (!offersApps() || !env.may(Permissions.API)) "" else SettingsRows.link(APP_PAGE, "phone", tx("web_app_title"), tx("web_app_desc"))

/**
 * The address the phone should use, as far as this server can tell: SONGPORT_URL when it is not this very machine's,
 * else the one the browser has open ([ex]), with https when a proxy of this network says so. Shown to be checked, never taken for sure.
 */
internal fun Web.appAddress(ex: HttpExchange?): String? {
    fun good(a: String?) = a?.let(ServerCode::address)?.takeIf { ServerCode.check(it) != ServerCode.Problem.THIS_DEVICE }
    good(env.baseUrl)?.let { return it }
    val host = ex?.requestHeaders?.getFirst("Host") ?: return null
    val near = ex.remoteAddress?.address?.let(ClientAddress::private) == true
    val scheme = if (near && ex.requestHeaders.getFirst("X-Forwarded-Proto")?.substringBefore(',')?.trim().equals("https", true)) "https" else "http"
    return good("$scheme://$host" + SubPath(env.baseUrl).prefix)
}

/** [typed] as an address for a code, or why it cannot be one ([say] puts the reason in words). */
private fun addressFor(typed: String, say: (ServerCode.Problem) -> String): Pair<String?, String?> {
    val a = ServerCode.address(typed) ?: return null to say(ServerCode.Problem.ADDRESS)
    return ServerCode.check(a)?.let { null to say(it) } ?: (a to null)
}

/** Where the app takes a pasted code, by the names it has there. */
private fun whereInApp() = listOf("tab_settings", "settings_section_advanced", "server_locks_title").joinToString(" › ") { tx(it) }

internal fun Web.appPage(r: Web.Req) {
    if (!offersApps()) return send(r.ex, 404, errorPage(404))
    if (!env.may(Permissions.API)) return send(r.ex, 403, page(tx("web_app_title"), NOT_ALLOWED))
    if (r.method == "POST") {
        when (r.form["action"]) {
            "code" -> {
                val (address, problem) = addressFor(r.form["address"].orEmpty()) { p ->
                    tx(when (p) { ServerCode.Problem.ADDRESS -> "web_app_bad_address"; ServerCode.Problem.CLEAR -> "web_app_bad_clear"; ServerCode.Problem.THIS_DEVICE -> "web_app_bad_here" })
                }
                if (address == null) return redirect(r.ex, "$APP_PAGE?err=${q(problem.orEmpty())}")
                apps.newCode(address)
            }
            "cancel" -> apps.cancel()
            "disconnect" -> {
                val a = apps.list().firstOrNull { it.id == r.form["app"] }
                if (a != null && apps.revoke(a.id)) return redirect(r.ex, "$APP_PAGE?ok=${q(tx("web_app_disconnected", a.name))}")
            }
        }
        return redirect(r.ex, APP_PAGE)
    }
    val body = StringBuilder(notice(r))
    val p = apps.waiting()
    if (p != null) {
        val link = p.code.link()
        val qr = ShareLink.qrSvg(link, 240)
        val minutes = ((p.until - System.currentTimeMillis() + 59_999) / 60_000).coerceIn(1, 5).toInt()
        body.append("""<div class="card"><p><b>${h(p.code.address)}</b></p>""")
        if (p.code.inClear) body.append("""<p class="warn">${th("web_app_clear")}</p>""")
        body.append(if (qr != null) """<p>$qr</p><p>${th("web_app_scan", h(whereInApp()))}</p>""" else """<p>${th("web_app_too_long", h(whereInApp()))}</p>""")
        body.append("""<label for="app-code">${th("web_app_text")}</label><p class="row"><input type="text" id="app-code" value="${h(link)}" readonly onfocus="this.select()"> <button type="button" class="secondary" onclick="var i=document.getElementById('app-code');i.select();(navigator.clipboard?navigator.clipboard.writeText(i.value):Promise.reject()).catch(function(){document.execCommand('copy')})">${th("setup_copy")}</button></p>
<p class="muted">${th("web_app_until", minutes)}</p><div class="actions">${Html.postButton(APP_PAGE, tx("cancel"), "secondary", mapOf("action" to "cancel"))}</div></div>""")
    } else {
        when (val l = apps.outcome()) {
            is AppAccess.Last.Connected -> apps.list().firstOrNull { it.id == l.id }?.let { body.append("""<div class="card ok">${th("web_app_connected", h(it.name))}</div>""") }
            is AppAccess.Last.Twice -> body.append("""<div class="card err">${th("web_app_twice")}</div>""")
            null -> {}
        }
        body.append("""<form method="post" action="$APP_PAGE" class="card"><input type="hidden" name="action" value="code"><p>${th("web_app_what")}</p>""")
        if (unprotected) body.append("""<p class="warn">${th("web_app_no_password")}</p>""")
        body.append("""<label for="app-address">${th("web_app_address")}</label><input type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" id="app-address" name="address" value="${h(appAddress(r.ex).orEmpty())}" placeholder="http://192.168.1.10:8080" required>
<p class="muted">${th("web_app_address_hint")}</p><p><button>${th("web_app_show")}</button></p></form>""")
    }
    body.append("""<div class="card" id="apps"><h3>${th("web_app_list")}</h3>""")
    val all = apps.list()
    if (all.isEmpty()) body.append("""<p class="muted">${th("web_app_none")}</p>""")
    all.forEach { a ->
        body.append("""<div class="row"><div><b>${h(a.name)}</b><br><span class="muted">${th("web_app_when", h(Html.date(a.created)), h(Html.date(a.lastUsed)))}</span></div>""" +
            Html.postButton(APP_PAGE, tx("disconnect"), "secondary", mapOf("action" to "disconnect", "app" to a.id), confirm = tx("web_app_confirm", a.name)) + "</div>")
    }
    body.append("</div>")
    // The page follows the phone: once the code is used it says who came.
    send(r.ex, 200, page(tx("web_app_title"), body.toString(), refresh = if (p != null) 5 else null))
}

// ------------------------------------------------------------------ API

private const val WHAT = "Trackhop Desktop answers its own computer only: a phone cannot connect to it."

internal fun appJson(a: AppAccess.App) = buildJsonObject { put("id", a.id); put("name", a.name); put("created", a.created); put("lastUsed", a.lastUsed) }

/** POST /apps/link, the one call that comes with a code and no token: false for any other. */
internal fun Web.apiAppLink(ex: HttpExchange, method: String, rest: List<String>, auth: String?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("apps", "link") || method != "POST") return false
    val secret = apps.codeOf(auth) ?: return true.also { error(401, "Send the code as: Authorization: ${ServerCode.SCHEME} <code>") }
    val name = apiJson(ex)?.text("name").orEmpty()
    when (val g = apps.redeem(secret.take(200), name, ClientAddress.of(ex))) {
        is AppAccess.Given.Access -> json(200, buildJsonObject { put("token", g.token); put("id", g.app.id); put("name", g.app.name); put("server", version) })
        AppAccess.Given.No -> error(410, "This code is not good any more: it works once, for a few minutes. Make a new one on Trackhop's page, Settings › Connect the app.")
        is AppAccess.Given.Wait -> {
            ex.responseHeaders.set("Retry-After", ((g.ms + 999) / 1000).toString())
            error(429, "Too many wrong codes: try again later.")
        }
    }
    return true
}

/** True when [app] may make this call; otherwise the refusal was sent. The settings it may change are read from the body, which stays there to be read again. */
internal fun Web.appMay(app: AppAccess.App, ex: HttpExchange, method: String, rest: List<String>, error: (Int, String) -> Unit): Boolean {
    if (!AppAccess.allows(method, rest)) return false.also { error(403, "Not allowed for an app connected with a code: it may only do what the app does. For anything else make an API token on Trackhop's page, Tools › API.") }
    if (rest == listOf("settings") && method == "PATCH") {
        val bytes = ex.requestBody.readNBytes(MAX_SETTINGS + 1)
        val keys = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject.keys }.getOrNull()
        if (bytes.size > MAX_SETTINGS || keys == null || !AppAccess.SETTINGS.containsAll(keys))
            return false.also { error(403, "An app connected with a code may change only: ${AppAccess.SETTINGS.joinToString(", ")}.") }
        ex.setStreams(java.io.ByteArrayInputStream(bytes), null)
    }
    apps.touch(app)
    return true
}

private const val MAX_SETTINGS = 20_000

/** GET, POST and DELETE /apps…: false for any other call. [self] is the app that asks, null for a token or the command line. */
internal fun Web.apiApps(ex: HttpExchange, method: String, rest: List<String>, self: AppAccess.App?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "apps" || rest.size > 2) return false
    fun gone(a: AppAccess.App) { apps.revoke(a.id); env.log("apps", "a connected app was disconnected"); json(200, buildJsonObject { put("disconnected", a.id); put("name", a.name) }) }
    when {
        rest.size == 1 && method == "GET" -> json(200, buildJsonObject {
            put("apps", buildJsonArray { apps.list().forEach { add(appJson(it)) } })
            // Never the code: only that one waits.
            put("codeUntil", apps.waiting()?.let { JsonPrimitive(it.until) } ?: JsonNull)
        })
        rest.size == 1 && method == "DELETE" -> json(200, buildJsonObject { put("disconnected", apps.revokeAll()) })
        rest.getOrNull(1) == "code" && method == "POST" -> {
            if (!offersApps()) return true.also { error(409, WHAT) }
            val typed = (apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"address\": \"https://trackhop.example.org\"}, or nothing.") }).text("address")
            // A caller on this machine asks for localhost: only the address the server was given counts then.
            val asked = typed ?: appAddress(null) ?: return true.also { error(400, "Say the address the phone reaches this server at: {\"address\": \"http://192.168.1.10:8080\"} (or set SONGPORT_URL).") }
            val (address, problem) = addressFor(asked) { p ->
                when (p) {
                    ServerCode.Problem.ADDRESS -> "\"address\" is this server's address as the phone reaches it: http:// or https://, a name or an IP, a port if any."
                    ServerCode.Problem.CLEAR -> "http:// is only for a home network or a VPN: use https:// for an address on the internet."
                    ServerCode.Problem.THIS_DEVICE -> "localhost is this machine: say the address the phone reaches it at."
                }
            }
            if (address == null) return true.also { error(400, problem.orEmpty()) }
            val p = apps.newCode(address)
            json(200, buildJsonObject { put("link", p.code.link()); put("address", address); put("until", p.until); put("encrypted", !p.code.inClear) })
        }
        rest.getOrNull(1) == "code" && method == "DELETE" -> json(200, buildJsonObject { put("cancelled", apps.cancel()) })
        rest.getOrNull(1) == "self" && method == "DELETE" -> if (self == null) error(404, "Only an app connected with a code has an access of its own to end.") else gone(self)
        rest.size == 2 && method == "DELETE" -> apps.find(rest[1])?.let { gone(it) } ?: error(404, "No connected app by that id or name.")
        else -> error(405, "GET or DELETE /apps, POST or DELETE /apps/code, DELETE /apps/{app}.")
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val APPS_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/apps", "General", "The apps connected with a code (Settings › Connect the app): id, name (the one the app gave itself), created, lastUsed; codeUntil: until when a code waits to be used, or null."),
    ApiDocs.Call("POST", "/apps/code", "General", "A code that connects the app: link, the text to show as a QR code or to paste in the app; it works once, until the time in until (five minutes). address: this server's address as the phone reaches it (SONGPORT_URL when left out). The code before it stops working. Needs a token with every scope.", body = "{\"address\": \"https://trackhop.example.org\"}"),
    ApiDocs.Call("DELETE", "/apps/code", "General", "Take back the code that waits, if any."),
    ApiDocs.Call("POST", "/apps/link", "General", "What the app calls with the code: Authorization: Link <code> in place of a token. Answers the app's own token, which may only do what the app does. 410 when the code was used, is too old or unknown; sent a second time it also ends the access it gave.", body = "{\"name\": \"Pixel 8\"}"),
    ApiDocs.Call("DELETE", "/apps/self", "General", "What the app calls to end its own access, with its own token."),
    ApiDocs.Call("DELETE", "/apps/{app}", "General", "Disconnect one app, by its id, or its name when only one has it: its token stops working at once."),
    ApiDocs.Call("DELETE", "/apps", "General", "Disconnect every app and take back the code that waits."),
)

// ------------------------------------------------------------------ command line

/** `trackhop apps …`. */
internal class CliApps(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("apps", "Settings", listOf("apps", "apps connect [<address>]", "apps cancel", "apps disconnect <app | all>"),
                "connect the Trackhop app on your phone with a code; list the connected apps, disconnect them",
                "apps connect shows a QR code to scan with the phone's camera, and the same as text to paste in the app; it works once, for five minutes.\n" +
                    "<address> is this server's address as the phone reaches it (http://192.168.1.10:8080); SONGPORT_URL when left out.\n<app> is the id the list shows, or its name when only one has it.",
                listOf("connect", "cancel", "disconnect")),
        )

        /** [text] as a QR code of half blocks, two rows a line, light on dark as a terminal is; "" when it is too long for one. */
        fun qr(text: String): String {
            val s = runCatching { QrCode.encode(text) }.getOrNull() ?: return ""
            fun light(x: Int, y: Int) = x !in 0 until s.size || y !in 0 until s.size || !s[x, y]
            return (-2 until s.size + 2 step 2).joinToString("\n") { y ->
                (-2 until s.size + 2).joinToString("") { x -> if (light(x, y)) (if (light(x, y + 1)) "█" else "▀") else if (light(x, y + 1)) "▄" else " " }
            }
        }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun run(command: String, p: List<String>, @Suppress("UNUSED_PARAMETER") o: Cli.Opts): Int? {
        if (command != "apps") return null
        val out = c.out
        val r: JsonObject = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("apps").jsonObject.also { r ->
                if (c.asJson) return@also
                val all = r["apps"]!!.jsonArray.map { it.jsonObject }
                if (all.isEmpty()) out.println("No app connected. trackhop apps connect shows a code for one.")
                all.forEach { a -> out.println("${a.s("id")}  ${a.s("name")}: connected ${Html.date(a.s("created").toLongOrNull() ?: 0)}, last used ${Html.date(a.s("lastUsed").toLongOrNull() ?: 0)}") }
            }
            "connect" -> c.api.post("apps/code", buildJsonObject { p.getOrNull(1)?.let { put("address", it) } }).jsonObject.also { r ->
                if (c.asJson) return@also
                qr(r.s("link")).takeIf { it.isNotEmpty() }?.let { out.println(it); out.println() }
                out.println("Scan it with the phone's camera and confirm in Trackhop, or paste this in the app (Settings › Advanced › Coordinate with my server):")
                out.println(r.s("link"))
                out.println("It connects the phone to ${r.s("address")}. It works once, for five minutes: whoever uses it first is connected.")
                if (r.s("encrypted") == "false") out.println("This address has no encryption (http): use it only on a network you trust.")
            }
            "cancel" -> c.api.send("DELETE", "apps/code").jsonObject.also { if (!c.asJson) out.println(if (it.s("cancelled") == "true") "The code no longer works." else "No code was waiting.") }
            "disconnect", "revoke", "rm" -> {
                val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop apps disconnect <app | all>") }
                (if (ask == "all") c.api.send("DELETE", "apps") else c.api.send("DELETE", "apps/${java.net.URLEncoder.encode(ask, Charsets.UTF_8).replace("+", "%20")}")).jsonObject
                    .also { if (!c.asJson) out.println(if (ask == "all") "${it.s("disconnected")} apps disconnected." else "${it.s("name")} is disconnected.") }
            }
            else -> throw Cli.Failure(2, "usage: trackhop apps [connect [<address>] | cancel | disconnect <app | all>]")
        }
        if (c.asJson) out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), r))
        return 0
    }
}
