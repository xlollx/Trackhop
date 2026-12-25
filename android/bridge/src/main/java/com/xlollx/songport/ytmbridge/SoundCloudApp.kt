package com.xlollx.songport.ytmbridge

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/*
 * SoundCloud's app side: the session kept with the Keystore, the sign-in's identity and the hidden
 * WebView that renews it. The client and the rules ([SoundCloudWebClient], [SoundCloudBridge],
 * [SoundCloudRenewal]) are shared with Desktop and Docker and take a [SoundCloudHost]; the functions
 * here give them the app's own from a Context.
 */

private val SESSION = WebSession("soundcloud", listOf("soundcloud.com", "secure.soundcloud.com", "api-auth.soundcloud.com", "m.soundcloud.com"))

/** The app's SoundCloud session. */
val SoundCloudBridge.session: WebSession get() = SESSION

private class AppSoundCloud(ctx: Context) : SoundCloudHost {
    private val app = ctx.applicationContext
    override val turn: SessionTurn get() = SESSION.turn
    override fun cookies(): String? = SESSION.cookies(app)
    override fun account(): String? = SESSION.account(app)
    override fun get(key: String): String? = SESSION.get(app, key)
    override fun put(key: String, value: String?) = SESSION.put(app, key, value)
    /** The user agent of the sign-in; a session from before it was kept ran as desktop Chrome. */
    override val userAgent: String get() = SESSION.get(app, "userAgent") ?: BridgeUa.desktop(app)
    override val pageUserAgent: String get() = BridgeUa.desktop(app)
    override fun saveCookies(cookies: String) = SESSION.save(app, cookies, SESSION.account(app))
    override fun openSite(old: String?): SoundCloudRenewal.Page = openPage(app, old)
}

/** The hidden page, replaced in tests (a JVM test has no WebView). */
@Volatile private var openPage: (Context, String?) -> SoundCloudRenewal.Page = { ctx, old -> openHidden(ctx, old) }
var SoundCloudRenewal.hiddenPage: (Context, String?) -> SoundCloudRenewal.Page
    get() = openPage
    set(page) { openPage = page }

fun SoundCloudWebClient(ctx: Context): SoundCloudWebClient = SoundCloudWebClient(AppSoundCloud(ctx))

fun SoundCloudBridge.token(ctx: Context): String? = token(AppSoundCloud(ctx))
fun SoundCloudBridge.tokenAt(ctx: Context): Long? = tokenAt(AppSoundCloud(ctx))
fun SoundCloudBridge.rememberToken(ctx: Context, found: SoundCloudBridge.Found) = rememberToken(AppSoundCloud(ctx), found)
fun SoundCloudBridge.rememberClientId(ctx: Context, url: String) = rememberClientId(AppSoundCloud(ctx), url)
fun SoundCloudRenewal.expiredAt(ctx: Context): String? = expiredAt(AppSoundCloud(ctx))
fun SoundCloudRenewal.keepAlive(ctx: Context): Boolean = keepAlive(AppSoundCloud(ctx))
internal fun SoundCloudRenewal.markExpired(ctx: Context, why: String) = markExpired(AppSoundCloud(ctx), why)
internal fun SoundCloudRenewal.strike(ctx: Context, now: Long = System.currentTimeMillis()) = strike(AppSoundCloud(ctx), now)
internal fun SoundCloudRenewal.renew(ctx: Context, refused: String?, why: String, quiet: Boolean = false, ahead: Boolean = false): Boolean =
    renew(AppSoundCloud(ctx), refused, why, quiet, ahead)

/**
 * The sign-in runs as the WebView itself (its own user agent, no desktop disguise, no scripts):
 * soundcloud.com sits behind DataDome, which blocked the disguised WebView, whose user agent and
 * client hints said desktop Chrome while everything else about it said Android. The API calls
 * afterwards carry the user agent the sign-in ran with, so the two never disagree.
 */
fun SoundCloudBridge.rememberUserAgent(ctx: Context, ua: String?) { SESSION.put(ctx, "userAgent", ua?.takeIf { it.isNotBlank() }) }

/** The account's name, read once after sign-in. Blocking; never on the main thread. */
fun SoundCloudBridge.accountName(ctx: Context): String? = SoundCloudWebClient(ctx).me(refresh = true).second

/**
 * Sign-out: the sites' web storage goes with their cookies (WebSession.clear), so a mobile site
 * that kept its session in localStorage does not sign the next sign-in straight back in.
 */
fun SoundCloudBridge.forgetWebStorage() {
    runCatching {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { android.webkit.WebStorage.getInstance().let { ws -> COOKIE_SITES.forEach(ws::deleteOrigin) } }
        }
    }
}

private const val TIMEOUT_S = 40L
/** After the page has loaded, how long a renewal is waited for before giving up early. */
private const val SETTLE_MS = 12_000L
private const val VIEW_W = 412
private const val VIEW_H = 915

@SuppressLint("SetJavaScriptEnabled")
private fun openHidden(app: Context, old: String?): SoundCloudRenewal.Page {
    if (Looper.myLooper() == Looper.getMainLooper()) return SoundCloudRenewal.Page(null, null, "asked on the main thread")
    val main = Handler(Looper.getMainLooper())
    val latch = CountDownLatch(1)
    val header = AtomicReference<SoundCloudBridge.Found?>(null)
    val problem = AtomicReference<String?>(null)
    val loadedAt = AtomicLong(0)
    val over = AtomicBoolean(false)
    val checked = AtomicBoolean(false)
    val netFailed = AtomicReference<String?>(null)
    var web: WebView? = null
    val cm = CookieManager.getInstance()
    fun jars() = SoundCloudBridge.COOKIE_SITES.associateWith { runCatching { cm.getCookie(it) }.getOrNull() }
    // Each site's token before the page runs: only one the page then changes is a renewal.
    val before = AtomicReference<Map<String, String?>>(emptyMap())

    // Only watched, as at sign-in: the client id and the token the page's API calls carry.
    fun watch(request: WebResourceRequest) {
        DataDome.kindOf(request.url.toString())?.let { kind ->
            if (kind == DataDome.Kind.CHECK) checked.set(true)
            SoundCloudRenewal.dataDomeProblem(kind)?.let { problem.compareAndSet(null, it); latch.countDown() }
        }
        val host = request.url.host
        if (!SoundCloudBridge.isApiHost(host)) return
        runCatching { SoundCloudBridge.rememberClientId(app, request.url.toString()) }
        val auth = request.requestHeaders?.entries?.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value ?: return
        val token = SoundCloudBridge.tokenOfAuthorization(auth) ?: return
        if (token != old && header.compareAndSet(null, SoundCloudBridge.Found(token, "header:$host"))) latch.countDown()
    }
    val workers = WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
        WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)

    main.post {
        try {
            cm.setAcceptCookie(true)
            val w = WebView(app)
            web = w
            w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true }
            cm.setAcceptThirdPartyCookies(w, true)
            // The sign-in's identity: the WebView's own user agent, without the app header, no script.
            BridgeUa.dropAppHeader(w)
            // A page nobody sees still needs a size to lay itself out and start.
            w.measure(View.MeasureSpec.makeMeasureSpec(VIEW_W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(VIEW_H, View.MeasureSpec.EXACTLY))
            w.layout(0, 0, VIEW_W, VIEW_H)
            if (workers) runCatching {
                ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? { watch(request); return null }
                })
            }
            w.webViewClient = object : SafeWebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? { watch(request); return null }
                // "Open in app" and the stores: the page stays where it is.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    SoundCloudBridge.isAppHandoff(request.url.toString())
                override fun onPageFinished(view: WebView, url: String) { loadedAt.compareAndSet(0, System.currentTimeMillis()) }
                // The site answering with an error (5xx, 403…) is no proof the session is gone.
                override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                    if (req.isForMainFrame && resp.statusCode >= 400) { problem.compareAndSet(null, "the page did not load (HTTP ${resp.statusCode})"); latch.countDown() }
                }
                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                    val d = err.description?.toString()
                    if (req.isForMainFrame) { problem.compareAndSet(null, YtmRenewal.didNotLoad(err.errorCode, d, req.url.host ?: "m.soundcloud.com")); latch.countDown() }
                    // The page's own requests to SoundCloud that got no answer: a page that then renews
                    // nothing says the connection failed, not that the site's session is gone.
                    else if (SoundCloudBridge.isApiHost(req.url.host) && NetWords.isNetworkPageError(err.errorCode, d))
                        netFailed.compareAndSet(null, NetWords.pageLoad("a request of the page", req.url.host ?: "api-v2.soundcloud.com", err.errorCode, d))
                }
            }
            before.set(jars().mapValues { (_, jar) -> SoundCloudBridge.oauthToken(jar) })
            w.loadUrl(SoundCloudBridge.MOBILE_SITE + "/")
            // The cookie the page renews has no request to show it: the jar is looked at every second,
            // and a page that has loaded and renewed nothing for a while is given up on.
            main.postDelayed(object : Runnable {
                override fun run() {
                    if (over.get()) return
                    if (SoundCloudRenewal.newToken(null, jars(), old, before.get()) != null) { latch.countDown(); return }
                    val at = loadedAt.get()
                    if (at > 0 && System.currentTimeMillis() - at > SETTLE_MS) { problem.compareAndSet(null, SoundCloudRenewal.settled(checked.get(), netFailed.get())); latch.countDown(); return }
                    main.postDelayed(this, 1_000)
                }
            }, 1_000)
        } catch (e: Exception) {
            problem.compareAndSet(null, e.message ?: e.javaClass.simpleName)
            latch.countDown()
        }
    }
    val inTime = latch.await(TIMEOUT_S, TimeUnit.SECONDS)
    over.set(true)
    val result = AtomicReference<SoundCloudRenewal.Page>()
    val done = CountDownLatch(1)
    main.post {
        try {
            val jars = jars()
            val found = SoundCloudRenewal.newToken(header.get(), jars, old, before.get())
            val why = problem.get() ?: if (!inTime) "no new token within $TIMEOUT_S s" else null
            // DataDome's page means the renewal failed, whatever the jar says.
            val fail = problem.get()?.contains("DataDome") == true
            result.set(SoundCloudRenewal.Page(if (fail) null else found, SoundCloudBridge.mergeCookies(jars.values.toList()), if (fail || found == null) why else null))
        } finally {
            runCatching { web?.stopLoading(); web?.destroy() }
            if (workers) runCatching {
                ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = null
                })
            }
            done.countDown()
        }
    }
    done.await(10, TimeUnit.SECONDS)
    return result.get() ?: SoundCloudRenewal.Page(null, null, "the hidden page did not close in time")
}
