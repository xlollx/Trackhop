package com.xlollx.songport.providers

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.get
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * Apple Music with the two tokens of its web player in place of a developer token of one's own: the
 * calls, the same on the phone and on Desktop and Docker. Where the tokens come from is each one's
 * ([developerToken], [userToken], [renewUserToken]). Not an official route.
 */
abstract class AppleWebPlayerProvider(slot: String = "") : AppleMusicProvider(slot) {
    override val serviceId = SERVICE
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "Apple Music"
    override val noteName = "provider_note_apple_bridge"
    override val setupGuide: SetupGuide? = null
    override fun usesOwnCredentials(ctx: Env) = false

    // The player's token is bound to its origin: api.music.apple.com answers it with a bare 401. Every
    // call goes to the player's own backend instead, with the headers the player sends. The user's
    // token only on library calls: the catalogue answers a search that carries it with 429 42900
    // "Request is forbidden", which no waiting gets past (#46).
    override fun apiUrl(url: String): String = url.replace("https://api.music.apple.com", AMP)

    // One search at a time, about a second apart: a fast run of hundreds of searches makes Apple
    // refuse them all for an hour or more (#46, #47). Slower on a first big sync, but it gets through.
    override val searchParallelism: Int get() = 1
    override val searchSpacingMs: Long get() = 1000
    override fun apiHeaders(ctx: Env, user: Boolean): Map<String, String> = mapOf(
        "Origin" to "https://music.apple.com", "Referer" to "https://music.apple.com/",
        "media-user-token" to (if (user) runCatching { userToken(ctx) }.getOrNull() ?: "" else ""),
    ).filterValues { it.isNotEmpty() } + browserHeaders(ctx)

    /** Who the browser that signed in says it is, where that is known (Desktop and Docker): sent with every call. */
    protected open fun browserHeaders(ctx: Env): Map<String, String> = emptyMap()

    // The web player's backend (amp-api.music.apple.com) takes the same two tokens and, unlike the
    // public API, removes tracks, renames and deletes library playlists: what music.apple.com does.
    override val canRemoveTracks: Boolean get() = true
    override val canRenamePlaylists: Boolean get() = true
    override val canDeletePlaylists: Boolean get() = true

    // The player lists its folders with the calls of the official route. That its tokens may make one was
    // never seen: until it is tried on a real account, a copy is not put in a folder here.
    override val makesFolders: Boolean get() = false

    private suspend fun amp(ctx: Env, method: String, path: String, body: JsonElement? = null, renewed: Boolean = false) {
        val (dev, user) = withContext(Dispatchers.IO) { developerToken(ctx) to userToken(ctx) }
        if (dev.isBlank() || user == null) throw ProviderException(ctx.text("error_not_connected", displayName))
        val headers = mapOf(
            "Authorization" to "Bearer $dev", "Music-User-Token" to user, "media-user-token" to user, "Accept" to "application/json",
            "Origin" to "https://music.apple.com", "Referer" to "https://music.apple.com/",
        ) + browserHeaders(ctx)
        val resp = Http.send(method, "$AMP$path", headers, body?.let { Http.jsonBody(it.toString()) })
        if (!resp.ok) {
            // A refused user token is renewed once from the player's session, and the call made again.
            if (resp.code == 401 && !renewed && withContext(Dispatchers.IO) { renewUserToken(ctx, user) })
                return amp(ctx, method, path, body, renewed = true)
            val detail = parseJson(resp.body)["errors"][0]["detail"].str ?: resp.body.take(200)
            if (resp.code == 403 || detail.contains("subscription tier", ignoreCase = true) || detail.contains("CloudLibrary"))
                throw ProviderException(ctx.text("apple_subscription_needed", displayName, detail))
            throw ProviderException("$displayName ${resp.code}: $detail")
        }
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        amp(ctx, "PATCH", "/v1/me/library/playlists/$playlistId", jsonObj("attributes" to mapOf("name" to name)))
    }

    override val canSetVisibility: Boolean get() = true
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        amp(ctx, "PATCH", "/v1/me/library/playlists/$playlistId", jsonObj("attributes" to mapOf("isPublic" to public)))
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        amp(ctx, "DELETE", "/v1/me/library/playlists/$playlistId")
    }

    /** Entries go by their library id (i.xxx), which the playlist listing carries as itemId. */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val missing = tracks.filter { it.itemId == null }.map { it.id }.toSet()
        val byCatalog = if (missing.isNotEmpty()) tracks(ctx, playlistId).filter { it.id in missing }.groupBy { it.id } else emptyMap()
        val libIds = tracks.flatMap { t -> t.itemId?.let { listOf(it) } ?: byCatalog[t.id].orEmpty().mapNotNull { it.itemId } }.distinct()
        for (lib in libIds) amp(ctx, "DELETE", "/v1/me/library/playlists/$playlistId/tracks?ids[library-songs]=${Http.enc(lib)}&mode=all")
    }

    companion object {
        const val SERVICE = "apple_bridge"
        /** The web player's own backend. */
        private const val AMP = "https://amp-api.music.apple.com"
    }
}
