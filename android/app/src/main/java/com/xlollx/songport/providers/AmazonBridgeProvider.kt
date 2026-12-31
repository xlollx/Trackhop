package com.xlollx.songport.providers

import android.content.Intent
import android.net.Uri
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
import com.xlollx.songport.platform.android
import com.xlollx.songport.providers.ConnectorLog.logged
import kotlinx.serialization.json.JsonElement

/**
 * Amazon Music through the companion app "Trackhop Bridge", experimental: what Trackhop does with it
 * is [AmazonAccountProvider]'s, the same on Desktop and Docker; here the calls to the Bridge.
 */
class AmazonBridgeProvider(slot: String = "") : AmazonAccountProvider(slot) {
    // Renaming and deleting were mapped from the desktop player's own calls; an older plugin lacks them.
    // Renaming on the GraphQL player (updatePlaylistDetails, 11/2026) comes with the Bridge app of the
    // saved albums ([libraryKinds]); an older one renames on the skill API only, so none is asked of it.
    override val knowsLibrary: Boolean get() = libraryKinds(BridgePlugin.builtIn, BridgePlugin.reportedVersion)
    override val canDeletePlaylists: Boolean get() = BridgePlugin.full
    override val installUrl = BridgePlugin.installUrl
    override val notConfiguredName: String? = "amazon_not_installed_hint"
    override val pluginBased = true

    /** "Configured" means a Bridge new enough to know Amazon Music is installed. */
    override fun isConfigured(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "amazon.status").containsKey("connected") }.getOrDefault(false)

    override fun isConnected(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "amazon.status").getBoolean("connected", false) }.getOrDefault(false)

    override fun accountName(ctx: Env): String? =
        runCatching { call(ctx, "amazon.status").getString("account") }.getOrNull()

    override fun startAuth(ctx: Env) {
        val pkg = BridgePlugin.packageName(ctx)
        if (pkg == null) {
            installUrl?.let { ctx.android.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        // The store chosen before sign-in; an older Bridge ignores the extra. Nothing chosen (a sign-in
        // again after a restart, not through the connect dialog): no extra, so the sign-in screen
        // starts where the account's last session worked, else on the device's country.
        BridgePlugin.startLogin(ctx, LOGIN_ACTION, extras = loginExtras(AmazonSites.chosen))
        AmazonSites.chosen = null
    }

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the Bridge completes the login itself */ }

    override fun disconnect(ctx: Env) { runCatching { call(ctx, "amazon.disconnect") } }

    override fun site(ctx: Env): String =
        runCatching { call(ctx, "amazon.status").getString("domain") }.getOrNull()?.takeIf { it.startsWith("music.amazon.") } ?: "music.amazon.com"

    override fun listed(ctx: Env): List<Playlist> = json(ctx, "amazon.playlists").arr.let { all ->
        all.mapNotNull { p -> Playlist(p["id"].str ?: return@mapNotNull null, p["name"].str ?: "", p["count"]?.long?.toInt() ?: -1, imageUrl = BridgeImages.of(p)) }.logged(ctx, this, "playlists", all.size)
    }

    override fun entries(ctx: Env, playlistId: String): List<Track> = json(ctx, "amazon.tracks", playlistId).arr.mapNotNull { toTrack(it) }

    override fun find(ctx: Env, query: String, kind: String?): List<Track> =
        json(ctx, "amazon.search", query, kind?.let { Bundle().apply { putString("kind", it) } }).arr.mapNotNull { toTrack(it) }

    override fun purchasedCount(ctx: Env): Int? = call(ctx, "amazon.purchased").takeIf { it.containsKey("count") }?.getInt("count")

    override fun create(ctx: Env, name: String): String? = json(ctx, "amazon.create", null, Bundle().apply { putString("name", name) })["id"].str
    override fun rename(ctx: Env, playlistId: String, name: String) { call(ctx, "amazon.rename", playlistId, Bundle().apply { putString("name", name) }) }
    override fun delete(ctx: Env, playlistId: String) { call(ctx, "amazon.delete", playlistId) }
    override fun setPublic(ctx: Env, playlistId: String, public: Boolean) { call(ctx, "amazon.visibility", playlistId, Bundle().apply { putBoolean("public", public) }) }

    override fun add(ctx: Env, playlistId: String, tracks: List<Track>): Added {
        val b = call(ctx, "amazon.add", playlistId, Bundle().apply {
            putStringArray("ids", tracks.map { it.id }.toTypedArray())
            putStringArray("titles", tracks.map { it.title }.toTypedArray())
            putBoolean("partial", true)
        })
        return Added(
            b.getStringArray("duplicates").orEmpty().toList(),
            b.getStringArray("refused").orEmpty().toList().zip(b.getStringArray("refusedWhy").orEmpty().toList()).toMap(),
            b.getStringArray("notAdded").orEmpty().toList(), b.getString("notAddedWhy"),
        )
    }

    override fun remove(ctx: Env, playlistId: String, tracks: List<Track>): Removed {
        val b = call(ctx, "amazon.remove", playlistId, Bundle().apply {
            putStringArray("ids", tracks.map { it.id }.toTypedArray())
            putStringArray("entryIds", tracks.map { it.itemId ?: "" }.toTypedArray())
            putBoolean("partial", true)
        })
        return Removed(b.getStringArray("kept")?.toSet() ?: emptySet(), b.getStringArray("left")?.toSet() ?: emptySet(), b.getString("leftWhy"))
    }

    private fun toTrack(j: JsonElement?): Track? {
        val id = j["id"].str ?: return null
        return Track(
            id = id,
            title = j["title"].str ?: return null,
            artists = j["artists"].arr.mapNotNull { it.str },
            album = j["album"].str ?: "",
            durationMs = j["durationMs"].long ?: 0,
            itemId = j["setVideoId"].str,
            kind = when (j["kind"].str) { "album" -> Track.KIND_ALBUM; "artist" -> Track.KIND_ARTIST; else -> "" },
            year = j["year"].long?.toInt() ?: 0,
        )
    }

    private fun json(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): JsonElement? =
        parseJson(call(ctx, method, arg, extras).getString("json") ?: "")

    private fun call(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle {
        if (!BridgePlugin.installed(ctx)) throw ProviderException(ctx.text("ytm_not_installed"))
        val b = try {
            BridgePlugin.call(ctx, method, arg, extras)
        } catch (e: Exception) {
            throw ProviderException("Connector plugin: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("Connector plugin: no answer")
        // A session gone for good is told once ("sign in again"); a signed-in listing that answers ends that.
        com.xlollx.songport.sync.SessionKeepAlive.noticeAnswer(ctx, id, familyName, method, b)
        b.getString("error")?.let { throw ProviderException(named(it)) }
        return b
    }

    companion object {
        /** The sign-in's extras: the store [chosen] in the connect dialog, none when nothing was chosen. */
        fun loginExtras(chosen: String?): Map<String, String> = chosen?.let { mapOf(SITE_EXTRA to it) } ?: emptyMap()

        /**
         * Saved albums and followed artists: built in, or a Bridge app that reports [BridgePlugin.AMAZON_LIBRARY_VERSION]
         * (1.11.0) or more. An older one would read `__albums__` or `__artists__` as a playlist id.
         */
        fun libraryKinds(builtIn: Boolean, version: Int): Boolean = builtIn || version >= BridgePlugin.AMAZON_LIBRARY_VERSION

        const val SERVICE = AmazonAccountProvider.SERVICE
        /** The sign-in's optional extra: the Amazon site (a key of [AmazonSites.SITES]). */
        const val SITE_EXTRA = "site"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.AMAZON_LOGIN"
    }
}
