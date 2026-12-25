package com.xlollx.songport.ytmbridge

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The credentials of the Amazon Music web player, taken from the player itself.
 *
 * Since October 2026 the player talks GraphQL to `gql.music.amazon.<tld>`, authenticated by its
 * cookies and a few HTTP headers (CSRF triple, device and session ids). [AmazonClient] rebuilds
 * those from the page configuration; when Amazon refuses them, the ones mirrored here from the real
 * player are used: exactly what the player sends, with no guessing.
 *
 * Two chances to see them, because a player that nobody is looking at does not always start:
 * the sign-in and traffic-capture screens install [HOOK] in their own visible WebView and store
 * whatever it sees, and [player] can also run the player in an offscreen WebView when the stored
 * headers are too old. Nothing leaves the phone: the headers stay in this app, encrypted with the
 * session, and are used only for its own requests.
 */
object AmazonBridge {

    @Volatile private var cached: AmazonPlayer? = null

    fun forget() { cached = null }

    /** True if usable credentials are already at hand, without starting anything. */
    fun ready(ctx: Context): Boolean = AmazonCapture.stored(AppAmazon(ctx)) != null

    fun rememberSkill(ctx: Context, host: String, method: String, headersJson: String, userHash: String, userAgent: String?, pageSawGql: Boolean): Boolean =
        AmazonCapture.rememberSkill(AppAmazon(ctx), host, method, headersJson, userHash, userAgent, pageSawGql)

    /**
     * Stores headers seen in a visible WebView (sign-in, traffic capture). Called from JavaScript,
     * so it accepts whatever arrives and simply ignores anything without a token.
     */
    fun remember(ctx: Context, headersJson: String, userAgent: String?, host: String?) {
        val map = AmazonCapture.headersOf(headersJson) ?: return
        AmazonSession.saveHeaders(ctx.applicationContext, headersJson, userAgent, host)
        cached = AmazonPlayer(map, null, userAgent, System.currentTimeMillis())
    }

    /**
     * Installs the hook into a WebView the user can see (sign-in, traffic capture): a player someone
     * is actually looking at always starts, so this is the surest place to see its headers. Returns
     * true when the script runs by itself at every document start; otherwise the caller must also
     * evaluate [HOOK] in its page callbacks.
     */
    @SuppressLint("AddJavascriptInterface")
    fun install(ctx: Context, web: WebView, onConfig: ((JsonObject) -> Unit)? = null): Boolean {
        val app = ctx.applicationContext
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun headers(json: String, ua: String?, host: String?) { remember(app, json, ua, host) }
            /** The host the player's API calls go to (an EU-side one for a "Rest of Europe" account). */
            @JavascriptInterface
            fun gqlHost(host: String) { AppAmazon(app).let { it.saveGqlHost(host); AmazonCapture.sawGql(it) } }
            /** One of the player's skill API calls (an account left on the older API, issue #35). */
            @JavascriptInterface
            fun skill(host: String, method: String, headers: String, userHash: String, ua: String?, sawGql: Boolean) {
                rememberSkill(app, host, method, headers, userHash, ua, sawGql)
            }
            /** Status of one of the player's own API calls, for the diagnostics log. */
            @JavascriptInterface
            fun status(op: String, code: Int) { AmazonCapture.playerStatus(op, code) }
            /** The configuration: the display name shown on the status screen, and the account's store for the sign-in ([onConfig]). */
            @JavascriptInterface
            fun config(json: String, ua: String?) {
                val j = parseJson(json) as? JsonObject ?: return
                AmazonClient.Config(j).customerName?.takeIf { it.isNotBlank() }?.let { AmazonSession.saveAccount(app, it) }
                onConfig?.invoke(j)
            }
        }, "AmzBridge")
        val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (early) WebViewCompat.addDocumentStartJavaScript(web, HOOK, setOf("*"))
        return early
    }

    /**
     * The player's credentials, from cache or freshly captured; [refresh] always runs the player,
     * which also renews the session cookies in the WebView's jar. Blocking; never on the main thread.
     */
    @Synchronized
    fun player(ctx: Context, domain: String, refresh: Boolean = false): AmazonPlayer {
        if (!refresh) {
            cached?.takeIf { AmazonCapture.fresh(it.at) && it.signedIn }?.let { return it }
            AmazonCapture.stored(AppAmazon(ctx))?.let { cached = it; return it }
        }
        val p = capture(ctx.applicationContext, domain, keep = refresh)
        cached = p
        return p
    }

    /**
     * Runs the player offscreen until it makes a skill API call with its credentials (or a GraphQL
     * one), for [AmazonSkillClient]: what it saw is in [AmazonSession]. Blocking; never on the main thread.
     */
    @Synchronized
    fun skillPlayer(ctx: Context, domain: String) {
        capture(ctx.applicationContext, domain, skill = true)
    }

    // ------------------------------------------------------------------ calls from inside the player

    /** The offscreen player kept open after a refresh, and when it was last used. Main thread only. */
    @Volatile private var page: WebView? = null
    @Volatile private var pageUsed = 0L
    private val results = ConcurrentHashMap<String, CompletableFuture<Pair<Int, String>>>()
    private val ids = AtomicInteger(0)
    private const val PAGE_IDLE_MS = 3 * 60_000L

    /** True while a player page is open to run calls in. */
    val pageOpen: Boolean get() = page != null

    /**
     * Sends one GraphQL request from inside the running player page, as the player itself would:
     * the browser adds the cookies, renews what it renews, and the request carries the headers the
     * player last sent. Used when Amazon accepts the session from the browser but not from our own
     * HTTP client. Opens the player first if it is not running. Blocking; never on the main thread.
     */
    fun gqlInPage(ctx: Context, domain: String, body: String): Pair<Int, String> {
        if (page == null) player(ctx, domain, refresh = true)
        val id = "q" + ids.incrementAndGet()
        val future = CompletableFuture<Pair<Int, String>>()
        results[id] = future
        pageUsed = System.currentTimeMillis()
        val js = "window.__amzCall && window.__amzCall(${JsonPrimitive(id)}, ${JsonPrimitive(body)});"
        Handler(Looper.getMainLooper()).post {
            val w = page
            if (w == null) future.complete(-1 to "the player page is closed") else w.evaluateJavascript(js, null)
        }
        return try {
            future.get(45, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            -1 to "no answer from the player page in 45 s"
        } finally {
            results.remove(id)
            pageUsed = System.currentTimeMillis()
        }
    }

    /** Called from the page with the answer to [gqlInPage]. */
    private fun answer(id: String, status: Int, text: String) { results[id]?.complete(status to text) }

    /** Closes the kept player once nobody has used it for a while. */
    private fun scheduleClose(main: Handler) {
        main.postDelayed({
            val w = page ?: return@postDelayed
            if (System.currentTimeMillis() - pageUsed < PAGE_IDLE_MS) scheduleClose(main)
            else { page = null; runCatching { w.stopLoading(); w.destroy() } }
        }, 60_000L)
    }

    /** Closes the kept player now, when no call is waiting in it: the next one that needs it opens it again. */
    fun releaseIdle() {
        if (page != null) Handler(Looper.getMainLooper()).post {
            val w = page
            if (w != null && results.isEmpty() && System.currentTimeMillis() - pageUsed >= EngineUse.QUIET_MS) { page = null; runCatching { w.stopLoading(); w.destroy() } }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun capture(app: Context, domain: String, keep: Boolean = false, skill: Boolean = false): AmazonPlayer {
        val seen = AmazonCapture(AppAmazon(app), skill)
        var web: WebView? = null
        val main = Handler(Looper.getMainLooper())

        val sink = object {
            @JavascriptInterface
            fun headers(json: String, ua: String?, host: String?) = seen.headers(json, ua, host)
            @JavascriptInterface
            fun config(json: String, ua: String?) = seen.config(json, ua)
            @JavascriptInterface
            fun other(where: String) = seen.other(where)
            @JavascriptInterface
            fun gqlHost(host: String) = seen.gqlHost(host)
            @JavascriptInterface
            fun skill(host: String, method: String, headers: String, userHash: String, ua: String?, sawGql: Boolean) = seen.skill(host, method, headers, userHash, ua, sawGql)
            @JavascriptInterface
            fun page(text: String) = seen.page(text)
            @JavascriptInterface
            fun status(op: String, code: Int) = seen.status(op, code)
            /** The answer to a call made with [gqlInPage]. */
            @JavascriptInterface
            fun result(id: String, status: Int, text: String) { answer(id, status, text) }
        }

        // A kept page from an earlier refresh is replaced by this one.
        main.post { page?.let { old -> page = null; runCatching { old.stopLoading(); old.destroy() } } }

        main.post {
            try {
                CookieManager.getInstance().apply { setAcceptCookie(true); flush() }
                val w = WebView(app)
                web = w
                w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; loadWithOverviewMode = true; useWideViewPort = true }
                CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
                // A window this player is never shown in still needs a size: without a viewport the
                // single page application lays nothing out and makes no calls at all.
                w.measure(View.MeasureSpec.makeMeasureSpec(VIEW_W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(VIEW_H, View.MeasureSpec.EXACTLY))
                w.layout(0, 0, VIEW_W, VIEW_H)
                // Desktop Chrome, as in the traffic capture, whose player Amazon accepts on this session.
                BridgeUa.apply(app, w)
                w.addJavascriptInterface(sink, "AmzBridge")
                val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                if (early) WebViewCompat.addDocumentStartJavaScript(w, HOOK, setOf("*"))
                w.webViewClient = object : SafeWebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        if (!early) view.evaluateJavascript(HOOK, null)
                        seen.at(url ?: "")
                    }
                    override fun onPageFinished(view: WebView, url: String) {
                        seen.at(url)
                        if (!early) view.evaluateJavascript(HOOK, null)
                        view.evaluateJavascript(CONFIG, null)
                    }
                    override fun onReceivedError(view: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                        if (!req.isForMainFrame) return
                        val d = err.description?.toString()
                        if (NetWords.isNetworkPageError(err.errorCode, d) && !seen.usable) seen.network(NetWords.pageLoad("the Amazon Music player", req.url.host ?: domain, err.errorCode, d))
                        else seen.failed("page error ${err.errorCode}")
                    }
                }
                w.loadUrl("https://${AmazonSession.headersHost(app) ?: domain}/")
                // The configuration is worth asking for even if the page never reports itself finished.
                listOf(5_000L, 12_000L, 25_000L, 40_000L).forEach { at ->
                    main.postDelayed({ runCatching { web?.evaluateJavascript(CONFIG, null) } }, at)
                }
            } catch (e: Exception) {
                seen.failed(e.message ?: e.javaClass.simpleName, over = true)
            }
        }
        seen.await(50)
        val usable = seen.usable
        main.post {
            if (keep && usable && web != null) {
                page = web
                pageUsed = System.currentTimeMillis()
                scheduleClose(main)
            } else runCatching { web?.stopLoading(); web?.destroy() }
        }

        return seen.player()
    }

    private const val VIEW_W = 1280
    private const val VIEW_H = 2000

    /** What runs in the player's page, shared with Desktop and Docker. */
    val HOOK: String get() = AmazonScripts.HOOK
    val CONFIG: String get() = AmazonScripts.CONFIG
}
