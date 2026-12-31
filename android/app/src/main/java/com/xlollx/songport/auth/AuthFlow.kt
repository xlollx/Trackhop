package com.xlollx.songport.auth

import com.xlollx.songport.providers.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.R
import com.xlollx.songport.providers.OAuthProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.UnknownHostException

/**
 * Login OAuth: apre il browser (Custom Tab) sull'URL di autorizzazione del servizio e
 * conserva verifier/state in attesa del redirect (gestito da AuthCallbackActivity).
 * Lo stato e' su disco perche' il processo puo' essere ucciso mentre il browser e' aperto.
 */
object AuthFlow {
    const val REDIRECT_URI = "songport://callback"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("auth_pending", Context.MODE_PRIVATE)

    fun start(ctx: Context, provider: MusicProvider) {
        // A service the user made signs in on its own site, on a screen of the builds that have them.
        val own = if (com.xlollx.songport.diy.DiyServices.isDiy(provider.id)) com.xlollx.songport.ui.DiyEntries.signIn(ctx, provider.id) else null
        if (own != null) ctx.startActivity(own.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else provider.startAuth(ctx)
    }

    /** Avvia un flusso OAuth nel browser (Custom Tab) conservando verifier e state. */
    fun startBrowserFlow(ctx: Context, provider: MusicProvider) {
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        prefs(ctx).edit()
            .putString("provider", provider.id)
            .putString("verifier", verifier)
            .putString("state", state)
            .putLong("at", System.currentTimeMillis())
            .apply()
        val url = (provider as OAuthProvider).authUrl(ctx, state, Pkce.challenge(verifier))
        if (provider.loginInApp) {
            // The service's sign-in page inside the app: "Continue with Facebook" stays on the page
            // instead of being handed to the Facebook app (see WebAuthActivity).
            ctx.startActivity(
                Intent(ctx, WebAuthActivity::class.java)
                    .putExtra(WebAuthActivity.EXTRA_URL, url)
                    .putExtra(WebAuthActivity.EXTRA_SERVICE, provider.displayName)
                    // A code flow (PKCE) comes back from a browser as well; Deezer's implicit token only from this page.
                    .putExtra(WebAuthActivity.EXTRA_BROWSER, provider !is DeezerProvider)
                    // An account not signed in starts without the cookies an earlier sign-in left (#8).
                    .putExtra(WebAuthActivity.EXTRA_FRESH, !provider.isConnected(ctx))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        openInBrowser(ctx, url, provider.displayName)
    }

    /**
     * The sign-in page in the phone's browser (a Custom Tab), from any context: started from the
     * application context it needs FLAG_ACTIVITY_NEW_TASK, or Android stops the app (1.5.9, TIDAL).
     * No Custom Tab browser: any browser; no browser at all: the page inside the app.
     */
    fun openInBrowser(ctx: Context, url: String, service: String) {
        val uri = Uri.parse(url)
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { tab.launchUrl(ctx, uri); return } catch (_: android.content.ActivityNotFoundException) {}
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: android.content.ActivityNotFoundException) {}
        ctx.startActivity(
            Intent(ctx, WebAuthActivity::class.java)
                .putExtra(WebAuthActivity.EXTRA_URL, url)
                .putExtra(WebAuthActivity.EXTRA_SERVICE, service)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Flusso OAuth con redirect su loopback (client "installed app" di Google): apre una porta
     * su 127.0.0.1, manda il browser li' e attende il codice. Serve perche' un client Desktop
     * non accetta schemi personalizzati, e permette all'utente di usare le proprie credenziali
     * Google senza che il redirect sia cablato nel manifest.
     */
    fun startLoopbackFlow(scope: CoroutineScope, ctx: Context, provider: OAuthProvider) {
        // A sign-in started again (the browser tab closed by mistake, Connect tapped twice): the earlier
        // one ends now, its port closed, instead of speaking up minutes later with "time is up".
        loopbackServer?.close()
        loopbackJob?.cancel()
        lateinit var self: Job
        self = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val server = try {
                val app = ctx.getString(R.string.app_name)
                LoopbackServer.open(LoopbackServer.Texts(
                    ctx.getString(R.string.loopback_done_title), ctx.getString(R.string.loopback_done_text, app),
                    ctx.getString(R.string.loopback_failed_title), ctx.getString(R.string.loopback_failed_text, app),
                ))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                AuthEvents.post(ctx.getString(R.string.auth_failed, e.message ?: e.javaClass.simpleName))
                return@launch
            }
            if (!isActive) { server.close(); return@launch }
            loopbackServer = server
            try {
                val verifier = Pkce.verifier()
                val state = Pkce.state()
                val url = provider.authUrl(ctx, state, Pkce.challenge(verifier), server.redirectUri)
                val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
                tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { tab.launchUrl(ctx, Uri.parse(url)) } catch (_: android.content.ActivityNotFoundException) {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

                if (isGoogle(provider)) { googleAudience = audienceOf(ctx, provider); googleWaitingSince = System.currentTimeMillis(); googleHinted = false }
                val params = try { server.awaitRedirect(state) } finally { if (loopbackJob === self) googleWaitingSince = 0 }
                // Ended by a newer sign-in while it waited: that one speaks, this one says nothing.
                ensureActive()
                // Il browser ha ricevuto il redirect: prima di parlare con Google riportiamo l'app in primo
                // piano. In secondo piano, con risparmio dati o batteria attivi, Android nega la rete e il
                // DNS fallisce con "Unable to resolve host".
                if (params.isNotEmpty()) {
                    runCatching {
                        ctx.startActivity(
                            Intent(ctx, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_ACCOUNTS)
                            }
                        )
                    }
                }
                var action: String? = null
                val message = try {
                    when {
                        // Google's "Access blocked" page is its own: the browser never comes back, so a Google sign-in with the person's own key that times out gets the hint too.
                        params.isEmpty() && isGoogle(provider) && googleHinted -> ctx.getString(R.string.auth_failed, ctx.getString(R.string.auth_timeout))
                        params.isEmpty() && isGoogle(provider) -> { action = audienceOf(ctx, provider); ctx.getString(R.string.auth_google_timeout_hint) }
                        params.isEmpty() -> ctx.getString(R.string.auth_failed, ctx.getString(R.string.auth_timeout))
                        params["error"] != null && needsTestUser(provider, params["error"], params["error_description"]) -> { action = audienceOf(ctx, provider); ctx.getString(R.string.auth_google_test_users) }
                        params["error"] != null ->
                            ctx.getString(R.string.auth_failed, params["error_description"] ?: params["error"]!!)
                        else -> {
                            retryOnDns {
                                provider.completeAuth(
                                    ctx,
                                    params + mapOf(OAuthProvider.PARAM_REDIRECT_URI to server.redirectUri),
                                    verifier,
                                )
                            }
                            ctx.getString(R.string.auth_done, provider.displayName)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    ctx.getString(R.string.auth_failed, friendlyError(ctx, provider, e.message))
                }
                AuthEvents.post(message, action)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                // Never out of the coroutine: an exception here would close the whole app.
                AuthEvents.post(ctx.getString(R.string.auth_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                server.close()
            }
        }
        loopbackJob = self
        self.start()
    }

    /** The sign-in on the loopback that waits now, and its port: ended when another starts. */
    @Volatile private var loopbackJob: Job? = null
    @Volatile private var loopbackServer: LoopbackServer? = null

    /**
     * Traduce gli errori criptici dei servizi in una frase che dice cosa fare. Il caso tipico e'
     * Spotify: un'app in modalita' sviluppo accetta 5 utenti, chi non e' nell'elenco riceve un
     * generico access_denied e non capisce perche'.
     */
    /** Il DNS puo' fallire per qualche secondo mentre l'app torna in primo piano: riproviamo. */
    private suspend fun <T> retryOnDns(times: Int = 4, block: suspend () -> T): T {
        var last: Exception? = null
        repeat(times) { i ->
            try {
                return block()
            } catch (e: UnknownHostException) {
                last = e
                delay(1000L * (i + 1))
            }
        }
        throw last!!
    }

    const val GOOGLE_AUDIENCE_URL = com.xlollx.songport.providers.GoogleSignIn.AUDIENCE_URL

    // A Google sign-in waiting for the browser: since when (0 = none), and whether the hint was shown.
    @Volatile private var googleWaitingSince = 0L
    @Volatile private var googleHinted = false
    @Volatile private var googleAudience = GOOGLE_AUDIENCE_URL

    /** The Audience page of the project the person's own client belongs to. */
    private fun audienceOf(ctx: Context, provider: MusicProvider): String =
        com.xlollx.songport.providers.GoogleSignIn.let { g -> g.chooseAccount(g.audienceUrl(com.xlollx.songport.data.Store.get(ctx).data.settings.clientIds[provider.serviceId])) }

    /**
     * Back in the app while a Google sign-in still waits: Google's "Access blocked" page never sends
     * the browser back, so the hint about Test users (with the button to the Audience page) is shown
     * now, once, instead of when the wait ends minutes later. The wait goes on: a sign-in finished
     * after this still connects.
     */
    fun onAppResumed(ctx: Context) {
        val since = googleWaitingSince
        if (since == 0L || googleHinted || System.currentTimeMillis() - since < 5_000) return
        googleHinted = true
        AuthEvents.post(ctx.getString(R.string.auth_google_timeout_hint), googleAudience)
    }

    private fun isGoogle(provider: MusicProvider) = provider.authDomain == com.xlollx.songport.providers.GoogleSignIn.DOMAIN

    private fun needsTestUser(provider: MusicProvider, error: String?, description: String?): Boolean =
        com.xlollx.songport.providers.GoogleSignIn.needsTestUser(provider.authDomain, error, description)

    fun friendlyError(ctx: Context, provider: MusicProvider, raw: String?): String {
        val text = raw.orEmpty()
        if (needsTestUser(provider, null, text)) return ctx.getString(R.string.auth_google_test_users)
        // No internet at all, or a service too slow to answer: plain words (the line itself is in the log).
        val net = com.xlollx.songport.net.NetError.messageKind(text)
        if (net != com.xlollx.songport.net.NetError.Kind.NONE && com.xlollx.songport.net.Connectivity.isOffline) return ctx.getString(R.string.net_offline)
        if (net == com.xlollx.songport.net.NetError.Kind.TIMEOUT) return ctx.getString(R.string.net_timeout)
        if (text.contains("Unable to resolve host", true) || text.contains("UnknownHost", true)) {
            return ctx.getString(R.string.error_network)
        }
        val notRegistered = text.contains("not registered", true) ||
            text.contains("access_denied", true) ||
            text.contains("User not registered", true)
        if (notRegistered && provider.setupGuide != null && !provider.usesOwnCredentials(ctx)) {
            return ctx.getString(R.string.error_dev_mode_limit, provider.displayName)
        }
        return text.ifBlank { ctx.getString(R.string.error_generic) }
    }

    /**
     * The redirect the in-app sign-in page ([WebAuthActivity], not reachable by other apps) saw last:
     * the one callback that may come back without its state (Deezer's implicit flow does not always
     * send it back). Kept in this process only.
     */
    @Volatile private var inAppRedirect: String? = null

    /** Called by [WebAuthActivity] with the redirect its own page reached, before handing it on. */
    fun fromInAppPage(uri: Uri) { inAppRedirect = uri.toString() }

    /** How long a sign-in started waits for its redirect: after that, a callback finds nothing to complete. */
    const val PENDING_MS = 15 * 60_000L

    /** What to do with a callback, from what is waiting. */
    internal enum class Verdict { OK, NONE_PENDING, STATE_MISMATCH }

    /**
     * A callback is taken only for a sign-in that waits ([pendingAt], within [PENDING_MS]) and with
     * its state ([gotState] equal to [expectedState]). Without a state only when it came from the
     * in-app page ([fromInApp]): any app can open songport://callback, and an implicit token has no
     * code exchange to make it fail later, as PKCE does for the others.
     */
    internal fun verdict(expectedState: String, gotState: String?, pendingAt: Long, now: Long, fromInApp: Boolean): Verdict = when {
        pendingAt <= 0 || now - pendingAt > PENDING_MS || now < pendingAt - 60_000 -> Verdict.NONE_PENDING
        gotState == null -> if (fromInApp) Verdict.OK else Verdict.STATE_MISMATCH
        expectedState.isEmpty() || gotState != expectedState -> Verdict.STATE_MISMATCH
        else -> Verdict.OK
    }

    /** Completa il login a partire dall'URI di redirect. Ritorna il provider collegato. */
    suspend fun complete(ctx: Context, uri: Uri): MusicProvider {
        val p = prefs(ctx)
        val fromInApp = inAppRedirect == uri.toString()
        inAppRedirect = null
        val providerId = p.getString("provider", null) ?: throw AuthException(ctx.getString(com.xlollx.songport.R.string.auth_no_pending))
        val verifier = p.getString("verifier", "") ?: ""
        val expectedState = p.getString("state", "") ?: ""
        val at = p.getLong("at", 0L)
        val provider = Providers.byId(providerId) ?: run { p.edit().clear().apply(); throw AuthException("unknown provider $providerId") }

        // Parametri sia nella query (?code=...) sia nel fragment (#access_token=..., flusso implicito Deezer).
        val params = HashMap<String, String>()
        uri.queryParameterNames.forEach { k -> uri.getQueryParameter(k)?.let { params[k] = it } }
        uri.fragment?.split("&")?.forEach { kv ->
            val i = kv.indexOf('=')
            if (i > 0) params[Uri.decode(kv.substring(0, i))] = Uri.decode(kv.substring(i + 1))
        }

        when (verdict(expectedState, params["state"], at, System.currentTimeMillis(), fromInApp)) {
            Verdict.NONE_PENDING -> {
                p.edit().clear().apply()
                throw AuthException(ctx.getString(com.xlollx.songport.R.string.auth_no_pending))
            }
            // Not this sign-in's: refused, and the one that waits goes on (its own redirect may still come).
            Verdict.STATE_MISMATCH -> throw AuthException(ctx.getString(com.xlollx.songport.R.string.auth_state_mismatch))
            Verdict.OK -> {}
        }
        // This sign-in's answer, whatever it says: the wait is over.
        p.edit().clear().apply()
        params["error"]?.let { err ->
            throw AuthException(friendlyError(ctx, provider, params["error_description"] ?: err))
        }
        provider.completeAuth(ctx, params, verifier)
        return provider
    }
}

class AuthException(message: String) : Exception(message)
