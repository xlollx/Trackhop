package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.AppleWebPlayerProvider
import com.xlollx.songport.ytmbridge.AppleWebClient
import com.xlollx.songport.ytmbridge.BridgeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Apple Music through its web player, on Desktop and Docker: the app's own code for the calls
 * ([AppleWebPlayerProvider]) and for the two tokens ([AppleWebClient], compiled from :bridge). The
 * session is the player's `media-user-token` cookie, read once after a sign-in in the browser
 * ([EngineSessions]) or pasted; nothing else of the Apple Account is kept here. Refused, it is renewed
 * by opening music.apple.com again in the browser's profile, as the app does in its hidden page.
 * Unofficial: Apple's terms do not allow it and it can stop working when the player changes.
 */
class AppleWebServerProvider(slot: String = "") : AppleWebPlayerProvider(slot), CookieConnector {
    override val displayName = "Apple Music (web)"
    override val noteName = "provider_note_apple_web"
    /** Another account: its own session, kv file and browser profile (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val cookieSite = "music.apple.com"
    override val cookieExample = "${AppleWebClient.USER_COOKIE}=…"

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun canRead(ctx: Env, playlistId: String): Boolean = isConnected(ctx)

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: Apple must name the account's storefront. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val kept = session(pasted) ?: throw ProviderException(ctx.text("apple_web_no_session"))
        val extra = browser?.extra().orEmpty()
        val me = withContext(Dispatchers.IO) {
            val client = AppleWebClient(ServerWebHost(ctx, id, cache(ctx), Tokens(accessToken = kept, extra = extra))) { if (BrowserEngine.place?.phone == true) fromPlayer(ctx) else null } // On a phone the sign-in takes it from the player, as Android's.
            try { client.me(client.userToken()!!) } catch (e: BridgeException) { throw ProviderException("$displayName: ${e.message}", e) }
        }
        if (me.code == 401) throw ProviderException(ctx.text("apple_web_signed_out"))
        // An Apple Account without the subscription has no library to read or write.
        if (me.code == 403) throw ProviderException(ctx.text("apple_subscription_needed", displayName, "HTTP 403"))
        if (me.code !in 200..299) throw ProviderException("$displayName: HTTP ${me.code}", code = me.code)
        ctx.tokens.set(id, Tokens(accessToken = kept, userName = displayName, extra = extra + listOfNotNull(me.storefront?.let { "storefront" to it })))
    }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        cache(ctx).clear()
        BrowserEngine.forget(ctx.dataDir, id)
    }

    override fun developerToken(ctx: Env): String = try {
        AppleWebClient(ServerWebHost(ctx, id, cache(ctx))) { fromPlayer(ctx) }.developerToken()
    } catch (e: BridgeException) { throw ProviderException("$displayName: ${e.message}", e) }

    override fun userToken(ctx: Env): String? = AppleWebClient.userToken(ctx.tokens.get(id)?.accessToken)

    override fun browserHeaders(ctx: Env): Map<String, String> = BrowserIdentity.headers(ctx.tokens.get(id)?.extra)

    /** Two calls refused together open the page once: the second finds the token the first one left. */
    override fun renewUserToken(ctx: Env, refused: String): Boolean = synchronized(RENEWALS.getOrPut(ServerWebHost.scope(ctx, id)) { Any() }) {
        val now = userToken(ctx) ?: return false
        if (now != refused) return true
        val fresh = EngineSessions.renewCookies(ctx, id, WebSites.of(SERVICE)!!, null) ?: return false
        if (AppleWebClient.userToken(fresh) == refused) return false
        val t = ctx.tokens.get(id) ?: return false
        ctx.tokens.set(id, t.copy(accessToken = fresh))
        true
    }

    /** The player's own calls carry the developer token: its page opened in the browser, where there is one. */
    private fun fromPlayer(ctx: Env): String? = if (!EngineSessions.maySeed(ctx, id)) null else runCatching {
        EngineSessions.visit(ctx, id, WebSites.of(SERVICE)!!, null, 25_000) { _, _, e ->
            if (e.method != "Network.requestWillBeSent") return@visit null
            val r = e.params.obj("request") ?: return@visit null
            val host = runCatching { java.net.URI(r.text("url").orEmpty()).host }.getOrNull() ?: return@visit null
            if (host != "music.apple.com" && !host.endsWith(".music.apple.com")) null
            else AppleWebClient.developerTokenIn(EngineSessions.headers(r).entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value)
        }
    }.onFailure { ctx.log("browser", "$id: the player's page did not run (${EngineSessions.plain(it)})") }.getOrNull()

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("apple_web", slot))

    companion object {
        const val SERVICE = AppleWebPlayerProvider.SERVICE
        private val DOMAINS = listOf("apple.com")
        private val RENEWALS = java.util.concurrent.ConcurrentHashMap<String, Any>()
        /** The token alone, as the cookie list of the developer tools gives it. */
        private val BARE = Regex("[A-Za-z0-9._+/%=-]{60,4000}")

        /** What is kept of [pasted]: the player's own cookie and nothing else, whatever else of the Apple Account came with it. */
        fun session(pasted: String): String? {
            val text = pasted.trim()
            if (BARE.matches(text) && !text.startsWith(AppleWebClient.USER_COOKIE)) return "${AppleWebClient.USER_COOKIE}=$text"
            val all = pastedCookies(pasted, DOMAINS, AppleWebClient.USER_COOKIE) ?: return null
            return "${AppleWebClient.USER_COOKIE}=${com.xlollx.songport.ytmbridge.WebHost.cookieValue(all, AppleWebClient.USER_COOKIE)}"
        }
    }
}
