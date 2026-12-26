package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * KKBOX (https://www.kkbox.com), catalogue only: the public playlists and charts of its Open API
 * (https://docs-en.kkbox.codes) as a source, from a pasted link or from the chart list. No account of
 * the user's is touched and nothing is written: the Open API's client credentials flow reads the
 * catalogue with an app's own key, so each user brings their own (Client ID and Client secret from
 * developer.kkbox.com, free): none is shipped. KKBOX's public pages are behind a bot check, so they
 * are not read; the API is the way.
 *
 * A pasted playlist link carries the playlist's id (see [com.xlollx.songport.sync.PlaylistLinks]); it
 * names a shared playlist, a chart, a featured or a new-hits playlist, which the API keeps apart, so a
 * plain id is tried in that order. The ids of the listed charts say their kind ("charts:", "new-hits:").
 * KKBOX serves five territories (TW, HK, SG, MY, JP): [TERRITORY] is the catalogue read.
 */
class KkboxProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "KKBOX"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_kkbox"
    override val brandColor = 0xFF1FB8E0
    override val noteName = "provider_note_kkbox"
    override val beta = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsMultipleAccounts = false
    override val loginForm = LoginForm(needsUrl = false, needsUser = false, needsSecret = false, hintName = "login_hint_kkbox")
    override val setupGuide = SetupGuide(
        dashboardUrl = "https://developer.kkbox.com/",
        stepUrls = listOf("https://developer.kkbox.com/", null, null),
        whyName = "setup_why_kkbox",
        stepsArrayName = "setup_steps_kkbox",
        fieldLabelName = "setup_field_client_id",
        needsSecret = true,
    )

    private fun clientId(ctx: Env) = ctx.store.data.settings.clientIds[serviceId]?.trim().orEmpty()
    private fun clientSecret(ctx: Env) = ctx.store.data.settings.clientSecrets[serviceId]?.trim().orEmpty()

    /** Only the user's own key: Trackhop ships none for KKBOX. */
    override fun isConfigured(ctx: Env) = clientId(ctx).isNotEmpty() && clientSecret(ctx).isNotEmpty()
    override fun usesOwnCredentials(ctx: Env) = isConfigured(ctx)

    private class Cached(val token: String, val until: Long, val key: String)
    @Volatile private var cached: Cached? = null

    /** An access token of the client credentials flow (POST /oauth2/token), kept until shortly before it ends. */
    private suspend fun token(ctx: Env, fresh: Boolean = false): String {
        val id = clientId(ctx); val secret = clientSecret(ctx)
        if (id.isEmpty() || secret.isEmpty()) throw ProviderException(ctx.text("kkbox_needs_key"))
        val now = System.currentTimeMillis()
        cached?.takeIf { !fresh && it.key == id + secret && it.until > now }?.let { return it.token }
        val resp = Http.send("POST", TOKEN_URL, mapOf("Accept" to "application/json"), Http.form(mapOf("grant_type" to "client_credentials", "client_id" to id, "client_secret" to secret)))
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        val t = j["access_token"].str
        if (!resp.ok || t.isNullOrBlank()) {
            if (resp.code == 400 || resp.code == 401 || resp.code == 403) throw ProviderException(ctx.text("kkbox_bad_key"), code = resp.code)
            throw ProviderException("$displayName: HTTP ${resp.code}", code = resp.code)
        }
        // expires_in is the token's life in seconds; kept an hour at most.
        val life = (j["expires_in"].long ?: 3600).coerceIn(60, 3600)
        cached = Cached(t, now + (life - 30) * 1000, id + secret)
        return t
    }

    /** One GET of the Open API; a 401 gets a new token once. A 404 is [NotFound]. */
    private suspend fun api(ctx: Env, path: String, params: Map<String, String> = emptyMap(), retry: Boolean = true): JsonElement {
        val tk = token(ctx)
        val resp = Http.send("GET", "$API/$path?" + Http.query(mapOf("territory" to TERRITORY) + params), mapOf("Accept" to "application/json", "Authorization" to "Bearer $tk"))
        if (resp.code == 401 && retry) { token(ctx, fresh = true); return api(ctx, path, params, retry = false) }
        if (resp.code == 404) throw NotFound()
        if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}", code = resp.code)
        return runCatching { parseJson(resp.body) }.getOrElse { throw ProviderException("$displayName: unexpected response") }
    }

    private class NotFound : Exception("not found")

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        if (!isConfigured(ctx)) throw ProviderException(ctx.text("kkbox_needs_key"))
        token(ctx, fresh = true)
        save(ctx, Tokens(accessToken = "", userName = clientId(ctx)))
    }

    override fun accountName(ctx: Env): String? = if (isConnected(ctx)) "Open API" else null

    /** The chart playlists and the new-hits ones: the public catalogue, nothing of the user's. */
    override suspend fun playlists(ctx: Env): List<Playlist> {
        val out = ArrayList<Playlist>()
        for ((kind, path) in LISTED) {
            val j = try { api(ctx, path, mapOf("limit" to "50")) } catch (_: NotFound) { continue }
            out += parsePlaylists(j, "$kind:")
        }
        return out
    }

    /** Where a playlist id reads from: a listed one says its kind, a pasted one is tried as each in turn. */
    private fun kinds(id: String): List<Pair<String, String>> {
        val kind = id.substringBefore(':', "")
        return if (kind.isNotEmpty()) KINDS.filter { it.first == kind }.map { it.first to it.second } else KINDS
    }

    private suspend fun <T> readFirst(ctx: Env, id: String, read: suspend (path: String, id: String) -> T): T {
        val bare = id.substringAfter(':')
        for ((_, path) in kinds(id)) {
            try { return read(path, bare) } catch (_: NotFound) { /* the next kind */ }
        }
        throw ProviderException(ctx.text("kkbox_not_found"), code = 404)
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = readFirst(ctx, playlistId) { path, id ->
        parsePlaylist(api(ctx, "$path/${Http.enc(id)}"), playlistId)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = readFirst(ctx, playlistId) { path, id ->
        val out = ArrayList<Track>()
        var offset = 0
        var more: Boolean
        do {
            val j = api(ctx, "$path/${Http.enc(id)}/tracks", mapOf("limit" to "$PAGE", "offset" to "$offset"))
            val (page, size) = parseTracks(j)
            out += page
            offset += size
            more = size > 0 && j.hasMore(offset)
        } while (more && offset < MAX_TRACKS)
        out.distinctBy { it.id }
    }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? =
        runCatching { readFirst(ctx, playlistId) { path, id -> api(ctx, "$path/${Http.enc(id)}")["updated_at"].str } }.getOrNull()

    /** A source only: never searched, never written. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = unsupported(ctx)

    companion object {
        const val SERVICE = "kkbox"
        private const val API = "https://api.kkbox.com/v1.1"
        private const val TOKEN_URL = "https://account.kkbox.com/oauth2/token"
        /** The territory read: TW, KKBOX's home (the others are HK, JP, MY, SG). */
        const val TERRITORY = "TW"
        private const val PAGE = 500
        private const val MAX_TRACKS = 10_000

        /** (kind, path) in the order a pasted id is tried. */
        private val KINDS = listOf("shared" to "shared-playlists", "charts" to "charts", "featured" to "featured-playlists", "new-hits" to "new-hits-playlists")
        /** The kinds that list themselves. */
        private val LISTED = listOf("charts" to "charts", "new-hits" to "new-hits-playlists")

        private fun JsonElement.hasMore(offset: Int): Boolean {
            val total = this["summary"]["total"].int
            return if (total != null) offset < total else !this["paging"]["next"].str.isNullOrBlank()
        }

        /** A track as the Open API gives it: the artist is the album's. */
        fun track(t: JsonElement?): Track? {
            val id = t["id"].str?.takeIf { it.isNotBlank() } ?: return null
            val title = t["name"].str?.takeIf { it.isNotBlank() } ?: return null
            val album = t["album"]
            return Track(
                id = id, title = title,
                artists = listOfNotNull(album["artist"]["name"].str?.takeIf { it.isNotBlank() }),
                album = album["name"].str.orEmpty(),
                durationMs = t["duration"].long ?: 0,
                isrc = t["isrc"].str?.takeIf { it.isNotBlank() },
                uri = t["url"].str,
                explicit = (t["explicitness"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull(),
                year = album["release_date"].str?.take(4)?.toIntOrNull() ?: 0,
                trackNo = t["track_number"].int ?: 0,
                albumArtist = album["artist"]["name"].str.orEmpty(),
            )
        }

        /** A page of tracks, and how many entries the page had (some may not be tracks). */
        fun parseTracks(j: JsonElement): Pair<List<Track>, Int> {
            val data = j["data"].arr
            return data.mapNotNull { track(it) } to data.size
        }

        fun parsePlaylist(j: JsonElement, id: String): Playlist = Playlist(
            id = id,
            name = j["title"].str?.takeIf { it.isNotBlank() } ?: id.substringAfter(':'),
            trackCount = j["tracks"]["summary"]["total"].int ?: -1,
            ownedByMe = false,
            description = j["description"].str.orEmpty(),
            imageUrl = j["images"].arr.lastOrNull()?.get("url")?.str,
            isPublic = true,
        )

        /** The playlists of a list answer; [prefix] is the kind's, so the id says where to read it again. */
        fun parsePlaylists(j: JsonElement, prefix: String): List<Playlist> = j["data"].arr.mapNotNull { p ->
            val id = p["id"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            parsePlaylist(p, prefix + id)
        }
    }
}
