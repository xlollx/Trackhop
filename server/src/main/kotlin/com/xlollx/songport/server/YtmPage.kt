package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.ytmbridge.YtmWebTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * YouTube Music's calls made by a page on music.youtube.com that nobody sees, as Android's YtmWeb makes
 * them: the browser's own connection, cookies, `Origin` and `Sec-Fetch-*`. The page is the site's
 * robots.txt, a few lines with no script of their own. Only where the browser is the app's own
 * ([BrowserPlace.phone]); Desktop and Docker call as they always did.
 */
internal class YtmPage(place: BrowserPlace, profile: String, signedIn: BrowserIdentity?, private val stored: String?) : HeldPage(place, profile, signedIn) {
    private class Said(val code: Int, val body: String)
    private val waiting = ConcurrentHashMap<String, CompletableFuture<Said>>()
    private val ids = AtomicInteger()
    private val loaded = CountDownLatch(1)
    @Volatile private var failed: String? = null

    override val site: WebSite get() = WebSites.of(YtmServerProvider.SERVICE)!!
    override val idle: Boolean get() = waiting.isEmpty()

    override fun prepare(b: BrowserSession, page: String, identity: BrowserIdentity?) {
        // A pasted session, or one the browser lost: the page gets the cookies kept with the account. Another account's never stay.
        val kept = stored
        if (kept != null && mark(site.session(b.cookies())) != mark(kept)) b.setCookies(WebCookieJar.seed(kept, java.net.URI(site.homeUrl).host!!, site.cookies!!.domains.first()))
        b.cdp.call("Runtime.enable", session = page)
        b.cdp.call("Runtime.addBinding", jsonOf("name" to BINDING), page)
    }
    private fun mark(cookies: String?): String? = cookies?.let { com.xlollx.songport.ytmbridge.YtmAuth.sapisid(it) }

    override fun visit(b: BrowserSession, page: String) {
        failed = b.cdp.call("Page.navigate", jsonOf("url" to site.homeUrl.trimEnd('/') + "/robots.txt"), page).text("errorText")
        if (failed != null) loaded.countDown()
    }

    override fun event(b: BrowserSession, page: String, e: Cdp.Event) {
        when (e.method) {
            "Page.loadEventFired" -> loaded.countDown()
            "Runtime.bindingCalled" -> if (e.params.text("name") == BINDING) runCatching {
                val a = Json.parseToJsonElement(e.params.text("payload").orEmpty()) as JsonArray
                fun word(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.contentOrNull.orEmpty()
                waiting[word(0)]?.complete(Said(word(1).toIntOrNull() ?: -1, word(2)))
            }
        }
    }

    override fun gone(e: Exception?) { loaded.countDown(); waiting.values.forEach { it.complete(Said(-1, "the page is closed")) } }

    /** Runs what [make] writes for a call's id; its answer, or an exception that says there was none. */
    private fun run(timeoutMs: Long, make: (String) -> String): YtmWebTransport.Answer {
        val id = "y" + ids.incrementAndGet()
        val answer = CompletableFuture<Said>()
        waiting[id] = answer
        usedAt = System.currentTimeMillis()
        try {
            if (!loaded.await(20, TimeUnit.SECONDS) || failed != null || ended) throw java.io.IOException("the YouTube Music page did not open")
            val b = browser; val page = tab
            if (b == null || page == null) throw java.io.IOException("the YouTube Music page is closed")
            b.cdp.call("Runtime.evaluate", jsonOf("expression" to make(id) + ";true", "returnByValue" to true), page)
            val r = answer.get(timeoutMs, TimeUnit.MILLISECONDS)
            if (r.code < 0) throw java.io.IOException("the YouTube Music page: ${r.body}")
            return YtmWebTransport.Answer(r.code, r.body)
        } finally { waiting.remove(id); usedAt = System.currentTimeMillis() }
    }

    fun post(path: String, body: String, headers: Map<String, String>, credentials: Boolean) = run(40_000) { id ->
        """(function(){fetch(${js(path)},{method:'POST',credentials:'${if (credentials) "include" else "omit"}',headers:${of(headers)},body:${js(body)}})
.then(function(r){return r.text().then(function(t){${say(id, "r.status", "t")}})}).catch(function(e){${say(id, "-1", "String(e)")}})})()"""
    }

    /** The two requests of a playlist's picture, as Android's YtmWeb.uploadScript. */
    fun upload(path: String, bytes: ByteArray, headers: Map<String, String>, type: String) = run(60_000) { id ->
        """(function(){var b=atob(${js(Base64.getEncoder().encodeToString(bytes))}),a=new Uint8Array(b.length);for(var i=0;i<b.length;i++)a[i]=b.charCodeAt(i);
function h(more){return Object.assign({},${of(headers)},{'Content-Type':${js(type)}},more)}
fetch(${js(path)},{method:'POST',credentials:'include',body:'',headers:h({'X-Goog-Upload-Command':'start','X-Goog-Upload-Protocol':'resumable','X-Goog-Upload-Header-Content-Length':String(a.length)})}).then(function(r){
var u=r.headers.get('X-Goog-Upload-URL');if(!u||new URL(u,location.href).origin!==location.origin){${say(id, "-1", "'no upload address (HTTP '+r.status+')'")};return}
return fetch(u,{method:'POST',credentials:'include',body:a,headers:h({'X-Goog-Upload-Command':'upload, finalize','X-Goog-Upload-Offset':'0'})}).then(function(r2){return r2.text().then(function(t){${say(id, "r2.status", "t")}})})
}).catch(function(e){${say(id, "-1", "String(e)")}})})()"""
    }

    fun start(): YtmPage = apply { run("browser-ytm") }

    companion object {
        private const val BINDING = "trackhopYtm"
        private fun js(s: String) = JsonPrimitive(s).toString()
        private fun of(h: Map<String, String>) = JsonObject(h.mapValues { JsonPrimitive(it.value) }).toString()
        private fun say(id: String, code: String, body: String) = "window.$BINDING(JSON.stringify([${js(id)},String($code),$body]))"
        private val pages = ConcurrentHashMap<String, YtmPage>()
        /** After a page that did not answer (iOS had put it to sleep, no connection), plain calls until then: Android's RETRY_MS. */
        private val rest = ConcurrentHashMap<String, Long>()
        private const val REST_MS = 60_000L

        /** The way out for connector [id]'s calls; null where calls do not go through a page. */
        fun transport(env: Env, id: String, cookies: () -> String?): YtmWebTransport? {
            val place = BrowserEngine.place?.takeIf { it.phone && BrowserEngine.on(env) } ?: return null
            val profile = BrowserEngine.profile(env.dataDir, id)
            return object : YtmWebTransport {
                override fun usable() = System.currentTimeMillis() >= (rest[profile] ?: 0)
                private fun <T> with(work: (YtmPage) -> T): T { val page = at(); return try { work(page) } catch (e: Exception) {
                    if (page.givenUp) throw e
                    rest[profile] = System.currentTimeMillis() + REST_MS
                    Log.add("browser", "$id: a call did not go through the page (${e.message ?: e.javaClass.simpleName}): plain calls for a minute")
                    throw e
                } }
                private fun at(): YtmPage = synchronized(pages) {
                    val kept = cookies()
                    pages[profile]?.takeIf { !it.ended && it.problem == null && it.stored == kept } ?: run {
                        pages.remove(profile)?.close()
                        YtmPage(place, profile, BrowserIdentity.from(env.tokens.get(id)?.extra), kept).also { pages[profile] = it; it.start() }
                    }
                }
                override fun post(path: String, body: String, headers: Map<String, String>, credentials: Boolean) = with { it.post(path, body, headers, credentials) }
                override fun upload(path: String, bytes: ByteArray, headers: Map<String, String>, contentType: String) = with { it.upload(path, bytes, headers, contentType) }
            }
        }
    }
}
