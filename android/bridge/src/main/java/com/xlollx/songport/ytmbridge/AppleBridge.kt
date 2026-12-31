package com.xlollx.songport.ytmbridge

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * Apple Music through the web player session, without an Apple Developer Program membership.
 *
 * Two tokens are needed by the MusicKit API: a developer token and a music user token. The web
 * player at music.apple.com ships Apple's own developer token inside its JavaScript, and after the
 * user signs in it keeps the music user token in the `media-user-token` cookie. The Bridge reads
 * both and hands them to Trackhop, which then uses its normal Apple Music code. How they are read is
 * [AppleWebClient]'s, shared with Desktop and Docker; here is the app's side of it, the WebView.
 */
object AppleBridge {
    /** The service's name in its sessions' storage and in the WebView profiles of its extra accounts. */
    const val PROFILE = "apple"
    val session = WebSession(PROFILE, listOf("music.apple.com", "idmsa.apple.com", "apple.com"))
    const val HOME = AppleWebClient.HOME

    /** The session of one account: the primary's, or an extra slot's own (see [Slots]). */
    fun session(slot: String): WebSession = session.forSlot(slot)
    const val API = "https://api.music.apple.com"
    /** The player's own backend: the only one that takes the player's token. */
    const val AMP = AppleWebClient.AMP

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    fun signedIn(cookies: String?): Boolean = userToken(cookies) != null

    /** The app's side of [AppleWebClient]: the WebView sign-in in [session]. */
    private fun client(ctx: Context, slot: String): AppleWebClient {
        val sess = session(slot)
        val turn = sess.turn.now
        return AppleWebClient(object : WebHost {
            override fun cookies(): String? = sess.cookies(ctx)
            override fun account(): String? = sess.account(ctx)
            override fun get(key: String): String? = sess.get(ctx, key)
            /** Nothing for a session signed out meanwhile. */
            override fun put(key: String, value: String?) { sess.turn.during(turn) { sess.put(ctx, key, value) } }
            override val userAgent: String get() = UA
            override val slot: String get() = sess.slot
            override fun renewSession(refused: String?): Boolean = renewal.renew(ctx, sess.slot, refused)
        }) { viaWebView(ctx, slot) }
    }

    /**
     * The music user token renewed without the person when Apple refuses it (401): music.apple.com,
     * opened hidden in the account's profile, renews its `media-user-token` cookie from the Apple
     * ID session the sign-in left; the jar, read every second, then holds another one, which is kept
     * with the jar as the sign-in keeps it. Nothing is cleared.
     */
    val renewal = SessionRenewal(
        service = "apple",
        session = { session(it) },
        tokenKey = USER_TOKEN,
        labels = mapOf(USER_TOKEN to "user token"),
        stored = { ctx, s -> mapOf(USER_TOKEN to userToken(s.cookies(ctx))) },
        keep = { ctx, s, v -> v[JAR]?.let { s.save(ctx, it, s.account(ctx)) } },
    ) { slot ->
        HiddenSessionPage.Spec(
            profile = PROFILE, slot = slot, url = HOME, desktop = false, cookieSite = "https://music.apple.com",
            fromCookies = { jar -> userToken(jar)?.let { mapOf(USER_TOKEN to it, JAR to jar!!) } },
        )
    }
    private const val USER_TOKEN = "userToken"
    private const val JAR = "jar"

    /** The music user token, URL-decoded when the cookie stores it encoded. */
    fun userToken(cookies: String?): String? = AppleWebClient.userToken(cookies)

    /** Apple's web developer token ([AppleWebClient.developerToken]). */
    @Synchronized
    fun developerToken(ctx: Context, slot: String = Slots.PRIMARY): String = client(ctx, slot).developerToken()

    private const val TOKEN_JS = "(function(){try{return MusicKit.getInstance().developerToken||''}catch(e){return ''}})()"

    /**
     * Loads music.apple.com in an off-screen WebView on the main thread and waits, at most 25 s, for
     * the token to show up: in the `Authorization` header of a call the player makes, or in MusicKit's
     * instance. Gives up at once when the main thread is busy (a caller blocking it would deadlock).
     */
    private fun viaWebView(ctx: Context, slot: String): String? {
        val app = ctx.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (android.os.Looper.getMainLooper().isCurrentThread) return null
        val started = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.CountDownLatch(1)
        val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
        var web: android.webkit.WebView? = null
        fun offer(raw: String?) {
            val tok = AppleWebClient.developerTokenIn(raw) ?: return
            if (found.compareAndSet(null, tok)) done.countDown()
        }
        main.post {
            runCatching {
                val w = android.webkit.WebView(app)
                web = w
                // An extra account's player runs in that account's profile: set before anything loads.
                Slots.apply(w, PROFILE, slot)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.webViewClient = object : SafeWebViewClient() {
                    override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                        if (request.url.host?.endsWith("music.apple.com") == true) offer(request.requestHeaders?.get("Authorization"))
                        return null
                    }
                    override fun onPageFinished(view: android.webkit.WebView, url: String) { poll(view, 0) }
                    // The page did not load (no internet, the connection just back): no token will come, no use waiting 25 s.
                    override fun onReceivedError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                        if (request.isForMainFrame && NetWords.isNetworkPageError(err.errorCode, err.description?.toString())) done.countDown()
                    }
                    private fun poll(view: android.webkit.WebView, n: Int) {
                        if (found.get() != null || n > 20) return
                        view.evaluateJavascript(TOKEN_JS) { v -> offer(v); if (found.get() == null) main.postDelayed({ poll(view, n + 1) }, 1000) }
                    }
                }
                w.loadUrl(HOME)
            }.onFailure { done.countDown() }
            started.countDown()
        }
        if (!started.await(3, TimeUnit.SECONDS)) return null
        done.await(25, TimeUnit.SECONDS)
        main.post { runCatching { web?.stopLoading(); web?.destroy() } }
        return found.get()
    }

    /** Keeps a developer token seen in the player: from the login screen's own WebView. */
    fun rememberDeveloperToken(ctx: Context, jwt: String?, slot: String = Slots.PRIMARY): Boolean = client(ctx, slot).remember(jwt)

    const val EXPIRED = AppleWebClient.EXPIRED

    /**
     * Trackhop's keep-alive: one signed-in call (the account's storefront) with the stored user
     * token; refused (401), the token is renewed in a hidden page ([renewal]) and the call made
     * again. Throws [EXPIRED] when Apple refuses the session and no renewal works.
     */
    fun keepAlive(ctx: Context, slot: String = Slots.PRIMARY) = client(ctx, slot).keepAlive()

    /** Storefront of the signed-in account (it, de, us...), fetched once. */
    fun storefront(ctx: Context, slot: String = Slots.PRIMARY): String? = client(ctx, slot).storefront()
}
