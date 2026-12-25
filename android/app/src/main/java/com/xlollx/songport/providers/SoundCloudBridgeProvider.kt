package com.xlollx.songport.providers

import com.xlollx.songport.providers.ConnectorLog.logged
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.android
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * [SoundCloudAccountProvider] in the app: the session is kept by the companion connectors ("Trackhop
 * Bridge", built into this app on GitHub and F-Droid), where the user signs in on soundcloud.com, and
 * every call goes through them. In the Google Play build public pages go through the plugin too, when
 * one serves SoundCloud.
 */
class SoundCloudBridgeProvider(slot: String = "") : SoundCloudAccountProvider(slot), StartsOver {
    override val displayName = if (BridgePlugin.builtIn) "SoundCloud (web)" else "SoundCloud (plugin)"
    // Tried on a real account (sign-in, renewal, liked songs to a playlist): out of alpha.
    override val beta = true
    override val pluginBased = true
    override val installUrl = BridgePlugin.installUrl
    override val notConfiguredName: String? = "bridge_needed_hint"
    override val readsLinksItself: Boolean get() = BridgePlugin.builtIn

    override fun isConfigured(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "soundcloud.status").containsKey("connected") }.getOrDefault(false)
    override fun isConnected(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "soundcloud.status").getBoolean("connected", false) }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, "soundcloud.status").getString("account") }.getOrNull()

    /** Signed in, but the session has expired for good: Accounts says to sign in again. */
    fun sessionExpired(ctx: Env): Boolean = runCatching { call(ctx, "soundcloud.status").getString("expiredAt") != null }.getOrDefault(false)

    override fun startAuth(ctx: Env) {
        if (BridgePlugin.packageName(ctx) == null) {
            installUrl?.let { ctx.android.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        BridgePlugin.startLogin(ctx, LOGIN_ACTION)
    }

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the connector completes the login itself */ }
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "soundcloud.disconnect") } }

    // Start over: the Bridge forgets the session and the sites' data; an older one only signs out.
    override fun startOver(ctx: Env) { runCatching { call(ctx, "soundcloud.reset") }.onFailure { disconnect(ctx) } }
    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx, "soundcloud.playlists") { j -> j.arr.mapNotNull { toPlaylist(it) }.logged(ctx, this, "playlists", j.arr.size) }

    override suspend fun accountInfo(ctx: Env, playlistId: String): Playlist =
        io(ctx, "soundcloud.playlistInfo", playlistId) { j -> toPlaylist(j) ?: Playlist(playlistId, playlistId) }

    override suspend fun accountVersion(ctx: Env, playlistId: String): String? =
        withContext(Dispatchers.IO) { call(ctx, "soundcloud.version", playlistId).getString("version") }

    override suspend fun accountTracks(ctx: Env, playlistId: String): List<Track> {
        return withContext(Dispatchers.IO) {
            val out = ArrayList<Track>()
            val same = BridgePlugin.OneListing()
            var offset: Int? = 0
            while (offset != null) {
                val b = call(ctx, "soundcloud.tracks", playlistId, BridgePlugin.page(offset!!, MusicProvider.readsFresh() && !same.restarted))
                if (same.changed(offset!!, b)) { out.clear(); offset = 0; continue }
                if (playlistId == MusicProvider.LIKED_ID && offset == 0) likedRead = BridgePlugin.likedCount(b)
                out += parseJson(b.getString("json") ?: "[]").arr.mapNotNull { toTrack(it) }
                offset = if (b.containsKey("next")) b.getInt("next") else null
            }
            out
        }
    }

    /** What the last listing of Liked songs counted ([tracks]); null before one, from a Bridge before the count, or where the service gave none. */
    @Volatile private var likedRead: LikedCount? = null

    override suspend fun likedCount(ctx: Env): LikedCount? = likedRead

    override suspend fun find(ctx: Env, query: String): List<Track> = io(ctx, "soundcloud.search", query) { j -> j.arr.mapNotNull { toTrack(it) } }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx, "soundcloud.create", null, Bundle().apply { putString("name", name); putString("description", description) }) { j ->
            toPlaylist(j) ?: throw ProviderException("SoundCloud: playlist not created")
        }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        withContext(Dispatchers.IO) { call(ctx, "soundcloud.rename", playlistId, Bundle().apply { putString("name", name) }) }
    }

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        withContext(Dispatchers.IO) { call(ctx, "soundcloud.visibility", playlistId, Bundle().apply { putBoolean("public", public) }) }
    }

    /** A set's artwork, as the web app's "Edit" sends it. An older plugin does not know the method: no cover ([BridgePlugin.setCover]). */
    override val canSetCover: Boolean get() = BridgePlugin.knows("soundcloud.setCover")
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) =
        BridgePlugin.setCover("soundcloud.setCover", playlistId, jpeg) { m, id, extras -> call(ctx, m, id, extras) }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        withContext(Dispatchers.IO) { call(ctx, "soundcloud.delete", playlistId) }
    }

    /** A set is written whole: one call with every id, so a sync adds its tracks in one go. */
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withContext(Dispatchers.IO) {
            call(ctx, "soundcloud.add", playlistId, Bundle().apply { putStringArray("ids", tracks.map { it.id }.toTypedArray()) })
        }
    }

    /** By track id: every copy of a track leaves the set (as removal by id does on Spotify and Deezer). */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withContext(Dispatchers.IO) {
            call(ctx, "soundcloud.remove", playlistId, Bundle().apply { putStringArray("ids", tracks.map { it.id }.distinct().toTypedArray()) })
        }
    }

    /** The whole order in one call: SoundCloud takes a set's full track list. */
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        if (ordered.map { it.id } == current.map { it.id }) return
        withContext(Dispatchers.IO) {
            call(ctx, "soundcloud.reorder", playlistId, Bundle().apply { putStringArray("ids", ordered.map { it.id }.toTypedArray()) })
        }
    }

    private fun toPlaylist(j: JsonElement?): Playlist? {
        val id = j["id"].str ?: return null
        return Playlist(id, j["name"].str ?: "", j["count"]?.long?.toInt() ?: -1, ownedByMe = j["owned"].bool != false, description = j["description"].str.orEmpty(), imageUrl = BridgeImages.of(j))
    }

    private suspend fun <T> io(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null, map: (JsonElement?) -> T): T =
        withContext(Dispatchers.IO) { map(parseJson(call(ctx, method, arg, extras).getString("json") ?: "")) }

    private fun call(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle {
        if (!BridgePlugin.installed(ctx)) throw ProviderException(ctx.text("ytm_not_installed"))
        val b = try {
            BridgePlugin.call(ctx, method, arg, extras)
        } catch (e: Exception) {
            throw ProviderException("Connector plugin: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("Connector plugin: no answer")
        // The session found gone for good (by a sync or any call): one notification per expiry.
        com.xlollx.songport.sync.SessionKeepAlive.noticeAnswer(ctx, id, familyName, method, b)
        b.getString("error")?.let { throw ProviderException("$displayName: $it") }
        return b
    }

    companion object {
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.SOUNDCLOUD_LOGIN"
    }
}
