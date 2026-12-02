package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.long
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * osu! through its official API v2 (https://osu.ppy.sh/docs), as a read-only source of the Games
 * category. Each user brings their own OAuth application (osu! → Settings → OAuth), the way Spotify
 * has its own key; the client credentials grant with the `public` scope reads public data only, so
 * no sign-in on osu! and no access to anything private. Playlists: the user's favourite beatmapsets,
 * their most played, and osu!'s Featured Artists. A song is a beatmapset's artist and title, cleaned
 * of "(TV Size)" and the like ([GameTitles]); no beatmap and no audio is ever downloaded.
 * The API allows 60 requests a minute: calls are spaced a second apart.
 */
class OsuProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "osu!"
    override val brandColor = 0xFFFF66AA
    override val noteName = "provider_note_osu"
    override val category get() = ServiceCatalog.Category.GAMES
    override val authDomain: String? get() = "osu.ppy.sh"
    override val revokeUrl: String? get() = "https://osu.ppy.sh/home/account/edit#oauth"
    override val alpha = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1
    override val loginForm = LoginForm(
        needsUrl = false, needsUser = true, needsSecret = true, secretLabelName = "login_osu_secret", hintName = "login_hint_osu",
    )

    override fun trackUrl(ctx: Env, trackId: String): String? = trackId.removePrefix("osu:").toLongOrNull()?.let { "https://osu.ppy.sh/beatmapsets/$it" }

    private suspend fun token(ctx: Env): Tokens {
        val t = creds(ctx)
        if (t.accessToken.isNotBlank() && !t.isExpiringSoon()) return t
        val id = t.extra["client_id"].orEmpty(); val secret = t.extra["client_secret"].orEmpty()
        val fresh = grant(ctx, id, secret)
        return t.copy(accessToken = fresh.first, expiresAt = fresh.second).also { save(ctx, it) }
    }

    /** The client credentials grant: a bearer token for the public scope, and when it ends (epoch ms). */
    private suspend fun grant(ctx: Env, clientId: String, secret: String): Pair<String, Long> {
        val resp = pace.paced {
            Http.send("POST", "$base/oauth/token", mapOf("Accept" to "application/json"), Http.form(mapOf(
                "client_id" to clientId, "client_secret" to secret, "grant_type" to "client_credentials", "scope" to "public",
            )))
        }
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        val access = j["access_token"].str
        if (!resp.ok || access.isNullOrBlank()) throw ProviderException(ctx.text("osu_login_invalid"))
        return access to System.currentTimeMillis() + (j["expires_in"].long ?: 86_400L) * 1000
    }

    private suspend fun api(ctx: Env, path: String): JsonElement {
        val t = token(ctx)
        val resp = pace.paced { Http.send("GET", "$base/api/v2$path", mapOf("Accept" to "application/json", "Authorization" to "Bearer ${t.accessToken}"), maxRateLimitRetries = 8) }
        if (!resp.ok) throw ProviderException("$displayName API ${resp.code}: ${resp.body.take(160)}")
        return parseJson(resp.body)
    }

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val (cid, csecret) = secret.trim().split(':', limit = 2).map { it.trim() }.let { (it.getOrNull(0).orEmpty()) to (it.getOrNull(1).orEmpty()) }
        if (cid.isEmpty() || csecret.isEmpty() || user.isBlank()) throw ProviderException(ctx.text("osu_login_invalid"))
        val (access, ends) = grant(ctx, cid, csecret)
        val name = user.trim().removePrefix("@")
        val key = if (name.all { it.isDigit() }) name else "@${Http.enc(name)}"
        val resp = pace.paced { Http.send("GET", "$base/api/v2/users/$key", mapOf("Accept" to "application/json", "Authorization" to "Bearer $access")) }
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        val id = j["id"].long
        if (!resp.ok || id == null) throw ProviderException(ctx.text("osu_user_not_found", name))
        save(ctx, Tokens(accessToken = access, expiresAt = ends, userId = id.toString(), userName = j["username"].str ?: name,
            extra = mapOf("client_id" to cid, "client_secret" to csecret)))
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(FAVOURITE, ctx.text("osu_favourites"), ownedByMe = false),
        Playlist(MOST_PLAYED, ctx.text("osu_most_played"), ownedByMe = false),
        Playlist(FEATURED, ctx.text("osu_featured_artists"), ownedByMe = false),
    )

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        playlists(ctx).firstOrNull { it.id == playlistId } ?: super.playlistInfo(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val sets = ArrayList<JsonElement>()
        when (playlistId) {
            FAVOURITE, MOST_PLAYED -> {
                val uid = creds(ctx).userId
                var offset = 0
                while (offset < MAX_ITEMS) {
                    val items = api(ctx, "/users/$uid/beatmapsets/$playlistId?limit=$PAGE&offset=$offset").arr
                    // Most played lists beatmaps with their set inside: the set is the song.
                    items.mapNotNullTo(sets) { if (playlistId == MOST_PLAYED) it["beatmapset"]?.takeIf { s -> s is JsonObject } else it }
                    if (items.size < PAGE) break
                    offset += items.size
                }
            }
            FEATURED -> {
                var cursor: String? = null
                for (page in 0 until FEATURED_PAGES) {
                    val extra = cursor?.let { "&cursor_string=${Http.enc(it)}" }.orEmpty()
                    val j = api(ctx, "/beatmapsets/search?c=featured_artists&sort=plays_desc$extra")
                    sets += j["beatmapsets"].arr
                    cursor = j["cursor_string"].str
                    if (cursor.isNullOrBlank()) break
                }
            }
            else -> throw ProviderException("$displayName: unknown list $playlistId")
        }
        return fromBeatmapsets(sets)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = throw ProviderException("osu! is read-only.")
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("osu! is read-only.")
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = throw ProviderException("osu! is read-only.")

    companion object {
        const val SERVICE = "osu"
        const val FAVOURITE = "favourite"
        const val MOST_PLAYED = "most_played"
        const val FEATURED = "featured_artists"
        private const val PAGE = 50
        private const val MAX_ITEMS = 1000
        private const val FEATURED_PAGES = 5
        /** The API's address; a test points it at a stand-in. */
        @Volatile internal var base = "https://osu.ppy.sh"
        @Volatile internal var pace = Pacer(1000)

        /** One song per beatmapset (osu! lists each of its difficulties' sets once, most played once per beatmap), in order. */
        fun fromBeatmapsets(sets: List<JsonElement>): List<Track> {
            val seen = HashSet<Long>()
            return sets.mapNotNull { s ->
                val id = s["id"].long ?: return@mapNotNull null
                val title = s["title"].str?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (!seen.add(id)) return@mapNotNull null
                Track(
                    id = "osu:$id", title = GameTitles.title(title), artists = GameTitles.artists(s["artist"].str),
                    durationMs = 0,
                )
            }
        }
    }
}
