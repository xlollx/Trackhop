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
 * Gentle: [GAP_MS] between two writes, across calls too ([pace]: a sync loves in blocks, one after
 * the other); a 429 stops at once, what was written before it kept ([com.xlollx.songport.model.AddsLimited]).
 */
object LastFmWebLove {
    /** Where the cookies are kept in the account's tokens. */
    const val COOKIES = "webCookies"
    /** Where the User-Agent of the browser the session was signed in with is kept (with the cookies; not a secret). */
    const val USER_AGENT = "webUserAgent"
    const val GAP_MS = 1_100L
    /** The pace of the writes, whoever sends them. */
    val pace = LastFmWeb.Pace(GAP_MS)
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
     * the site refuses it. The cookies the site sets on the way (a rotated `csrftoken`, a renewed
     * `sessionid`) go to [onCookies] once, at the end, to be kept instead of the old ones.
     *
     * A 403 is answered once without the user: the loved page is read again with the session (the
     * site renews its cookies and gives its form's masked CSRF token there) and the write is sent
     * again with what came back. Only a second refusal, or a page that sends to the sign-in form,
     * ends the session.
     */
    suspend fun send(
        env: Env, user: String, cookies: String, tracks: List<Track>, love: Boolean,
        onExpired: () -> Unit, onCookies: (String) -> Unit = {}, userAgent: String? = null,
    ) {
        var jar = cookies
        var ended = false
        try {
            var token = cookie(jar, CSRF_COOKIE) ?: run { ended = true; onExpired(); throw ProviderException(env.text("lastfm_web_session_expired"), code = 403) }
            var refreshed = false
            tracks.forEachIndexed { i, t ->
                while (true) {
                    val r = pace.run { post(user, jar, token, t, love, userAgent) }
                    val before = jar
                    jar = LastFmWebSession.merge(jar, r.headers.values("Set-Cookie"))
                    // The site rotated its CSRF cookie: the new secret is the token from now on.
                    if (jar != before) cookie(jar, CSRF_COOKIE)?.takeIf { it != cookie(before, CSRF_COOKIE) }?.let { token = it }
                    when {
                        r.code == 403 && !refreshed -> {
                            refreshed = true
                            val again = refresh(user, jar, userAgent)
                            if (again == null) { ended = true; expired(env, onExpired) }
                            val fresh = again.token ?: cookie(again.cookies, CSRF_COOKIE)
                            if (fresh == null || (fresh == token && again.cookies == jar)) { ended = true; expired(env, onExpired) }
                            runCatching { env.log(LastFmProvider.SERVICE, "web love: the site refused the call (403): session refreshed, sent once more") }
                            jar = again.cookies
                            token = fresh
                            continue
                        }
                        r.code == 403 -> { ended = true; expired(env, onExpired) }
                        r.code == 429 -> {
                            runCatching { env.log(LastFmProvider.SERVICE, "web ${if (love) "love" else "unlove"}: the site answered 429 after $i of ${tracks.size}: stopped") }
                            val why = env.text("lastfm_web_refused", 429)
                            // Some loved already: those stay done, the rest waits for the next run (a sync's adds).
                            if (love && i > 0) throw com.xlollx.songport.model.AddsLimited(tracks.drop(i).mapTo(LinkedHashSet()) { it.id }, why)
                            throw ProviderException(why, code = 429)
                        }
                        !r.ok -> throw ProviderException("Last.fm (web): HTTP ${r.code}", code = r.code)
                    }
                    val ok = runCatching { parseJson(r.body)["result"].bool }.getOrNull()
                    if (ok != true) throw ProviderException(env.text("lastfm_web_love_failed", t.title))
                    break
                }
            }
            runCatching { env.log(LastFmProvider.SERVICE, "web ${if (love) "love" else "unlove"}: ${tracks.size} track(s)") }
        } finally {
            // Rotated cookies are kept whatever the outcome, unless the session ended.
            if (!ended && jar != cookies) runCatching { onCookies(jar) }
        }
    }

    /** What reading a page with the session gave: the cookies after its Set-Cookie, and its form's masked CSRF token (null when none). */
    class Refreshed(val cookies: String, val token: String?)

    /**
     * The loved page read again with the session [cookies]: the site's renewed cookies and its
     * form's masked token. Null when the site sent the request to the sign-in form (the session is
     * gone) or refused it outright.
     */
    suspend fun refresh(user: String, cookies: String, userAgent: String? = null): Refreshed? {
        val r = Http.send("GET", lovedPage(user), headers(user, cookies, userAgent) - "X-Requested-With" + ("Accept" to "text/html"), maxRateLimitRetries = 0)
        if (LastFmWebSession.landedOnLogin(r.url) || r.code == 401 || r.code == 403) return null
        val jar = LastFmWebSession.merge(cookies, r.headers.values("Set-Cookie"))
        return Refreshed(jar, if (r.ok) FORM_TOKEN.find(r.body)?.groupValues?.get(1) else null)
    }

    /** What the keep-alive found of the session ([probe]). */
    sealed class Probe {
        /** Signed in: [cookies] as the site left them (renewed or the same). */
        class Alive(val cookies: String) : Probe()
        /** The site sent the request to its sign-in form: only a new sign-in brings it back. */
        object Ended : Probe()
        /** Not known this time (a browser check, a 429, an outage): nothing changed. */
        class Unknown(val why: String) : Probe()
    }

    /** A signed-in-only page of the site: signed out, it sends to the sign-in form. */
    const val PROBE_PATH = "/settings"

    /**
     * One gentle signed-in request (the keep-alive's, twice a day): the account settings page with
     * the session, which keeps it in use and takes the cookies the site renews. Never retried.
     */
    suspend fun probe(user: String, cookies: String, userAgent: String? = null): Probe {
        val r = Http.send("GET", LastFmWeb.SITE + PROBE_PATH, headers(user, cookies, userAgent) - "X-Requested-With" + ("Accept" to "text/html"), maxRateLimitRetries = 0)
        return when {
            LastFmWebSession.landedOnLogin(r.url) || r.code == 401 -> Probe.Ended
            !r.ok -> Probe.Unknown("HTTP ${r.code}")
            else -> Probe.Alive(LastFmWebSession.merge(cookies, r.headers.values("Set-Cookie")))
        }
    }

    private fun expired(env: Env, onExpired: () -> Unit): Nothing {
        runCatching { env.log(LastFmProvider.SERVICE, "web love: the site refused the session (403): dropped") }
        onExpired()
        throw ProviderException(env.text("lastfm_web_session_expired"), code = 403)
    }

    private fun lovedPage(user: String) = "${LastFmWeb.SITE}/user/${Http.enc(user.trim())}/loved"

    /** [userAgent]: the sign-in's, kept with the session; the same browser identity as the page reads ([LastFmWeb.sessionUserAgent]). */
    private fun headers(user: String, cookies: String, userAgent: String?) = mapOf(
        "Cookie" to cookies,
        "User-Agent" to LastFmWeb.sessionUserAgent(userAgent),
        "X-Requested-With" to "XMLHttpRequest",
        "Origin" to LastFmWeb.SITE,
        "Referer" to lovedPage(user),
        "Accept" to "*/*",
    )

    private suspend fun post(user: String, cookies: String, token: String, t: Track, love: Boolean, userAgent: String?) = Http.send(
        "POST", lovedPage(user), headers(user, cookies, userAgent),
        body = Http.jsonBody(Http.query(linkedMapOf(
            "csrfmiddlewaretoken" to token,
            "action" to if (love) "love" else "unlove",
            "track" to t.title,
            "artist" to t.artists.firstOrNull().orEmpty(),
            "ajax" to "1",
        )), FORM_TYPE),
        maxRateLimitRetries = 0,
    )
}
