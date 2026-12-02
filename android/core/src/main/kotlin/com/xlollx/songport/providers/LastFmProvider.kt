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
 * most played tracks, as sources. Needs a free API key, issued at once
 * (https://www.last.fm/api/account/create).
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
    override val noteName = "provider_note_lastfm"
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

    /** The one "playlist": the user's most played tracks of the last month. */
    override suspend fun playlists(ctx: Env): List<Playlist> =
        listOf(Playlist(TOP_MONTH_ID, ctx.text("lastfm_top_month"), ownedByMe = false, description = ctx.text("lastfm_top_month_desc")))

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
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
        val (tracks, totalTracks) = Listening.lastFmTracks(call(ctx, mapOf("method" to "user.gettoptracks", "user" to user, "period" to p, "limit" to "${Listening.TOP}")))
        val (artists, totalArtists) = Listening.lastFmArtists(call(ctx, mapOf("method" to "user.gettopartists", "user" to user, "period" to p, "limit" to "${Listening.TOP}")))
        val now = System.currentTimeMillis() / 1000
        val span = period.days * 86_400L
        val plays = extra { Listening.lastFmTotal(call(ctx, mapOf("method" to "user.getrecenttracks", "user" to user, "from" to "${now - span}", "limit" to "1"))) } ?: 0
        val before = extra { Listening.lastFmBefore(call(ctx, mapOf("method" to "user.getweeklyartistchart", "user" to user, "from" to "${now - 2 * span}", "to" to "${now - span}"))) }
        return Listening.Report(tracks, artists, totalTracks, totalArtists, plays, before)
    }

    private suspend fun <T> extra(block: suspend () -> T): T? =
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    /**
     * Mark as listened (1.18): [listens] as scrobbles (track.scrobble), [com.xlollx.songport.sync.Scrobbles.LASTFM_BATCH]
     * at a time, with the session that loving uses. Answers how many Last.fm accepted.
     */
    suspend fun scrobble(ctx: Env, listens: List<com.xlollx.songport.sync.Scrobbles.Listen>): Int {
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
        private const val LOVE_SPACING_MS = 300L
        /** The most played tracks of the last month (user.gettoptracks, period 1month). */
        const val TOP_MONTH_ID = "lastfm:top:1month"
        fun signature(params: Map<String, String>, secret: String): String = AudioscrobblerProvider.signature(params, secret)
    }
}
