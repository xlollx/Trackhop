package com.xlollx.songport.server

import com.xlollx.songport.net.OwnCerts
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.providers.CredentialsProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// A home server with a certificate of its own ([OwnCerts]), as the app asks about it: the certificate the page showed waits
// in memory with the sign-in's draft, by a code used once, so the yes is for what was on the page.

private fun day(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Language.locale))

/** The draft of a sign-in that failed with [e]: with the server's certificate when it was refused. Null when it is another matter. */
internal fun Web.draftWithCertificate(form: Map<String, String>, e: Throwable): SignInDraft? {
    val seen = runBlocking { OwnCerts.ask(e, listOf(form["url"], form["url2"])) } ?: return null
    return SignInDraft.of(form).copy(cert = seen)
}

/** The question: what the certificate says of itself, its fingerprint to compare, and what a yes means. Going back is the main button. */
internal fun Web.certificateCard(p: CredentialsProvider, draft: SignInDraft): String {
    val s = draft.cert ?: return ""
    val good = s.kind == OwnCerts.Kind.NOW_GOOD
    val code = signInDrafts.put(p.id, draft)
    fun warn(name: String, arg: String) = """<p class="warn">${h(env.text(name, arg))}</p>"""
    fun said(name: String, value: String, mark: Boolean = false) =
        """<dt class="muted">${h(env.text(name))}</dt><dd${if (mark) """ class="certprint"""" else ""}>${h(value)}</dd>"""
    val title = when (s.kind) { OwnCerts.Kind.NEW -> "cert_title"; OwnCerts.Kind.CHANGED -> "cert_changed_title"; OwnCerts.Kind.NOW_GOOD -> "cert_good_title" }
    return """<div class="card certask" id="certificate"><style>$CERT_CSS</style><h3>${h(env.text(title))}</h3>""" +
        (if (s.kind == OwnCerts.Kind.CHANGED) """<p class="err">${h(env.text("cert_changed_body", s.address))}</p>""" else """<p>${h(env.text(if (good) "cert_good_body" else "cert_new_body", s.address))}</p>""") +
        (if (!good && s.away) warn("cert_away", s.host) else "") + (if (s.expired) warn("cert_expired", day(s.until)) else "") + (if (!s.matches) warn("cert_other_name", s.host) else "") +
        "<dl>" + said("cert_fingerprint", OwnCerts.shown(s.sha256), true) + (s.before?.let { said("cert_before", OwnCerts.shown(it.sha256), true) } ?: "") +
        said("cert_name", s.name) + said("cert_issuer", s.issuer ?: env.text("cert_self")) + said("cert_valid", env.text("cert_dates", day(s.from), day(s.until))) + "</dl>" +
        (if (good) "" else """<p>${h(env.text("cert_compare"))}</p><p class="muted">${h(env.text("cert_scope", s.address))}</p>""") +
        """<div class="actions"><a class="button${if (good) " secondary" else ""}" href="/connectors/${q(p.id)}">${h(env.text("cancel"))}</a> """ +
        Html.postButton("/connectors/${q(p.id)}/certificate", env.text(if (good) "cert_continue" else "cert_trust"), if (good) "" else "secondary", fields = mapOf("certificate" to code)) + "</div></div>"
}

private const val CERT_CSS = ".certask dl{margin:0}.certask dt{margin-top:10px;font-size:.85em}.certask dd{margin:2px 0 0;overflow-wrap:anywhere}.certprint{font-family:ui-monospace,Menlo,Consolas,monospace;user-select:all}"

/** The https addresses the account [p] is at. */
private fun Web.certificateUrls(p: CredentialsProvider): List<String> =
    listOfNotNull(env.tokens.get(p.id)?.extra?.get("url"), p.awayAddress(env)).filter { it.startsWith("https://", true) }

/** On a connected server: the certificates trusted for it, each to take away, and a look at the one it shows now. Empty for one reached by http. */
internal fun Web.certificatesCard(p: CredentialsProvider): String {
    val urls = certificateUrls(p)
    if (urls.isEmpty()) return ""
    val action = "/connectors/${q(p.id)}/certificate"
    val rows = OwnCerts.of(urls).joinToString("") { t ->
        val a = OwnCerts.address(t.host, t.port)
        """<p${if (t.expired) """ class="warn"""" else ""}>${h(env.text("cert_trusted_row", a, day(t.until)))}</p>""" +
            Html.postButton(action, env.text("cert_forget"), "secondary", fields = mapOf("forget" to a)) + " "
    }
    return """<div class="card">$rows${Html.postButton(action, env.text("cert_look"), "secondary", fields = mapOf("look" to "1"))}</div>"""
}

/** The answers to the two cards above. */
internal fun Web.certificatePost(r: Web.Req, p: CredentialsProvider) {
    val back = "/connectors/${q(p.id)}"
    val connected = p.isConnected(env)
    fun done(key: String, address: String, name: String, draft: SignInDraft = SignInDraft.NONE) =
        redirect(r.ex, "$back?$key=${q(env.text(name, address))}" + if (draft == SignInDraft.NONE) "" else "&again=${signInDrafts.put(p.id, draft)}")
    r.form["forget"]?.let { a ->
        val t = OwnCerts.of(certificateUrls(p)).firstOrNull { OwnCerts.address(it.host, it.port) == a } ?: return redirect(r.ex, back)
        OwnCerts.forget(t.host, t.port)
        return done("ok", a, "cert_forgotten")
    }
    if (r.form["look"] == "1") {
        val seen = runBlocking { certificateUrls(p).firstNotNullOfOrNull { OwnCerts.look(it) } } ?: return redirect(r.ex, "$back?ok=${q(env.text("cert_fine"))}")
        return redirect(r.ex, "$back?again=${signInDrafts.put(p.id, SignInDraft(cert = seen))}#certificate")
    }
    val draft = signInDrafts.take(r.form["certificate"], p.id)
    val seen = draft.cert ?: return redirect(r.ex, back)
    if (!OwnCerts.trust(seen)) return redirect(r.ex, back)
    if (connected) done("ok", seen.address, "cert_trusted_done") else done("ok", seen.address, "cert_trusted_type_again", draft.copy(cert = null))
}

// ------------------------------------------------------------------ the API

private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

/** The account's certificates: "trusted", and "asks", the one its server shows that is not accepted (null when there is nothing to decide). */
internal fun Web.certificateJson(p: CredentialsProvider): JsonObject {
    val urls = certificateUrls(p)
    val seen = runBlocking { urls.firstNotNullOfOrNull { OwnCerts.look(it) } }
    return buildJsonObject {
        put("trusted", JsonArray(OwnCerts.of(urls).map { t -> buildJsonObject {
            put("address", OwnCerts.address(t.host, t.port)); put("fingerprint", OwnCerts.shown(t.sha256)); put("name", t.name)
            put("validFrom", iso(t.from)); put("validUntil", iso(t.until)); put("expired", t.expired)
        } }))
        put("asks", seen?.let { s -> buildJsonObject {
            put("address", s.address); put("kind", s.kind.name.lowercase()); put("fingerprint", OwnCerts.shown(s.sha256)); put("name", s.name)
            put("issuer", s.issuer); put("validFrom", iso(s.from)); put("validUntil", iso(s.until)); put("expired", s.expired)
            put("matchesAddress", s.matches); put("homeAddress", !s.away); put("before", s.before?.let { OwnCerts.shown(it.sha256) })
        } } ?: JsonNull)
    }
}

/** /services/{id}/certificate: GET what is trusted and what asks, PUT {"fingerprint"} to trust the one it shows, DELETE to trust none. */
internal fun Web.certificateApi(p: CredentialsProvider, method: String, fingerprint: () -> String?, json: (Int, kotlinx.serialization.json.JsonElement) -> Unit, error: (Int, String) -> Unit) {
    when (method) {
        "DELETE" -> OwnCerts.of(certificateUrls(p)).forEach { OwnCerts.forget(it.host, it.port) }
        "PUT" -> {
            val want = fingerprint().orEmpty().lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
            if (want.length != 64) return error(400, "Say the SHA-256 fingerprint of the certificate to trust: see \"asks\" in GET /api/v1/services/${p.id}/certificate.")
            val seen = runBlocking { certificateUrls(p).mapNotNull { OwnCerts.look(it) } }
            val one = seen.firstOrNull { it.sha256 == want }
                ?: return error(409, if (seen.isEmpty()) env.text("cert_fine") else "The server does not show a certificate with that fingerprint. It shows ${seen.joinToString(", ") { it.address + " " + OwnCerts.shown(it.sha256) }}")
            if (!OwnCerts.trust(one)) return error(409, env.text("cert_fine"))
            env.log("auth", "${p.id}: its server's own certificate trusted through the API")
        }
    }
    json(200, certificateJson(p))
}
