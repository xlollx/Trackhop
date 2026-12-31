package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * The web side of the assistants' sign-in (OAuth.kt): the metadata, registration, token and
 * revocation endpoints (answered before the page's password, like the API: they carry their own
 * proof), the consent page (after it: the person signs in as for any page), Desktop's waiting page,
 * the card on Tools › API, the API's calls and the command line's `trackhop assistants`.
 */

/** The paths that answer without the page's password (and, on Desktop, at the public address). */
internal fun oauthOpenPath(path: List<String>): Boolean = when {
    path.firstOrNull() == ".well-known" && path.getOrNull(1) in setOf("oauth-protected-resource", "oauth-authorization-server", "openid-configuration") -> true
    path.size == 2 && path[0] == "oauth" && path[1] in setOf("register", "token", "revoke") -> true
    else -> false
}

/** Desktop: the paths its public address answers (the rest only on 127.0.0.1). */
internal fun oauthPublicPath(path: List<String>): Boolean = oauthOpenPath(path) || path == listOf("mcp") || path == listOf("style.css") || path == listOf("health") ||
    (path.size == 2 && path[0] == "oauth" && path[1] in setOf("authorize", "wait"))

private const val MAX_FORM = 64_000

private fun cors(ex: HttpExchange, methods: String) {
    ex.responseHeaders.set("Access-Control-Allow-Origin", "*")
    ex.responseHeaders.set("Access-Control-Allow-Methods", "$methods, OPTIONS")
    ex.responseHeaders.set("Access-Control-Allow-Headers", "Content-Type, Authorization, MCP-Protocol-Version")
    ex.responseHeaders.set("Access-Control-Max-Age", "600")
}

/** The token or revocation endpoint's parameters: a form, as RFC 6749 sends them, or JSON from a client that does. */
internal fun oauthForm(contentType: String?, bytes: ByteArray): Map<String, String> {
    val text = String(bytes, StandardCharsets.UTF_8)
    if (contentType.orEmpty().startsWith("application/json")) {
        return runCatching { Json.parseToJsonElement(text).jsonObject.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap() }.getOrDefault(emptyMap())
    }
    return text.split('&').filter { it.isNotEmpty() }.associate {
        URLDecoder.decode(it.substringBefore('='), StandardCharsets.UTF_8) to URLDecoder.decode(it.substringAfter('=', ""), StandardCharsets.UTF_8)
    }
}

/** /.well-known/…, /oauth/register, /oauth/token, /oauth/revoke. */
internal fun Web.oauthOpen(ex: HttpExchange, path: List<String>) {
    val method = ex.requestMethod.uppercase()
    fun json(code: Int, e: JsonElement) = send(ex, code, e.toString(), "application/json")
    fun oauthError(code: Int, error: String, description: String) = json(code, buildJsonObject { put("error", error); put("error_description", description) })
    val metadata = path[0] == ".well-known"
    cors(ex, if (metadata) "GET" else "POST")
    if (method == "OPTIONS") { ex.sendResponseHeaders(204, -1); return }
    if (!oauth.allowed) return oauthError(404, "not_found", "Signing in with OAuth is turned off on this server (SONGPORT_OAUTH).")
    val client = ClientAddress.of(ex)
    if (metadata) {
        if (method != "GET" && method != "HEAD") return oauthError(405, "invalid_request", "GET only.")
        return json(200, if (path[1] == "oauth-protected-resource") oauth.resourceMetadata() else oauth.serverMetadata())
    }
    if (method != "POST") return oauthError(405, "invalid_request", "POST only.")
    val bytes = ex.requestBody.readNBytes(MAX_FORM + 1)
    if (bytes.size > MAX_FORM) return oauthError(413, "invalid_request", "Too large.")
    when (path[1]) {
        "register" -> {
            if (!oauth.registerLimit.take(client)) return oauthError(429, "slow_down", "Too many registrations from here: try again later.")
            val body = runCatching { Json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8)).jsonObject }.getOrNull()
                ?: return oauthError(400, "invalid_client_metadata", "Send the client's metadata as JSON.")
            try {
                json(201, oauth.register(body))
            } catch (e: OAuth.Refused) {
                oauthError(400, e.error, e.description)
            }
        }
        "token" -> {
            if (!oauth.tokenLimit.take(client)) return oauthError(429, "slow_down", "Too many requests from here: wait a minute.")
            ex.responseHeaders.set("Pragma", "no-cache")
            try {
                json(200, oauth.token(oauthForm(ex.requestHeaders.getFirst("Content-Type"), bytes)))
            } catch (e: OAuth.Refused) {
                oauthError(if (e.error == "invalid_client") 401 else 400, e.error, e.description)
            }
        }
        "revoke" -> {
            if (!oauth.tokenLimit.take(client)) return oauthError(429, "slow_down", "Too many requests from here: wait a minute.")
            oauth.revokeToken(oauthForm(ex.requestHeaders.getFirst("Content-Type"), bytes)["token"])
            send(ex, 200, "", "text/plain")
        }
    }
}

/** Assistants' sign-in is a preview: the badge, and where to tell what went wrong. */
private val OAUTH_PREVIEW_TEXT get() = """${th("web_signing_in_ai_assistants_is_new", """<a href="https://github.com/xlollx/Trackhop/issues/new/choose" target="_blank" rel="noopener">""")}"""
internal val OAUTH_PREVIEW get() = """<p class="preview-note"><span class="badge">${th("web_lidarr_badge")}</span> $OAUTH_PREVIEW_TEXT</p>"""

/** The page's look for the sign-in's own pages (no menu: the person may not be signed in to it as such). */
private fun Web.signInPage(title: String, body: String): String =
    // Desktop's footer button (Quit) is not for a page that may be open at the public address.
    Html.page(title, body, version, null, Html.Edition.SERVER, "oauth", null, showNav = false, theme = Theme.of(env), look = Look.attrs(env))

/** The scopes' chooser: three ready choices and one box per scope; only those [requested] can be ticked. */
internal fun scopeChooser(requested: Set<String>, chosen: Set<String> = requested, idPrefix: String = "s"): String {
    val preset = Scopes.PRESETS.firstOrNull { it.third.filter { s -> s in requested }.toSet() == chosen && (it.first != "all" || chosen == requested) }?.first ?: "custom"
    val presets = (Scopes.PRESETS.map { it.first to it.second } + ("custom" to tx("web_custom"))).joinToString("") { (key, label) ->
        val hint = when (key) {
            "read" -> tx("web_see_everything_change_nothing")
            "run" -> tx("web_read_and_run_stop_or_pause")
            "all" -> if (requested == Scopes.EVERYTHING) tx("web_everything_below") else tx("web_everything_it_asked_for")
            else -> tx("web_choose_below")
        }
        """<label class="check scope-preset"><input type="radio" name="preset" value="$key"${if (key == preset) " checked" else ""}> <span><b>${h(label)}</b> <span class="muted">${h(hint)}</span></span></label>"""
    }
    val boxes = Scopes.ALL.joinToString("") { (name, text) ->
        val asked = name in requested
        val always = name == Scopes.READ
        """<label class="check scope-box"><input type="checkbox" name="scope" value="$name" id="$idPrefix-${name.replace('.', '-')}"${if (name in chosen || always) " checked" else ""}${if (!asked || always) " disabled" else ""}> <span><code>${h(name)}</code> ${h(text)}${if (!asked) " <span class=\"muted\">${th("web_not_asked_for")}</span>" else if (always) " <span class=\"muted\">(${th("web_word_always")})</span>" else ""}</span></label>"""
    }
    return """<fieldset class="scopes"><legend>${th("plugins24_manage")}</legend>$presets<details class="scope-custom"${if (preset == "custom") " open" else ""}><summary>${th("web_custom_one_by_one")}</summary>$boxes</details></fieldset>
<script>(function(){var f=document.currentScript.parentNode;var sets=${Scopes.PRESETS.joinToString(",", "{", "}") { "\"${it.first}\":[${it.third.joinToString(",") { s -> "\"$s\"" }}]" }};
f.querySelectorAll('input[name=preset]').forEach(function(r){r.addEventListener('change',function(){var s=sets[r.value];if(!s){f.querySelector('.scope-custom').open=true;return}
f.querySelectorAll('input[name=scope]').forEach(function(b){if(!b.disabled)b.checked=s.indexOf(b.value)>=0})})});
f.querySelectorAll('input[name=scope]').forEach(function(b){b.addEventListener('change',function(){var c=f.querySelector('input[name=preset][value=custom]');if(c)c.checked=true})})})()</script>"""
}

/** The scopes a form chose: a ready choice, or the ticked boxes for "custom". */
internal fun chosenScopes(form: Map<String, String>, rawForm: List<Pair<String, String>>): Set<String> {
    val preset = form["preset"]
    Scopes.PRESETS.firstOrNull { it.first == preset }?.let { return it.third }
    return Scopes.parse(rawForm.filter { it.first == "scope" }.joinToString(" ") { it.second })
}

private const val SCOPE_STYLE = """<style>.scopes{border:0;padding:0;margin:12px 0}.scopes legend{font-weight:600;margin-bottom:6px}.scope-preset,.scope-box{align-items:flex-start;margin:6px 0}.scope-preset input,.scope-box input{margin-top:4px}.scope-custom{margin:8px 0 0 4px}.scope-custom summary{margin:4px 0}.consent .asks{font-size:17px}.preview-note{margin:0 0 12px}.consent .host{font-family:ui-monospace,monospace;background:var(--surface-2);padding:1px 6px;border-radius:6px}</style>"""

/** /oauth/authorize (GET: the consent page; POST: its answer) and, on Desktop, /oauth/wait. */
internal fun Web.oauthAuthorize(r: Web.Req) {
    val ex = r.ex
    if (!oauth.authorizeLimit.take(ClientAddress.of(ex))) {
        ex.responseHeaders.set("Retry-After", "60")
        return send(ex, 429, signInPage(tx("web_wait_a_moment"), """<div class="card err">${th("web_too_many_sign_ins_from_here")}</div>"""))
    }
    fun refuse(code: Int, message: String, back: String = "") = send(ex, code, signInPage(tx("web_cant_connect_the_assistant"), """<div class="card err">$message</div>$back<p class="muted"><a href="${OAuth.GUIDE}">${th("web_how_assistants_connect_to_trackhop")}</a></p>"""))
    if (!oauth.allowed) return refuse(403, "${th("web_signing_in_with_oauth_is_turned")}")
    val waiting = r.path.getOrNull(1) == "wait"
    if (waiting) {
        oauth.takeAnswer(r.query["req"])?.let { return redirect(ex, it, 302) }
        val p = oauth.pending(r.query["req"]) ?: return refuse(404, tx("web_this_sign_in_expired_or_was"))
        return send(ex, 200, signInPage(tx("web_allow_it_on_your_computer"), waitingBody(p)))
    }
    // Why the person cannot allow an assistant here, whoever asks.
    val blocked = when {
        !env.may(Permissions.API) -> "${th("web_the_api_is_not_turned_on")}"
        !Api.enabled(env) -> "${th("web_the_api_is_off_on_this")}"
        !oauth.switchedOn() -> "${th("web_signing_in_assistants_is_turned_off")}"
        unprotected -> "${th("web_this_trackhop_has_no_password_so")}"
        else -> null
    }
    if (r.method == "POST") {
        if (blocked != null) return refuse(403, blocked)
        // Desktop: only Trackhop's own window or the browser it opened answers (LocalOwner).
        if (oauth.desktop && !ownerHere(r)) return refuse(403, tx("web_allow_it_in_trackhops_own_window"))
        val allow = r.form["action"] == "allow"
        val to = oauth.answer(r.form["req"], r.form["csrf"], allow, chosenScopes(r.form, r.rawForm))
            ?: return refuse(400, tx("web_this_sign_in_expired_or_was"))
        return redirect(ex, to, 302)
    }
    when (val c = oauth.check(r.query)) {
        is OAuth.Check.Page -> return refuse(400, h(c.message))
        is OAuth.Check.Back -> return refuse(400, tx("web_the_assistants_request_is_not_one", h(c.message)),
            """<p>${th("web_back_to_if_that_is_the", """<a href="${h(c.url)}" rel="noreferrer">""", h(OAuth.hostOf(c.url)))}</p>""")
        is OAuth.Check.Ok -> {
            if (blocked != null) return refuse(403, blocked)
            val p = oauth.hold(c, signedInName, ClientAddress.of(ex))
            if (oauth.desktop && !ownerHere(r)) return send(ex, 200, signInPage(tx("web_allow_it_on_your_computer"), waitingBody(p)))
            send(ex, 200, signInPage(tx("web_connect", p.client.name), consentBody(p)))
        }
    }
}

private fun Web.whatItCan(p: OAuth.Pending): String {
    val host = OAuth.hostOf(p.redirect)
    return """<p class="asks">${th("web_wants_to_use_trackhop_as", h(p.client.name), h(p.user))}</p>
<p>${th("web_after_you_answer_you_go_back")} <span class="host">${h(host)}</span>.${if (OAuth.opensAnApp(p.redirect)) " ${th("web_that_is_not_a_website_it")}" else ""} ${th("web_if_that_is_not_the_assistant")}</p>
<p class="muted">${th("web_the_name_above_is_the_one")}</p>"""
}

private fun Web.consentBody(p: OAuth.Pending): String {
    val warn = oauth.addressProblem()?.let { """<div class="card warn"><b>${th("web_check_this_servers_address")}</b> ${h(it)}</div>""" }.orEmpty()
    return """$SCOPE_STYLE$OAUTH_PREVIEW$warn<form method="post" action="/oauth/authorize" class="card consent">
<input type="hidden" name="req" value="${h(p.id)}"><input type="hidden" name="csrf" value="${h(p.csrf)}">
${whatItCan(p)}
${scopeChooser(p.requested)}
<p class="muted">${th("web_with_everything_it_can_do_what")}</p>
<p class="muted">${th("web_only_allow_assistants_you_trust_you")}</p>
<div class="actions"><button name="action" value="allow">${th("plugins24_allow")}</button> <button name="action" value="deny" class="secondary">${th("cancel")}</button></div>
</form>"""
}

/** Desktop, at the public address: the person answers in Trackhop's own window; this page waits for it. */
private fun Web.waitingBody(p: OAuth.Pending): String = """$OAUTH_PREVIEW<div class="card consent">
${whatItCan(p)}
<p>${th("web_to_allow_it_open_trackhop_on")}</p>
<p style="font-size:28px;font-weight:700;letter-spacing:.08em;margin:8px 0">${h(p.shortCode)}</p>
<p class="muted">${th("web_this_page_goes_on_by_itself")}</p>
<p><a class="button secondary" href="/oauth/wait?req=${h(p.id)}">${th("shazam_howto_retry")}</a></p>
</div><script>setTimeout(function(){location.href='/oauth/wait?req='+encodeURIComponent(${Json.encodeToString(JsonElement.serializer(), JsonPrimitive(p.id)).replace("</", "<\\/")})},3000)</script>"""

// ------------------------------------------------------------------ Tools › API

/** The card on Tools › API: the switch, the address, Desktop's public address and the request whose code was typed, the connected assistants. */
internal fun Web.oauthCard(r: Web.Req): String {
    val b = StringBuilder("""$SCOPE_STYLE<div class="card wt-form" id="assistants"><h2 class="wt-t">${th("web_ai_assistants_oauth")} <span class="badge">${th("web_lidarr_badge")}</span></h2>""")
    val how = ToolLook.more(th("web_assistants_that_run_in_the_cloud", h(oauth.resource())) + """ · <a href="${OAuth.GUIDE}">${th("web_updater_how")}</a>""", OAUTH_PREVIEW_TEXT)
    if (!oauth.allowed) {
        b.append("""<p class="muted">${th("web_turned_off_for_this_whole_server")}</p>$how</div>""")
        return b.toString()
    }
    oauth.addressProblem()?.let { b.append("""<p class="warn">${h(it)}</p>""") }
    oauth.rootPaths().takeIf { it.isNotEmpty() }?.let { b.append("""<p class="muted">${th("web_trackhop_is_under_a_sub_path")} ${it.joinToString(" and ") { p -> "<code>${h(p)}</code>" }}.</p>""") }
    if (!Api.enabled(env)) b.append("""<p class="muted">${th("web_make_a_token_above_first_assistants")}</p>""")
    b.append("""<form method="post" action="/tools/api" class="wt-gap"><input type="hidden" name="action" value="oauth-switch">
<label class="check"><input type="checkbox" name="on" value="1"${if (oauth.switchedOn()) " checked" else ""}> <span>${th("web_let_ai_assistants_sign_in_oauth")}</span></label><p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
    if (oauth.desktop) {
        b.append("""<form method="post" action="/tools/api"><input type="hidden" name="action" value="oauth-public">
<label for="public-url">${th("web_public_address_https_that_reaches")}</label>
<input type="text" id="public-url" name="url" value="${h(oauth.publicUrl())}" placeholder="https://trackhop.your-tailnet.ts.net">
<p class="muted">${th("web_point_it_at_http_127_0", r.ex.localAddress.port)}</p>
<p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        // Never a list: anyone who reaches the public address can ask, under any name. Only the request
        // whose code the person has in front of them is shown, and only that one can be answered.
        val typed = r.query["code"]?.trim().orEmpty()
        val asked = oauth.waitingFor(typed)
        b.append("""<h3 class="wt-t wt-gap">${th("web_an_assistant_shows_you_a_code")}</h3><form method="get" action="/tools/api#assistants">
<label for="oauth-code">${th("web_the_code_on_the_page_where")}</label>
<input type="text" id="oauth-code" name="code" value="${h(typed)}" placeholder="ABC-123" maxlength="20" autocomplete="off" autocapitalize="characters" spellcheck="false" required>
<p class="wt-do"><button class="secondary">${th("connect_continue")}</button></p></form>""")
        if (asked != null) {
            b.append("""<form method="post" action="/tools/api" class="card"><input type="hidden" name="action" value="oauth-window"><input type="hidden" name="code" value="${h(asked.shortCode)}">
<p>${th("web_wants_to_use_trackhop_code", h(asked.client.name), h(asked.shortCode))} · ${th("web_goes_back_to", h(OAuth.hostOf(asked.redirect)))}</p>
<p class="muted">${th("web_the_name_is_the_one_it")}</p>
${scopeChooser(asked.requested, idPrefix = "w")}
<div class="actions"><button name="answer" value="allow">${th("plugins24_allow")}</button> <button name="answer" value="deny" class="secondary">${th("cancel")}</button></div></form>""")
        } else if (typed.isNotEmpty()) b.append("""<p class="warn">${th("web_no_request_with_that_code_check")}</p>""")
    }
    val grants = oauth.list()
    b.append("""<h3 class="wt-t wt-gap">${th("web_connected_assistants")}</h3>""")
    if (grants.isEmpty()) b.append("""<p class="muted">${th("web_none_yet_an_assistant_appears_here")}</p>""")
    else {
        b.append("""<div style="overflow-x:auto"><table class="viz-table grants"><thead><tr><th>${th("web_assistant")}</th><th>${th("web_user")}</th><th>${th("web_may")}</th><th>${th("connected")}</th><th>${th("web_last_used")}</th><th></th></tr></thead><tbody>""")
        grants.forEach { g ->
            val may = if (Scopes.full(g.scopes)) tx("diag_range_all") else Scopes.NAMES.filter { it in g.scopes }.joinToString(", ")
            b.append("""<tr><th>${h(g.clientName)}<br><span class="muted">${h(g.redirectHost)}</span></th><td>${h(g.user)}</td><td style="white-space:normal;text-align:left">${h(may)}
<details><summary>${th("review_change")}</summary><form method="post" action="/tools/api"><input type="hidden" name="action" value="oauth-scopes"><input type="hidden" name="grant" value="${h(g.id)}">${scopeChooser(Scopes.EVERYTHING, g.scopes, "g" + g.id)}<button class="secondary">${th("web_lidarr_save")}</button></form></details></td>
<td>${h(Html.date(g.created))}</td><td>${h(Html.date(g.lastUsed))}</td><td>${Html.postButton("/tools/api", tx("web_revoke"), "danger", mapOf("action" to "oauth-revoke", "grant" to g.id), confirm = tx("web_take_access_back_from_it_stops", g.clientName))}</td></tr>""")
        }
        b.append("</tbody></table></div>")
    }
    b.append(how).append("</div>")
    return b.toString()
}

/** Tools › API's answers for the card above: the page to go back to, or null when [r] is none of them. */
internal fun Web.oauthAction(r: Web.Req): String? {
    fun back(ok: String? = null, err: String? = null) = "/tools/api" + (ok?.let { "?ok=${q(it)}" } ?: err?.let { "?err=${q(it)}" } ?: "") + "#assistants"
    return when (r.form["action"]) {
        "oauth-switch" -> { oauth.setSwitchedOn(r.form["on"] == "1"); back(ok = if (oauth.switchedOn()) tx("web_ai_assistants_can_sign_in") else tx("web_ai_assistants_can_no_longer_sign")) }
        "oauth-public" -> {
            if (!oauth.desktop) return back()
            if (!ownerHere(r)) return back(err = LocalOwner.NEEDED)
            oauth.setPublicUrl(r.form["url"].orEmpty())?.let { back(err = it) } ?: back(ok = tx("web_lidarr_saved"))
        }
        "oauth-window" -> {
            if (!ownerHere(r)) return back(err = LocalOwner.NEEDED)
            if (!oauth.answerInWindow(r.form["code"], r.form["answer"] == "allow", chosenScopes(r.form, r.rawForm))) back(err = tx("web_that_request_expired_or_was_already"))
            else back(ok = if (r.form["answer"] == "allow") tx("web_allowed_the_assistants_page_goes_on") else tx("web_cancelled"))
        }
        "oauth-revoke" -> if (oauth.revoke(r.form["grant"].orEmpty())) back(ok = tx("web_access_taken_back")) else back(err = tx("web_no_such_assistant"))
        "oauth-scopes" -> {
            if (!ownerHere(r)) return back(err = LocalOwner.NEEDED)
            if (oauth.setScopes(r.form["grant"].orEmpty(), chosenScopes(r.form, r.rawForm)) == null) back(err = tx("web_no_such_assistant")) else back(ok = tx("web_lidarr_saved"))
        }
        else -> null
    }
}

// ------------------------------------------------------------------ API

internal fun grantJson(g: OAuth.Grant) = buildJsonObject {
    put("id", g.id)
    put("client", g.clientName)
    put("redirectHost", g.redirectHost)
    put("user", g.user)
    putJsonArray("scopes") { Scopes.NAMES.filter { it in g.scopes }.forEach { add(it) } }
    put("created", g.created)
    put("lastUsed", g.lastUsed)
}

internal fun Web.scopesJson(granted: Set<String>?) = buildJsonObject {
    putJsonArray("scopes") { Scopes.ALL.forEach { (n, d) -> add(buildJsonObject { put("name", n); put("description", d) }) } }
    putJsonArray("granted") { Scopes.NAMES.filter { granted == null || it in granted }.forEach { add(it) } }
    putJsonArray("token") { Scopes.NAMES.filter { it in Api.scopes(env) }.forEach { add(it) } }
    put("oauth", oauth.enabled())
}

private fun scopesOf(b: JsonObject?): Set<String>? = when (val s = b?.get("scopes")) {
    is JsonArray -> Scopes.parse(s.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(" "))
    is JsonPrimitive -> s.contentOrNull?.let { Scopes.parse(it) }
    else -> null
}

/** GET/PATCH/DELETE /oauth/grants…, PATCH /token: false for any other call. */
internal fun Web.apiOAuth(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest == listOf("token")) {
        if (method != "PATCH") return true.also { error(405, "PATCH /token with {\"scopes\": [...]}.") }
        val scopes = scopesOf(body()) ?: return true.also { error(400, "Send {\"scopes\": [\"read\", \"syncs.run\"]} (read is always in).") }
        Api.setScopes(env, scopes)
        json(200, buildJsonObject { putJsonArray("scopes") { Scopes.NAMES.filter { it in Api.scopes(env) }.forEach { add(it) } } })
        return true
    }
    if (rest.firstOrNull() != "oauth" || rest.getOrNull(1) != "grants" || rest.size > 3) return false
    when {
        rest.size == 2 && method == "GET" -> json(200, buildJsonObject {
            put("enabled", oauth.enabled())
            put("mcp", oauth.resource())
            putJsonArray("grants") { oauth.list().forEach { add(grantJson(it)) } }
        })
        rest.size == 2 && method == "DELETE" -> json(200, buildJsonObject { put("revoked", oauth.revokeAll()) })
        rest.size == 3 && method == "DELETE" -> {
            val g = oauth.find(rest[2]) ?: return true.also { error(404, "No connected assistant by that id or name.") }
            oauth.revoke(g.id)
            json(200, buildJsonObject { put("revoked", g.id); put("client", g.clientName) })
        }
        rest.size == 3 && method == "PATCH" -> {
            val g = oauth.find(rest[2]) ?: return true.also { error(404, "No connected assistant by that id or name.") }
            val scopes = scopesOf(body()) ?: return true.also { error(400, "Send {\"scopes\": [\"read\", \"syncs.run\"]} (read is always in).") }
            json(200, grantJson(oauth.setScopes(g.id, scopes)!!))
        }
        else -> error(405, "GET or DELETE /oauth/grants, PATCH or DELETE /oauth/grants/{grant}.")
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val OAUTH_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/scopes", "General", "(Preview) The permissions (scopes) a token or an assistant can have, each with what it allows; granted: what this call's own token or assistant may do; token: what the API token may do; oauth: whether assistants can sign in."),
    ApiDocs.Call("PATCH", "/token", "General", "(Preview) Change what the API token may do: scopes (read is always in; every scope, as by default, is no limit). Needs a token with every scope.", body = "{\"scopes\": [\"read\", \"syncs.run\"]}"),
    ApiDocs.Call("GET", "/oauth/grants", "General", "(Preview) The AI assistants signed in with OAuth (Tools › API, Connected assistants): id, client (the name it gave itself), redirectHost, user, scopes, created, lastUsed; enabled, and the mcp address they connect to."),
    ApiDocs.Call("PATCH", "/oauth/grants/{grant}", "General", "(Preview) Change what a connected assistant may do (narrower or wider), without signing in again. The grant's id, or its name when only one has it.", body = "{\"scopes\": [\"read\", \"syncs.run\"]}"),
    ApiDocs.Call("DELETE", "/oauth/grants/{grant}", "General", "(Preview) Take access back from one connected assistant: its tokens stop working at once."),
    ApiDocs.Call("DELETE", "/oauth/grants", "General", "(Preview) Take access back from every connected assistant."),
)

// ------------------------------------------------------------------ command line

/** `trackhop assistants …` and `trackhop scopes …`. */
internal class CliAssistants(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("assistants", "Settings", listOf("assistants", "assistants revoke <assistant | all>", "assistants allow <assistant> <scopes>"),
                "the AI assistants signed in with OAuth: list them, take access back, change what they may do",
                "<assistant> is the id the list shows, or its name when only one has it.\n<scopes>: read, syncs.run, syncs.manage, playlists.write, settings (split by commas), or all; read is always in.",
                listOf("revoke", "allow")),
            Cli.Cmd("scopes", "Settings", listOf("scopes", "scopes token <scopes>"),
                "the permissions a token or an assistant can have; what this connection and the API token may do",
                "scopes token read,syncs.run limits the API token to reading and running syncs; scopes token all gives it everything again."),
        )
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    private fun scopes(words: List<String>) = buildJsonObject { putJsonArray("scopes") { Scopes.parse(words.joinToString(" ")).forEach { add(it) } } }

    fun run(command: String, p: List<String>, @Suppress("UNUSED_PARAMETER") o: Cli.Opts): Int? {
        if (command != "assistants" && command != "scopes") return null
        val out = c.out
        fun print(e: JsonElement) = out.println(Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), e))
        if (command == "scopes") {
            val r = when (p.firstOrNull()) {
                null, "list" -> c.api.get("scopes").jsonObject
                "token" -> {
                    if (p.size < 2) throw Cli.Failure(2, "usage: trackhop scopes token <scopes>")
                    c.api.send("PATCH", "token", scopes(p.drop(1))).jsonObject
                }
                else -> throw Cli.Failure(2, "usage: trackhop scopes [token <scopes>]")
            }
            if (c.asJson) print(r)
            else if (p.firstOrNull() == "token") out.println("The API token may now: ${r.list("scopes").joinToString(", ")}")
            else {
                r["scopes"]!!.jsonArray.forEach { val s = it.jsonObject; out.println("${s.s("name").padEnd(16)} ${s.s("description")}") }
                out.println()
                out.println("This connection may: ${r.list("granted").joinToString(", ")}")
                out.println("The API token may:   ${r.list("token").joinToString(", ")}")
            }
            return 0
        }
        val r: JsonObject = when (p.firstOrNull()) {
            null, "list", "ls" -> c.api.get("oauth/grants").jsonObject.also { r ->
                if (c.asJson) return@also
                val grants = r["grants"]!!.jsonArray.map { it.jsonObject }
                if (grants.isEmpty()) out.println("No assistant connected. They connect at ${r.s("mcp")} and sign in there.")
                grants.forEach { g ->
                    out.println("${g.s("id")}  ${g.s("client")} (${g.s("redirectHost")}), as ${g.s("user")}: ${g.list("scopes").joinToString(", ")}; last used ${Html.date(g.s("lastUsed").toLongOrNull() ?: 0)}")
                }
                if (r.s("enabled") != "true") out.println("Assistants cannot sign in now: the API or the OAuth switch is off (Tools › API).")
            }
            "revoke", "rm" -> {
                val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, "usage: trackhop assistants revoke <assistant | all>") }
                (if (ask == "all") c.api.send("DELETE", "oauth/grants") else c.api.send("DELETE", "oauth/grants/${enc(ask)}")).jsonObject
                    .also { if (!c.asJson) out.println(if (ask == "all") "Access taken back from ${it.s("revoked")} assistants." else "Access taken back from ${it.s("client")}.") }
            }
            "allow" -> {
                if (p.size < 3) throw Cli.Failure(2, "usage: trackhop assistants allow <assistant> <scopes>")
                c.api.send("PATCH", "oauth/grants/${enc(p[1])}", scopes(p.drop(2))).jsonObject
                    .also { if (!c.asJson) out.println("${it.s("client")} may now: ${it.list("scopes").joinToString(", ")}") }
            }
            else -> throw Cli.Failure(2, "usage: trackhop assistants [revoke|allow]")
        }
        if (c.asJson) print(r)
        return 0
    }
}
