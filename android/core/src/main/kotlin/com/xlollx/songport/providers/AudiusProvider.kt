package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.jsonArr
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PublicProfile
import kotlinx.serialization.json.JsonElement

/**
 * Audius, through its public API (https://docs.audius.co, "Log in with Audius": OAuth 2.0 with PKCE).
 *
 * Official and self-service: the user makes a developer app on audius.co/settings and pastes its API
 * key (a public identifier: no client secret exists, nothing is shipped in the build). The sign-in
 * asks for the `write` scope, which lets the app act for the user on the REST API with the Bearer
 * access token: read tracks, playlists and favorites, create and edit playlists, favorite tracks.
 * `write` does not reach direct messages or wallets.
 *
 * Audius only accepts http(s) redirects, so the phone returns through [REDIRECT_PAGE] (which hands
 * the code to the app, like Deezer's page); a server uses its own `/callback`.
 * Playlist writes replace the whole contents list (PUT /playlists/{id} with `playlist_contents`).
 * Track ids are Audius's short ids ("D7KyD"), not numbers.
 */
class AudiusProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    override val displayName = "Audius"
    override val brandColor = 0xFFCC0FE0
    override val noteName = "provider_note_audius"
    override val beta = true
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_api"
    override val revokeUrl = "https://audius.co/settings"
    override val authDomain: String? get() = "audius.co"
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val canSetVisibility = true
    override val searchParallelism = 2

    override val setupGuide = SetupGuide(
        dashboardUrl = "https://audius.co/settings",
        redirectUri = REDIRECT_PAGE,
        stepUrls = listOf("https://audius.co/settings", null, null, null, null),
        whyName = "setup_why_audius",
        stepsArrayName = "setup_steps_audius",
        fieldLabelName = "setup_field_api_key",
    )

    /** No key travels in the build: every user's own API key (each developer app has its own quota). */
    override val defaultClientId: String get() = ""
    override val authorizeEndpoint = "$API/oauth/authorize"
    override val tokenEndpoint = "$API/oauth/token"
    override val scopes = "write"

    /** Audius accepts http(s) only: on the phone, the page that hands the code to the app. */
    override fun redirectUri(ctx: Env): String = if (ctx.redirectUri.startsWith("http")) ctx.redirectUri else REDIRECT_PAGE

    /** The authorize request names the app by `api_key`, not `client_id`, and the code comes back in the query. */
    override fun authUrl(ctx: Env, state: String, codeChallenge: String, redirect: String): String =
        authorizeEndpoint + "?" + Http.query(
            mapOf(
                "response_type" to "code",
                "scope" to scopes,
                "api_key" to clientId(ctx),
                "redirect_uri" to redirect,
                "state" to state,
                "code_challenge" to codeChallenge,
                "code_challenge_method" to "S256",
                "response_mode" to "query",
                "display" to "fullScreen",
            )
        )

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {
        val code = params["code"] ?: throw ProviderException("missing authorization code")
        val resp = Http.send(
            "POST", tokenEndpoint, mapOf("Accept" to "application/json"),
            Http.jsonBody(jsonObj(
                "grant_type" to "authorization_code",
                "code" to code,
                "code_verifier" to verifier,
                "client_id" to clientId(ctx),
                "redirect_uri" to (params[PARAM_REDIRECT_URI] ?: redirectUri(ctx)),
            ).toString()),
        )
        if (!resp.ok) throw ProviderException("Audius: token exchange failed (${resp.code}): ${errorMessage(resp).take(200)}", code = resp.code)
        val j = parseJson(resp.body)
        val t = Tokens(
            accessToken = j["access_token"].str ?: throw ProviderException("no access_token in response"),
            refreshToken = j["refresh_token"].str,
            expiresAt = expiry(j["expires_in"].long),
        )
        keepSignIn(ctx, t)
    }

    /** GET /v1/me with the new access: the account's id (every write names it) and its handle. */
    override suspend fun enrichAccount(ctx: Env, t: Tokens): Tokens {
        val me = parseMe(api(ctx, "GET", url("/me")))
        return t.copy(userId = me.first, userName = me.second)
    }

    override suspend fun refresh(ctx: Env, t: Tokens): Tokens {
        val resp = Http.send(
            "POST", tokenEndpoint, mapOf("Accept" to "application/json"),
            Http.jsonBody(jsonObj("grant_type" to "refresh_token", "refresh_token" to (t.refreshToken ?: ""), "client_id" to clientId(ctx)).toString()),
        )
        if (!resp.ok) {
            if (resp.code == 400 || resp.code == 401) {
                val stored = ctx.tokens.get(id)
                if (stored != null && stored.refreshToken != t.refreshToken) return stored
                ctx.log(id, "access not renewed (HTTP ${resp.code}): signed out, a new sign-in is needed")
                ctx.tokens.clear(id)
                throw ProviderException("Audius: session expired, please reconnect (${resp.code})")
            }
            ctx.log(id, "access not renewed (HTTP ${resp.code})")
            throw ProviderException("Audius: access not renewed (HTTP ${resp.code}), try again later", code = resp.code)
        }
        val j = parseJson(resp.body)
        return t.copy(
            accessToken = j["access_token"].str ?: t.accessToken,
            refreshToken = j["refresh_token"].str ?: t.refreshToken,
            expiresAt = expiry(j["expires_in"].long),
        )
    }

    override fun errorMessage(resp: HttpResponse): String = runCatching {
        val j = parseJson(resp.body)
        j["error_description"].str ?: j["error"]["message"].str ?: j["error"].str ?: j["message"].str
    }.getOrNull() ?: super.errorMessage(resp)

    // ---- reading

    private fun url(path: String, params: Map<String, String?> = emptyMap()): String {
        val all = LinkedHashMap<String, String?>(params)
        all["app_name"] = APP_NAME
        return "$API$path?" + Http.query(all)
    }

    private suspend fun me(ctx: Env): String =
        tokens(ctx).userId.ifBlank { throw ProviderException(ctx.text("error_not_connected", displayName)) }

    /** A list read by offset: stops at a short page, an empty one, or one that only repeats what was read (an API that ignores the offset). */
    private suspend fun paged(ctx: Env, path: String, params: Map<String, String?> = emptyMap(), size: Int = PAGE): List<JsonElement> {
        val out = ArrayList<JsonElement>()
        val seen = HashSet<String>()
        var offset = 0
        while (offset < MAX_ENTRIES) {
            val rows = api(ctx, "GET", url(path, params + mapOf("limit" to size.toString(), "offset" to offset.toString())))["data"].arr
            var fresh = 0
            for (r in rows) {
                val key = (r["item"].takeUnless { it.isNullish } ?: r)["id"].str ?: r.toString()
                if (seen.add(key)) { fresh++; out += r }
            }
            if (rows.size < size || fresh == 0) break
            offset += size
        }
        return out
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = listed(ctx, me(ctx)).also { ConnectorLog.listed(ctx, this, "playlists", it.size) }

    override fun readsProfiles(ctx: Env): Boolean = isConnected(ctx)

    /** By the name in the profile's address (GET /users/handle/{handle}), then the playlists of that user (GET /users/{id}/playlists). */
    override suspend fun publicProfile(ctx: Env, id: String): PublicProfile {
        val u = api(ctx, "GET", url("/users/handle/${Http.enc(id)}"))["data"]
        val uid = u["id"].str ?: throw ProviderException(ctx.text("profile_empty", id))
        return PublicProfile(u["handle"].str ?: id, u["name"].str?.takeIf { it.isNotBlank() } ?: id, listed(ctx, uid).filter { it.isPublic != false })
    }

    private suspend fun listed(ctx: Env, uid: String): List<Playlist> {
        val rows = paged(ctx, "/users/$uid/playlists")
        return rows.filter { it["is_album"].bool != true }.mapNotNull { p ->
            Playlist(
                id = p["id"].str ?: return@mapNotNull null,
                name = p["playlist_name"].str ?: "",
                trackCount = p["track_count"].int ?: p["playlist_contents"].arr.size,
                description = p["description"].str.orEmpty(),
                imageUrl = artwork(p),
                isPublic = p["is_private"].bool?.not(),
            )
        }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId == MusicProvider.LIKED_ID) {
            val uid = me(ctx)
            return paged(ctx, "/users/$uid/favorites/tracks", mapOf("user_id" to uid)).mapNotNull { r ->
                trackFrom(r["item"].takeUnless { it.isNullish } ?: r)?.copy(addedAt = favoritedAt(r))
            }
        }
        return api(ctx, "GET", url("/playlists/${Http.enc(playlistId)}/tracks"))["data"].arr.mapNotNull { trackFrom(it) }
    }

    private fun favoritedAt(r: JsonElement): Long =
        r["timestamp"].str?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    /** A track as Audius lists it: its artist is the uploading account, `duration` is in seconds. */
    internal fun trackFrom(t: JsonElement?): Track? {
        val tid = t["id"].str ?: return null
        val title = t["title"].str ?: return null
        val artist = t["user"]["name"].str?.takeIf { it.isNotBlank() } ?: t["user"]["handle"].str
        return Track(
            id = tid,
            title = title,
            artists = listOfNotNull(artist),
            durationMs = (t["duration"].long ?: 0L) * 1000,
            isrc = t["isrc"].str?.takeIf { it.isNotBlank() },
            available = false.takeIf { t["is_available"].bool == false },
        )
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val d = playlistData(ctx, playlistId)
        return Playlist(
            playlistId, d["playlist_name"].str ?: playlistId, d["track_count"].int ?: d["playlist_contents"].arr.size,
            ownedByMe = d["user"]["id"].str == tokens(ctx).userId, description = d["description"].str.orEmpty(),
            imageUrl = artwork(d), isPublic = d["is_private"].bool?.not(),
        )
    }

    /** A playlist's picture: the 480 px one of its `artwork` sizes, else the next there is. */
    internal fun artwork(p: JsonElement?): String? {
        val a = p["artwork"]
        return listOf("480x480", "1000x1000", "150x150").firstNotNullOfOrNull { a[it].str?.takeIf { u -> u.startsWith("https://") } }
    }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? {
        if (MusicProvider.isLibrary(playlistId)) return null
        return playlistData(ctx, playlistId)["updated_at"].str
    }

    private suspend fun playlistData(ctx: Env, playlistId: String): JsonElement {
        val data = api(ctx, "GET", url("/playlists/${Http.enc(playlistId)}"))["data"]
        return data.arr.firstOrNull() ?: data ?: throw ProviderException("Audius: playlist not found", code = 404)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + Matcher.searchTitle(track.title)).joinToString(" ").take(200)
        return api(ctx, "GET", url("/tracks/search", mapOf("query" to q, "limit" to "10")))["data"].arr.mapNotNull { trackFrom(it) }
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://audius.co/search/" + Http.enc(query)

    // ---- writing (the sign-in asked for `write`)

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val uid = me(ctx)
        val body = jsonObj("playlist_name" to name, "description" to description)
        val j = api(ctx, "POST", url("/playlists", mapOf("user_id" to uid)), body)
        val pid = j["playlist_id"].str ?: j["data"]["playlist_id"].str ?: throw ProviderException("Audius: no playlist id in the answer")
        return Playlist(pid, name, 0, description = description)
    }

    /** A playlist's lists as this run saw them: the one it first read, then each one it wrote, newest last, with the moment. */
    private class Written(val lists: List<Pair<List<Pair<String, Long>>, Long>>)
    private val written = java.util.concurrent.ConcurrentHashMap<String, Written>()

    /** The lists of [playlistId] that Audius may still answer with, oldest first: what came before a list written [WRITTEN_TTL_MS] ago is gone. */
    private fun recent(playlistId: String): List<Pair<List<Pair<String, Long>>, Long>> {
        val lists = written[playlistId]?.lists ?: return emptyList()
        val old = System.currentTimeMillis() - WRITTEN_TTL_MS
        return if (lists.last().second < old) emptyList() else lists.drop(lists.indexOfLast { it.second < old }.coerceAtLeast(0))
    }

    /**
     * The playlist's entries as Audius keeps them now: track id and the moment each was added (seconds).
     * Read anew before every write, since a write replaces the whole list: a song added by hand a moment ago is in it.
     * Just after a write of ours the answer may still be an older list ([merged]).
     */
    private suspend fun contents(ctx: Env, playlistId: String): List<Pair<String, Long>> {
        val ours = recent(playlistId).map { it.first }
        // Between two writes of one run Audius may answer half-updated: asked twice more before giving up.
        var tries = if (ours.isEmpty()) 1 else 3
        while (true) {
            try {
                return merged(ours, readContents(ctx, playlistId))
            } catch (e: Incomplete) {
                if (--tries == 0) throw ProviderException(e.message.orEmpty())
                Http.pause(1_000)
            }
        }
    }

    private class Incomplete(message: String) : Exception(message)

    /** A missing or short `playlist_contents` is an error, never an empty list: writing from it would wipe the playlist. */
    private suspend fun readContents(ctx: Env, playlistId: String): List<Pair<String, Long>> {
        val d = playlistData(ctx, playlistId)
        val arr = (d["playlist_contents"] as? kotlinx.serialization.json.JsonArray)
            ?: throw Incomplete("Audius: the playlist's contents were not in the answer, nothing was written")
        val count = d["track_count"].int
        if (count != null && count != arr.size) throw Incomplete("Audius: the playlist's contents are incomplete (${arr.size} of $count), nothing was written")
        return arr.mapNotNull { (it["track_id"].str ?: return@mapNotNull null) to (it["timestamp"].long ?: 0L) }
    }

    /** Writes the whole list: Audius has no "add one track", an update replaces `playlist_contents`. [before]: the list it was made from. */
    private suspend fun writeContents(ctx: Env, playlistId: String, before: List<Pair<String, Long>>, entries: List<Pair<String, Long>>) {
        val seen = recent(playlistId).ifEmpty { listOf(before to 0L) }
        written.remove(playlistId)
        val body = jsonObj("playlist_contents" to jsonArr(entries.map { (tid, ts) -> mapOf("track_id" to tid, "timestamp" to ts) }))
        api(ctx, "PUT", url("/playlists/${Http.enc(playlistId)}", mapOf("user_id" to me(ctx))), body)
        written[playlistId] = Written(seen + (entries to System.currentTimeMillis()))
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (playlistId == MusicProvider.LIKED_ID) {
            val uid = me(ctx)
            for (t in tracks) api(ctx, "POST", url("/tracks/${Http.enc(t.id)}/favorites", mapOf("user_id" to uid)), jsonObj())
            return
        }
        val now = System.currentTimeMillis() / 1000
        val have = contents(ctx, playlistId)
        val present = have.mapTo(HashSet()) { it.first }
        val added = tracks.map { it.id }.distinct().filter { present.add(it) }
        if (added.isEmpty()) return
        writeContents(ctx, playlistId, have, have + added.map { it to now })
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (playlistId == MusicProvider.LIKED_ID) {
            val uid = me(ctx)
            for (t in tracks) api(ctx, "DELETE", url("/tracks/${Http.enc(t.id)}/favorites", mapOf("user_id" to uid)))
            return
        }
        val gone = tracks.mapTo(HashSet()) { it.id }
        val have = contents(ctx, playlistId)
        val kept = have.filter { it.first !in gone }
        if (kept.size != have.size) writeContents(ctx, playlistId, have, kept)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        api(ctx, "PUT", url("/playlists/${Http.enc(playlistId)}", mapOf("user_id" to me(ctx))), jsonObj("playlist_name" to name))
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        api(ctx, "DELETE", url("/playlists/${Http.enc(playlistId)}", mapOf("user_id" to me(ctx))))
    }

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        api(ctx, "PUT", url("/playlists/${Http.enc(playlistId)}", mapOf("user_id" to me(ctx))), jsonObj("is_private" to !public))
    }

    companion object {
        const val SERVICE = "audius"
        private const val API = "https://api.audius.co/v1"
        private const val WRITTEN_TTL_MS = 120_000L
        /** Names the app in Audius's usage statistics (`app_name`). */
        private const val APP_NAME = "Trackhop"
        private const val PAGE = 100
        private const val MAX_ENTRIES = 20_000
        /** Audius takes no app-scheme redirect: this page of the site forwards the code to the app. */
        const val REDIRECT_PAGE = "https://trackhop.org/audius-redirect.html"

        /**
         * The list to write from, when Audius answers [now] and this run saw [ours] (oldest first, the last one written).
         * The answer is one of ours, perhaps an older one, plus what a person changed meanwhile: the nearest of ours tells
         * the two apart, and only the person's change is carried onto the last one.
         */
        internal fun merged(ours: List<List<Pair<String, Long>>>, now: List<Pair<String, Long>>): List<Pair<String, Long>> {
            val last = ours.lastOrNull() ?: return now
            val ids = now.mapTo(HashSet()) { it.first }
            if (last.mapTo(HashSet()) { it.first } == ids) return now
            // Newest first, so that of two as near the newer one counts.
            val base = ours.asReversed().minByOrNull { l -> val o = l.mapTo(HashSet()) { it.first }; o.count { it !in ids } + ids.count { it !in o } }!!
            if (base === last) return now
            val had = base.mapTo(HashSet()) { it.first }
            val kept = last.filter { it.first in ids || it.first !in had }
            val present = kept.mapTo(HashSet()) { it.first }
            return kept + now.filter { it.first !in had && present.add(it.first) }
        }

        /** The account's (id, name) from GET /me: Audius documents `userId` and `handle`, its API reference `data.id`. */
        internal fun parseMe(j: JsonElement): Pair<String, String> {
            val d = j["data"].takeUnless { it.isNullish } ?: j
            val uid = d["userId"].str ?: d["id"].str ?: j["userId"].str ?: ""
            if (uid.isBlank()) throw ProviderException("Audius: the account's id is missing in the answer")
            return uid to (d["handle"].str ?: d["name"].str ?: "")
        }
    }
}
