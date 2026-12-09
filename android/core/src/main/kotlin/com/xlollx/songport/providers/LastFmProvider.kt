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
    private suspend fun <T> read(ctx: Env, web: suspend () -> T, api: suspend () -> T): T {
        if (readsFromWeb(ctx)) return web()
        return try { api() } catch (e: ProviderException) {
            if (e.code != REFUSED || !LastFmWeb.enabled) throw e
            runCatching { ctx.log(id, "reading the public profile pages instead") }
            web()
        }
    }

    /**
     * Signed in with the user name only and no working key: the public profile is checked on the site
     * (the name is kept as typed). A password always needs a working key: without one it is said why.
     */
    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val name = user.trim()
        fun onWeb() = save(ctx, com.xlollx.songport.data.Tokens(accessToken = name, userName = name))
        if (secret.isEmpty() && readsFromWeb(ctx)) { LastFmWeb.checkUser(ctx, name); return onWeb() }
        writeRefusal(ctx)?.let { throw it }
        try { super.login(ctx, url, user, secret) } catch (e: ProviderException) {
            if (e.code != REFUSED || !LastFmWeb.enabled || secret.isNotEmpty()) throw e
            LastFmWeb.checkUser(ctx, name)
            onWeb()
        }
    }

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
        LastFmWebLove.send(ctx, creds(ctx).userName, cookies!!, tracks, love) { forgetWebSession(ctx) }
    }

    /** The signed-in last.fm web session's cookies, where the unofficial way is allowed; null when none. */
    fun webCookies(ctx: Env): String? =
        if (!LastFmWeb.enabled) null else ctx.tokens.get(id)?.extra?.get(LastFmWebLove.COOKIES)?.takeIf { it.isNotBlank() }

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
        save(ctx, t.copy(extra = t.extra + (LastFmWebLove.COOKIES to c)))
    }

    /** Drops the web session (the site refused it): the account stays, read only again. */
    fun forgetWebSession(ctx: Env) {
        ctx.tokens.get(id)?.let { t -> save(ctx, t.copy(extra = t.extra - LastFmWebLove.COOKIES)) }
    }

    override fun keyRefusal(ctx: Env, code: Int?, http: Int): ProviderException? {
        if (!refusesKey(code, http)) return null
        val own = usesOwnCredentials(ctx)
        // The build's key is the same for everyone: refused once, refused for the rest of this run.
        if (!own) refusedBuildKey = apiKey(ctx)
        runCatching { ctx.log(id, "the ${if (own) "user's" else "build's"} API key was refused (error ${code ?: "none"}, HTTP $http): a Last.fm Pro account's key is needed") }
        return ProviderException(proMessage(ctx), code = REFUSED)
    }

    override fun knownRefusal(ctx: Env): ProviderException? =
        if (keyKnownRefused(ctx)) ProviderException(proMessage(ctx), code = REFUSED) else null

    /** The build's key was refused in this run (the user's own key is asked again each time: they may have just taken Pro). */
    fun keyKnownRefused(ctx: Env): Boolean = !usesOwnCredentials(ctx) && apiKey(ctx).let { it.isNotBlank() && it == refusedBuildKey }

    /** The one "playlist": the user's most played tracks of the last month. */
    override suspend fun playlists(ctx: Env): List<Playlist> =
        listOf(Playlist(TOP_MONTH_ID, ctx.text("lastfm_top_month"), ownedByMe = false, description = ctx.text("lastfm_top_month_desc")))

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = read(ctx, web = {
        val user = creds(ctx).userName
        when (playlistId) {
            TOP_MONTH_ID -> LastFmWeb.topTracks(ctx, this, user, "1month", 100)
            MusicProvider.LIKED_ID -> LastFmWeb.loved(ctx, this, user)
            MusicProvider.RECENT_ID -> LastFmWeb.recent(ctx, this, user, 200)
            else -> emptyList()
        }
    }) { apiTracks(ctx, playlistId) }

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
        val before = extra { Listening.lastFmBefore(call(ctx, mapOf("method" to "user.getweeklyartistchart", "user" to user, "from" to "${now - 2 * span}", "to" to "${now - span}"))) }
        return Listening.Report(tracks, artists, totalTracks, totalArtists, plays, before)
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
        /** [ProviderException.code] of a refused key. */
        const val REFUSED = 403
        /**
         * Last.fm's answers that refuse the key itself: 10 "Invalid API key", 26 "Suspended API key",
         * 12 "Subscribers only" (the one Last.fm has for paid features), or an HTTP 403 that names no
         * other error (a wrong password is error 4, an ended session 9: those stay what they are).
         * A rate limit (29) is not one: it is waited out or said as it is.
         */
        fun refusesKey(code: Int?, http: Int): Boolean = code in KEY_ERRORS || (code == null && http == 403)
        private val KEY_ERRORS = setOf(10, 12, 26)
        /** The build's key (Play, or the container's LASTFM_API_KEY) Last.fm refused in this run; null while none was. */
        @Volatile internal var refusedBuildKey: String? = null
        private const val LOVE_SPACING_MS = 300L
        /** The most played tracks of the last month (user.gettoptracks, period 1month). */
        const val TOP_MONTH_ID = "lastfm:top:1month"
        fun signature(params: Map<String, String>, secret: String): String = AudioscrobblerProvider.signature(params, secret)
    }
}
