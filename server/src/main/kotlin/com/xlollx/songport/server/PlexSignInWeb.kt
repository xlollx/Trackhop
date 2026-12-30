package com.xlollx.songport.server

import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.PlexSignIn
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/*
 * "Sign in with Plex" on the web page (2.3): a link to Plex's page where Trackhop is approved, a wait that
 * asks plex.tv every few seconds, then the account's servers to pick from. The account's token stays in
 * memory (a few minutes) until a server is picked, then goes where Plex's tokens are kept; it is never written to the log.
 * So do the extra headers of a server behind an authenticating proxy (#135).
 */

/** PINs waiting for their approval, in memory. */
internal class PlexSignIns {
    class Pending(val providerId: String, val pin: PlexSignIn.Pin, val clientId: String, val headers: String?, val at: Long) {
        val lock = Any()
        @Volatile var token: String? = null
        @Volatile var servers: List<PlexSignIn.Server>? = null
    }

    private val waiting = ConcurrentHashMap<String, Pending>()

    fun put(providerId: String, pin: PlexSignIn.Pin, clientId: String, headers: String? = null, now: Long = System.currentTimeMillis()): String {
        waiting.entries.removeIf { now - it.value.at > it.value.pin.expiresInMs }
        return UUID.randomUUID().toString().also { waiting[it] = Pending(providerId, pin, clientId, headers, now) }
    }

    fun get(token: String, providerId: String, now: Long = System.currentTimeMillis()): Pending? {
        val p = waiting[token] ?: return null
        if (p.providerId != providerId) return null
        if (now - p.at > p.pin.expiresInMs) { waiting.remove(token); return null }
        return p
    }

    fun remove(token: String) { waiting.remove(token) }
}

/** The card above Plex's token form. */
internal fun Web.plexSignInCard(p: PlexProvider, again: SignInDraft = SignInDraft.NONE): String =
    """<form method="post" action="/connectors/${q(p.id)}/plexsignin" class="card"><h3>${h(env.text("plex_signin_button"))}</h3>
<p class="muted">${h(env.text("plex_signin_hint"))}</p>
<details${if (again.headerNames.isEmpty()) "" else " open"}><summary>${h(env.text("login_headers"))}</summary>${headersField(p, again = again)}</details>
<p><button>${h(env.text("plex_signin_button"))}</button></p></form>"""

private fun plexOf(p: MusicProvider): PlexProvider? = p as? PlexProvider

/** Makes the PIN and goes to the page that waits for it. */
internal fun Web.plexSignInStart(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    val plex = plexOf(p) ?: return send(r.ex, 404, errorPage(404))
    val headers = r.form["headers"]?.takeIf { it.isNotBlank() }
    // A header written wrong is said now, not after the approval.
    val made = runCatching { plex.parseHeaders(env, headers); runBlocking { val id = PlexSignIn.clientId(env); id to PlexSignIn.api.createPin(id) } }
        .getOrElse { return signInAgain(r.ex, plex, it.message ?: it.javaClass.simpleName, SignInDraft.of(mapOf("headers" to headers.orEmpty()))) }
    val t = plexSignIns.put(p.id, made.second, made.first, headers)
    redirect(r.ex, "$back/plexsignin?t=${q(t)}")
}

/** The link to Plex's page, then (once approved) the servers; a small script asks every 3 seconds. */
internal fun Web.plexSignInPage(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    plexOf(p) ?: return send(r.ex, 404, errorPage(404))
    val t = r.query["t"].orEmpty()
    val pending = plexSignIns.get(t, p.id) ?: return redirect(r.ex, "$back?err=${q(env.text("plex_signin_expired"))}")
    val servers = pending.servers
    val body = if (servers == null) {
        val poll = "$back/plexsignin/poll"
        """<div class="card" id="ps" data-poll="${h(poll)}" data-token="${h(t)}" data-here="${h("$back/plexsignin?t=$t")}">
<p>${h(env.text("plex_signin_body"))}</p>
<p><a class="button" href="${h(PlexSignIn.authUrl(pending.clientId, pending.pin.code))}" target="_blank" rel="noopener">${h(env.text("plex_signin_reopen"))}</a></p>
<p class="muted" id="ps-status">${h(env.text("plex_signin_waiting"))}</p>
<div class="actions">${Html.postButton(poll, tx("notices_check_now"), "secondary", fields = mapOf("t" to t))} <a class="button secondary" href="$back">${th("cancel")}</a></div></div>
<script>(function(){var e=document.getElementById('ps');if(!e||!window.fetch)return;var u=e.getAttribute('data-poll'),t=e.getAttribute('data-token');
function ask(){fetch(u,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:'t='+encodeURIComponent(t)})
.then(function(r){return r.json()}).then(function(j){if(j.state==='waiting')setTimeout(ask,3000);else location.href=j.next})
.catch(function(){setTimeout(ask,6000)})}setTimeout(ask,3000)})();</script>"""
    } else {
        val pick = "$back/plexsignin/pick"
        """<div class="card"><h3>${h(env.text("plex_pick_title"))}</h3>""" +
            servers.joinToString("") { s ->
                val label = if (s.owned) s.name else env.text("plex_pick_shared", s.name)
                "<p>" + Html.postButton(pick, label, "secondary", fields = mapOf("t" to t, "machine" to s.machineId)) + "</p>"
            } + """<p><a class="button secondary" href="$back">${th("cancel")}</a></p></div>"""
    }
    send(r.ex, 200, page(env.text("plex_signin_button"), body))
}

/**
 * Whether the PIN was approved: then the servers are listed (and, with one only, signed in to). JSON for the
 * page's script ({"state":"waiting"|"pick"|"done"|"error","next":…}), a redirect to a plain form.
 */
internal fun Web.plexSignInPoll(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    val plex = plexOf(p) ?: return send(r.ex, 404, errorPage(404))
    val asJson = r.ex.requestHeaders.getFirst("Accept").orEmpty().contains("application/json")
    val t = r.form["t"].orEmpty()
    fun answer(state: String, next: String) {
        if (asJson) send(r.ex, 200, buildJsonObject { put("state", state); put("next", next) }.toString(), "application/json")
        else redirect(r.ex, next)
    }
    val expired = "$back?err=${q(env.text("plex_signin_expired"))}"
    val pending = plexSignIns.get(t, p.id) ?: return answer("error", expired)
    val here = "$back/plexsignin?t=${q(t)}"
    val state = runCatching { askPlex(pending) }.getOrElse { return answer("error", "$back?err=${q(it.message ?: it.javaClass.simpleName)}") }
    when {
        state == "waiting" -> answer("waiting", here)
        state == "pick" -> answer("pick", here)
        state == "expired" -> { plexSignIns.remove(t); answer("error", expired) }
        state == "none" -> { plexSignIns.remove(t); answer("error", "$back?err=${q(env.text("plex_pick_none"))}") }
        // One server: nothing to choose.
        else -> signInToPicked(pending, t, plex, state.removePrefix("one:"), back).let { answer(if (it == null) "done" else "error", it ?: "$back?ok=${q(tx("web_connected"))}") }
    }
}

/** plex.tv asked once: "waiting", "expired", "none" (no server in the account), "one:<machine>" (the only one) or "pick" (they are in [PlexSignIns.Pending.servers]). */
private fun askPlex(pending: PlexSignIns.Pending): String = synchronized(pending.lock) {
    if (pending.servers != null) return@synchronized "pick"
    when (val s = runBlocking { PlexSignIn.api.pin(pending.pin.id, pending.pin.code, pending.clientId) }) {
        PlexSignIn.PinState.Waiting -> "waiting"
        PlexSignIn.PinState.Expired -> "expired"
        is PlexSignIn.PinState.Approved -> {
            val list = runBlocking { PlexSignIn.api.servers(s.token, pending.clientId) }
            pending.token = s.token
            if (list.isEmpty()) "none" else if (list.size == 1) "one:" + list[0].machineId.also { pending.servers = list } else "pick".also { pending.servers = list }
        }
    }
}

/**
 * The same sign-in from the API and `trackhop plex signin`: POST /plex/{account}/signin makes the code and answers the link
 * to open; POST …/signin/{signin} asks whether it was approved, and with "machine" signs in to that server. Neither
 * ever answers a token or a header.
 */
internal fun Web.apiPlexSignIn(ex: com.sun.net.httpserver.HttpExchange, plex: PlexProvider, signIn: String?, json: (Int, kotlinx.serialization.json.JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val b = apiJson(ex) ?: kotlinx.serialization.json.JsonObject(emptyMap())
    if (signIn == null) {
        val headers = b.text("headers")
        val made = runCatching { plex.parseHeaders(env, headers); runBlocking { val id = PlexSignIn.clientId(env); id to PlexSignIn.api.createPin(id) } }
            .getOrElse { return error(400, it.message ?: it.javaClass.simpleName) }
        val t = plexSignIns.put(plex.id, made.second, made.first, headers)
        return json(200, buildJsonObject { put("signin", t); put("url", PlexSignIn.authUrl(made.first, made.second.code)); put("expiresInSeconds", made.second.expiresInMs / 1000) })
    }
    val gone = env.text("plex_signin_expired")
    val pending = plexSignIns.get(signIn, plex.id) ?: return error(410, gone)
    val machine = b.text("machine")
    val state = if (machine != null && pending.servers != null) "one:$machine" else runCatching { askPlex(pending) }.getOrElse { return error(502, it.message ?: it.javaClass.simpleName) }
    when {
        state == "expired" -> { plexSignIns.remove(signIn); error(410, gone) }
        state == "none" -> { plexSignIns.remove(signIn); error(404, env.text("plex_pick_none")) }
        state.startsWith("one:") -> {
            val picked = state.removePrefix("one:")
            if (pending.servers.orEmpty().none { it.machineId == picked }) return error(404, "No server with that id: see \"servers\".")
            pickServer(pending, signIn, plex, picked)?.let { return error(502, it) }
            // Signed in from here it may not be among the services yet: the page adds it before its sign-in.
            env.store.updateSettings { if (plex.id in it.connectors) it else it.copy(connectors = it.connectors + plex.id, connectorsInit = true) }
            json(200, buildJsonObject { put("state", "connected"); put("service", plex.id); put("server", pending.servers.orEmpty().first { it.machineId == picked }.name) })
        }
        else -> json(200, buildJsonObject {
            put("state", state)
            pending.servers?.let { list -> put("servers", kotlinx.serialization.json.JsonArray(list.map { s -> buildJsonObject { put("machine", s.machineId); put("name", s.name); put("owned", s.owned) } })) }
        })
    }
}

/** The server picked: signed in to, and the PIN forgotten. Null when it went well, else where to go with the error. */
private fun Web.signInToPicked(pending: PlexSignIns.Pending, t: String, plex: PlexProvider, machine: String, back: String): String? =
    pickServer(pending, t, plex, machine)?.let { "$back?err=${q(it)}" }

/** [signInToPicked] with the error in words alone. */
private fun Web.pickServer(pending: PlexSignIns.Pending, t: String, plex: PlexProvider, machine: String): String? {
    val server = pending.servers?.firstOrNull { it.machineId == machine } ?: return env.text("plex_signin_expired")
    val token = pending.token ?: return env.text("plex_signin_expired")
    runCatching { runBlocking { plex.loginWithServer(env, server, token, pending.headers) } }.exceptionOrNull()?.let { return it.message ?: it.javaClass.simpleName }
    plexSignIns.remove(t)
    env.log("auth", "${plex.id} connected (Sign in with Plex)")
    return null
}

/** POST …/plexsignin/pick: the server chosen on the page. */
internal fun Web.plexSignInPick(r: Web.Req, p: MusicProvider) {
    val back = "/connectors/${q(p.id)}"
    val plex = plexOf(p) ?: return send(r.ex, 404, errorPage(404))
    val t = r.form["t"].orEmpty()
    val pending = plexSignIns.get(t, p.id) ?: return redirect(r.ex, "$back?err=${q(env.text("plex_signin_expired"))}")
    redirect(r.ex, signInToPicked(pending, t, plex, r.form["machine"].orEmpty(), back) ?: "$back?ok=${q(tx("web_connected"))}")
}
