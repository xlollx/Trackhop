package com.xlollx.songport.server

import com.xlollx.songport.ytmbridge.AmazonClient
import com.xlollx.songport.ytmbridge.AmazonCapture
import com.xlollx.songport.ytmbridge.AmazonScripts
import com.xlollx.songport.ytmbridge.NetWords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Amazon Music's own player, open in the browser of its sign-in where nobody looks at it: what the
 * app does with a hidden WebView (AmazonBridge). Its page renews the session, and what it sends with
 * its own calls is what Trackhop's carry ([AmazonCapture]); a call Amazon takes only from the browser
 * is sent by the page ([call]). Nothing is played. Left open a short while for the calls that follow.
 */
internal class AmazonPage(
    place: BrowserPlace, profile: String,
    /** The player's address, on the account's own store. */
    private val address: String,
    private val start: Start,
    private val seen: AmazonCapture,
) : HeldPage(place, profile, start.signedIn) {
    /** What a page needs to start, and whom to tell. */
    class Start(
        /**
         * On Linux Amazon's player does not start: there, only in this page and only after its user said
         * yes ([AmazonNotice]), the app's script and a Windows platform. Elsewhere nothing is touched.
         */
        val asWindows: Boolean,
        /** The session kept, for a profile that has none (a new container). */
        val stored: String?,
        /** Who signed in: the language and the clock the page opens with ([BrowserIdentity.unseen]). */
        val signedIn: BrowserIdentity?,
        /** Who the browser says it is, before anything in this page changes. */
        val who: (BrowserIdentity) -> Unit = {},
        /** The session as the page leaves it. */
        val left: (String) -> Unit = {},
    )

    private val results = ConcurrentHashMap<String, CompletableFuture<Pair<Int, String>>>()
    private val ids = AtomicInteger()
    /** Amazon asks whether a person is there: nobody is, in this page. */
    @Volatile var asksPerson = false
        private set

    override val site: WebSite? get() = WebSites.of(AmazonWebServerProvider.SERVICE)
    fun start(): AmazonPage = apply { run("browser-amazon") }

    override val idle: Boolean get() = results.isEmpty() && seen.done
    override fun leaving() { cookies(address)?.takeIf { AmazonCapture.looksSignedIn(it) }?.let(start.left) }
    override fun gone(e: Exception?) {
        if (e != null) seen.failed(e.message ?: e.javaClass.simpleName, over = true)
        results.values.forEach { it.complete(-1 to "the player's page is closed") }
    }

    override fun prepare(b: BrowserSession, page: String, identity: BrowserIdentity?) {
        identity?.let(start.who)
        val host = java.net.URI(address).host!!
        if (start.stored != null && !AmazonCapture.looksSignedIn(cookies(address))) b.setCookies(WebCookieJar.seed(start.stored, host, host.removePrefix("music.")))
        // Without it the binding is accepted and never there (tried with Chromium 158).
        b.cdp.call("Runtime.enable", session = page)
        b.cdp.call("Runtime.addBinding", jsonOf("name" to BINDING), page)
        b.cdp.call("Page.addScriptToEvaluateOnNewDocument", jsonOf("source" to script(start.asWindows, java.net.URI(address).authority)), page)
        if (start.asWindows) windows(b, identity)?.let { b.cdp.call("Emulation.setUserAgentOverride", it, page) }
    }

    override fun visit(b: BrowserSession, page: String) {
        val error = b.cdp.call("Page.navigate", jsonOf("url" to address), page, timeoutMs = 60_000).text("errorText") ?: return
        val host = java.net.URI(address).host!!
        if (NetWords.isNetworkPageError(0, error)) seen.network(NetWords.pageLoad("the Amazon Music player", host, 0, error)) else seen.failed("page error $error")
    }

    override fun event(b: BrowserSession, page: String, e: Cdp.Event) {
        when (e.method) {
            "Runtime.bindingCalled" -> if (e.params.text("name") == BINDING) runCatching { said(e.params.text("payload").orEmpty()) }
            "Page.frameNavigated" -> e.params.obj("frame")?.takeIf { it.text("parentId") == null }?.text("url")?.let { at ->
                if (PERSON.containsMatchIn(at)) { asksPerson = true; seen.failed("Amazon asks to confirm that you are a person", over = true) }
                seen.at(at)
            }
        }
    }

    /** One call of the page's script to the bridge: its name, then what it says. */
    private fun said(payload: String) {
        val a = Json.parseToJsonElement(payload) as? JsonArray ?: return
        fun word(i: Int): String? = (a.getOrNull(i) as? JsonPrimitive)?.contentOrNull
        when (word(0)) {
            "headers" -> seen.headers(word(1) ?: return, word(2), word(3))
            "config" -> seen.config(word(1) ?: return, word(2))
            "other" -> seen.other(word(1) ?: return)
            "gqlHost" -> seen.gqlHost(word(1) ?: return)
            "skill" -> seen.skill(word(1) ?: return, word(2).orEmpty(), word(3).orEmpty(), word(4).orEmpty(), word(5), (a.getOrNull(6) as? JsonPrimitive)?.booleanOrNull == true)
            "page" -> seen.page(word(1) ?: return)
            "status" -> seen.status(word(1).orEmpty(), word(2)?.toIntOrNull() ?: 0)
            "result" -> results[word(1) ?: return]?.complete((word(2)?.toIntOrNull() ?: -1) to word(3).orEmpty())
        }
    }

    /** One GraphQL request sent from inside the page, as the player itself would; -1 when there was no answer. */
    fun call(body: String): Pair<Int, String> {
        val b = browser
        val page = tab
        if (b == null || page == null) return -1 to "the player's page is closed"
        val id = "q" + ids.incrementAndGet()
        val answer = CompletableFuture<Pair<Int, String>>()
        results[id] = answer
        usedAt = System.currentTimeMillis()
        return try {
            val r = b.cdp.call("Runtime.evaluate", jsonOf("expression" to "window.__amzCall ? (window.__amzCall(${JsonPrimitive(id)}, ${JsonPrimitive(body)}), true) : false", "returnByValue" to true), page)
            if ((r.obj("result")?.get("value") as? JsonPrimitive)?.booleanOrNull != true) -1 to "the player's page is not ready"
            else answer.get(45, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) { -1 to "no answer from the player's page in 45 s"
        } catch (e: Exception) { -1 to (e.message ?: e.javaClass.simpleName)
        } finally { results.remove(id); usedAt = System.currentTimeMillis() }
    }

    companion object {
        private const val BINDING = "trackhopAmazon"
        private val PERSON = Regex("/errors/validateCaptcha|/ap/cvf/")

        /** The open page of each profile. */
        private val pages = ConcurrentHashMap<String, AmazonPage>()
        fun of(profile: String): AmazonPage? = pages[profile]?.takeIf { it.open }
        fun put(profile: String, page: AmazonPage) { pages[profile] = page }
        fun close(profile: String) { pages.remove(profile)?.close() }

        /**
         * The app's script ([AmazonScripts]) in the player's own pages, with the bridge the app's WebView
         * gives it made of one function of the browser's; no other page keeps that function.
         */
        fun script(asWindows: Boolean, host: String): String = """
            (function(){
              var say = window.$BINDING;
              try { delete window.$BINDING; } catch(e){}
              if (!say || ${JsonArray((AmazonClient.MUSIC_DOMAINS + host).map { JsonPrimitive(it) })}.indexOf(location.host) < 0) return;
              var AmzBridge = {};
              ['headers', 'config', 'other', 'gqlHost', 'skill', 'page', 'status', 'result'].forEach(function(n){
                AmzBridge[n] = function(){ say(JSON.stringify([n].concat(Array.prototype.slice.call(arguments)))); };
              });
        """.trimIndent() + "\n" + (if (asWindows) AmazonScripts.HOOK else AmazonScripts.WATCH) + "\nsetTimeout(function(){\n" + AmazonScripts.CONFIG + "\n}, 3000);\n})();"

        /** This browser with Windows as its platform, its own name and version otherwise: Emulation.setUserAgentOverride's words. */
        private fun windows(b: BrowserSession, identity: BrowserIdentity?): JsonObject? {
            val ua = identity?.asWindows()?.userAgent ?: return null
            val full = b.cdp.call("Browser.getVersion").text("product").orEmpty().substringAfter('/')
            val brands = BRAND.findAll(identity.brands.orEmpty()).map { it.groupValues[1] to it.groupValues[2] }.toList()
            fun list(version: (String) -> String) = JsonArray(brands.map { (name, v) -> jsonOf("brand" to name, "version" to version(v)) })
            return jsonOf(
                "userAgent" to ua, "platform" to "Win32", "acceptLanguage" to identity.language?.let(::languages),
                "userAgentMetadata" to jsonOf(
                    "brands" to list { it }, "fullVersionList" to list { if (full.startsWith("$it.")) full else "$it.0.0.0" }, "fullVersion" to full,
                    "platform" to "Windows", "platformVersion" to "15.0.0", "architecture" to "x86", "bitness" to "64", "model" to "", "mobile" to false, "wow64" to false,
                ),
            )
        }
        private val BRAND = Regex("\"([^\"]+)\";v=\"([0-9]+)\"")
        /** "it-IT,it;q=0.9" as a plain list: the browser writes the weights itself. */
        private fun languages(header: String): String = header.split(',').joinToString(",") { it.substringBefore(';').trim() }
    }
}
