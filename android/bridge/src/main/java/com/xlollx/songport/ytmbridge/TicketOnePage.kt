package com.xlollx.songport.ytmbridge

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * TicketOne's concert dates for Trackhop's Concerts (Italy, unofficial): the site's normal search page
 * (or an artist's page) opened in a WebView out of sight, as the phone's own browser would open it,
 * and what the page shows read with a script ([Scripts.COLLECT]): its JSON-LD, its event and artist
 * links. Trackhop's core reads the dates out of that answer (`TicketOne.parsePage`). The method
 * `ticketone.read` answers it, in the full build in-process and in the plugin for the Play one.
 *
 * Polite and plain: one page at a time, at least [GAP_MS] between the end of one and the start of
 * the next; only www.ticketone.it's search and artist pages ([Scripts.allowed]); no sign-in, no form,
 * no pictures loaded (their addresses are still read). The phone's own WebView identity is kept
 * (a mobile browser); only the "X-Requested-With" header an app's WebView adds is dropped. A cookie
 * banner is left alone while the page shows its data; when it hides it, the "only necessary"
 * (or "reject all", which leaves only the necessary ones) choice is taken if there is one, else
 * the answer says "consent" and Trackhop stops. A check page (captcha, "access denied") is never
 * answered: "challenge". The cookies the site sets stay in the WebView's own jar, like a browser's.
 *
 * Needs a check on a device (none of this could be run against the real site from here): that the
 * page renders in a WebView that is not on screen, the markers of a check page and of "no results",
 * the cookie banner's buttons, and the shape of the event cards.
 */
object TicketOnePage {
    const val GAP_MS = 1_500L
    private const val LOAD_TIMEOUT_S = 25L
    private const val RENDER_TIMEOUT_MS = 15_000L
    private const val POLL_MS = 750L
    /** Larger than any search page's data: a Bundle across processes holds about 1 MB. */
    private const val MAX_ANSWER = 320_000

    private val lock = Any()
    @Volatile private var lastDone = 0L
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** The page at [url] as the collector's JSON, with `state` set (see the class). Blocks: never on the main thread. */
    fun read(ctx: Context, url: String): String {
        if (!Scripts.allowed(url)) throw BridgeException("ticketone: only www.ticketone.it's search and artist pages are read")
        synchronized(lock) {
            val wait = lastDone + GAP_MS - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            try {
                val answer = load(ctx.applicationContext, url)
                if (answer.length > MAX_ANSWER) throw BridgeException("ticketone: the page is too large to read")
                return answer
            } finally {
                lastDone = System.currentTimeMillis()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun load(app: Context, url: String): String {
        val loaded = CountDownLatch(1)
        val failure = AtomicReference<String?>(null)
        val holder = AtomicReference<WebView?>(null)
        main.post {
            try {
                val w = WebView(app)
                w.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    blockNetworkImage = true
                    allowFileAccess = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                }
                BridgeUa.dropAppHeader(w)
                // Not on screen, but the size of the phone's screen: pages lay out and lazy lists load as in a browser.
                val dm = app.resources.displayMetrics
                w.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
                w.layout(0, 0, dm.widthPixels, dm.heightPixels)
                w.webViewClient = object : SafeWebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return false
                        if (Scripts.onSite(request.url.toString())) return false
                        // A waiting room or another site: not followed.
                        failure.compareAndSet(null, "challenge:the page went to ${request.url.host}")
                        loaded.countDown()
                        return true
                    }
                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                        if (!Scripts.onSite(url)) { failure.compareAndSet(null, "challenge:the page went to ${Scripts.hostOf(url)}"); loaded.countDown() }
                    }
                    override fun onPageFinished(view: WebView, url: String) { loaded.countDown() }
                    override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                        if (req.isForMainFrame) {
                            val d = err.description?.toString()
                            failure.compareAndSet(null, "error:" + if (NetWords.isNetworkPageError(err.errorCode, d)) NetWords.pageLoad("the page", req.url.host ?: "www.ticketone.it", err.errorCode, d) else "the page did not load (${err.errorCode})")
                            loaded.countDown()
                        }
                    }
                    override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, res: WebResourceResponse) {
                        // 403/429 from a bot shield is a check page; any other error, an error.
                        if (req.isForMainFrame) {
                            val code = res.statusCode
                            failure.compareAndSet(null, (if (code == 403 || code == 429) "challenge" else "error") + ":the site answered $code")
                            loaded.countDown()
                        }
                    }
                }
                holder.set(w)
                w.loadUrl(url)
            } catch (e: Exception) {
                failure.compareAndSet(null, "error:the browser engine could not be started: ${e.message ?: e.javaClass.simpleName}")
                loaded.countDown()
            }
        }
        try {
            if (!loaded.await(LOAD_TIMEOUT_S, TimeUnit.SECONDS)) return done(null, "error", "the page did not load in ${LOAD_TIMEOUT_S}s")
            failure.get()?.let { return done(null, it.substringBefore(':'), it.substringAfter(':')) }
            val web = holder.get() ?: return done(null, "error", "no browser engine")
            val deadline = System.currentTimeMillis() + RENDER_TIMEOUT_MS
            var consentTried = false
            while (true) {
                failure.get()?.let { return done(null, it.substringBefore(':'), it.substringAfter(':')) }
                val seen = eval(web, Scripts.COLLECT)?.let { Scripts.decode(it) }
                val state = seen?.get("state")?.jsonPrimitive?.contentOrNull
                when (state) {
                    "challenge", "empty" -> return done(seen, state)
                    "found" -> return done(seen, "ready")
                    "consent" -> if (!consentTried) {
                        consentTried = true
                        val clicked = eval(web, Scripts.CONSENT)?.let { Scripts.decodeString(it) } == "clicked"
                        BridgeNet.log("ticketone", if (clicked) "cookie banner: only the necessary cookies chosen" else "cookie banner with no \"necessary only\" choice: stopped")
                        if (!clicked) return done(seen, "consent")
                    }
                }
                if (System.currentTimeMillis() > deadline) {
                    val artists = (seen?.get("artists") as? JsonArray)?.isNotEmpty() == true
                    return done(seen, when { artists -> "ready"; state == "consent" -> "consent"; else -> "waiting" })
                }
                Thread.sleep(POLL_MS)
            }
        } finally {
            main.post { holder.getAndSet(null)?.let { w -> runCatching { w.stopLoading(); w.destroy() } } }
        }
    }

    /** Runs [script] in the page and waits for its value (a JSON literal), or null. */
    private fun eval(web: WebView, script: String): String? {
        val out = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        main.post {
            try { web.evaluateJavascript(script) { v -> out.set(v); latch.countDown() } } catch (_: Exception) { latch.countDown() }
        }
        latch.await(10, TimeUnit.SECONDS)
        return out.get()
    }

    /** The answer: what the page showed ([seen], or nothing) with its final [state], and why when it failed. */
    private fun done(seen: JsonObject?, state: String, why: String? = null): String {
        BridgeNet.log("ticketone", "page read: $state" + (why?.let { " ($it)" }.orEmpty()) +
            (seen?.let { s -> " · ${(s["ld"] as? JsonArray)?.size ?: 0} JSON-LD, ${(s["cards"] as? JsonArray)?.size ?: 0} event links" }.orEmpty()))
        val fields = LinkedHashMap(seen ?: JsonObject(emptyMap()))
        fields["state"] = JsonPrimitive(state)
        why?.let { fields["error"] = JsonPrimitive(it) }
        return JsonObject(fields).toString()
    }

    /** The scripts and checks, apart from the WebView: the iPhone app reads the pages with the same ones. */
    val Scripts = TicketOneScripts
}
