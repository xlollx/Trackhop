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
 * only one. One page at a time; only www.last.fm's `/user/`, `/music/` and `/search/` pages.
 *
 * Writes (#2310, the site refusing the app's own requests with 406): the loved page opens the same
 * way and the love/unlove calls go out from it as its own script sends them (a same-origin fetch()
 * with the page's CSRF token: a real browser's request), one at a time ([writer]).
 */
object LastFmHiddenPage {
    private const val LOAD_MS = 25_000L
    private const val RENDER_MS = 15_000L
    private const val POLL_MS = 750L
    private const val POST_MS = 20_000L
    private const val POST_POLL_MS = 250L
    private val lock = Mutex()
    @Volatile private var defaultUa: String? = null

    /** This device's WebView User-Agent (cached; null when the engine cannot say). */
    fun userAgent(app: Context): String? = defaultUa ?: runCatching { WebSettings.getDefaultUserAgent(app) }.getOrNull()?.also { defaultUa = it }

    fun reader(app: Context) = LastFmWeb.PageReader { url, cookies, ua, ready ->
        if (!allowed(url) || LastFmWebJar.signingIn) return@PageReader null
        lock.withLock { read(app.applicationContext, url, cookies, ua, ready) }
    }

    fun writer(app: Context) = LastFmWeb.PageWriter { url, cookies, ua, block ->
        if (!allowed(url) || LastFmWebJar.signingIn) throw java.io.IOException("the page out of sight is busy (signing in)")
        lock.withLock { write(app.applicationContext, url, cookies, ua, block) }
    }

    /** Only www.last.fm's user, music and search pages are opened here. */
    fun allowed(url: String): Boolean = listOf("/user/", "/music/", "/search/").any { url.startsWith(LastFmWeb.SITE + it) }

    private suspend fun read(app: Context, url: String, cookies: String?, ua: String?, ready: (String) -> Boolean): LastFmWeb.Hidden? {
        val web = open(app, url, cookies, ua)
        try {
            var html = ""
            val deadline = System.currentTimeMillis() + RENDER_MS
            while (true) {
                html = outerHtml(web)
                if (ready(html) || System.currentTimeMillis() > deadline) break
                delay(POLL_MS)
            }
            val jar = if (cookies != null) withContext(Dispatchers.Main) { LastFmWebJar.cookies() }.takeIf { it.isNotEmpty() } else null
            return LastFmWeb.Hidden(html, jar)
        } finally { close(web) }
    }

    private suspend fun write(app: Context, url: String, cookies: String, ua: String?, block: suspend (LastFmWeb.HiddenPage) -> Unit): String? {
        val web = open(app, url, cookies, ua)
        try {
            block(object : LastFmWeb.HiddenPage {
                override suspend fun post(url: String, fields: Map<String, String>): LastFmWeb.Posted = fetchPost(web, url, fields)
            })
            return withContext(Dispatchers.Main) { LastFmWebJar.cookies() }.takeIf { it.isNotEmpty() }
        } finally { close(web) }
    }

    /**
     * A POST from the page as its own script sends it: same-origin fetch() with the session's
     * cookies, X-Requested-With, a form body and the page's CSRF token (its form's, else the cookie's)
     * where [fields] has none. The answer is waited for (the script leaves it in a page variable).
     */
    private suspend fun fetchPost(web: WebView, url: String, fields: Map<String, String>): LastFmWeb.Posted {
        if (!url.startsWith(LastFmWeb.SITE + "/")) throw java.io.IOException("not last.fm")
        val form = org.json.JSONObject(fields).toString()
        val script = """(function(){
            window.__thPost = null;
            var f = $form, p = new URLSearchParams();
            if (!f.csrfmiddlewaretoken) {
              var i = document.querySelector('input[name=csrfmiddlewaretoken]');
              var c = (document.cookie.match(/(?:^|; )csrftoken=([^;]+)/) || [])[1];
              var t = (i && i.value) || c; if (t) p.append('csrfmiddlewaretoken', t);
            }
            Object.keys(f).forEach(function(k){ p.append(k, f[k]); });
            fetch(${org.json.JSONObject.quote(url)}, {method: 'POST', credentials: 'same-origin',
              headers: {'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8', 'X-Requested-With': 'XMLHttpRequest'},
              body: p.toString()})
              .then(function(r){ return r.text().then(function(b){ window.__thPost = {s: r.status, b: b.slice(0, 4000)}; }); })
              .catch(function(e){ window.__thPost = {s: 0, b: String(e)}; });
            return 1; })()"""
        evaluate(web, script)
        val deadline = System.currentTimeMillis() + POST_MS
        while (System.currentTimeMillis() < deadline) {
            delay(POST_POLL_MS)
            val raw = evaluate(web, "JSON.stringify(window.__thPost)")
            val json = runCatching { org.json.JSONArray("[${raw ?: "null"}]").optString(0, "") }.getOrDefault("")
            if (json.isEmpty() || json == "null") continue
            val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: continue
            val code = o.optInt("s", 0)
            if (code == 0) throw java.io.IOException("the page's request failed (${o.optString("b").take(80)})")
            return LastFmWeb.Posted(code, o.optString("b"))
        }
        throw java.io.IOException("no answer in ${POST_MS / 1000}s")
    }

    /** [script]'s result as the engine gives it (JSON), null when it did not answer. */
    private suspend fun evaluate(web: WebView, script: String): String? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { c -> web.evaluateJavascript(script) { raw -> if (c.isActive) c.resume(raw) } }
        }
    }

    private suspend fun close(web: WebView) {
        withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
            runCatching { web.stopLoading(); web.destroy() }
            if (!LastFmWebJar.signingIn) runCatching { LastFmWebJar.clearSite {} }
        }
    }

    /** [url] loaded out of sight with the session; throws when it did not load (or the site refused it). */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun open(app: Context, url: String, cookies: String?, ua: String?): WebView {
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
                    // A check page answers 403 and then runs its script: only a 404, 406 or 429 ends here.
                    if (req.isForMainFrame && res.statusCode in setOf(404, 406, 429)) loaded.complete("the site answered ${res.statusCode}")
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
            return web
        } catch (e: Throwable) { close(web); throw e }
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
