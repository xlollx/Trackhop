package com.xlollx.songport.providers

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.platform.Env

/**
 * Loving and unloving on Last.fm without an API key (#134): what the website's own heart button
 * does, with the user's signed-in web session (its cookies, kept with the account's other secrets in
 * [com.xlollx.songport.data.Tokens.extra] under [COOKIES], never written to the log). Unofficial:
 * only where [LastFmWeb.enabled]; the store builds keep to the API.
 *
 * The call (seen from the site, 09/12/2026): `POST /user/<name>/loved`, a form with the CSRF token
 * (the `csrftoken` cookie's value, which Django accepts; else the masked one of a page's forms),
 * `action=love|unlove`, `track`, `artist` and `ajax=1`, sent as the page's script sends it
 * (X-Requested-With, a same-origin Origin and Referer: Django checks the Referer on HTTPS). The
 * answer is `{"result": true}`. A 403 is a session that ended or a CSRF token refused: the page's
 * token is tried once, then the session is dropped and the user asked to sign in again.
 * Gentle: [GAP_MS] between two tracks, a 429 stops at once.
 */
object LastFmWebLove {
    /** Where the cookies are kept in the account's tokens. */
    const val COOKIES = "webCookies"
    const val GAP_MS = 1_100L
    /** The site's session and CSRF cookies: both are needed. */
    const val SESSION_COOKIE = "sessionid"
    const val CSRF_COOKIE = "csrftoken"

    private const val FORM_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"
    private val FORM_TOKEN = Regex("""name=["']csrfmiddlewaretoken["']\s+value=["']([^"']+)["']""")

    /** The value of the cookie [name] in a `Cookie` header, or null. */
    fun cookie(header: String, name: String): String? = header.split(';').firstNotNullOfOrNull { part ->
        val i = part.indexOf('=')
        if (i > 0 && part.substring(0, i).trim() == name) part.substring(i + 1).trim().takeIf { it.isNotEmpty() } else null
    }

    /** True when [header] holds a signed-in session: the session cookie and the CSRF one. */
    fun signedIn(header: String): Boolean = cookie(header, SESSION_COOKIE) != null && cookie(header, CSRF_COOKIE) != null

    /**
     * Loves ([love] true) or unloves [tracks] for [user] with the session [cookies]. Throws a
     * [ProviderException] that says what to do; [onExpired] is called (to drop the session) when
     * the site refuses it.
     */
    suspend fun send(env: Env, user: String, cookies: String, tracks: List<Track>, love: Boolean, onExpired: () -> Unit) {
        var token = cookie(cookies, CSRF_COOKIE) ?: run { onExpired(); throw ProviderException(env.text("lastfm_web_session_expired"), code = 403) }
        var triedPageToken = false
        tracks.forEachIndexed { i, t ->
            if (i > 0) Http.pause(GAP_MS)
            while (true) {
                val r = post(user, cookies, token, t, love)
                when {
                    r.code == 403 && !triedPageToken -> {
                        // The cookie's secret refused: the masked token of a page's form, once.
                        triedPageToken = true
                        val page = pageToken(user, cookies)
                        if (page == null || page == token) { expired(env, onExpired) }
                        token = page
                        Http.pause(GAP_MS)
                        continue
                    }
                    r.code == 403 -> expired(env, onExpired)
                    r.code == 429 -> {
                        runCatching { env.log(LastFmProvider.SERVICE, "web love: the site answered 429: stopped") }
                        throw ProviderException(env.text("lastfm_web_refused", 429), code = 429)
                    }
                    !r.ok -> throw ProviderException("Last.fm (web): HTTP ${r.code}", code = r.code)
                }
                val ok = runCatching { parseJson(r.body)["result"].bool }.getOrNull()
                if (ok != true) throw ProviderException(env.text("lastfm_web_love_failed", t.title))
                break
            }
        }
        runCatching { env.log(LastFmProvider.SERVICE, "web ${if (love) "love" else "unlove"}: ${tracks.size} track(s)") }
    }

    private fun expired(env: Env, onExpired: () -> Unit): Nothing {
        runCatching { env.log(LastFmProvider.SERVICE, "web love: the site refused the session (403): dropped") }
        onExpired()
        throw ProviderException(env.text("lastfm_web_session_expired"), code = 403)
    }

    private fun lovedPage(user: String) = "${LastFmWeb.SITE}/user/${Http.enc(user.trim())}/loved"

    private fun headers(user: String, cookies: String) = mapOf(
        "Cookie" to cookies,
        "User-Agent" to Http.DESKTOP_UA,
        "X-Requested-With" to "XMLHttpRequest",
        "Origin" to LastFmWeb.SITE,
        "Referer" to lovedPage(user),
        "Accept" to "*/*",
    )

    private suspend fun post(user: String, cookies: String, token: String, t: Track, love: Boolean) = Http.send(
        "POST", lovedPage(user), headers(user, cookies),
        body = Http.jsonBody(Http.query(linkedMapOf(
            "csrfmiddlewaretoken" to token,
            "action" to if (love) "love" else "unlove",
            "track" to t.title,
            "artist" to t.artists.firstOrNull().orEmpty(),
            "ajax" to "1",
        )), FORM_TYPE),
        maxRateLimitRetries = 0,
    )

    /** The masked CSRF token of the loved page's forms, signed in; null when the page has none. */
    private suspend fun pageToken(user: String, cookies: String): String? {
        val r = Http.send("GET", lovedPage(user), headers(user, cookies) - "X-Requested-With" + ("Accept" to "text/html"), maxRateLimitRetries = 0)
        return if (r.ok) FORM_TOKEN.find(r.body)?.groupValues?.get(1) else null
    }
}
