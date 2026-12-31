package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.str

/**
 * Last.fm: the "loved" tracks of a user (public profile, the user name is enough), their recent and
 * most played tracks, as sources. Needs an API key (https://www.last.fm/api/account/create), and
 * since 1 December 2026 (#134) a key only works while the account that created it has Last.fm Pro:
 * keys of free accounts are refused, old ones too. How Last.fm says so is not documented, so the
 * answers that mean "this key is not accepted" ([refusesKey]) all end in the same plain message
 * ([proMessage]); the build's own key (Play), once refused, is not tried again until the app
 * restarts ([refusedBuildKey]).
 *
 * Where the unofficial sources are allowed ([LastFmWeb.enabled]: GitHub, F-Droid, Desktop, Docker),
 * a user without a working key is read from their public profile pages instead ([LastFmWeb]): the
 * loved, recent and most played tracks and the Wrapped's top tracks and artists. Read only: loving
 * and scrobbling need a key ([proMessage] says so). Play and AppGallery keep to the official API.
 * There, a signed-in last.fm web session (its cookies, pasted on Desktop/Docker) lets Trackhop love
 * and unlove the way the site does ([LastFmWebLove]) when no working key can.
 *
 * Signed in with the password too (#51), Loved tracks is also a target: Trackhop loves and unloves
 * tracks for the user (track.love / track.unlove). The password is sent once, to
 * auth.getMobileSession, and only the session key Last.fm gives back is kept; sessions do not
 * expire unless the user revokes them. Signed calls need the API key's shared secret. The rest is
 * [AudioscrobblerProvider], which Libre.fm shares.
 */
class LastFmProvider(slot: String = "") : AudioscrobblerProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "Last.fm"
    override val base = "https://ws.audioscrobbler.com/2.0/"
    override val prefix = "lastfm"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_lastfm"
    override val brandColor = 0xFFD51007
    /** Where the public pages can be read without a key, the note says so. */
    override val noteName: String get() = if (LastFmWeb.enabled) "provider_note_lastfm_web" else "provider_note_lastfm"
    // Out of beta (01/11/2026): used against real servers and accounts, and passing LiveServersIT.
    override val beta = false
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = true, secretLabelName = "login_password_lastfm",
        hintName = "login_hint_lastfm", secretOptional = true,
    )
    override val setupGuide = SetupGuide(
        dashboardUrl = "https://www.last.fm/api/account/create",
        stepUrls = listOf("https://www.last.fm/api/account/create", null, "https://www.last.fm/api/accounts"),
        whyName = "setup_why_lastfm",
        stepsArrayName = "setup_steps_lastfm",
        fieldLabelName = "setup_field_api_key",
        needsSecret = true,
        secretOptional = true,
        secretLabelName = "setup_field_shared_secret",
    )

    override fun apiKey(ctx: Env): String =
        ctx.store.data.settings.clientIds[serviceId]?.trim()?.takeIf { it.isNotEmpty() } ?: BuildDefaults["LASTFM_API_KEY"]

    /** The API key's shared secret, for signed calls (session, love, unlove): the user's own, or the build's. */
    override fun sharedSecret(ctx: Env): String =
        ctx.store.data.settings.clientSecrets[serviceId]?.trim()?.takeIf { it.isNotEmpty() } ?: BuildDefaults["LASTFM_SHARED_SECRET"]

    override fun sessionParams(user: String, password: String) = mapOf("username" to user, "password" to password)
    override fun noSecretMessage(ctx: Env): String = ctx.text("lastfm_no_secret")
    override fun usesOwnCredentials(ctx: Env) = !ctx.store.data.settings.clientIds[serviceId].isNullOrBlank()

    /** What the user reads when Last.fm refuses the key: a Pro subscription on the key's account is needed now, and what to do. */
    fun proMessage(ctx: Env): String = ctx.text("lastfm_key_needs_pro") + if (LastFmWeb.enabled) " " + ctx.text("lastfm_key_needs_pro_web") else ""

    /** A key is there to use (the user's or the build's), refused or not. */
    fun hasKey(ctx: Env): Boolean = apiKey(ctx).isNotBlank()

    /** Without a key the public pages can be read, where that is allowed. */
    override fun isConfigured(ctx: Env) = hasKey(ctx) || LastFmWeb.enabled

    /** Reads go to the public pages: allowed here, and no key, or the build's key already refused. */
    fun readsFromWeb(ctx: Env): Boolean = LastFmWeb.enabled && (!hasKey(ctx) || keyKnownRefused(ctx))

    /**
     * [api], or [web] where [readsFromWeb] says so, or when the key is refused on the way ([REFUSED]).
     * Only for reads: a write never goes to the web pages.
     */
    private suspend fun <T> read(ctx: Env, web: suspend () -> T, what: String = "reading the public profile pages", api: suspend () -> T): T {
        if (readsFromWeb(ctx)) return web()
        return try { api() } catch (e: ProviderException) {
            if (e.code != REFUSED || !LastFmWeb.enabled) throw e
            runCatching { ctx.log(id, "$what instead") }
            web()
        }
    }

    /**
     * Signed in with the user name only and no working key: the public profile is checked on the site
     * (the name is kept as typed). A password always needs a working key: without one it is said why.
     * A signed-in last.fm web session the account has ([webCookies]) is kept by a new sign-in of the
     * same user, by name or with the password: only another user's sign-in leaves it behind.
     */
    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val before = ctx.tokens.get(id)
        val name = user.trim()
        fun onWeb() = save(ctx, com.xlollx.songport.data.Tokens(accessToken = name, userName = name))
        // A new sign-in asks the user's own key again: they may have just taken Pro.
        refusedOwnKey = null
        try {
            if (secret.isEmpty() && readsFromWeb(ctx)) { LastFmWeb.checkUser(ctx, name); return onWeb() }
            writeRefusal(ctx)?.let { throw it }
            try { super.login(ctx, url, user, secret) } catch (e: ProviderException) {
                if (e.code != REFUSED || !LastFmWeb.enabled || secret.isNotEmpty()) throw e
                LastFmWeb.checkUser(ctx, name)
                onWeb()
            }
        } finally { keepWebSession(ctx, before) }
    }

    /** After a sign-in: the web session of [before] carried over when the account is still the same user's. */
    private fun keepWebSession(ctx: Env, before: com.xlollx.songport.data.Tokens?) {
        val cookies = before?.extra?.get(LastFmWebLove.COOKIES)?.takeIf { it.isNotBlank() } ?: return
        val now = ctx.tokens.get(id) ?: return
        if (now === before || LastFmWebLove.COOKIES in now.extra) return
        if (!sameUser(before.userName, now.userName)) {
            runCatching { ctx.log(id, "signed in as another user: the last.fm web session of the earlier one is not kept") }
            return
        }
        val ua = before.extra[LastFmWebLove.USER_AGENT]?.let { LastFmWebLove.USER_AGENT to it }
        save(ctx, now.copy(extra = now.extra + (LastFmWebLove.COOKIES to cookies) + listOfNotNull(ua)))
    }

    private fun sameUser(a: String, b: String) = a.isBlank() || a.trim().equals(b.trim(), ignoreCase = true)

    /**
     * Why a write (love, unlove, scrobble) cannot be made, where the public pages stand in for the API:
     * there is no key at all, or the build's key was refused. Null: try it (the API answers for itself).
     */
    private fun writeRefusal(ctx: Env): ProviderException? = when {
        !LastFmWeb.enabled -> null
        !hasKey(ctx) -> ProviderException(ctx.text("lastfm_web_readonly"))
        keyKnownRefused(ctx) -> ProviderException(proMessage(ctx), code = REFUSED)
        else -> null
    }

    /** With a key Last.fm refused and no website session, nothing is loved here whatever the sign-in. */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits {
        val known = super.limits(ctx, playlistId)
        return if (known.write == null && webCookies(ctx) == null && keyKnownRefused(ctx)) PlaylistLimits(write = Why.REFUSED_FOR_ACCOUNT)
            else if (known.write == null && webCookies(ctx) == null && writeRefusal(ctx) != null) PlaylistLimits(write = Why.NEEDS_SIGN_IN)
            else known
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) =
        loveOrWeb(ctx, playlistId, tracks, love = true) { super.addTracks(ctx, playlistId, tracks) }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) =
        loveOrWeb(ctx, playlistId, tracks, love = false) { super.removeTracks(ctx, playlistId, tracks) }

    /**
     * Loves or unloves with the API ([api]) while a key and its session work; otherwise, or when the
     * key is refused on the way, with the signed-in web session where there is one ([webCookies]).
     */
    private suspend fun loveOrWeb(ctx: Env, playlistId: String, tracks: List<Track>, love: Boolean, api: suspend () -> Unit) {
        val cookies = webCookies(ctx)
        val refusal = writeRefusal(ctx)
        if (refusal == null && (cookies == null || session(ctx) != null)) {
            try { return api() } catch (e: ProviderException) { if (e.code != REFUSED || cookies == null) throw e }
        } else if (cookies == null) throw refusal!!
        if (playlistId != MusicProvider.LIKED_ID) unsupported(ctx)
        LastFmWebLove.send(ctx, creds(ctx).userName, cookies!!, tracks, love, onExpired = { forgetWebSession(ctx) }, onCookies = { keepCookies(ctx, it) }, userAgent = webUserAgent(ctx))
    }

    /** The signed-in last.fm web session's cookies, where the unofficial way is allowed; null when none. */
    fun webCookies(ctx: Env): String? =
        if (!LastFmWeb.enabled) null else ctx.tokens.get(id)?.extra?.get(LastFmWebLove.COOKIES)?.takeIf { it.isNotBlank() }

    /** The User-Agent the web session was signed in with (its browser's), where there is a session and it was kept; null otherwise. */
    fun webUserAgent(ctx: Env): String? =
        if (webCookies(ctx) == null) null else ctx.tokens.get(id)?.extra?.get(LastFmWebLove.USER_AGENT)?.takeIf { it.isNotBlank() }

    /** Loving is possible with the API session, or with the web session where it is allowed. */
    override fun canLove(ctx: Env) = super.canLove(ctx) || webCookies(ctx) != null

    /**
     * Keeps the signed-in web session ([cookies], a `Cookie` header for last.fm) with the account's
     * other secrets, once it holds the session and the CSRF cookie. Never logged.
     */
    fun saveWebSession(ctx: Env, cookies: String) {
        if (!LastFmWeb.enabled) unsupported(ctx)
        val c = cookies.trim()
        if (!LastFmWebLove.signedIn(c)) throw ProviderException(ctx.text("lastfm_web_cookies_missing"))
        val t = ctx.tokens.get(id) ?: throw ProviderException(ctx.text("not_connected"))
        save(ctx, t.copy(extra = t.extra - LastFmWebSession.ENDED + (LastFmWebLove.COOKIES to c)))
    }

    /**
     * The app's "Sign in on last.fm (website)": the session [cookies] the sign-in page got, for the
     * user [webUser] it was signed in as (null when the page did not say). An account that is not
     * there yet is made with the web session only (reads from the public pages, loves through the
     * site); one that is keeps its name, key session and the rest, and gets the session. Signed in on
     * the site as another user than the account's: refused, nothing saved. Returns the account's name.
     * [userAgent]: the sign-in page's browser identity, kept with the session so that the pages are
     * later asked as that browser asks them.
     */
    fun signInWeb(ctx: Env, webUser: String?, cookies: String, userAgent: String? = null): String {
        if (!LastFmWeb.enabled) unsupported(ctx)
        val c = LastFmWebSession.cookieHeader(cookies)
        if (!LastFmWebLove.signedIn(c)) throw ProviderException(ctx.text("lastfm_web_cookies_missing"))
        val web = webUser?.trim()?.takeIf { it.isNotEmpty() }
        val t = ctx.tokens.get(id)
        val name = t?.userName?.trim()?.takeIf { it.isNotEmpty() } ?: web
            ?: throw ProviderException(ctx.text("lastfm_web_signin_no_name"))
        if (web != null && !web.equals(name, ignoreCase = true)) throw ProviderException(ctx.text("lastfm_web_signin_other_user", web, name), code = OTHER_USER)
        val base = t ?: com.xlollx.songport.data.Tokens(accessToken = name, userName = name)
        val ua = userAgent?.trim()?.takeIf { it.isNotEmpty() }
        val extra = base.extra - LastFmWebSession.ENDED - LastFmWebLove.USER_AGENT + (LastFmWebLove.COOKIES to c)
        save(ctx, base.copy(userName = name, extra = if (ua != null) extra + (LastFmWebLove.USER_AGENT to ua) else extra))
        runCatching { ctx.log(id, "signed in on the last.fm website: web session kept (${c.split("; ").size} cookies)") }
        return name
    }

    /** The cookies the site rotated (Set-Cookie), kept in place of the old ones while the session is there. */
    fun keepCookies(ctx: Env, cookies: String) {
        val t = ctx.tokens.get(id) ?: return
        val old = t.extra[LastFmWebLove.COOKIES] ?: return
        if (old == cookies || !LastFmWebLove.signedIn(cookies)) return
        save(ctx, t.copy(extra = t.extra + (LastFmWebLove.COOKIES to cookies)))
    }

    /**
     * Drops the web session (the site refused it): the account stays, read only again, and says the
     * session ended ([LastFmWebSession.ENDED]: [ENDED_UNTOLD] until the keep-alive has told it once).
     */
    fun forgetWebSession(ctx: Env, told: Boolean = false) {
        ctx.tokens.get(id)?.let { t -> save(ctx, t.copy(extra = t.extra - LastFmWebLove.COOKIES - LastFmWebLove.USER_AGENT + (LastFmWebSession.ENDED to if (told) ENDED_TOLD else ENDED_UNTOLD))) }
    }

    /** The site ended the web session and no new one was given: "Sign in again" is offered, where the web way is allowed. */
    fun webSessionEnded(ctx: Env): Boolean =
        LastFmWeb.enabled && webCookies(ctx) == null && ctx.tokens.get(id)?.extra?.containsKey(LastFmWebSession.ENDED) == true

    /**
     * The keep-alive (twice a day, the app's and the server's): a signed-in web session is used once,
     * gently ([LastFmWebLove.probe]), so it does not lapse unused, and the cookies the site renews
     * are kept. Ended (here, or by a write's second 403 since the last run): dropped and said once
     * ([KeepAlive.State.EXPIRED]); an account without a web session has nothing to renew here (null).
     */
    override suspend fun keepAlive(ctx: Env): KeepAlive? {
        if (!LastFmWeb.enabled) return null
        val t = ctx.tokens.get(id) ?: return null
        // Ended by a write's second 403: told once ("sign in again"), with no request; then nothing to renew.
        if (webCookies(ctx) == null && t.extra[LastFmWebSession.ENDED] == ENDED_UNTOLD) {
            save(ctx, t.copy(extra = t.extra + (LastFmWebSession.ENDED to ENDED_TOLD)))
            return KeepAlive.EXPIRED
        }
        val cookies = webCookies(ctx) ?: return null
        val user = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() } ?: return null
        return when (val p = try { LastFmWebLove.probe(user, cookies, webUserAgent(ctx)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return KeepAlive.failed(e) }) {
            is LastFmWebLove.Probe.Alive -> { keepCookies(ctx, p.cookies); KeepAlive.RENEWED }
            LastFmWebLove.Probe.Ended -> {
                runCatching { ctx.log(id, "keep-alive: the last.fm website ended the web session") }
                forgetWebSession(ctx, told = true)
                KeepAlive.EXPIRED
            }
            is LastFmWebLove.Probe.Unknown -> KeepAlive(KeepAlive.State.FAILED, "last.fm website: ${p.why}")
        }
    }

    /**
     * Last.fm's search with the API (track.search) while the key works; with the site's search
     * ([LastFmWeb.search]) where the public pages stand in for it ([readsFromWeb]) or the key is
     * refused on the way (#239). Its tracks have the ids the loved list gives.
     */
    override suspend fun search(ctx: Env, track: Track): List<Track> = read(ctx, web = {
        LastFmWeb.search(ctx, this, ctx.tokens.get(id)?.userName.orEmpty(), track.artists.firstOrNull().orEmpty(), track.title)
    }, what = "searching on the website") { super.search(ctx, track) }

    override fun keyRefusal(ctx: Env, code: Int?, http: Int, message: String?): ProviderException? {
        if (!refusesKey(code, http, message)) return null
        val own = usesOwnCredentials(ctx)
        // The build's key is the same for everyone: refused once, refused for the rest of this run.
        if (!own) refusedBuildKey = apiKey(ctx)
        // The user's own: not asked again for a while where the pages stand in (every search asked it, #239).
        else refusedOwnKey = apiKey(ctx) to LastFmWeb.clock()
        runCatching { ctx.log(id, "the ${if (own) "user's" else "build's"} API key was refused (error ${code ?: "none"}, HTTP $http): a Last.fm Pro account's key is needed") }
        return ProviderException(proMessage(ctx), code = REFUSED)
    }

    override fun knownRefusal(ctx: Env): ProviderException? =
        if (keyKnownRefused(ctx)) ProviderException(proMessage(ctx), code = REFUSED) else null

    /**
     * The build's key was refused in this run; or the user's own, where the public pages stand in for
     * the API, less than [OWN_KEY_REST_MS] ago (without them it is asked again each time; a new sign-in
     * asks it again: they may have just taken Pro).
     */
    fun keyKnownRefused(ctx: Env): Boolean {
        val key = apiKey(ctx).takeIf { it.isNotBlank() } ?: return false
        if (!usesOwnCredentials(ctx)) return key == refusedBuildKey
        val (refused, at) = refusedOwnKey ?: return false
        return LastFmWeb.enabled && refused == key && LastFmWeb.clock() - at < OWN_KEY_REST_MS
    }

    /** The one "playlist": the user's most played tracks of the last month. */
    override suspend fun playlists(ctx: Env): List<Playlist> =
        listOf(Playlist(TOP_MONTH_ID, ctx.text("lastfm_top_month"), ownedByMe = false, description = ctx.text("lastfm_top_month_desc")))

    /** By playlist id, the rows the last listing from the public pages found and could not give ([leftOut]). */
    private val short = java.util.concurrent.ConcurrentHashMap<String, Int>()

    override fun leftOut(playlistId: String): Int = short[playlistId] ?: 0

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        // A list read through the API, or one that fails, says nothing of rows left out.
        short.remove(playlistId)
        if (playlistId == MusicProvider.LIKED_ID) forgetCount()
        return read(ctx, web = {
            val user = creds(ctx).userName
            when (playlistId) {
                TOP_MONTH_ID -> LastFmWeb.topTracks(ctx, this, user, "1month", 100) { short[playlistId] = it }
                MusicProvider.LIKED_ID -> {
                    var past = 0
                    LastFmWeb.loved(ctx, this, user, past = { past = it }) { short[playlistId] = it }.also { if (past > 0) countCut(it.size + past) }
                }
                MusicProvider.RECENT_ID -> LastFmWeb.recent(ctx, this, user, 200)
                else -> emptyList()
            }
        }) { apiTracks(ctx, playlistId) }
    }

    /** Read from the public pages, the profile does not say it: the last play is what there is. */
    override suspend fun nowPlaying(ctx: Env): List<Playing> = read(ctx, web = { emptyList() }) { super.nowPlaying(ctx) }

    private suspend fun apiTracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId != TOP_MONTH_ID) return super.tracks(ctx, playlistId)
        val user = creds(ctx).userName
        val j = call(ctx, mapOf("method" to "user.gettoptracks", "user" to user, "period" to "1month", "limit" to "100"))
        return list(j["toptracks"]["track"]).mapNotNull { t ->
            val title = t["name"].str ?: return@mapNotNull null
            val artist = t["artist"]["name"].str
            Track(id = t["mbid"].str?.takeIf { it.isNotBlank() } ?: t["url"].str ?: "$title|$artist", title = title, artists = listOfNotNull(artist))
        }.distinctBy { it.id }
    }

    /**
     * What the user played most in [period], for the Wrapped: the top songs and artists with their
     * scrobbles, the period's plays and the artists of the period before (for its discovery; one
     * weekly chart spanning it). The last two are extras: without them the Wrapped still stands.
     */
    suspend fun listening(ctx: Env, period: Listening.Period): Listening.Report {
        val p = Listening.lastFmPeriod(period) ?: unsupported(ctx)
        val user = creds(ctx).userName
        return read(ctx, web = {
            // Without the API: the first page of each (50, Listening.TOP); no plays total, no period before.
            Listening.Report(LastFmWeb.topPlays(ctx, this, user, p, Listening.TOP), LastFmWeb.topArtists(ctx, this, user, p, Listening.TOP))
        }) { apiListening(ctx, period, p, user) }
    }

    private suspend fun apiListening(ctx: Env, period: Listening.Period, p: String, user: String): Listening.Report {
        val (tracks, totalTracks) = Listening.lastFmTracks(call(ctx, mapOf("method" to "user.gettoptracks", "user" to user, "period" to p, "limit" to "${Listening.TOP}")))
        val (artists, totalArtists) = Listening.lastFmArtists(call(ctx, mapOf("method" to "user.gettopartists", "user" to user, "period" to p, "limit" to "${Listening.TOP}")))
        val now = System.currentTimeMillis() / 1000
        val span = period.days * 86_400L
        val plays = extra { Listening.lastFmTotal(call(ctx, mapOf("method" to "user.getrecenttracks", "user" to user, "from" to "${now - span}", "limit" to "1"))) } ?: 0
        val chart = extra { call(ctx, mapOf("method" to "user.getweeklyartistchart", "user" to user, "from" to "${now - 2 * span}", "to" to "${now - span}")) }
        val before = chart?.let { Listening.lastFmBefore(it) }
        // A month is told next to the one before: its plays, counted the same way.
        val playsBefore = if (period != Listening.Period.MONTH || plays == 0) 0
            else extra { Listening.lastFmTotal(call(ctx, mapOf("method" to "user.getrecenttracks", "user" to user, "from" to "${now - 2 * span}", "to" to "${now - span}", "limit" to "1"))) } ?: 0
        // The plays are user.getrecenttracks' own count over the period: every scrobble, not the top songs' added up.
        return Listening.Report(
            tracks, artists, totalTracks, totalArtists, plays, before, playsExact = plays > 0, countsExact = totalTracks > 0 && totalArtists > 0,
            playsBefore = playsBefore, topBefore = if (playsBefore > 0) Listening.lastFmTopBefore(chart) else "",
        )
    }

    /**
     * Mark as listened (1.18): [listens] as scrobbles (track.scrobble), [com.xlollx.songport.sync.Scrobbles.LASTFM_BATCH]
     * at a time, with the session that loving uses. Answers how many Last.fm accepted.
     */
    suspend fun scrobble(ctx: Env, listens: List<com.xlollx.songport.sync.Scrobbles.Listen>): Int {
        writeRefusal(ctx)?.let { throw it }
        val sk = session(ctx) ?: throw ProviderException(ctx.text("${prefix}_needs_password"))
        var accepted = 0
        listens.chunked(com.xlollx.songport.sync.Scrobbles.LASTFM_BATCH).forEachIndexed { n, chunk ->
            if (n > 0) Http.pause(LOVE_SPACING_MS)
            val params = linkedMapOf("method" to "track.scrobble", "sk" to sk)
            chunk.forEachIndexed { i, l ->
                params["artist[$i]"] = l.track.artists.firstOrNull().orEmpty()
                params["track[$i]"] = l.track.title
                params["timestamp[$i]"] = (l.at / 1000).toString()
                if (l.track.album.isNotBlank()) params["album[$i]"] = l.track.album
                if (l.track.durationMs > 0) params["duration[$i]"] = (l.track.durationMs / 1000).toString()
            }
            accepted += signedCall(ctx, params)["scrobbles"]["@attr"]["accepted"].int ?: chunk.size
        }
        return accepted
    }

    companion object {
        const val SERVICE = "lastfm"
        /** [LastFmWebSession.ENDED]'s values: not yet told by the keep-alive, told. */
        const val ENDED_UNTOLD = "1"
        const val ENDED_TOLD = "told"
        /** [ProviderException.code] of a website sign-in as another user than the account's. */
        const val OTHER_USER = 409
        /** [ProviderException.code] of a refused key. */
        const val REFUSED = 403
        /**
         * Last.fm's answers that refuse the key itself: 10 "Invalid API key", 26 "Suspended API key",
         * 12 "Subscribers only" (the one Last.fm has for paid features), or an HTTP 403 that names no
         * other error (a wrong password is error 4, an ended session 9: those stay what they are).
         * A rate limit (29) is not one: it is waited out or said as it is.
         */
        fun refusesKey(code: Int?, http: Int, message: String? = null): Boolean =
            code in KEY_ERRORS || (code == null && http == 403) || message?.let { PRO_MESSAGE.containsMatchIn(it) } == true
        /** Last.fm's own words for a key without Pro (seen 09/12/2026: "Pro Required - The owner of this API key must have an active Pro subscription to call this method"), whatever the error code. */
        private val PRO_MESSAGE = Regex("""\bPro Required\b|\bPro subscription\b""", RegexOption.IGNORE_CASE)
        private val KEY_ERRORS = setOf(10, 12, 26)
        /** The build's key (Play, or the container's LASTFM_API_KEY) Last.fm refused in this run; null while none was. */
        @Volatile internal var refusedBuildKey: String? = null
        /** The user's own key Last.fm refused, and when ([LastFmWeb.clock]); null while none was. */
        @Volatile internal var refusedOwnKey: Pair<String, Long>? = null
        /** How long a refused own key is not asked again (where the pages stand in). */
        const val OWN_KEY_REST_MS = 30 * 60_000L
        private const val LOVE_SPACING_MS = 300L
        /** The most played tracks of the last month (user.gettoptracks, period 1month). */
        const val TOP_MONTH_ID = "lastfm:top:1month"
        fun signature(params: Map<String, String>, secret: String): String = AudioscrobblerProvider.signature(params, secret)
    }
}
