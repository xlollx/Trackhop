package com.xlollx.songport.server

import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.OAuthProvider
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * OAuth sign-ins through the browser: the page sends the user to the service, which comes back to
 * `<SONGPORT_URL>/callback` with a code (or, for Deezer, a token in the fragment). PKCE as in the app.
 */
/** Google blocked the sign-in because the Gmail is not a Test user of the person's project (the page then offers the Audience page). */
class GoogleTestUserNeeded(message: String) : IllegalStateException(message)

class Auth(private val env: ServerEnv) {
    private class Pending(val providerId: String, val verifier: String, val at: Long, val redirect: String)

    private val pending = ConcurrentHashMap<String, Pending>()
    private val rnd = SecureRandom()

    /** The service's sign-in page for [provider], or null when it signs in with a form (or not at all here). */
    fun begin(provider: MusicProvider, host: String? = null): String? {
        val mode = env.requestedAuth(provider)
        if (mode != AuthMode.BROWSER && mode != AuthMode.LOOPBACK) return null
        val p = provider as? OAuthProvider ?: return null
        val verifier = random(64)
        val base = callbackBase(p, host, env.baseUrl)
        // Inside the iPhone app each service comes back as on Android, on the address it has there.
        val inApp = appRedirect != null && mode == AuthMode.BROWSER
        val redirect = if (inApp) "" else redirectFor(base)
        // Through the relay the state also carries the address the relay forwards the browser to.
        val state = if (redirect == RELAY_URL) encodeState(random(24), "$base/callback") else random(24)
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > TTL_MS }
        pending[state] = Pending(p.id, verifier, now, redirect)
        // Deezer's redirect is its own setting (it must be https); every other service comes back here.
        return if (p is DeezerProvider || inApp) p.authUrl(env, state, challenge(verifier))
        else p.authUrl(env, state, challenge(verifier), redirect)
    }

    /** Completes the sign-in the service came back with; returns the connector signed in. */
    suspend fun complete(params: Map<String, String>): MusicProvider {
        params["error"]?.let {
            val domain = params["state"]?.let { s -> pending[s] }?.providerId?.let { id -> com.xlollx.songport.providers.Providers.byId(id)?.authDomain }
            if (com.xlollx.songport.providers.GoogleSignIn.needsTestUser(domain, it, params["error_description"])) throw GoogleTestUserNeeded(env.text("auth_google_test_users"))
            throw IllegalStateException(params["error_description"] ?: it)
        }
        val state = params["state"]
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > TTL_MS }
        val entry = if (state != null) pending.remove(state) ?: throw IllegalStateException(env.text("auth_state_mismatch"))
        else stateless()
        val provider = com.xlollx.songport.providers.Providers.byId(entry.providerId) ?: throw IllegalStateException("unknown connector ${entry.providerId}")
        val extra = if (provider is DeezerProvider || entry.redirect.isEmpty()) emptyMap() else mapOf(OAuthProvider.PARAM_REDIRECT_URI to entry.redirect)
        provider.completeAuth(env, params + extra, entry.verifier)
        return provider
    }

    /**
     * A sign-in that came back without its state: only Deezer's implicit flow may (Deezer does not
     * always send it back), and only when its sign-in is the one waiting. Any other (a page that
     * makes the browser load /callback with a token of its own while a sign-in waits) is refused:
     * there is no code exchange to make it fail later, as PKCE does for the others.
     */
    private fun stateless(): Pending {
        val open = pending.entries.toList()
        val only = open.singleOrNull() ?: throw IllegalStateException(env.text(if (open.isEmpty()) "auth_no_pending" else "auth_state_mismatch"))
        if (com.xlollx.songport.providers.Providers.byId(only.value.providerId) !is DeezerProvider) throw IllegalStateException(env.text("auth_state_mismatch"))
        return pending.remove(only.key) ?: throw IllegalStateException(env.text("auth_no_pending"))
    }

    private fun random(bytes: Int): String {
        val buf = ByteArray(bytes)
        rnd.nextBytes(buf)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
    }

    companion object {
        private const val TTL_MS = 30 * 60_000L

        /**
         * The iPhone app, which shows these pages in its own window: the app's address that a sign-in comes back on
         * ("songport://callback", as on Android). Null on Docker and Desktop.
         */
        @Volatile var appRedirect: String? = null

        /** The static page on the HTTPS site that forwards a sign-in's answer to the address in its state (docs/oauth-return.html). */
        const val RELAY_URL = "https://trackhop.org/oauth-return"

        /** state = random part, ".", base64url of the callback address the relay forwards to. The random part is what [Auth.complete] checks. */
        fun encodeState(random: String, callbackUrl: String): String =
            random + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(callbackUrl.toByteArray(Charsets.UTF_8))

        /** The callback address inside [state], or null when it has none (a plain random state). */
        fun decodeState(state: String): String? = runCatching {
            String(Base64.getUrlDecoder().decode(state.substringAfter('.', "")), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

        private val HOST = Regex("""^(\[[0-9A-Fa-f:.]+]|[A-Za-z0-9.\-]+)(:\d{1,5})?$""")

        /**
         * Where the user's browser reaches this server, without "/callback": the host of the page it was opened
         * with ([host], the Host header), so a SONGPORT_URL left at an example no longer matters. An https
         * [baseUrl] is kept as it is (behind a reverse proxy the Host header is the inner one).
         */
        fun callbackBase(host: String?, baseUrl: String): String {
            val base = baseUrl.trimEnd('/')
            if (base.startsWith("https://") || host == null || !HOST.matches(host.trim())) return base
            val path = runCatching { java.net.URI(base).rawPath.orEmpty().trimEnd('/') }.getOrDefault("")
            return "http://${host.trim()}$path"
        }

        /**
         * [callbackBase] as [provider] takes it: Spotify refuses the name "localhost" and accepts 127.0.0.1, the
         * same place. The page that shows the address and the sign-in itself both ask here, so they never differ.
         */
        fun callbackBase(provider: MusicProvider, host: String?, baseUrl: String): String {
            val base = callbackBase(host, baseUrl)
            return if (provider.serviceId == com.xlollx.songport.providers.SpotifyProvider.SERVICE) base.replace(LOCALHOST, "http://127.0.0.1") else base
        }

        private val LOCALHOST = Regex("""^http://localhost(?=[:/]|$)""", RegexOption.IGNORE_CASE)

        /** Whether a service that wants https or 127.0.0.1 refuses this address (a plain-http LAN or hostname address). */
        fun needsRelay(base: String): Boolean {
            if (!base.startsWith("http://")) return false
            val h = runCatching { java.net.URI(base).host }.getOrNull()?.lowercase().orEmpty()
            return h != "127.0.0.1" && h != "localhost" && h != "[::1]" && h != "::1"
        }

        /** The redirect address registered with the service: the relay when [base] cannot be one, else [base]/callback. */
        fun redirectFor(base: String): String = if (needsRelay(base)) RELAY_URL else "$base/callback"

        fun challenge(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
