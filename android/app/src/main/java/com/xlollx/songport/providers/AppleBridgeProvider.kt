package com.xlollx.songport.providers

import android.content.Context
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.android
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.model.ProviderException

/**
 * Apple Music through the companion app "Trackhop Bridge": the user signs in with their Apple ID on
 * music.apple.com inside the Bridge, no Apple Developer Program needed. The Bridge hands over the
 * web player's developer token and the music user token, and everything else is [AppleWebPlayerProvider]'s
 * (shared with Desktop and Docker) and the normal [AppleMusicProvider] code.
 *
 * Not an official route: those tokens belong to the web player. The Bridge shows the notice before
 * sign-in. The official path with your own developer token stays available as [AppleMusicProvider].
 */
class AppleBridgeProvider(slot: String = "") : AppleWebPlayerProvider(slot), WebAccounts.Connector, StartsOver {
    override val displayName = if (BridgePlugin.builtIn) "Apple Music (web)" else "Apple Music (plugin)"
    /** Another account: where the WebView keeps profiles apart and the connectors take a slot (see [WebAccounts]). */
    override val supportsMultipleAccounts: Boolean get() = WebAccounts.allowed(STATUS)
    override val statusMethod: String get() = STATUS
    /** An extra account of a web connector is new: said so, as the other new connectors are. */
    override val beta: Boolean get() = slot.isNotEmpty()
    override val pluginBased = true
    override val installUrl = BridgePlugin.installUrl
    override val notConfiguredName: String? = "bridge_needed_hint"

    // Tokens come from the Bridge; cached briefly so a playlist listing does not call it per request.
    @Volatile private var cache: Pair<Long, Bundle>? = null

    private fun tokens(ctx: Env): Bundle {
        val now = System.currentTimeMillis()
        cache?.let { (at, b) -> if (now - at < 5 * 60_000) return b }
        // Built in, the Bridge may fetch the token from the player, even through a WebView on the
        // main thread: the callers read tokens off the main thread (see api and amp).
        if (android.os.Looper.getMainLooper().isCurrentThread) throw ProviderException("$displayName: tokens are read off the main thread")
        val b = call(ctx, "apple.tokens")
        cache = now to b
        return b
    }

    /** Asks the Bridge to renew the refused user token from the player's own session (`apple.renew`); an older Bridge cannot. */
    override fun renewUserToken(ctx: Env, refused: String): Boolean {
        val renewed = runCatching { call(ctx, "apple.renew", refused).getBoolean("renewed", false) }.getOrDefault(false)
        if (renewed) cache = null
        return renewed
    }

    // The Bridge's own reason (not signed in, token not found) is more useful than "no developer token".
    override fun developerToken(ctx: Env): String =
        runCatching { tokens(ctx) }.getOrElse { throw ProviderException(it.message ?: "$displayName: no tokens") }.getString("developerToken") ?: ""
    override fun userToken(ctx: Env): String? = runCatching { tokens(ctx).getString("userToken") }.getOrNull()
    // The storefront goes into URLs built on the caller's thread: the cache a token read filled
    // serves it there; failing that, the default one, rather than a network call on the main thread.
    override fun storefront(ctx: Env): String =
        cache?.second?.getString("storefront") ?: runCatching { tokens(ctx).getString("storefront") }.getOrNull() ?: super.storefront(ctx)

    override fun isConfigured(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "apple.status").containsKey("connected") }.getOrDefault(false)
    override fun isConnected(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "apple.status").getBoolean("connected", false) }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, "apple.status").getString("account") }.getOrNull()
    override fun canRead(ctx: Env, playlistId: String): Boolean = isConnected(ctx)

    override fun startAuth(ctx: Env) {
        val pkg = BridgePlugin.packageName(ctx)
        if (pkg == null) {
            installUrl?.let { ctx.android.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        BridgePlugin.startLogin(ctx, LOGIN_ACTION, slot)
    }

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the Bridge completes the login itself */ }
    override fun disconnect(ctx: Env) { cache = null; runCatching { call(ctx, "apple.disconnect") } }

    // Start over: the Bridge forgets the session and the sites' data; an older one only signs out.
    override fun startOver(ctx: Env) { cache = null; runCatching { call(ctx, "apple.reset") }.onFailure { disconnect(ctx) } }
    private fun call(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle {
        if (!BridgePlugin.installed(ctx)) throw ProviderException(ctx.text("ytm_not_installed"))
        val b = try {
            BridgePlugin.call(ctx, method, arg, extras, slot)
        } catch (e: Exception) {
            throw ProviderException("Connector plugin: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("Connector plugin: no answer")
        b.getString("error")?.let { throw ProviderException("$displayName: $it") }
        return b
    }

    companion object {
        const val SERVICE = AppleWebPlayerProvider.SERVICE
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.APPLE_LOGIN"
        /** The status call of this service, which says whether the connectors take extra accounts. */
        const val STATUS = "apple.status"
    }
}
