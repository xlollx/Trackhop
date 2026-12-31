package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * Signing in with the browser, in the pages: the first choice on a connector's page wherever there is
 * a browser ([BrowserEngine]), and, where that browser is a container without a screen, the page that
 * shows its window and passes on the user's taps and keys. That page belongs to one sign-in of one
 * person: it is given a ticket that only it knows and that the next page to open the same window
 * takes over. What is shown and what is typed goes through memory only: no log, no file, no report.
 */

/**
 * Amazon's player does not run on Linux ([AmazonNotice]): what Trackhop does about it, asked before
 * anything is opened, and once accepted a line that stays, with the way back. "" where it runs as it is.
 */
internal fun Web.amazonNotice(p: CookieConnector): String {
    if (p !is AmazonWebServerProvider || !AmazonNotice.needed() || AmazonNotice.accepted(env) == null && unprotected) return ""
    val at = "/connectors/${q(p.id)}"
    val day = AmazonNotice.accepted(env) ?: return """<form method="post" action="$at/amazon-accept" class="card"><h3>${h(env.text("amazon_linux_title"))}</h3>
<p>${h(env.text("amazon_linux_text"))}</p><label class="check"><input type="checkbox" name="understood" required> ${h(env.text("amazon_linux_accept"))}</label>
<p><button>${h(env.text("browser_http_continue"))}</button></p></form>"""
    return """<div class="card row"><p class="muted">${h(env.text("amazon_linux_line", day))}</p><div class="actions">""" +
        Html.postButton("$at/amazon-off", env.text("amazon_linux_off"), "secondary", confirm = env.text("amazon_linux_off") + "?") + "</div></div>"
}

/** The browser's sign-in is there for [p] on these pages: never where anybody could open them ([Web.unprotected]). */
internal fun Web.offersBrowser(p: CookieConnector): Boolean = !unprotected && EngineSessions.offersSignIn(env, p)

/** The way to sign in to [p] with the browser, or how to get one; "" where there is nothing to say. [languages]: the page's own. */
internal fun Web.browserCard(p: CookieConnector, languages: String? = null): String {
    val site = WebSites.of(p.serviceId) ?: return ""
    if (BrowserEngine.on(env) && unprotected) return """<div class="card"><p class="muted">${h(env.text("browser_needs_password"))}</p></div>"""
    val s = EngineSessions.signIn(env, p.id)
    val at = "/connectors/${q(p.id)}"
    if (s?.running == true) return signInCard(at, s)
    if (!BrowserEngine.on(env)) {
        val why = when {
            !p.pastes -> BrowserEngine.needed(env, site.name)
            BrowserEngine.place != null -> env.text("browser_is_off")
            else -> env.text(when (BrowserEngine.missing) { "none" -> "browser_missing_none"; "package" -> "browser_missing_package"; "container" -> "browser_missing_container"; else -> return "" })
        }
        val guide = if (BrowserEngine.place == null && BrowserEngine.missing == "container") """ <a href="https://trackhop.org/guide/docker#sign-in-with-the-browser">${h(env.text("browser_guide"))}</a>""" else ""
        return """<div class="card"><p class="muted">${h(why)}$guide</p></div>"""
    }
    val shown = BrowserEngine.place?.shown == true
    val open = if (BrowserEngine.place?.sandboxed != false) "" else
        """<p class="muted">${h(env.text("browser_no_sandbox"))} <a href="https://trackhop.org/guide/docker#chromiums-own-sandbox">${h(env.text("browser_no_sandbox_more"))}</a></p>"""
    return """<form method="post" action="$at/browser-signin" class="card" id="browser-start"><p>${h(env.text(if (shown) "browser_signin_desc_shown" else "browser_signin_desc", site.name))}</p>${if (BrowserEngine.place?.phone == true) beforeSignIn(site.name, env.text("connect_where_web", p.authDomain ?: site.name), "ios_connect_session") else ""}$open
<input type="hidden" name="language"><input type="hidden" name="timeZone"><input type="hidden" name="width"><input type="hidden" name="height"><input type="hidden" name="scale">
${if (p is AmazonWebServerProvider) storeChoice(p, languages) else ""}<p><button>${h(if (BrowserEngine.place?.phone == true) env.text("ios_sign_in_on", site.name) else env.text("browser_signin_button"))}</button></p></form>
<script>(function(){var f=document.getElementById('browser-start'),w=Math.max(500,Math.min(1280,innerWidth)),n=innerWidth<700;
f.language.value=navigator.language||'';try{f.timeZone.value=Intl.DateTimeFormat().resolvedOptions().timeZone||''}catch(e){}
f.width.value=w;f.height.value=Math.max(420,Math.min(1200,Math.round(n?w*(innerHeight-210)/innerWidth:innerHeight-230)));f.scale.value=n&&devicePixelRatio>1.4?2:1})()</script>"""
}

/** What the app says before a sign-in on a service's own page (ConnectNotice), in its words. [kept]: the text on what stays on the phone. */
internal fun Web.beforeSignIn(name: String, where: String, kept: String): String =
    listOf(where, env.text(kept), env.text("connect_noserver", name), env.text("connect_forget")).joinToString("", "<ul class=\"muted\">", "</ul>") { "<li>${h(it)}</li>" }

/** A sign-in under way: what to do in its window, and the buttons that end it from here (none where the window has them itself). */
internal fun Web.signInCard(at: String, s: EngineSessions.SignIn, buttons: Boolean = true): String = watched(at, s) + when (s.step) {
    EngineSessions.Step.OPENING, EngineSessions.Step.OPEN -> """<div class="card"><p><b>${h(env.text("browser_open_title", s.site.name))}</b> ${h(env.text("browser_open_desc", env.text("browser_done_button")))}</p>""" + (if (!buttons || BrowserEngine.place?.phone == true) "" else """<div class="actions">""" +
        Html.postButton("$at/browser-done", env.text("browser_done_button")) + " " +
        (if (BrowserEngine.place?.shown == true) """<a class="button secondary" href="$at/browser">${h(env.text("browser_back_to_window"))}</a> """ else "") +
        Html.postButton("$at/browser-close", env.text("browser_cancel_button"), "secondary") + "</div>") + "</div>"
    else -> """<div class="card"><p>${h(env.text("browser_checking", s.site.name))}</p></div>"""
}

/** The page follows a sign-in under way: loaded again when its step changes (the window was closed, the session checked). */
private fun watched(at: String, s: EngineSessions.SignIn): String = """<script>(function f(){setTimeout(function(){fetch('$at/browser-state',{credentials:'same-origin',cache:'no-store'})
.then(function(r){return r.text()}).then(function(t){if(t==='${stateOf(s)}')f();else location.replace('$at')},f)},1200)})()</script>"""

internal fun Web.browserState(r: Web.Req, id: String) = send(r.ex, 200, stateOf(EngineSessions.signIn(env, id)), "text/plain; charset=utf-8")

/** What the user sees of it: "open", "checking" or "ended". */
private fun stateOf(s: EngineSessions.SignIn?): String = when (s?.step) {
    null, EngineSessions.Step.DONE, EngineSessions.Step.FAILED -> "ended"
    EngineSessions.Step.CHECKING -> "checking"
    else -> "open"
}

/** Which of Amazon's stores the account belongs to, as the app asks it. */
private fun Web.storeChoice(p: AmazonWebServerProvider, languages: String?): String {
    val first = p.firstStore(env, languages)
    return """<label>${h(env.text("connect_amazon_store"))}</label><select name="store">""" + com.xlollx.songport.ytmbridge.AmazonClient.DOMAINS.keys.joinToString("") { d ->
        """<option value="$d"${if (d == first) " selected" else ""}>${d.removePrefix("music.")}</option>"""
    } + """</select><p class="muted">${h(env.text("connect_amazon_store_hint"))}</p>"""
}

/** The routes under /connectors/<id>/: true when [action] was one of them. */
internal fun Web.browserRoutes(r: Web.Req, p: CookieConnector, action: List<String>): Boolean {
    val back = "/connectors/${q(p.id)}"
    val post = r.method == "POST"
    val s = EngineSessions.signIn(env, p.id)
    // Without a password anyone who reaches this server would have the window, on accounts that are signed in there.
    if (unprotected && (action.firstOrNull() == "browser" || action == listOf("browser-signin") || action == listOf("amazon-accept"))) {
        if (action.size > 1) empty(r.ex, 403) else redirect(r.ex, "$back?err=${q(env.text("browser_needs_password"))}")
        return true
    }
    // Desktop's pages answer every user and program of the computer: a window on its owner's screen, and a yes in their name, are the owner's.
    if (post && (action == listOf("browser-signin") || action == listOf("amazon-accept")) && !ownerHere(r)) { redirect(r.ex, "$back?err=${q(LocalOwner.NEEDED)}"); return true }
    when {
        action == listOf("browser-signin") && post -> {
            if (!EngineSessions.offersSignIn(env, p)) { redirect(r.ex, back); return true }
            val shown = BrowserEngine.place?.shown == true
            // The window on the user's own screen is the computer's: its language, its clock, its size.
            val start = if (!shown) WindowStart("") else WindowStart(
                "", r.form["width"]?.toIntOrNull()?.coerceIn(500, 1280) ?: 1100, r.form["height"]?.toIntOrNull()?.coerceIn(420, 1200) ?: 760, r.form["scale"]?.toIntOrNull()?.coerceIn(1, 2) ?: 1,
                r.form["language"]?.takeIf { LANGUAGE.matches(it) }, r.form["timeZone"]?.takeIf { it in java.time.ZoneId.getAvailableZoneIds() },
            )
            EngineSessions.start(env, p, start, (p as? AmazonWebServerProvider)?.site(env, r.form["store"]))
            redirect(r.ex, if (shown) "$back/browser" else back)
        }
        action == listOf("google-check") && post -> { GoogleCheck.show(env, p); redirect(r.ex, back) }
        action == listOf("notice-accept") && post -> { PhoneNotice.accept(env); redirect(r.ex, back) }
        action == listOf("amazon-accept") && post && p is AmazonWebServerProvider -> { if (r.form["understood"] != null) AmazonNotice.accept(env); redirect(r.ex, back) }
        action == listOf("amazon-off") && post && p is AmazonWebServerProvider -> { s?.finish(false); p.disconnect(env); AmazonNotice.withdraw(env); redirect(r.ex, back) }
        (action == listOf("browser-done") || action == listOf("browser-close")) && post -> {
            s?.finish(action[0] == "browser-done")
            // The window closes in a moment: the page that follows already says so.
            val until = System.currentTimeMillis() + 2_000
            while (stateOf(s) == "open" && System.currentTimeMillis() < until) Thread.sleep(50)
            redirect(r.ex, back)
        }
        action == listOf("browser-state") && r.method == "GET" -> browserState(r, p.id)
        action == listOf("browser") && r.method == "GET" -> {
            if (s?.running != true || BrowserEngine.place?.shown != true) { redirect(r.ex, back); return true }
            send(r.ex, 200, page(env.text("browser_page_title", s.site.name), windowPage(back, s), wide = true))
        }
        // The page asks for the window once it is there, with a request no other site can make for it.
        action == listOf("browser", "take") && post -> if (s?.running == true && BrowserEngine.place?.shown == true) sendBytes(r.ex, 200, s.claim().toByteArray(), "text/plain; charset=utf-8") else empty(r.ex, 410)
        action.size == 2 && action[0] == "browser" -> {
            // Everything below is for the one page that has this window now.
            if (s == null || !s.has(r.ex.requestHeaders.getFirst(TICKET))) { empty(r.ex, 403); return true }
            if (!s.running) { empty(r.ex, 410); return true }
            when {
                action[1] == "next" && r.method == "GET" -> frame(r, s)
                action[1] == "input" && post -> { s.usedAt = System.currentTimeMillis(); s.display?.let { d -> BrowserInput.play(d, r.form["events"].orEmpty()) }; empty(r.ex, 204) }
                else -> empty(r.ex, 404)
            }
        }
        else -> return false
    }
    return true
}

/**
 * /services/{service}/signin on the API: the same sign-in for scripts and the command line, where the window
 * is on the user's own screen. Shown in Trackhop's page (Docker), it is opened from there: here is the address.
 */
internal fun Web.browserSignInApi(id: String, method: String, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val p = Providers.byId(id) as? CookieConnector ?: return error(404, "No service with that id signs in with the browser: see GET /api/v1/services.")
    val page = "${env.baseUrl}/connectors/${q(p.id)}"
    if (method == "POST") {
        val b = body() ?: JsonObject(emptyMap())
        val s = EngineSessions.signIn(env, p.id)
        when {
            b.flag("done") == true -> s?.finish(true)
            b.flag("cancel") == true -> s?.finish(false)
            unprotected -> return error(403, env.text("browser_needs_password"))
            !BrowserEngine.on(env) -> return error(409, BrowserEngine.needed(env, p.displayName))
            AmazonNotice.asks(env, p) -> return error(409, env.text("amazon_linux_ask", p.displayName) + " $page")
            BrowserEngine.place?.shown == true -> return error(409, "The browser's window is shown in Trackhop's page: open $page and sign in there.")
            else -> {
                val store = b.text("store")
                if (store != null && (p !is AmazonWebServerProvider || store !in com.xlollx.songport.ytmbridge.AmazonClient.DOMAINS))
                    return error(400, "\"store\" is one of Amazon Music's: ${com.xlollx.songport.ytmbridge.AmazonClient.DOMAINS.keys.joinToString(", ")}.")
                EngineSessions.start(env, p, WindowStart(""), (p as? AmazonWebServerProvider)?.site(env, store))
            }
        }
    }
    json(200, buildJsonObject {
        val s = EngineSessions.signIn(env, p.id)
        put("offered", offersBrowser(p))
        // none, opening, open, checking, done, failed; message: why it failed.
        put("state", s?.step?.name?.lowercase() ?: "none"); put("message", s?.message)
        put("connected", p.isConnected(env)); put("account", p.accountName(env)); put("page", page)
    })
}

private const val TICKET = "X-Trackhop-Window"
private val LANGUAGE = Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*")

/** What changed in the window since the page's last picture: a line of JSON, then the JPEG; 204 when nothing did for a while. */
private fun Web.frame(r: Web.Req, s: EngineSessions.SignIn) {
    s.seenAt = System.currentTimeMillis()
    // One waiting request per window: more would only take the server's threads.
    if (!s.watching.tryAcquire()) return empty(r.ex, 409)
    try {
        val d = s.display ?: run { Thread.sleep(300); return empty(r.ex, if (s.running) 204 else 410) }
        // A little at a time: another page may take the window over, and is not kept waiting for this one.
        val ticket = r.ex.requestHeaders.getFirst(TICKET)
        val seen = r.query["v"]?.toLongOrNull() ?: 0
        val until = System.currentTimeMillis() + FRAME_WAIT_MS
        var f: Rfb.Frame? = null
        while (f == null && !d.closed && s.has(ticket) && System.currentTimeMillis() < until) f = d.next(seen, 400)
        if (f == null) return empty(r.ex, if (d.closed) 410 else if (!s.has(ticket)) 403 else 204)
        val head = jsonOf("v" to f.version, "x" to f.x, "y" to f.y, "W" to d.width, "H" to d.height).toString() + "\n"
        sendBytes(r.ex, 200, head.toByteArray() + f.jpeg, "application/octet-stream")
    } finally { s.watching.release() }
}

/** An answer that is only its code. */
private fun empty(ex: com.sun.net.httpserver.HttpExchange, code: Int) {
    ex.responseHeaders.set("Cache-Control", "no-store")
    ex.sendResponseHeaders(code, -1)
    ex.close()
}

private const val FRAME_WAIT_MS = 15_000L

private fun Web.windowPage(back: String, s: EngineSessions.SignIn): String {
    fun t(name: String, vararg a: Any) = h(env.text(name, *a))
    return """<style>
#bw-box{max-width:1280px;margin:0 auto}#bw{display:block;width:100%;height:auto;border:1px solid var(--line,#8884);border-radius:8px;touch-action:none;background:#fff;cursor:default}
#bw-keys{position:fixed;left:-99px;top:0;width:1px;height:1px;opacity:0}#bw-type{display:none;gap:6px;margin:8px 0;align-items:center;flex-wrap:wrap}#bw-type input[type=text],#bw-type input[type=password]{flex:1 1 180px;margin:0;font-size:16px}
#bw-type button{margin:0}@media(pointer:coarse){#bw-type{display:flex}}</style>
<div id="bw-warn" class="card err" hidden><p>${t("browser_http_warning")}</p><p><button type="button" id="bw-go">${t("browser_http_continue")}</button></p></div>
<div id="bw-box"><div class="actions">${Html.postButton("$back/browser-done", env.text("browser_done_button"))} ${Html.postButton("$back/browser-close", env.text("browser_cancel_button"), "secondary")}</div>
<p class="muted">${t("browser_page_hint", s.site.name)}</p>
<div id="bw-type"><input type="password" id="bw-text" autocomplete="new-password" autocapitalize="none" autocorrect="off" spellcheck="false" aria-label="${t("browser_page_type")}" placeholder="${t("browser_page_type")}">
<button type="button" class="secondary" id="bw-back" aria-label="Backspace">⌫</button><button type="button" class="secondary" id="bw-tab" aria-label="Tab">⇥</button><button type="button" class="secondary" id="bw-enter" aria-label="Enter">↵</button>
<label><input type="checkbox" id="bw-show"> ${t("browser_page_show")}</label></div>
<canvas id="bw" width="${maxOf(500, s.display?.width ?: 500)}" height="${maxOf(420, s.display?.height ?: 420)}" role="img" aria-label="${t("browser_page_title", s.site.name)}"></canvas>
<textarea id="bw-keys" autocomplete="off" autocapitalize="none" spellcheck="false" aria-label="${t("browser_page_type")}"></textarea>
<p id="bw-note" class="muted" role="status" aria-live="polite" data-lost="${t("browser_page_lost")}" data-taken="${t("browser_page_taken")}"></p></div>
<script>$WINDOW_JS</script>"""
}

private val WINDOW_JS: String by lazy { EngineSessions::class.java.getResourceAsStream("/browser/window.js")!!.use { String(it.readBytes()) } }

/** What the page's user did, played on the display: a pointer with its main button, the wheel, text, and the keys a form needs. Nothing else is taken. */
internal object BrowserInput {
    /** X11's names of the keys that are not letters. */
    private val KEYS = mapOf(
        "Enter" to 0xff0d, "Tab" to 0xff09, "Backspace" to 0xff08, "Escape" to 0xff1b, "Delete" to 0xffff,
        "ArrowLeft" to 0xff51, "ArrowUp" to 0xff52, "ArrowRight" to 0xff53, "ArrowDown" to 0xff54, "Home" to 0xff50, "End" to 0xff57, "PageUp" to 0xff55, "PageDown" to 0xff56,
    )
    private const val SHIFT = 0xffe1
    private const val CONTROL = 0xffe3
    private const val MAX_EVENTS = 400
    private const val MAX_TEXT = 4_000

    /** [events]: a JSON array; anything unknown in it is left out. Never logged, whatever is wrong with it. */
    fun play(display: Rfb, events: String) {
        val all = runCatching { Json.parseToJsonElement(events) as? JsonArray }.getOrNull() ?: return
        for (e in all.take(MAX_EVENTS)) runCatching { one(display, e as? JsonObject ?: return@runCatching) }
    }

    private fun one(d: Rfb, e: JsonObject) {
        e.numbers("m")?.let { (x, y, b) -> return d.pointer(x, y, if (b == 1) 1 else 0) }
        e.numbers("w")?.let { (x, y, n) ->
            val wheel = if (n < 0) 8 else 16
            repeat(kotlin.math.abs(n.coerceIn(-20, 20))) { d.pointer(x, y, wheel); d.pointer(x, y, 0) }
            return
        }
        // Not trimmed: a space is a key like any other.
        (e["t"] as? JsonPrimitive)?.takeIf { it.isString }?.let { return d.type(it.content.take(MAX_TEXT)) }
        e.text("k")?.let { name ->
            // "Select all", the one shortcut a form needs: the browser's own (new tab, open file, print) never get through.
            if (name == "SelectAll") { d.key(CONTROL, true); d.tap('a'.code); d.key(CONTROL, false); return }
            val shift = name.startsWith("Shift+")
            val key = KEYS[name.removePrefix("Shift+")] ?: return
            if (shift) d.key(SHIFT, true)
            d.tap(key)
            if (shift) d.key(SHIFT, false)
        }
    }

    private fun JsonObject.numbers(name: String): List<Int>? = (this[name] as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: return null }?.takeIf { it.size == 3 }
}
