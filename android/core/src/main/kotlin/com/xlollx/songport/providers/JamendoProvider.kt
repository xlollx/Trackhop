package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.Matcher
import kotlinx.serialization.json.JsonElement

/**
 * Jamendo, through its official API v3.0 (https://developer.jamendo.com/v3.0): OAuth 2.0 authorization
 * code with the user's OWN Jamendo developer app (client id + client secret pasted in Trackhop, like
 * the Spotify and YouTube keys; nothing is shipped in the build). Jamendo's catalogue is Creative
 * Commons music: most mainstream songs are simply not there, and the matcher reports them as not found.
 *
 * Only what the documentation lists is used:
 *  - read: `tracks` (search by name and artist), `users` (the signed-in account), `playlists` and
 *    `playlists/tracks` (the account's playlists), `users/tracks` with `relation=favorite` (Liked songs);
 *  - write (needs the app's "Read & write" plan, approved by Jamendo): `setuser/favorite` (add a track
 *    to the favourites). The v3.0 docs describe no call to create a playlist, add or remove its tracks,
 *    or remove a favourite, so none is made: playlists are a source only, Liked songs a target too.
 *
 * Calls carry `client_id` and `access_token` as parameters (Jamendo's form, not a Bearer header) and
 * answer HTTP 200 with a `headers` object whose `code` is 0 or the error (6 = rate limit, 12 = access
 * token invalid, 13 = scope, 101 = subscription). The access token lasts 2 hours; each refresh also
 * returns a NEW refresh token that replaces the old one (stored under the base class's lock).
 */
class JamendoProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    override val displayName = "Jamendo"
    override val brandColor = 0xFFFF2D55
    override val noteName = "provider_note_jamendo"
    override val beta = true
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_api"
    override val revokeUrl = "https://www.jamendo.com/settings"
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    /** Its playlists are only read: the API has no documented call to change one. */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits =
        if (playlistId == MusicProvider.LIKED_ID) PlaylistLimits.NONE else PlaylistLimits(write = Why.LIST_NOT_WRITABLE)
    override val searchParallelism = 2

    override val setupGuide = SetupGuide(
        dashboardUrl = "https://devportal.jamendo.com",
        redirectUri = Env.APP_REDIRECT_URI,
        stepUrls = listOf("https://devportal.jamendo.com", null, null, null, null),
        whyName = "setup_why_jamendo",
        stepsArrayName = "setup_steps_jamendo",
        fieldLabelName = "setup_field_client_id",
        needsSecret = true,
    )

    /** No key travels in the build: every user's own Jamendo app. */
    override val defaultClientId: String get() = ""
    override val authorizeEndpoint = "$API/oauth/authorize"
    override val tokenEndpoint = "$API/oauth/grant"
    override val scopes = "music"

    /** The app needs both halves: the grant and the refresh send the secret. */
    override fun isConfigured(ctx: Env): Boolean = clientId(ctx).isNotBlank() && !ownClientSecret(ctx).isNullOrBlank()

    /** Jamendo's authorize request has no PKCE: client id, redirect, scope, `state`, `response_type=code`. */
    override fun authUrl(ctx: Env, state: String, codeChallenge: String, redirect: String): String =
        authorizeEndpoint + "?" + Http.query(
            mapOf(
                "client_id" to clientId(ctx),
                "redirect_uri" to redirect,
                "scope" to scopes,
                "response_type" to "code",
                "state" to state,
            )
        )

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {
        // The sign-in always sends `state`; one that comes back without it is not ours (the caller
        // already refused a different one).
        if (params["state"].isNullOrBlank()) throw ProviderException("Jamendo: the sign-in came back without its state, please try again")
        val code = params["code"] ?: throw ProviderException("missing authorization code")
        val secret = ownClientSecret(ctx) ?: throw ProviderException("Jamendo: the client secret of your app is missing")
        val resp = Http.send(
            "POST", tokenEndpoint, mapOf("Accept" to "application/json"),
            Http.form(
                mapOf(
                    "client_id" to clientId(ctx),
                    "client_secret" to secret,
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to (params[PARAM_REDIRECT_URI] ?: redirectUri(ctx)),
                )
            ),
        )
        if (!resp.ok) throw ProviderException("Jamendo: token exchange failed (${resp.code}): ${errorMessage(resp).take(200)}", code = resp.code)
        val j = parseJson(resp.body)
        j["error"].str?.let { throw ProviderException("Jamendo: token exchange failed: ${j["error_description"].str ?: it}") }
        val t = Tokens(
            accessToken = j["access_token"].str ?: throw ProviderException("no access_token in response"),
            refreshToken = j["refresh_token"].str,
            expiresAt = expiry(j["expires_in"].long),
        )
        keepSignIn(ctx, t)
    }

    /** `users` with the access token alone answers with the signed-in account. */
    override suspend fun enrichAccount(ctx: Env, t: Tokens): Tokens {
        val me = call(ctx, "GET", "users", emptyMap())["results"].arr.firstOrNull()
            ?: throw ProviderException("Jamendo: the account is missing in the answer")
        return t.copy(userId = me["id"].str ?: "", userName = me["dispname"].str?.takeIf { it.isNotBlank() } ?: me["name"].str ?: "")
    }

    /** A grant error is `{"error":"invalid_grant","error_description":"..."}`; an API one has `headers.error_message`. */
    override fun errorMessage(resp: HttpResponse): String = runCatching {
        val j = parseJson(resp.body)
        j["error_description"].str ?: j["error"].str ?: j["headers"]["error_message"].str
    }.getOrNull() ?: super.errorMessage(resp)

    // ---- one call

    /**
     * A documented call: [params] plus `client_id`, the access token and `format=json`. GET carries them
     * in the query, POST in a form body (the write methods' content type). Jamendo reports failures in
     * `headers.code` of a 200 answer: 12 renews the access once, 6 is a rate limit.
     */
    private suspend fun call(ctx: Env, method: String, endpoint: String, params: Map<String, String?>, renewed: Boolean = false): JsonElement {
        val t = tokens(ctx)
        val all = LinkedHashMap<String, String?>(params)
        all["client_id"] = clientId(ctx)
        all["access_token"] = t.accessToken
        all["format"] = "json"
        val url = "$API/$endpoint/"
        val resp = if (method == "GET") Http.send("GET", url + "?" + Http.query(all), mapOf("Accept" to "application/json"))
        else Http.send("POST", url, mapOf("Accept" to "application/json"), Http.form(all.filterValues { it != null }.mapValues { it.value!! }))
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        val code = j["headers"]["code"].int ?: if (resp.ok) 0 else resp.code
        val tokenRefused = code == CODE_TOKEN || resp.code == 401
        if (tokenRefused && !renewed && t.refreshToken != null) {
            renew(ctx, t)
            return call(ctx, method, endpoint, params, renewed = true)
        }
        if (resp.ok && code == 0) return j ?: throw ProviderException("Jamendo: unreadable answer")
        val msg = j["headers"]["error_message"].str?.takeIf { it.isNotBlank() } ?: errorMessage(resp)
        ctx.log(id, "error $code (HTTP ${resp.code}) $method $endpoint: ${msg.take(160)}")
        throw ProviderException(describe(code, msg, resp.code), code = if (code == CODE_RATE_LIMIT || resp.code == 429) 429 else resp.code)
    }

    private fun describe(code: Int, msg: String, http: Int): String = when {
        code == CODE_RATE_LIMIT || http == 429 -> "Jamendo: rate limit exceeded (error 6, too many requests), try again later"
        code == CODE_TOKEN -> "Jamendo: access token invalid (error 12), please reconnect"
        code == CODE_SCOPE -> "Jamendo: your app lacks the access this needs (error 13): check its \"Read & write\" plan"
        code == CODE_SUBSCRIPTION -> "Jamendo: check your app's subscription in the developer portal (error 101)"
        code == CODE_CLIENT -> "Jamendo: the client ID is not valid (error 5): check it in Trackhop's key page"
        code == CODE_SUSPENDED -> "Jamendo: your app is suspended (error 11)"
        else -> "Jamendo API error $code: $msg"
    }

    // ---- reading

    /** A list read by offset, 200 a page (Jamendo's maximum); stops at a short page or one that adds nothing new. */
    private suspend fun paged(ctx: Env, endpoint: String, params: Map<String, String?>, rows: (JsonElement) -> List<JsonElement>): List<JsonElement> {
        val out = ArrayList<JsonElement>()
        val seen = HashSet<String>()
        var offset = 0
        while (offset < MAX_ENTRIES) {
            val page = rows(call(ctx, "GET", endpoint, params + mapOf("limit" to PAGE.toString(), "offset" to offset.toString())))
            var fresh = 0
            for (r in page) if (seen.add((r["id"].str ?: "") + "#" + (r["position"].str ?: r.toString().hashCode().toString()))) { fresh++; out += r }
            if (page.size < PAGE || fresh == 0) break
            offset += PAGE
        }
        return out
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val rows = paged(ctx, "playlists", mapOf("order" to "name_asc")) { it["results"].arr }
        val out = rows.mapNotNull { p -> Playlist(id = p["id"].str ?: return@mapNotNull null, name = p["name"].str ?: "", trackCount = -1) }
        ConnectorLog.listed(ctx, this, "playlists", out.size)
        return out
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) {
            return paged(ctx, "users/tracks", mapOf("relation" to "favorite", "order" to "updatedate_desc")) { it["results"].arr }
                .mapNotNull { trackFrom(it) }
        }
        return paged(ctx, "playlists/tracks", mapOf("id" to playlistId, "order" to "track_position_asc", "track_type" to "single albumtrack")) { j ->
            j["results"].arr.firstOrNull()["tracks"].arr
        }.mapNotNull { trackFrom(it) }
    }

    /** A track as `tracks`, `playlists/tracks` and `users/tracks` list it: `duration` in seconds (a string or a number). */
    internal fun trackFrom(t: JsonElement?): Track? {
        val tid = t["id"].str ?: return null
        val title = t["name"].str ?: return null
        return Track(
            id = tid,
            title = title,
            artists = listOfNotNull(t["artist_name"].str?.takeIf { it.isNotBlank() }),
            album = t["album_name"].str.orEmpty(),
            durationMs = (t["duration"].long ?: 0L) * 1000,
            year = Durations.year(t["releasedate"].str),
        )
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val p = call(ctx, "GET", "playlists", mapOf("id" to playlistId))["results"].arr.firstOrNull()
            ?: throw ProviderException("Jamendo: playlist not found", code = 404)
        return Playlist(playlistId, p["name"].str ?: playlistId, -1, ownedByMe = p["user_id"].str == tokens(ctx).userId)
    }

    /** Jamendo's catalogue is Creative Commons music: a song that is not there gives an empty list, which the sync reports as not found. */
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val title = Matcher.searchTitle(track.title).take(200)
        if (title.isBlank()) return emptyList()
        val artist = track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }?.take(100)
        val base = mapOf("namesearch" to title, "limit" to "10")
        val rows = (if (artist.isNullOrBlank()) emptyList() else call(ctx, "GET", "tracks", base + ("artist_name" to artist))["results"].arr)
            .ifEmpty { call(ctx, "GET", "tracks", base)["results"].arr }
        return rows.mapNotNull { trackFrom(it) }
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.jamendo.com/search?q=" + Http.enc(query)
    override fun trackUrl(ctx: Env, trackId: String): String = "https://www.jamendo.com/track/$trackId"

    // ---- writing: favourites only (the one write the docs list for what a sync needs)

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        throw ProviderException("Jamendo's API has no documented call to create playlists: only Liked songs can be written")

    /** `setuser/favorite`, one track per call. Adding one already there is not an error (23, duplicate, is taken as done). */
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (playlistId != MusicProvider.LIKED_ID) throw ProviderException("Jamendo's API has no documented call to change playlists: only Liked songs can be written")
        val ids = tracks.map { it.id }.distinct()
        for ((i, tid) in ids.withIndex()) {
            try {
                call(ctx, "POST", "setuser/favorite", mapOf("track_id" to tid))
            } catch (e: ProviderException) {
                if (e.code == 429) throw AddsLimited(ids.drop(i).toSet(), e.message ?: "rate limit exceeded")
                if (e.message?.contains("error 23") == true) continue
                throw e
            }
        }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        throw ProviderException("Jamendo's API has no documented call to remove tracks")
    }

    companion object {
        const val SERVICE = "jamendo"
        private const val API = "https://api.jamendo.com/v3.0"
        private const val PAGE = 200
        private const val MAX_ENTRIES = 20_000
        private const val CODE_CLIENT = 5
        private const val CODE_RATE_LIMIT = 6
        private const val CODE_SUSPENDED = 11
        private const val CODE_TOKEN = 12
        private const val CODE_SCOPE = 13
        private const val CODE_SUBSCRIPTION = 101
    }
}
