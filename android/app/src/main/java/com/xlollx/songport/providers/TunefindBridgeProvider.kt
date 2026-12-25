package com.xlollx.songport.providers

import android.os.Bundle
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * Tunefind with an account, through the site's own web app, built into the GitHub and F-Droid
 * builds only (never Google Play, where this service is not even installed: see installConnectors).
 * The user signs in on tunefind.com inside the app; the site's cookies are kept encrypted by the
 * web connectors (TunefindWebClient).
 *
 * Read-only sources, two of them: "Songs I favourited on Tunefind" ([FAVOURITES]) and "New songs
 * from titles I follow" ([FOLLOWING], the latest episodes of each followed title). Each is read
 * again at every scheduled run. Songs carry the store links the site gives, which the engine asks
 * the destination for by id before it searches. Never a destination.
 *
 * Not an official route: Tunefind has no interface for apps and it can stop working when the site
 * changes; alpha. The sign-in screen shows the notice first.
 */
class TunefindBridgeProvider(override val slot: String = "") : MusicProvider {
    override val serviceId = SERVICE
    override val displayName = "Tunefind (web)"
    override val familyName: String get() = "Tunefind"
    override val brandColor = 0xFF1DB6A8
    override val noteName = "provider_note_tunefind_web"
    override val alpha = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsMultipleAccounts = false
    override val authDomain = "tunefind.com"
    override val searchParallelism = 1

    override fun label(ctx: Env): String = ctx.text("tunefind_web_label")
    override fun isConfigured(ctx: Env): Boolean = BridgePlugin.builtIn
    override fun isConnected(ctx: Env): Boolean = BridgePlugin.builtIn && runCatching { call(ctx, "tunefind.status").getBoolean("connected", false) }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, "tunefind.status").getString("account") }.getOrNull()

    override fun startAuth(ctx: Env) = BridgePlugin.startLogin(ctx, LOGIN_ACTION, slot)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the sign-in screen keeps the session itself */ }
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "tunefind.disconnect") } }

    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(FAVOURITES, ctx.text("tunefind_favourites"), -1, ownedByMe = false),
        Playlist(FOLLOWING, ctx.text("tunefind_following"), -1, ownedByMe = false),
    )

    override fun canRead(ctx: Env, playlistId: String) = playlistId == FAVOURITES || playlistId == FOLLOWING

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        Playlist(playlistId, ctx.text(if (playlistId == FOLLOWING) "tunefind_following" else "tunefind_favourites"), -1, ownedByMe = false)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val id = if (playlistId == FOLLOWING) FOLLOWING else FAVOURITES
        val out = ArrayList<Track>()
        val same = BridgePlugin.OneListing()
        var offset: Int? = 0
        while (offset != null) {
            val b = call(ctx, "tunefind.tracks", id, BridgePlugin.page(offset!!, MusicProvider.readsFresh() && !same.restarted))
            if (same.changed(offset!!, b)) { out.clear(); offset = 0; continue }
            out += parseJson(b.getString("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            offset = if (b.containsKey("next")) b.getInt("next") else null
        }
        out
    }

    /** Never a destination, so never searched or written. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", displayName))

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.tunefind.com/search?q=" + android.net.Uri.encode(query)

    private fun toTrack(j: JsonElement?): Track? {
        val id = j["id"].str ?: return null
        val title = j["title"].str ?: return null
        return Track(
            id = id,
            title = title,
            artists = j["artists"].arr.mapNotNull { it.str },
            album = j["album"].str ?: "",
            durationMs = j["durationMs"].long ?: 0,
            links = j["links"].arr.mapNotNull { it.str },
        )
    }

    private fun call(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle {
        if (!BridgePlugin.builtIn) throw ProviderException(ctx.text("error_not_connected", displayName))
        val b = try {
            BridgePlugin.call(ctx, method, arg, extras, slot)
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("$displayName: no answer")
        b.getString("error")?.let { throw ProviderException("$displayName: $it") }
        return b
    }

    companion object {
        const val SERVICE = "tunefind_web"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.TUNEFIND_LOGIN"
        const val FAVOURITES = "favourites"
        const val FOLLOWING = "following"
    }
}
