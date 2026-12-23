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
 * session is the shared server's ([Sessions], in sessions.json: hashes, 30 days, over with a new
 * password), and wrong passwords count with the box's own (LoginLimit.kt).
 */
internal class PasswordSignIn(dataDir: File, private val password: String, private val user: String?, private val baseUrl: String, private val failures: LoginLimit) {
    private val name = user?.let { MultiUser.normalize(it) } ?: MultiUser.ADMIN
    private val sessions = Sessions(File(dataDir, "sessions.json"), name)

    /** True when [ex] carries the cookie of a session made here and still good. */
    fun signedIn(ex: HttpExchange): Boolean = token(ex)?.let { sessions.user(it, password) } == name

    fun signOut(ex: HttpExchange, everywhere: Boolean) {
        // Everybody's only by somebody who is in: this page answers before the password.
        if (everywhere && signedIn(ex)) sessions.removeUser(name) else token(ex)?.let { sessions.remove(it) }
        ex.responseHeaders.add("Set-Cookie", cookie(ex, "", 0))
    }

    fun signIn(ex: HttpExchange) = ex.responseHeaders.add("Set-Cookie", cookie(ex, sessions.create(name, password), 30 * 86_400L))

    /** How long this browser must wait before a try is looked at; 0 when it may try. */
    fun waitMs(ex: HttpExchange): Long = failures.waitMs(client(ex), user.orEmpty())

    /** Checks what was typed and counts it. */
    fun check(ex: HttpExchange, typedUser: String, typed: String): Boolean {
        val ok = java.security.MessageDigest.isEqual(typed.toByteArray(), password.toByteArray()) && (user == null || typedUser.trim().equals(user, ignoreCase = true))
        val client = client(ex)
        if (ok) {
            failures.succeeded(client, user.orEmpty())
            KnownBrowser.issue(ex, password, user.orEmpty(), https(ex))?.let { ex.responseHeaders.add("Set-Cookie", it) }
        } else failures.failed(client, user.orEmpty(), "$typedUser:$typed")
        return ok
    }

    private fun client(ex: HttpExchange) = KnownBrowser.client(ex, password, user.orEmpty())

    /** With the port in its name: browsers send a cookie to every port of a host, and a NAS may run two Trackhops. */
    private fun cookieName(ex: HttpExchange): String =
        MultiUser.COOKIE + (ex.requestHeaders.getFirst("Host")?.substringAfterLast(':', "")?.takeIf { it.length in 1..5 && it.all(Char::isDigit) }?.let { "_$it" } ?: "")

    private fun token(ex: HttpExchange): String? = ex.requestHeaders["Cookie"].orEmpty().flatMap { it.split(';') }.map { it.trim() }
        .firstOrNull { it.startsWith(cookieName(ex) + "=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

    private fun cookie(ex: HttpExchange, value: String, maxAge: Long) =
        "${cookieName(ex)}=$value; Path=/; Max-Age=$maxAge; HttpOnly; SameSite=Lax" + if (https(ex)) "; Secure" else ""

    /** This request came over https: the proxy says so, or it asked for SONGPORT_URL's own host. (A Secure cookie on the plain home address would be thrown away.) */
    private fun https(ex: HttpExchange): Boolean = ex.requestHeaders.getFirst("X-Forwarded-Proto")?.substringBefore(',')?.trim()?.equals("https", true)
        ?: (baseUrl.startsWith("https://") && runCatching { URI(baseUrl).authority }.getOrNull().equals(ex.requestHeaders.getFirst("Host"), ignoreCase = true))

    fun page(next: String, error: String?): String = Html.page(
        "Sign in",
        """${error?.let { """<div class="card err" role="alert">${h(it)}</div>""" } ?: ""}<form method="post" action="/login" class="card">
<input type="hidden" name="next" value="${h(next)}">
${if (user != null) """<label for="user">User name</label><input type="text" id="user" name="user" autocomplete="username" autocapitalize="none" required>""" else """<input type="text" name="user" value="trackhop" autocomplete="username" hidden>"""}
<label for="password">Password</label><input type="password" id="password" name="password" autocomplete="current-password" required autofocus>
<p><button>Sign in</button></p></form>
<p class="muted">The password is <code>SONGPORT_PASSWORD</code> in the server's settings${if (user != null) ", the user name <code>SONGPORT_USER</code>" else ""}. This browser stays signed in for 30 days.</p>""",
        "", null, Html.Edition.SERVER, "login", null, showNav = false,
    )

    companion object {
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
    if (post && !sameOrigin({ ex.requestHeaders.getFirst(it) }, env.baseUrl)) { send(ex, 403, "Cross-site request refused", "text/plain"); return true }
    val form = if (post) oauthForm("application/x-www-form-urlencoded", ex.requestBody.readNBytes(16_384)) else oauthForm("application/x-www-form-urlencoded", ex.requestURI.rawQuery.orEmpty().toByteArray())
    val next = MultiUser.safeNext(form["next"])
    when {
        path[0] == "logout" -> { sign.signOut(ex, everywhere = form["all"] == "1"); redirect(ex, "/login") }
        !post -> if (sign.signedIn(ex)) redirect(ex, next) else send(ex, 200, sign.page(next, null))
        else -> {
            val wait = sign.waitMs(ex)
            when {
                // While it waits, not even the right password is looked at.
                wait > 0 -> {
                    ex.responseHeaders.set("Retry-After", ((wait + 999) / 1000).toString())
                    send(ex, 429, sign.page(next, "Too many wrong passwords from here: wait ${MultiUser.waitText(wait)} and try again."))
                }
                sign.check(ex, form["user"].orEmpty(), form["password"].orEmpty()) -> { sign.signIn(ex); redirect(ex, next) }
                else -> send(ex, 401, sign.page(next, "That is not the password."))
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
    if (page) send(ex, 401, sign.page(next, null))
    else sendSignInEnded(ex, "Password required", "Your sign-in had ended, so this was not done. Sign in, then do it again.", "/login", "Sign in")
}

/** In Settings, for a browser that came in by the sign-in page (the browser's own box has no way out). */
internal fun Web.signedInCard(ex: HttpExchange): String = if (passwordSignIn?.signedIn(ex) != true) "" else
    """<div class="card" id="sign-out"><h3>Signed in</h3><p class="muted">This browser came in with the server's password, for 30 days.</p><div class="actions">${Html.postButton("/logout", "Sign out", "secondary")}${Html.postButton("/logout", "Sign out every browser", "secondary", mapOf("all" to "1"), confirm = "Sign out every browser that used the sign-in page? The password stays the same.")}</div></div>"""
