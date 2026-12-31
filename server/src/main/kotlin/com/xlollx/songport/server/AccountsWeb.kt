package com.xlollx.songport.server

import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.OAuthProvider
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A connector's own name, and one more account of its service (Accounts.kt), at the foot of its page.
 * Nothing for File and the sources with nothing to sign in to.
 */
internal fun Web.accountCard(p: MusicProvider): String {
    if (p is LocalFilesProvider || !p.requiresAuth) return ""
    val id = q(p.id)
    val sb = StringBuilder("""<form method="post" action="/connectors/$id/rename" class="card">""")
    sb.append("""<label>${h(env.text("connector_name_label"))}</label><input type="text" name="name" maxlength="80" autocomplete="off" value="${h(com.xlollx.songport.providers.Providers.customName(p.id).orEmpty())}" placeholder="${h(p.displayName)}">""")
    sb.append("""<p><button class="secondary">${h(env.text("connector_rename"))}</button></p></form>""")
    sb.append(colorForm(p))
    if (p is OAuthProvider && p.slot.isNotEmpty()) {
        sb.append("""<p class="muted">${th("web_the_key_above_is_the_one", h(p.displayName))}</p>""")
    }
    if (Accounts.allowsAnother(p)) {
        sb.append(
            """<div class="card row"><div class="muted">${th("web_another_account_or_server_with_its", h(p.displayName))}</div>""" +
                Html.postButton("/connectors/add", env.text("account_add"), "secondary", fields = mapOf("service" to p.serviceId + Accounts.ANOTHER)) + "</div>",
        )
    }
    return sb.toString()
}

/** The colour of an account: a ring round its logo here and in the app (AccountColors), seven colours or none. Plain radio buttons, no script. */
internal fun Web.colorForm(p: MusicProvider): String {
    val current = com.xlollx.songport.data.AccountColors.of(env.store.data.settings, p.id)
    fun choice(value: String, name: String, hex: String?) =
        """<label title="$name"><input type="radio" name="color" value="$value"${if ((current ?: "none") == value) " checked" else ""} aria-label="$name"><span class="dot${if (hex == null) " none" else ""}"${hex?.let { " style=\"background:$it\"" }.orEmpty()}></span></label>"""
    val choices = choice("none", tx("sched_none"), null) + com.xlollx.songport.data.AccountColors.ALL.joinToString("") { (k, hex) -> choice(k, colourSaid(k).replaceFirstChar { it.uppercase() }, hex) }
    return """<form method="post" action="/connectors/${q(p.id)}/color" class="card"><label>${th("job_color")}</label>
<p class="muted">${th("web_a_ring_round_this_accounts_logo")}</p>
<div class="swatches">$choices</div>
<p><button class="secondary">${th("web_save_colour")}</button></p></form>"""
}

// ------------------------------------------------------------------ OpenSubsonic API key

/** The second sign-in under the password form: the server's address and an API key, no user or password. */
internal fun Web.apiKeyForm(p: CredentialsProvider, again: SignInDraft = SignInDraft.NONE): String =
    """<form method="post" action="/connectors/${q(p.id)}/connect" class="card"><h3>${h(env.text("login_apikey"))}</h3>
<p class="muted">${h(env.text("login_apikey_hint"))}</p>
<input type="hidden" name="mode" value="apikey">
<label>${h(env.text("login_url"))}</label><input type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" value="${h(again.url)}" name="url" required>
${if (p.offersSecondAddress) awayField(again.away) else ""}
<label>${h(env.text("login_apikey"))}</label><input type="password" name="apiKey" autocomplete="off" required>
${headersField(p, again = again)}
<p><button class="secondary">${h(env.text("login_submit"))}</button></p></form>"""

// ------------------------------------------------------------------ Extra headers (#135)

/**
 * The extra headers of a sign-in form, for a server behind an authenticating proxy: optional, one per line.
 * Empty for a connector without them. [again]: the names of those there were, to be typed again.
 */
internal fun Web.headersField(p: CredentialsProvider, required: Boolean = false, again: SignInDraft = SignInDraft.NONE): String =
    if (!p.offersExtraHeaders) "" else
        """<label>${h(env.text("login_headers"))}</label><textarea name="headers" rows="3" autocomplete="off" spellcheck="false" placeholder="CF-Access-Client-Id: …"${if (required) " required" else ""}></textarea>
<p class="muted">${h(env.text("login_headers_hint"))}</p>""" +
            if (again.headerNames.isEmpty()) "" else """<p class="warn">${h(env.text("web_headers_again", again.headerNames.joinToString(", ")))}</p>"""

/**
 * On a connected server: the names of its extra headers (never their values, which stay with its
 * sign-in), new ones to replace them, and a button to take them away.
 */
internal fun Web.headersCard(p: CredentialsProvider): String {
    val names = p.extraHeaderNames(env)
    val now = if (names.isEmpty()) "" else """<p>${th("web_sent_now", h(names.joinToString(", ")))}</p>"""
    return """<form method="post" action="/connectors/${q(p.id)}/headers" class="card">$now${headersField(p, required = true)}<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""" +
        if (names.isNotEmpty()) Html.postButton("/connectors/${q(p.id)}/headers", tx("web_remove_the_extra_headers"), "secondary", fields = mapOf("remove" to "1")) else ""
}

// ------------------------------------------------------------------ Two addresses (2.2)

/** The second address of a sign-in form: optional, tried when the first does not answer. */
internal fun Web.awayField(value: String = ""): String =
    """<label>${h(env.text("login_url_away"))}</label><input type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" name="url2" value="${h(value)}" placeholder="https://…">
<p class="muted">${h(env.text("login_url_away_hint"))}</p>"""

/** On a connected server: which address the requests go to now, and its second address to set or take away. */
internal fun Web.addressCard(p: CredentialsProvider): String {
    val away = p.awayAddress(env)
    // The one that answered last, never a guess: nothing until one has.
    val now = p.addressAnswered(env)
    val via = if (away != null && now != null) """<p>${h(env.text(if (now == away) "account_via_away" else "account_via_home", now.removePrefix("https://").removePrefix("http://")))}</p>""" else ""
    return """<form method="post" action="/connectors/${q(p.id)}/address" class="card">$via${awayField(away.orEmpty())}<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""" +
        if (away != null) """<form method="post" action="/connectors/${q(p.id)}/tryaddresses"><button class="secondary">${h(env.text("account_try_both"))}</button></form>""" else ""
}

/** What is new in writing to [p] and not tried yet, with the button that turns it on or off ([com.xlollx.songport.providers.NewWrites]). */
internal fun Web.newWritesCard(p: MusicProvider): String {
    val on = com.xlollx.songport.providers.NewWrites.allowed(env, p)
    return """<div class="card row"><div><h3>${h(env.text("new_writes_title", p.displayName))}</h3><p class="muted">${h(env.text("new_writes_note", p.displayName))}</p></div>""" +
        Html.postButton("/connectors/${q(p.id)}/newwrites", env.text(if (on) "new_writes_turn_off" else "new_writes_turn_on"), if (on) "secondary" else "", fields = mapOf("on" to if (on) "0" else "1")) + "</div>"
}

/**
 * Why the sign-in to a personal server failed, for the page. A server that never answered: which address,
 * and in a container that localhost is not the computer. All the rest in the words it came with.
 */
internal fun Web.signInError(form: Map<String, String>, e: Throwable): String {
    val said = e.message ?: e.javaClass.simpleName
    if (e is com.xlollx.songport.model.ProviderException || !com.xlollx.songport.net.NetError.isNetwork(e)) return said
    val hosts = listOf(form["url"], form["url2"]).map { SignInDraft.address(it).substringAfter("://").substringBefore('/') }.filter { it.isNotEmpty() }
    if (hosts.isEmpty()) return said
    val own = edition == Html.Edition.SERVER && hosts.all { OWN_ADDRESS.matches(it) }
    return env.text(if (own) "web_server_localhost_docker" else "web_server_no_answer", hosts.distinct().joinToString(", "))
}

/** localhost by any of its names, with or without a port. */
private val OWN_ADDRESS = Regex("""(?:localhost|127(?:\.\d{1,3}){3}|\[::1])\.?(?::\d+)?""", RegexOption.IGNORE_CASE)

/** "Sign in again" for [p], whose session the service ended: renewed if it still can be, else on to its sign-in. */
internal fun Web.sessionEndedCard(p: MusicProvider): String =
    """<div class="card err"><p>${h(env.text("web_session_ended", p.label(env)))}</p><div class="actions">""" +
        Html.postButton("/connectors/${q(p.id)}/reconnect", env.text("sign_in_again")) + "</div></div>"

/** The home page's: one card for each session that is over; empty when none is. */
internal fun Web.sessionEndedCards(): String =
    SessionsKeepAlive.accounts(env).filter { SessionsKeepAlive.ended(env, it) }.joinToString("") { sessionEndedCard(it) }

// ------------------------------------------------------------------ Jellyfin Quick Connect

/** The button under Jellyfin's sign-in form: the server's address, then a code to approve. */
internal fun Web.quickConnectForm(p: JellyfinProvider, again: SignInDraft = SignInDraft.NONE): String =
    """<form method="post" action="/connectors/${q(p.id)}/quickconnect" class="card"><h3>${h(env.text("login_qc_title"))}</h3>
<p class="muted">${h(env.text("login_qc_hint"))}</p>
<label>${h(env.text("login_url"))}</label><input type="text" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false" value="${h(again.url)}" name="url" required>
${headersField(p, again = again)}
<p><button class="secondary">${h(env.text("login_qc_button"))}</button></p></form>"""

private fun quickConnectOf(p: MusicProvider): JellyfinProvider? = (p as? JellyfinProvider)?.takeIf { it.supportsQuickConnect }

/** Asks the Jellyfin server for a code, then shows it ([quickConnectPage]). */
internal fun Web.quickConnectStart(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    val jf = quickConnectOf(p) ?: return send(r.ex, 404, errorPage(404))
    internalAddressProblem(r.form["url"])?.let { return signInAgain(r.ex, p, it, SignInDraft.of(r.form)) }
    val qc = runCatching { runBlocking { jf.quickConnectStart(env, r.form["url"].orEmpty(), r.form["headers"]) } }
        .getOrElse { return signInAgain(r.ex, p, signInError(r.form, it), SignInDraft.of(r.form)) }
    val token = quickConnects.put(p.id, qc)
    redirect(r.ex, "$back/quickconnect?t=${q(token)}")
}

/** The code to approve, and a small script asking every 3 seconds whether it was ([quickConnectPoll]). */
internal fun Web.quickConnectPage(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    if (quickConnectOf(p) == null) return send(r.ex, 404, errorPage(404))
    val token = r.query["t"].orEmpty()
    val pending = quickConnects.get(token, p.id) ?: return redirect(r.ex, "$back?err=${q(env.text("jellyfin_qc_expired"))}")
    val poll = "$back/quickconnect/poll"
    val body = """<div class="card" id="qc" data-poll="${h(poll)}" data-token="${h(token)}">
<p>${h(env.text("login_qc_body"))}</p>
<p style="font-size:2.2em;font-weight:700;letter-spacing:.25em;margin:.4em 0"><code>${h(pending.qc.code)}</code></p>
<p class="muted" id="qc-status">${h(env.text("login_qc_waiting"))}</p>
<div class="actions">${Html.postButton(poll, tx("notices_check_now"), "secondary", fields = mapOf("t" to token))} <a class="button secondary" href="$back">${th("cancel")}</a></div></div>
<script>(function(){var e=document.getElementById('qc');if(!e||!window.fetch)return;var u=e.getAttribute('data-poll'),t=e.getAttribute('data-token');
function ask(){fetch(u,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:'t='+encodeURIComponent(t)})
.then(function(r){return r.json()}).then(function(j){if(j.state==='waiting')setTimeout(ask,3000);else location.href=j.next})
.catch(function(){setTimeout(ask,6000)})}setTimeout(ask,3000)})();</script>"""
    send(r.ex, 200, page(env.text("login_qc_title"), body))
}

/**
 * Whether the code was approved: the sign-in is saved by the engine when it was. Answers JSON to
 * the page's script ({"state":"waiting"|"done"|"error","next":…}), a redirect to a plain form.
 */
internal fun Web.quickConnectPoll(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    val jf = quickConnectOf(p) ?: return send(r.ex, 404, errorPage(404))
    val asJson = r.ex.requestHeaders.getFirst("Accept").orEmpty().contains("application/json")
    val token = r.form["t"].orEmpty()
    fun answer(state: String, next: String, message: String? = null) {
        if (asJson) send(r.ex, 200, buildJsonObject { put("state", state); put("next", next); message?.let { put("message", it) } }.toString(), "application/json")
        else redirect(r.ex, next)
    }
    val pending = quickConnects.get(token, p.id)
        ?: return answer("error", "$back?err=${q(env.text("jellyfin_qc_expired"))}", env.text("jellyfin_qc_expired"))
    // One question at a time per code, and an answer kept once there is one: two tabs (or a click
    // during the script's turn) sign in once and both hear how it went.
    val result = synchronized(pending.lock) {
        pending.outcome ?: runCatching { runBlocking { jf.quickConnectPoll(env, pending.qc) } }.also { res ->
            if (res.getOrNull() != false) pending.outcome = res
        }
    }
    result.exceptionOrNull()?.let { e ->
        val message = e.message ?: e.javaClass.simpleName
        return answer("error", "$back?err=${q(message)}", message)
    }
    if (result.getOrNull() == true) {
        if (pending.logged.compareAndSet(false, true)) env.log("auth", "${p.id} connected (Quick Connect)")
        return answer("done", "$back?ok=${q(tx("web_connected"))}")
    }
    answer("waiting", "$back/quickconnect?t=${q(token)}")
}
