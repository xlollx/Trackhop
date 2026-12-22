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
 * Refused as a client (406, #2310: after a few requests the site answered every one so): the rest
 * is sent from the loved page open out of sight ([LastFmWeb.pageWriter], a real browser's requests)
 * where the platform has one; elsewhere the run stops there, what was done kept.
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
    val pace = LastFmWeb.Pace(GAP_MS, LastFmWeb::limitedGap)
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
        val what = if (love) "love" else "unlove"
        // Tracks the site did not confirm, even sent twice: not added, the others go on (id to why).
        val unconfirmed = LinkedHashMap<String, String>()
        // Stopped by the site's limit or refusal at [at]: those before stay done. A sync's adds get
        // the rest as not added this time (matched, for the next run); a first 429 stays the plain refusal.
        fun limited(at: Int, code: Int, why: String = env.text("lastfm_web_refused", code)): Nothing {
            runCatching { env.log(LastFmProvider.SERVICE, "web $what: stopped after $at of ${tracks.size} (${if (code > 0) "the site answered $code" else why})") }
            if (love && (at > 0 || code != 429 || unconfirmed.isNotEmpty()))
                throw com.xlollx.songport.model.AddsLimited(tracks.drop(at).mapTo(LinkedHashSet()) { it.id } + unconfirmed.keys, why)
            throw ProviderException(why, code = code)
        }
        fun endSession(): Nothing { ended = true; expired(env, onExpired) }
        try {
            var token = cookie(jar, CSRF_COOKIE) ?: run { ended = true; onExpired(); throw ProviderException(env.text("lastfm_web_session_expired"), code = 403) }
            var refreshed = false
            var again = false
            // Where the rest goes out of sight (the site refusing this client, 406); -1: none does.
            var from = if (LastFmWeb.outOfSightFirst(env) && writer() != null) 0 else -1
            if (from < 0) outer@ for ((i, t) in tracks.withIndex()) {
                while (true) {
                    val sent = headers(user, jar, userAgent)
                    val r = pace.run { post(user, sent, fields(token, t, love)) }
                    if (!r.ok) runCatching { env.log(LastFmProvider.SERVICE, LastFmWeb.failure("$what POST", r.code, r.body, r.headers, sent, user)) }
                    val before = jar
                    jar = LastFmWebSession.merge(jar, r.headers.values("Set-Cookie"))
                    // The site rotated its CSRF cookie: the new secret is the token from now on.
                    if (jar != before) cookie(jar, CSRF_COOKIE)?.takeIf { it != cookie(before, CSRF_COOKIE) }?.let { token = it }
                    when {
                        // The site answered with its sign-in form (the write followed there): the session is gone, nothing was written.
                        LastFmWebSession.landedOnLogin(r.url) -> endSession()
                        // A 403 that is the site's browser check refuses this client, not the session: as a 406.
                        r.code == LastFmWeb.BLOCKED || browserCheck(r.code, r.body) -> {
                            LastFmWeb.rateLimitedNow(env)
                            if (writer() == null) limited(i, r.code)
                            LastFmWeb.slowDown(env, "$what refused (${r.code})")
                            from = i; break@outer
                        }
                        r.code == 403 && !refreshed -> {
                            refreshed = true
                            val fresh0 = (try { refresh(env, user, jar, userAgent) } catch (e: ProviderException) {
                                if (e.code == LastFmWeb.BLOCKED && writer() != null) { LastFmWeb.slowDown(env, "$what page refused (406)"); from = i; break@outer }
                                if (e.code == 429 || e.code == LastFmWeb.BLOCKED) limited(i, e.code)
                                throw e
                            }) ?: endSession()
                            val fresh = fresh0.token ?: cookie(fresh0.cookies, CSRF_COOKIE)
                            if (fresh == null || (fresh == token && fresh0.cookies == jar)) endSession()
                            runCatching { env.log(LastFmProvider.SERVICE, "web love: the site refused the call (403): session refreshed, sent once more") }
                            jar = fresh0.cookies
                            token = fresh
                            continue
                        }
                        r.code == 403 -> endSession()
                        r.code == 429 -> limited(i, 429)
                        !r.ok -> throw ProviderException("Last.fm (web): HTTP ${r.code}", code = r.code)
                    }
                    if (!confirmed(r.body)) {
                        // Not shown as loved: sent once more, then counted as not added and the rest goes on.
                        if (!again) { again = true; continue }
                        unconfirmed[t.id] = env.text("lastfm_web_love_failed", t.title)
                    }
                    again = false
                    break
                }
            }
            if (from >= 0) jar = outOfSight(env, user, jar, tracks, from, love, userAgent, unconfirmed, ::limited, ::endSession)
            runCatching { env.log(LastFmProvider.SERVICE, "web $what: ${tracks.size - unconfirmed.size} track(s)" + if (unconfirmed.isEmpty()) "" else ", ${unconfirmed.size} not confirmed") }
            if (unconfirmed.isNotEmpty()) {
                if (love) throw com.xlollx.songport.model.TracksRefused(unconfirmed)
                throw ProviderException(unconfirmed.values.first())
            }
        } finally {
            // Rotated cookies are kept whatever the outcome, unless the session ended.
            if (!ended && jar != cookies) runCatching { onCookies(jar) }
        }
    }

    private fun confirmed(body: String): Boolean = runCatching { parseJson(body)["result"].bool }.getOrNull() == true

    /**
     * A 403 whose page is a browser check (Last.fm's "Client Challenge", Cloudflare's): the site
     * refusing this client's request, as with a 406. Not the session refused: that one stays.
     */
    private fun browserCheck(code: Int, body: String): Boolean = code == 403 && LastFmWeb.challengeMarkers(body).isNotEmpty()

    private fun writer(): LastFmWeb.PageWriter? = LastFmWeb.pageWriter?.takeIf { LastFmWeb.enabled }

    /**
     * [tracks] from [from] on, loved or unloved from the loved page open out of sight (#2310): the
     * site refused this client's own requests (406), a real browser's page sends them instead, with
     * the same pace. The page's script adds its own CSRF token. A refusal there (406, 429) is waited
     * out ([LastFmWeb.slowDown]) and sent once more; a page that did not open, or that Android closed,
     * is opened once more after a pause. Answers the cookies after it.
     */
    private suspend fun outOfSight(
        env: Env, user: String, cookies: String, tracks: List<Track>, from: Int, love: Boolean, userAgent: String?,
        unconfirmed: MutableMap<String, String>, limited: (Int, Int, String) -> Nothing, endSession: () -> Nothing,
    ): String {
        val what = if (love) "love" else "unlove"
        val refused = { code: Int -> env.text("lastfm_web_refused", code) }
        val w = writer() ?: limited(from, LastFmWeb.BLOCKED, refused(LastFmWeb.BLOCKED))
        // The next writes (and reads) go there at once for a while.
        LastFmWeb.blocked()
        runCatching { env.log(LastFmProvider.SERVICE, "web $what: sent from a page out of sight (the site refuses this client's own requests), from ${from + 1} of ${tracks.size}") }
        var at = from
        var opens = 0
        while (true) {
            try {
                val after = w.open(lovedPage(user), cookies, userAgent) { page ->
                    var retried = false
                    var again = false
                    while (at < tracks.size) {
                        val t = tracks[at]
                        val r = pace.run { page.post(lovedPage(user), fields(null, t, love)) }
                        if (r.code !in 200..299) runCatching {
                            env.log(LastFmProvider.SERVICE, LastFmWeb.failure("$what POST (out of sight)", r.code, r.body, null, mapOf("Cookie" to "yes", "User-Agent" to LastFmWeb.sessionUserAgent(userAgent), "Accept" to "the page's"), user))
                        }
                        when {
                            r.code == 429 || r.code == LastFmWeb.BLOCKED || browserCheck(r.code, r.body) -> {
                                if (retried) limited(at, r.code, refused(r.code))
                                retried = true
                                LastFmWeb.slowDown(env, "$what refused out of sight (${r.code})")
                                continue
                            }
                            r.code == 401 || r.code == 403 -> endSession()
                            r.code !in 200..299 -> throw ProviderException("Last.fm (web): HTTP ${r.code}", code = r.code)
                        }
                        retried = false
                        if (!confirmed(r.body)) {
                            if (!again) { again = true; continue }
                            unconfirmed[t.id] = env.text("lastfm_web_love_failed", t.title)
                        }
                        again = false
                        at++
                    }
                }
                return after?.let { LastFmWebSession.merge(cookies, LastFmWebSession.cookieHeader(it).split("; ").filter { c -> '=' in c }) } ?: cookies
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: ProviderException) { throw e
            } catch (e: com.xlollx.songport.model.AddsLimited) { throw e
            } catch (e: Exception) {
                val why = e.message ?: e.javaClass.simpleName
                runCatching { env.log(LastFmProvider.SERVICE, "web $what: the page out of sight failed ($why)") }
                if (++opens < 2) { LastFmWeb.slowDown(env, "the page out of sight failed"); continue }
                limited(at, if (e is LastFmWeb.PageGone) 0 else LastFmWeb.BLOCKED, if (e is LastFmWeb.PageGone) env.text("web_page_crashed") else refused(LastFmWeb.BLOCKED))
            }
        }
    }

    /** What reading a page with the session gave: the cookies after its Set-Cookie, and its form's masked CSRF token (null when none). */
    class Refreshed(val cookies: String, val token: String?)

    /**
     * The loved page read again with the session [cookies]: the site's renewed cookies and its
     * form's masked token. Null when the site sent the request to the sign-in form (the session is
     * gone) or refused it outright (401, 403); another answer but a 2xx is said in the log and
     * thrown with its code (a 406 or 429 is the site's limit, not the session's end). A 403 that is
     * a browser check is thrown as a 406: the site refusing this client, with the session as it was.
     */
    suspend fun refresh(env: Env, user: String, cookies: String, userAgent: String? = null): Refreshed? {
        val sent = LastFmWeb.headers(LastFmWeb.Session(cookies, userAgent), referer = lovedPage(user))
        val r = Http.send("GET", lovedPage(user), sent, maxRateLimitRetries = 0)
        val check = browserCheck(r.code, r.body)
        if (!check && (LastFmWebSession.landedOnLogin(r.url) || r.code == 401 || r.code == 403)) return null
        if (!r.ok) {
            runCatching { env.log(LastFmProvider.SERVICE, LastFmWeb.failure("love page GET", r.code, r.body, r.headers, sent, user)) }
            throw ProviderException("Last.fm (web): HTTP ${r.code}", code = if (check) LastFmWeb.BLOCKED else r.code)
        }
        val jar = LastFmWebSession.merge(cookies, r.headers.values("Set-Cookie"))
        return Refreshed(jar, FORM_TOKEN.find(r.body)?.groupValues?.get(1))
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
        val sent = LastFmWeb.headers(LastFmWeb.Session(cookies, userAgent), referer = LastFmWeb.SITE + "/")
        val r = Http.send("GET", LastFmWeb.SITE + PROBE_PATH, sent, maxRateLimitRetries = 0)
        return when {
            LastFmWebSession.landedOnLogin(r.url) || r.code == 401 -> Probe.Ended
            // The whole line of the failure: what the keep-alive says is all the log gets of it.
            !r.ok -> Probe.Unknown(LastFmWeb.failure("keep-alive GET", r.code, r.body, r.headers, sent, user))
            else -> Probe.Alive(LastFmWebSession.merge(cookies, r.headers.values("Set-Cookie")))
        }
    }

    private fun expired(env: Env, onExpired: () -> Unit): Nothing {
        runCatching { env.log(LastFmProvider.SERVICE, "web love: the site refused the session (403): dropped") }
        onExpired()
        throw ProviderException(env.text("lastfm_web_session_expired"), code = 403)
    }

    private fun lovedPage(user: String) = "${LastFmWeb.SITE}/user/${Http.enc(user.trim())}/loved"

    /**
     * [userAgent]: the sign-in's, kept with the session; the same browser identity as the page reads
     * ([LastFmWeb.sessionUserAgent]). What the page's script sends with its XHR (#2310): any Accept,
     * the device's languages, and the Sec-Fetch-* of a same-origin CORS-mode request.
     */
    private fun headers(user: String, cookies: String, userAgent: String?) = linkedMapOf(
        "Cookie" to cookies,
        "User-Agent" to LastFmWeb.sessionUserAgent(userAgent),
        "X-Requested-With" to "XMLHttpRequest",
        "Origin" to LastFmWeb.SITE,
        "Referer" to lovedPage(user),
        "Accept" to "*/*",
        "Accept-Language" to LastFmWeb.acceptLanguage(),
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "same-origin",
    )

    /** The form of a love or unlove; without [token] (null) the page out of sight adds its own. */
    private fun fields(token: String?, t: Track, love: Boolean): Map<String, String> = linkedMapOf<String, String>().apply {
        token?.let { put("csrfmiddlewaretoken", it) }
        put("action", if (love) "love" else "unlove")
        put("track", t.title)
        put("artist", t.artists.firstOrNull().orEmpty())
        put("ajax", "1")
    }

    private suspend fun post(user: String, sent: Map<String, String>, fields: Map<String, String>) = Http.send(
        "POST", lovedPage(user), sent,
        body = Http.jsonBody(Http.query(fields), FORM_TYPE),
        maxRateLimitRetries = 0,
    )
}
