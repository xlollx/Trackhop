package com.xlollx.songport.providers

/**
 * The last.fm web session as the app's sign-in screen gets it and as [LastFmWebLove] keeps it (#134):
 * the site's cookies in one `Cookie` header ("name=value; name2=value2"), stored in the account's
 * tokens under [LastFmWebLove.COOKIES]. Pure functions, so the sign-in's rules are tested off device:
 *
 * - [cookieHeader]: what a WebView's cookie jar answers for the site's addresses, made one header.
 * - [signedIn]: the sign-in is over when the jar holds the session and the CSRF cookie and the page
 *   is no longer the sign-in form.
 * - [userFromPage] / [userFromUrl]: the signed-in user's name, from the site's header (its own
 *   profile link) or from where the site sent the browser (`/user/<name>`).
 * - [merge]: the cookies the site sets on any answer (Set-Cookie) folded into the stored ones, so a
 *   rotated `csrftoken` or `sessionid` is kept instead of going stale.
 *
 * The password never passes here: it is typed on last.fm's own page inside the WebView.
 */
object LastFmWebSession {
    const val LOGIN_URL = "${LastFmWeb.SITE}/login"
    /** The addresses whose cookies make the session (the jar keeps www.last.fm's and .last.fm's apart). */
    val COOKIE_URLS = listOf(LastFmWeb.SITE, "https://last.fm")
    /** In the account's tokens: the site ended the web session; the account reads on, "Sign in again" is offered. */
    const val ENDED = "webSessionEnded"

    /** One `Cookie` header from [jars] (each a jar's answer, `a=1; b=2`), each name once (the first wins), empty ones left out. */
    fun cookieHeader(vararg jars: String?): String {
        val out = LinkedHashMap<String, String>()
        jars.filterNotNull().forEach { jar ->
            jar.split(';').forEach { part ->
                val i = part.indexOf('=')
                if (i <= 0) return@forEach
                val name = part.substring(0, i).trim()
                val value = part.substring(i + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty() && name !in out) out[name] = value
            }
        }
        return out.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** Whether [url] is the site's sign-in form (also with a language prefix, `/it/login`, or `?next=`). */
    fun isLoginPage(url: String?): Boolean {
        val path = sitePath(url) ?: return false
        return path == "/login" || path.startsWith("/login/") || LANG_LOGIN.matches(path)
    }

    /**
     * Whether an answer to a request sent to the site came from its sign-in form (the site redirects
     * a signed-out visitor there): its path only, the host being the one asked.
     */
    fun landedOnLogin(url: String?): Boolean {
        val path = runCatching { java.net.URI(url.orEmpty()).rawPath }.getOrNull() ?: return false
        return isLoginPage(LastFmWeb.SITE + path)
    }

    /** The sign-in is done: the session and CSRF cookies are there, and the page left the sign-in form. */
    fun signedIn(cookies: String, url: String?): Boolean = LastFmWebLove.signedIn(cookies) && !isLoginPage(url)

    /** The user whose page [url] is, on the site (`/user/<name>`, any language prefix); null otherwise. */
    fun userFromUrl(url: String?): String? {
        val path = sitePath(url) ?: return null
        return USER_PATH.find(path)?.groupValues?.get(1)?.let(::decode)?.takeIf(::validName)
    }

    /**
     * The signed-in user's name from a page of the site: the header's link to the visitor's own
     * profile (`class="auth-link"`, or the user menu's profile entry). Other people's names on the
     * page (a feed, a chart) are never taken. Null when the page shows none (signed out).
     */
    fun userFromPage(html: String?): String? {
        if (html.isNullOrEmpty()) return null
        for (m in A_TAG.findAll(html)) {
            val tag = m.value
            if (!OWN_LINK.containsMatchIn(tag)) continue
            val href = HREF.find(tag)?.groupValues?.get(1) ?: continue
            userFromUrl(if (href.startsWith("/")) LastFmWeb.SITE + href else href)?.let { return it }
        }
        return null
    }

    /**
     * [header] with the cookies of [setCookies] (an answer's Set-Cookie lines) applied: a new value
     * replaces the old one, a cookie the site deletes (Max-Age=0, an expiry in 1970, an empty value)
     * goes. The order of the others is kept.
     */
    fun merge(header: String, setCookies: List<String>): String {
        if (setCookies.isEmpty()) return header
        val out = LinkedHashMap<String, String>()
        cookieHeader(header).split("; ").filter { it.isNotEmpty() }.forEach { out[it.substringBefore('=')] = it.substringAfter('=') }
        for (line in setCookies) {
            val parts = line.split(';')
            val first = parts.first()
            val i = first.indexOf('=')
            if (i <= 0) continue
            val name = first.substring(0, i).trim()
            val value = first.substring(i + 1).trim().removeSurrounding("\"")
            val attrs = parts.drop(1).map { it.trim().lowercase() }
            val gone = value.isEmpty() || value == "deleted" ||
                attrs.any { a -> a.startsWith("max-age=") && (a.substringAfter('=').trim().toLongOrNull() ?: 1) <= 0 } ||
                attrs.any { a -> a.startsWith("expires=") && "1970" in a }
            if (gone) out.remove(name) else out[name] = value
        }
        return out.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** The path of [url] when it is on last.fm; null for another site or no address. */
    private fun sitePath(url: String?): String? {
        val m = SITE_URL.find(url?.trim().orEmpty()) ?: return null
        return m.groupValues[1].ifEmpty { "/" }.substringBefore('?').substringBefore('#')
    }

    private fun decode(s: String): String = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    /** Last.fm user names: letters, digits, '_' and '-' (2 to 15 long on sign-up; up to 64 accepted). */
    private fun validName(s: String): Boolean = s.length in 2..64 && s.all { it.isLetterOrDigit() || it == '_' || it == '-' }

    private val SITE_URL = Regex("""^https?://(?:www\.)?last\.fm(/[^\s]*)?$""", RegexOption.IGNORE_CASE)
    private val LANG_LOGIN = Regex("""^/[a-z]{2}(?:-[a-z]{2})?/login(?:/.*)?$""", RegexOption.IGNORE_CASE)
    private val USER_PATH = Regex("""^(?:/[a-z]{2}(?:-[a-z]{2})?)?/user/([^/?#]+)""", RegexOption.IGNORE_CASE)
    private val A_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val OWN_LINK = Regex("""class\s*=\s*["'][^"']*\b(?:auth-link|user-nav-link--profile|masthead-avatar)\b|data-analytics-label\s*=\s*["']profile["']""", RegexOption.IGNORE_CASE)
    private val HREF = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
}
