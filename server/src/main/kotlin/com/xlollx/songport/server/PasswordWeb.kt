package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import java.io.File
import java.net.URI
import java.net.URLEncoder

/**
 * The sign-in page of a server with SONGPORT_PASSWORD and one person. The browser's own password box
 * (HTTP Basic) goes on as it was, for scripts and for whoever has the password saved there; this page
 * is for browsers that never show that box, as an iPhone's home-screen app is said to do. The
 * session is the shared server's ([Sessions], in sessions.json: hashes, over with a new password),
 * 30 days without use and 180 in all, and wrong passwords count with the box's own (LoginLimit.kt).
 */
internal class PasswordSignIn(dataDir: File, private val password: String, private val user: String?, private val baseUrl: String, private val failures: LoginLimit, private val known: KnownBrowser) {
    private val name = user?.let { MultiUser.normalize(it) } ?: MultiUser.ADMIN
    private val sessions = Sessions(File(dataDir, "sessions.json"), name)

    /** True when [ex] carries the cookie of a session made here and still good. */
    fun signedIn(ex: HttpExchange): Boolean = token(ex)?.let { sessions.user(it, password) } == name

    /** A request of somebody in: their 30 days start again, once a day, up to 180. */
    fun used(ex: HttpExchange) { token(ex)?.let { if (sessions.used(it)) ex.responseHeaders.add("Set-Cookie", cookie(ex, it, AGE_S)) } }

    /** The browsers that came in by this page, this one marked. */
    fun browsers(ex: HttpExchange): List<Sessions.Browser> = sessions.browsers(name, password, token(ex))

    /** This browser out; with [who] true (somebody who is in asks), also [one] of the list or [everywhere]. */
    fun signOut(ex: HttpExchange, who: Boolean, everywhere: Boolean, one: String?) {
        if (who && one != null && browsers(ex).none { it.here && it.id == one }) return sessions.removeOne(name, one)
        if (who && everywhere) sessions.removeUser(name) else token(ex)?.let { sessions.remove(it) }
        ex.responseHeaders.add("Set-Cookie", cookie(ex, "", 0))
    }

    /** Always a new id. The one this browser had, if any, is over. */
    fun signIn(ex: HttpExchange) {
        token(ex)?.let { sessions.remove(it) }
        ex.responseHeaders.add("Set-Cookie", cookie(ex, sessions.create(name, password, browserName(ex.requestHeaders.getFirst("User-Agent")), MOST), AGE_S))
    }

    /** Looks at what was typed: null when it may come in, else how long to wait before the next try (0: it was looked at, and is wrong). */
    fun refused(ex: HttpExchange, typedUser: String, typed: String): Long? {
        val account = user.orEmpty()
        val client = known.client(ex, account)
        val ok = failures.checked(client, account, "$typedUser:$typed") {
            java.security.MessageDigest.isEqual(typed.toByteArray(), password.toByteArray()) && (user == null || typedUser.trim().equals(user, ignoreCase = true))
        } ?: return failures.waitMs(client, account).coerceAtLeast(1)
        if (!ok) return 0
        known.issue(ex, account, https(ex))?.let { ex.responseHeaders.add("Set-Cookie", it) }
        return null
    }

    /**
     * A form of this server's own page: its Origin is there and is the address the browser used, or
     * SONGPORT_URL's. Stricter than [sameOrigin], which lets a request that says nothing pass for the
     * scripts that send the password.
     */
    fun ownPage(ex: HttpExchange): Boolean {
        val origin = ex.requestHeaders.getFirst("Origin")?.trim()?.lowercase() ?: return false
        val scheme = origin.substringBefore("://", "")
        if (scheme != "https" && (scheme != "http" || https(ex))) return false
        return origin.substringAfter("://") in setOfNotNull(ex.requestHeaders.getFirst("Host")?.trim()?.lowercase(), runCatching { URI(baseUrl).authority?.lowercase() }.getOrNull())
    }

    /**
     * With the port in its name: browsers send a cookie to every port of a host, and a NAS may run two
     * Trackhops. Over https the name's start makes the browser refuse one set over http or by a neighbour name.
     */
    private fun cookieName(ex: HttpExchange): String =
        (if (!https(ex)) "" else if (path == "/") "__Host-" else "__Secure-") + MultiUser.COOKIE +
            (ex.requestHeaders.getFirst("Host")?.substringAfterLast(':', "")?.takeIf { it.length in 1..5 && it.all(Char::isDigit) }?.let { "_$it" } ?: "")

    /** Behind a sub-path the cookie is for that path: what else the host serves does not get it. */
    private val path = SubPath(baseUrl).prefix.ifEmpty { "/" }

    private fun token(ex: HttpExchange): String? = ex.requestHeaders["Cookie"].orEmpty().flatMap { it.split(';') }.map { it.trim() }
        .firstOrNull { it.startsWith(cookieName(ex) + "=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

    private fun cookie(ex: HttpExchange, value: String, maxAge: Long) =
        "${cookieName(ex)}=$value; Path=$path; Max-Age=$maxAge; HttpOnly; SameSite=Lax" + if (https(ex)) "; Secure" else ""

    /** This request came over https: the proxy says so, or it asked for SONGPORT_URL's own host. (A Secure cookie on the plain home address would be thrown away.) */
    fun https(ex: HttpExchange): Boolean = ex.requestHeaders.getFirst("X-Forwarded-Proto")?.substringBefore(',')?.trim()?.equals("https", true)
        ?: (baseUrl.startsWith("https://") && runCatching { URI(baseUrl).authority }.getOrNull().equals(ex.requestHeaders.getFirst("Host"), ignoreCase = true))

    /** The same words whichever of the two is wrong. */
    val wrong = if (user == null) "That is not the password." else "Wrong user name or password."

    fun page(ex: HttpExchange, next: String, error: String?): String = Html.page(
        "Sign in",
        """${error?.let { """<div class="card err" role="alert">${h(it)}</div>""" } ?: ""}<form method="post" action="/login" class="card">
<input type="hidden" name="next" value="${h(next)}">
${if (user != null) """<label for="user">User name</label><input type="text" id="user" name="user" autocomplete="username" autocapitalize="none" required>""" else """<input type="text" name="user" value="trackhop" autocomplete="username" hidden>"""}
<label for="password">Password</label><input type="password" id="password" name="password" autocomplete="current-password" required autofocus>
<p><button>Sign in</button></p></form>
<p class="muted">The password is <code>SONGPORT_PASSWORD</code> in the server's settings${if (user != null) ", the user name <code>SONGPORT_USER</code>" else ""}. This browser stays signed in until 30 days pass without use, 180 at most. An app on the home screen may ask once more.</p>${if (https(ex)) "" else """
<p class="warn">This address is plain http: what you type here, the password too, crosses the network without encryption. On your own Wi-Fi that may be fine; for anywhere else <a href="https://trackhop.org/guide/docker#behind-a-reverse-proxy">give Trackhop an https address</a>, with Tailscale or a reverse proxy.</p>"""}""",
        "", null, Html.Edition.SERVER, "login", null, showNav = false,
    )

    companion object {
        private const val AGE_S = 30 * 86_400L
        /** Browsers signed in at once: past that, the one not seen for longest is out. */
        const val MOST = 50

        /** "iPhone", "Chrome on Windows": for the list, from the browser's own words. */
        fun browserName(userAgent: String?): String {
            val ua = userAgent ?: return "Unknown browser"
            val device = PhoneView.name(ua).takeIf { it != "Phone" } ?: if ("Linux" in ua || "X11" in ua) "Linux" else return "Unknown browser"
            val browser = listOf("Edg" to "Edge", "OPR/" to "Opera", "Firefox/" to "Firefox", "FxiOS" to "Firefox", "CriOS" to "Chrome", "Chrome/" to "Chrome", "Safari/" to "Safari").firstOrNull { it.first in ua }?.second
            return if (browser == null) device else "$browser on $device"
        }

        /**
         * True for a browser that gets this page at once, not after its own password box: an iPhone's or
         * iPad's, and an Apple web view that is not Safari (an iPad's home-screen app calls itself a Mac).
         */
        fun formFirst(userAgent: String?): Boolean = userAgent != null &&
            (listOf("iPhone", "iPad", "iPod").any { it in userAgent } || "Macintosh" in userAgent && "AppleWebKit" in userAgent && "Safari/" !in userAgent)
    }
}

/** /login and /logout: true when answered here. */
internal fun Web.passwordPages(ex: HttpExchange, sign: PasswordSignIn, path: List<String>): Boolean {
    val post = ex.requestMethod.uppercase() == "POST"
    // The sign-in page's look, asked for before anybody is in: the same for everyone.
    if (path == listOf("style.css")) { send(ex, 200, Html.CSS, "text/css"); return true }
    if (path != listOf("login") && !(post && path == listOf("logout"))) return false
    if (post && !sign.ownPage(ex)) { send(ex, 403, "Cross-site request refused", "text/plain"); return true }
    val form = if (post) oauthForm("application/x-www-form-urlencoded", ex.requestBody.readNBytes(16_384)) else oauthForm("application/x-www-form-urlencoded", ex.requestURI.rawQuery.orEmpty().toByteArray())
    val next = MultiUser.safeNext(form["next"])
    when {
        path[0] == "logout" -> {
            // One of the list, or everybody, only by somebody who is in: this page answers before the password.
            val one = form["id"]?.takeIf { it.isNotEmpty() }
            val who = (one != null || form["all"] == "1") && (sign.signedIn(ex) || authorized(ex))
            sign.signOut(ex, who, everywhere = form["all"] == "1", one = one)
            redirect(ex, if (who && one != null) "/settings#sign-out" else "/login")
        }
        !post -> if (sign.signedIn(ex)) redirect(ex, next) else send(ex, 200, sign.page(ex, next, null))
        else -> when (val wait = sign.refused(ex, form["user"].orEmpty(), form["password"].orEmpty())) {
            null -> { sign.signIn(ex); redirect(ex, next) }
            0L -> send(ex, 401, sign.page(ex, next, sign.wrong))
            // While it waits, not even the right password is looked at.
            else -> {
                ex.responseHeaders.set("Retry-After", ((wait + 999) / 1000).toString())
                send(ex, 429, sign.page(ex, next, "Too many wrong passwords from here: wait ${MultiUser.waitText(wait)} and try again."))
            }
        }
    }
    return true
}

/**
 * A request without the password. A script, and any browser's box, get the 401 they always got; the
 * page under the box is now the sign-in page. A browser that shows no box is sent to the page itself.
 */
internal fun Web.askPassword(ex: HttpExchange, sign: PasswordSignIn, path: String) {
    val head = ex.requestHeaders
    val page = ex.requestMethod.uppercase() == "GET" && head.getFirst("Accept")?.contains("text/html") == true
    val next = if (page) MultiUser.safeNext(path + (ex.requestURI.rawQuery?.let { "?$it" } ?: "")) else "/"
    val formFirst = PasswordSignIn.formFirst(head.getFirst("User-Agent")) && head.getFirst("Authorization") == null
    if (page && formFirst) return redirect(ex, if (next == "/") "/login" else "/login?next=${URLEncoder.encode(next, Charsets.UTF_8)}")
    ex.responseHeaders.add("WWW-Authenticate", "Basic realm=\"Trackhop\", charset=\"UTF-8\"")
    if (page) send(ex, 401, sign.page(ex, next, null))
    else sendSignInEnded(ex, "Password required", "Your sign-in had ended, so this was not done. Sign in, then do it again.", "/login", "Sign in")
}

/** In Settings: the browsers that came in by the sign-in page, each with its way out (the browser's own box has none). Nothing where nobody used it. */
internal fun Web.signedInCard(ex: HttpExchange): String {
    val list = passwordSignIn?.browsers(ex).orEmpty().ifEmpty { return "" }
    val now = System.currentTimeMillis()
    val here = list.any { it.here }
    return """<div class="card" id="sign-out"><h3>Signed in</h3><p class="muted">Browsers that came in by the sign-in page. Each one is out by itself after 30 days without use, and in any case after 180.</p>""" +
        list.joinToString("") { b ->
            """<div class="row" style="margin:10px 0"><div><b>${h(b.name.ifEmpty { "Unknown browser" })}</b>${if (b.here) """ <span class="badge">this one</span>""" else ""}<br><span class="muted">Last here ${PhoneView.ago(now - b.seen)} · since ${h(Html.date(b.created))}</span></div>""" +
                (if (b.here) "" else Html.postButton("/logout", "Sign out", "secondary", mapOf("id" to b.id))) + "</div>"
        } + """<div class="actions">${if (here) Html.postButton("/logout", "Sign out this browser", "secondary") else ""}${Html.postButton("/logout", "Sign out every browser", "secondary", mapOf("all" to "1"), confirm = "Sign out every browser that used the sign-in page? The password stays the same.")}</div></div>"""
}
