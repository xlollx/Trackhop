package com.xlollx.songport.ytmbridge

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong

/**
 * A web connector's calls made by a real browser engine: a hidden WebView on the service's own site
 * runs each request as a `fetch()`, so it carries Chrome's TLS and HTTP fingerprint, the browser's
 * own `Origin`, `Sec-Fetch-*` and client-hint headers, and the account's cookies, exactly like the
 * service's web player. Bot protections that answer plain HTTP clients (Anghami's 406, #53) let it
 * through. [YtmWeb] did this first for YouTube Music; this is the same idea for any service.
 *
 * One engine per service and account ([Slots]): created lazily on the main thread in that account's
 * profile (the cookie jar its sign-in filled), parked on a small same-origin page ([Config.startUrl]),
 * torn down after [Config.idleMs] without calls. [warm] loads the player's full page once (its
 * scripts may set the cookies a bot check wants) for a call that was refused. Callers block: never
 * on the main thread. Only [Config.hosts] are ever fetched.
 */
class WebEngine(val config: Config) {

    /**
     * @param service the [Slots] profile name of the service (as its sign-in uses), and the log tag
     * @param startUrl a light page of the site the calls are made from (their origin)
     * @param fullUrl the player's page, loaded by [warm]
     * @param hosts the hosts (and their subdomains) a call may go to
     * @param desktop the desktop identity and wide page, as the service's sign-in has
     * @param dress what else the hidden page needs, called before it loads anything (main thread)
     * @param watch every request the page makes, before it leaves (a thread of the WebView's own); an
     *   answer given here is the page's in place of the site's (tests)
     * @param stay whether the hidden page may move to an address (a redirect, a script of its own): where it says no, it stays where it is
     * @param quiet the site is nobody's business: no line of the log names its host
     */
    class Config(
        val service: String,
        val slot: String,
        val startUrl: String,
        val fullUrl: String,
        val hosts: List<String>,
        val desktop: Boolean = true,
        val idleMs: Long = 3 * 60_000L,
        val dress: ((WebView) -> Unit)? = null,
        val watch: ((android.webkit.WebResourceRequest) -> android.webkit.WebResourceResponse?)? = null,
        val stay: ((String) -> Boolean)? = null,
        val quiet: Boolean = false,
    )

    class Response(val code: Int, val body: String, val url: String)

    /** What came of [fetchOnce]: an answer ([checks]: the site's guard gave it in the site's place), or why there is none. */
    sealed interface Once {
        class Answer(val code: Int, val body: String, val url: String, val checks: Boolean) : Once
        /** The site sent the call to another address, which was not followed. */
        data object Redirected : Once
        data object TooLong : Once
        data object TimedOut : Once
        /** [started]: the site's page was there, and the call itself failed. */
        class Failed(val started: Boolean) : Once
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var web: WebView? = null
    @Volatile private var ready: CountDownLatch? = null
    @Volatile private var broken = false
    /** Why the page did not load, in the network's words, when it was the connection ([NetWords.pageLoad]). */
    @Volatile private var loadError: String? = null
    /** Where the hidden page ended up: a site that wants a new sign-in sends it elsewhere. */
    @Volatile var landed: String? = null
        private set
    @Volatile var warmed = false
        private set
    private val ids = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableFuture<Response>>()
    private val onceAsked = ConcurrentHashMap<String, CompletableFuture<Once>>()
    private val use = EngineUse()
    private val idle = Runnable { use.ifIdle { teardown("idle") } }

    /**
     * Whether calls go through the engine at all (not in JVM tests). A start that failed fails that
     * call only: the next one starts the engine again, so one bad start does not leave the service on
     * plain HTTP for the rest of the process.
     */
    fun usable(): Boolean = enabled

    /**
     * Sends [method] [url] from the site's page. [body] goes as is with [contentType]; with
     * [credentials] the account's cookies go along. Fails with a [BridgeException] on a timeout, a
     * network error or a host outside [Config.hosts]; an HTTP error is an answer, with its code.
     */
    fun fetch(
        ctx: Context, method: String, url: String, headers: Map<String, String> = emptyMap(),
        body: String? = null, contentType: String? = null, credentials: Boolean = true, timeoutMs: Long = 40_000,
    ): Response {
        if (!Scripts.allowed(url, config.hosts)) throw BridgeException("${config.service}: ${Scripts.hostOf(url)} is not a host of this service")
        return using {
            ensureStarted(ctx.applicationContext, config.startUrl)
            call(method, url, headers, body, contentType, credentials, timeoutMs)
        }
    }

    /** The hidden page, loaded if it was not: what a caller that waits for something the page itself does begins with. False: it did not load. */
    fun open(ctx: Context): Boolean = using { runCatching { ensureStarted(ctx.applicationContext, config.startUrl) }.isSuccess }

    /**
     * One call to a whole host of [hosts], for a site that is not one of Trackhop's connectors: no redirect is followed, no more than
     * [maxBytes] are read, and whatever fails is said without a word of the site.
     */
    fun fetchOnce(ctx: Context, hosts: Set<String>, method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?, credentials: Boolean, maxBytes: Long, timeoutMs: Long): Once {
        if (!url.startsWith("https://") || Scripts.hostOf(url) !in hosts) return Once.Failed(started = false)
        return using {
            try { ensureStarted(ctx.applicationContext, config.startUrl) } catch (_: BridgeException) { return@using Once.Failed(started = false) }
            val id = ids.getAndIncrement().toString()
            val future = CompletableFuture<Once>()
            onceAsked[id] = future
            val all = if (contentType != null) headers + ("Content-Type" to contentType) else headers
            val script = Scripts.fetchOnce(IFACE, id, method, url, all, body, credentials, maxBytes)
            main.post { web?.evaluateJavascript(script, null) ?: future.complete(Once.Failed(started = false)) }
            try { future.get(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { Once.TimedOut } finally { onceAsked.remove(id) }
        }
    }

    /** [work] with the engine, which is not closed under it, nor between looking for it and calling it. */
    private fun <T> using(work: () -> T): T {
        use.enter()
        try { return work() } finally {
            if (use.leave()) { main.removeCallbacks(idle); main.postDelayed(idle, config.idleMs) }
        }
    }

    private fun call(method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?, credentials: Boolean, timeoutMs: Long): Response {
        val id = ids.getAndIncrement().toString()
        val future = CompletableFuture<Response>()
        pending[id] = future
        val all = if (contentType != null) headers + ("Content-Type" to contentType) else headers
        val script = Scripts.fetch(IFACE, id, method, url, all, body, credentials)
        main.post { web?.evaluateJavascript(script, null) ?: future.completeExceptionally(IllegalStateException("no engine")) }
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            throw BridgeException("${config.service} did not answer within ${timeoutMs / 1000}s (browser engine): timed out")
        } catch (e: java.util.concurrent.ExecutionException) {
            // "TypeError: Failed to fetch" says nothing of why: when the site cannot be reached, the words say so.
            val why = (e.cause?.message ?: e.message).orEmpty()
            throw BridgeException("${config.service} request failed in the browser engine: ${NetWords.fetchFailure(Scripts.hostOf(url), why)}")
        } finally {
            pending.remove(id)
        }
    }

    /**
     * Loads the player's full page once ([Config.fullUrl]) and waits a moment for its scripts: a bot
     * check may want what they leave behind. Later calls are made from that page.
     */
    fun warm(ctx: Context) {
        if (warmed) return
        teardown("warming")
        warmed = true
        using { ensureStarted(ctx.applicationContext, config.fullUrl); Thread.sleep(WARM_SETTLE_MS) }
        BridgeNet.log(config.service, "browser engine: the player's page loaded for its calls")
    }

    /** Drops the engine, for instance after a sign-out: the next call starts a fresh one. */
    fun reset() { warmed = false; teardown("reset") }

    private val sink = object {
        @JavascriptInterface
        fun done(id: String, status: Int, text: String, url: String) { pending[id]?.complete(Response(status, text, url)) }
        @JavascriptInterface
        fun fail(id: String, message: String) { pending[id]?.completeExceptionally(RuntimeException(message)) }
        @JavascriptInterface
        fun once(id: String, what: String, status: Int, text: String, url: String, checks: Boolean) {
            onceAsked[id]?.complete(when (what) { "answer" -> Once.Answer(status, text, url, checks); "redirected" -> Once.Redirected; "long" -> Once.TooLong; else -> Once.Failed(started = true) })
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun ensureStarted(app: Context, page: String) {
        if (web != null) { ready?.await(INIT_TIMEOUT_S, TimeUnit.SECONDS); if (broken) throw notStarted(); return }
        synchronized(this) {
            if (web != null) { ready?.await(INIT_TIMEOUT_S, TimeUnit.SECONDS); if (broken) throw notStarted(); return }
            broken = false
            loadError = null
            val latch = CountDownLatch(1)
            ready = latch
            main.post {
                try {
                    val w = WebView(app)
                    // The account's own profile (its sign-in's cookie jar): set before anything loads.
                    Slots.apply(w, config.service, config.slot)
                    w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true }
                    if (config.desktop) { BridgeUa.apply(app, w); DesktopPage.apply(w) }
                    config.dress?.invoke(w)
                    w.addJavascriptInterface(sink, IFACE)
                    w.webViewClient = object : SafeWebViewClient(quiet = config.quiet) {
                        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                            val stay = config.stay
                            if (stay == null || !request.isForMainFrame || stay(request.url.toString())) return super.shouldOverrideUrlLoading(view, request)
                            // Where it wanted to go says why its calls fail; it does not get there.
                            landed = request.url.toString()
                            latch.countDown()
                            return true
                        }
                        override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                            config.watch?.invoke(request) ?: super.shouldInterceptRequest(view, request)
                        override fun onPageFinished(view: WebView, url: String) { landed = url; latch.countDown() }
                        override fun onReceivedError(view: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                            if (req.isForMainFrame) {
                                val d = err.description?.toString()
                                if (NetWords.isNetworkPageError(err.errorCode, d)) loadError = NetWords.pageLoad("the ${config.service} page", Scripts.hostOf(page), err.errorCode, d)
                                broken = true; latch.countDown()
                            }
                        }
                    }
                    web = w
                    w.loadUrl(page)
                } catch (e: Exception) {
                    broken = true
                    latch.countDown()
                }
            }
            if (!latch.await(INIT_TIMEOUT_S, TimeUnit.SECONDS)) broken = true
            if (broken) { teardown("not started"); broken = true; throw notStarted() }
        }
    }

    private fun notStarted() = BridgeException("the browser engine for ${config.service} could not be started" + (loadError?.let { ": $it" } ?: ""))

    private fun teardown(why: String) {
        // The next engine starts from the light page again: the player's page is loaded anew when asked.
        warmed = false
        val w = web ?: return
        web = null; ready = null
        main.post { runCatching { w.destroy() } }
        if (why == "idle") BridgeNet.log(config.service, "browser engine: closed after a while without calls")
    }

    /** The JavaScript and checks, apart from the WebView so they can be tested on the JVM. */
    object Scripts {
        fun hostOf(url: String): String = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: "?"

        fun allowed(url: String, hosts: List<String>): Boolean {
            if (!url.startsWith("https://")) return false
            val host = hostOf(url)
            return hosts.any { host == it || host.endsWith(".$it") }
        }

        fun fetch(iface: String, id: String, method: String, url: String, headers: Map<String, String>, body: String?, credentials: Boolean): String {
            val h = headers.entries.joinToString(",", "{", "}") { (k, v) -> "${js(k)}: ${js(v)}" }
            val b = if (body != null && method != "GET" && method != "HEAD") ", body: ${js(body)}" else ""
            return """
                (function(){
                  fetch(${js(url)}, {method: ${js(method)}, credentials: ${if (credentials) "'include'" else "'omit'"}, headers: $h$b})
                    .then(function(r){ return r.text().then(function(t){ $iface.done(${js(id)}, r.status, t, String(r.url || '')); }); })
                    .catch(function(e){ $iface.fail(${js(id)}, String(e)); });
                })();
            """.trimIndent()
        }

        /** [fetch] for [WebEngine.fetchOnce]: stops at a redirect, and past [maxBytes] of the answer. */
        fun fetchOnce(iface: String, id: String, method: String, url: String, headers: Map<String, String>, body: String?, credentials: Boolean, maxBytes: Long): String {
            val h = headers.entries.joinToString(",", "{", "}") { (k, v) -> "${js(k)}: ${js(v)}" }
            val b = if (body != null && method != "GET" && method != "HEAD") ", body: ${js(body)}" else ""
            return """
                (function(){
                  var end = function(what, status, text, url, checks){ $iface.once(${js(id)}, what, status, text, url, checks); };
                  fetch(${js(url)}, {method: ${js(method)}, redirect: 'manual', cache: 'no-store', credentials: ${if (credentials) "'include'" else "'omit'"}, headers: $h$b})
                    .then(function(r){
                      if (r.type === 'opaqueredirect') { end('redirected', 0, '', '', false); return; }
                      var checks = r.headers.get('cf-mitigated') === 'challenge', from = String(r.url || '');
                      if (!r.body) { end('answer', r.status, '', from, checks); return; }
                      var reader = r.body.getReader(), decoder = new TextDecoder(), parts = [], size = 0;
                      var next = function(){
                        return reader.read().then(function(c){
                          if (c.done) { parts.push(decoder.decode()); end('answer', r.status, parts.join(''), from, checks); return; }
                          size += c.value.length;
                          if (size > $maxBytes) { reader.cancel(); end('long', 0, '', '', false); return; }
                          parts.push(decoder.decode(c.value, {stream: true}));
                          return next();
                        });
                      };
                      return next();
                    })
                    .catch(function(){ end('failed', 0, '', '', false); });
                })();
            """.trimIndent()
        }

        private fun js(s: String): String = JsonPrimitive(s).toString()
    }

    companion object {
        private const val IFACE = "TrackhopEngine"
        private const val INIT_TIMEOUT_S = 25L
        private const val WARM_SETTLE_MS = 3_000L

        private val engines = ConcurrentHashMap<String, WebEngine>()

        /** Off in JVM tests, where there is no browser engine: the clients use plain HTTP (a mock server). */
        @Volatile var enabled: Boolean = true

        /** The engine of [config]'s service and account, made once and kept. */
        fun of(config: Config): WebEngine = engines.getOrPut("${config.service}#${Slots.valid(config.slot)}") { WebEngine(config) }

        /** Closes the engines no call is using, without waiting for their time: the next call starts one again. */
        fun releaseIdle() = engines.values.forEach { e -> if (e.web != null && e.use.quiet()) e.main.post(e.idle) }

        /** Drops [service]'s engine for [slot] (a sign-out, a start over). */
        fun reset(service: String, slot: String) { engines["$service#${Slots.valid(slot)}"]?.reset() }
    }
}
