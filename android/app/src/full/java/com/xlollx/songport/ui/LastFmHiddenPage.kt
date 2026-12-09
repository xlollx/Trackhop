package com.xlollx.songport.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import com.xlollx.songport.auth.SafeWebViewClient
import com.xlollx.songport.providers.LastFmWeb
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * A last.fm profile page read in a WebView out of sight (#238, GitHub and F-Droid builds, where
 * [LastFmWeb.enabled]): what [LastFmWeb] falls back on when the site answered its plain request with a
 * browser check. The page opens in last.fm's own browser profile ([LastFmWebJar]) with the account's
 * web session put in its jar for the time of the read and, where kept, the sign-in's User-Agent; its
 * HTML is taken once [LastFmWeb.PageReader]'s `ready` says it is the list (or after [RENDER_MS]); the
 * site's cookies then go back to the account and the jar is cleared, so the account's copy stays the
 * only one. One page at a time; only www.last.fm's `/user/` pages; nothing on the page is touched.
 */
object LastFmHiddenPage {
    private const val LOAD_MS = 25_000L
    private const val RENDER_MS = 15_000L
    private const val POLL_MS = 750L
    private val lock = Mutex()
    @Volatile private var defaultUa: String? = null

    /** This device's WebView User-Agent (cached; null when the engine cannot say). */
    fun userAgent(app: Context): String? = defaultUa ?: runCatching { WebSettings.getDefaultUserAgent(app) }.getOrNull()?.also { defaultUa = it }

    fun reader(app: Context) = LastFmWeb.PageReader { url, cookies, ua, ready ->
        if (!allowed(url) || LastFmWebJar.signingIn) return@PageReader null
        lock.withLock { read(app.applicationContext, url, cookies, ua, ready) }
    }

    /** Only www.last.fm's user pages are opened here. */
    fun allowed(url: String): Boolean = url.startsWith(LastFmWeb.SITE + "/user/")

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun read(app: Context, url: String, cookies: String?, ua: String?, ready: (String) -> Boolean): LastFmWeb.Hidden? {
        val loaded = CompletableDeferred<String?>()
        val web = withContext(Dispatchers.Main) {
            val w = WebView(app)
            LastFmWebJar.ownProfile(w)
            w.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                blockNetworkImage = true
                allowFileAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                ua?.let { userAgentString = it }
            }
            com.xlollx.songport.ytmbridge.BridgeUa.dropAppHeader(w)
            val dm = app.resources.displayMetrics
            w.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
            w.layout(0, 0, dm.widthPixels, dm.heightPixels)
            w.webViewClient = object : SafeWebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && request.url.host?.endsWith("last.fm") != true
                override fun onPageFinished(view: WebView, url: String) { loaded.complete(null) }
                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (req.isForMainFrame) loaded.complete("the page did not load (${err.errorCode})")
                }
                override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, res: WebResourceResponse) {
                    // A check page answers 403 and then runs its script: only a 404 or 429 ends here.
                    if (req.isForMainFrame && (res.statusCode == 404 || res.statusCode == 429)) loaded.complete("the site answered ${res.statusCode}")
                }
            }
            LastFmWebJar.jar().setAcceptCookie(true)
            cookies?.let { LastFmWebJar.put(it) }
            w.loadUrl(url)
            w
        }
        try {
            val failed = withTimeoutOrNull(LOAD_MS) { loaded.await() } ?: if (!loaded.isCompleted) "the page did not load in ${LOAD_MS / 1000}s" else null
            failed?.let { throw java.io.IOException(it) }
            var html = ""
            val deadline = System.currentTimeMillis() + RENDER_MS
            while (true) {
                html = outerHtml(web)
                if (ready(html) || System.currentTimeMillis() > deadline) break
                delay(POLL_MS)
            }
            val jar = if (cookies != null) withContext(Dispatchers.Main) { LastFmWebJar.cookies() }.takeIf { it.isNotEmpty() } else null
            return LastFmWeb.Hidden(html, jar)
        } finally {
            withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                runCatching { web.stopLoading(); web.destroy() }
                if (!LastFmWebJar.signingIn) runCatching { LastFmWebJar.clearSite {} }
            }
        }
    }

    /** The page's HTML as it is now ("" when the script did not answer). */
    private suspend fun outerHtml(web: WebView): String = withContext(Dispatchers.Main) {
        withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { c ->
                web.evaluateJavascript("document.documentElement.outerHTML") { raw ->
                    if (c.isActive) c.resume(runCatching { org.json.JSONArray("[${raw ?: "null"}]").optString(0, "") }.getOrDefault(""))
                }
            }
        } ?: ""
    }
}
