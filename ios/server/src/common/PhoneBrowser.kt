package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** How a web view shows itself. Always this iPhone's own Safari engine; only which of its own faces changes. */
enum class PhoneFace {
    /** Untouched, as iOS makes it: Google, Apple and SoundCloud, as Android leaves its WebView to them. */
    OWN,
    /** With Safari's own ending ("Version/18.5 … Safari/604.1"): Spotify's sign-in turns away what reads as an app's view, as it does "wv" on Android. */
    PHONE,
    /** "Request Desktop Website", iOS's own setting: the web players. */
    DESKTOP,
}

/** The app's web views ([PhoneBrowser] drives them). The iPhone's are in ios/pagine; the tests on Linux have made-up ones. Called from any thread but the screen's. */
interface PhoneViews {
    /** Changes when iOS does: its browser is part of it. */
    val version: String
    /** The profile's cookies, as a JSON array in the words of [BrowserCookie]. */
    fun cookies(profile: String): String
    fun putCookies(profile: String, cookies: String)
    /** Everything the sites keep in the profile. */
    fun forget(profile: String)
    /** [title]: a window over the app, with "Cancel" and "Done"; null: nobody sees it. [wide]: a page laid out as on a computer's screen. */
    fun open(profile: String, title: String?, face: PhoneFace, wide: Boolean, on: PhoneViewEvents): PhoneView
}

interface PhoneView {
    val address: String?
    fun load(url: String)
    /** An empty page with the storage of [origin], which is not asked anything. */
    fun blank(origin: String)
    /** [html] as if it had come from [address]. */
    fun show(html: String, address: String)
    /** Before every page's own scripts, from the next page on. Never called for a window. */
    fun script(source: String)
    /** What the page's script can call as `webkit.messageHandlers.trackhop.postMessage(text)`. Never called for a window. */
    fun listen()
    /** The value of [expression] as JSON; null when there is none. */
    fun ask(expression: String): String?
    fun close()
}

/** On the screen's thread: nothing slow in them. */
interface PhoneViewEvents {
    /** The view shows a page of [url] now. */
    fun arrived(url: String)
    fun loaded()
    /** A page did not come: the network's words. */
    fun failed(why: String)
    fun said(text: String)
    /** The person closed the window; [done] with "Done". */
    fun closed(done: Boolean)
}

/** Called once, before the start; not in the edition for Apple's shop. */
fun phoneBrowses(views: PhoneViews) { BrowserEngine.own = PhoneBrowser(views); SpotifyWebServerProvider.worksHere = true; PhoneTicketOne(views).start(); PhoneSetlists(views).start(); PhoneGoogleCheck(views).start() }

fun phoneNote(text: String) = Log.add("browser", text)

/**
 * The browser of the iPhone app: what Desktop's own browser is to Desktop ([LocalBrowser]) and the hidden WebViews are to
 * Android. The engine speaks to it in the browser protocol's few commands it uses ([PhoneLink]).
 */
internal class PhoneBrowser(private val views: PhoneViews) : BrowserPlace {
    override val name: String get() = "Safari's engine (WKWebView)"
    override val shown: Boolean get() = false
    override val phone: Boolean get() = true
    override fun version(): String = views.version

    override fun window(profile: String, start: WindowStart): PlainWindow = object : PlainWindow {
        @Volatile override var open = true
        @Volatile override var cancelled = false
        private val view: PhoneView = views.open(profile, if (start.hidden) null else start.site?.name.orEmpty(), face(start.site, start.hidden), wide(start.site, start.hidden), object : PhoneViewEvents {
            override fun arrived(url: String) = Unit
            override fun loaded() = Unit
            override fun failed(why: String) = Unit
            override fun said(text: String) = Unit
            override fun closed(done: Boolean) { cancelled = !done; open = false }
        })
        init { view.load(start.url) }
        override val address: String? get() = view.address
        override fun cookies(): List<BrowserCookie> = of(views, profile)
        override fun ask(expression: String): String? = view.ask(expression)
        override fun close() { open = false; view.close() }
    }

    override fun read(profile: String): BrowserSession = session(profile, null)
    override fun driven(profile: String, start: WindowStart): BrowserSession = session(profile, start.site)
    override fun forget(profile: String) = views.forget(profile)
    override fun startPage(next: String?): StartPage = StartPage(next).also { it.listenHere() }

    private fun session(profile: String, site: WebSite?): BrowserSession = BrowserSession(Cdp.over { PhoneLink(it, views, profile, face(site, true), wide(site, true)) }) {}

    companion object {
        private val OWN = setOf(YtmServerProvider.SERVICE, AppleWebServerProvider.SERVICE, com.xlollx.songport.providers.AppleMusicProvider.SERVICE, SoundCloudWebServerProvider.SERVICE)
        /** What Android learnt of each site (WebLoginActivity.identity), in Safari's words. */
        fun face(site: WebSite?, hidden: Boolean): PhoneFace = when {
            site == null || site.serviceId in OWN -> PhoneFace.OWN
            site.serviceId == SpotifyWebServerProvider.SERVICE && !hidden -> PhoneFace.PHONE
            else -> PhoneFace.DESKTOP
        }
        /** Players that want a computer's width: Qobuz says "download the app" under 1024 (#37), Anghami's narrow page comes out cut (#53). */
        fun wide(site: WebSite?, hidden: Boolean): Boolean = if (hidden) face(site, true) == PhoneFace.DESKTOP
            else site?.serviceId == QobuzWebServerProvider.SERVICE || site?.serviceId == AnghamiWebServerProvider.SERVICE

        fun of(views: PhoneViews, profile: String): List<BrowserCookie> = WebCookieJar.fromCdp(jsonOf("cookies" to (Json.parseToJsonElement(views.cookies(profile)))))

        /** Google's own sign-in pages: whatever the site's face, there the view is itself, as on Android (BridgeUa.isGoogleSignIn). */
        fun isGoogle(host: String?): Boolean = host?.lowercase()?.let { it == "google.com" || it.endsWith(".google.com") || it == "accounts.youtube.com" } == true
        /** Spotify's sign-in and those it leads to stay the phone's; its player is the desktop's (BridgeUa.isSpotifySignIn). */
        fun isSpotifySignIn(host: String?): Boolean = host?.lowercase()?.let { it == "accounts.spotify.com" || it == "challenge.spotify.com" || it == "facebook.com" || it.endsWith(".facebook.com") || it == "appleid.apple.com" } == true
    }
}

/** The face for a page of [host], in a view that started with [face]. For the views: a sign-in passes from one site to another. */
fun faceAt(face: PhoneFace, host: String?): PhoneFace = when {
    face == PhoneFace.OWN || host == null || host == "127.0.0.1" -> face
    PhoneBrowser.isGoogle(host) -> PhoneFace.OWN
    PhoneBrowser.isSpotifySignIn(host) -> PhoneFace.PHONE
    else -> PhoneFace.DESKTOP
}

/** Google's sign-in for another service asks which account, each time (WebLoginActivity.withAccountChoice); null: the address is fine as it is. */
fun withAccountChoice(url: String): String? {
    if (!url.startsWith("https://accounts.google.com/o/oauth2/") || Regex("[?&]prompt=").containsMatchIn(url)) return null
    val (page, mark) = url.substringBefore('#') to url.substringAfter('#', "")
    return page + (if ('?' in page) "&" else "?") + "prompt=select_account" + if (mark.isEmpty()) "" else "#$mark"
}

/** The browser protocol's commands that the engine uses, done by a web view of the phone. Anything else is refused in words. */
private class PhoneLink(private val cdp: Cdp, private val views: PhoneViews, private val profile: String, private val face: PhoneFace, private val wide: Boolean) : CdpLink {
    private inner class Page(val id: String) : PhoneViewEvents {
        val view: PhoneView = views.open(profile, null, face, wide, this)
        @Volatile var going: Int? = null
        var watched = false; var heard = false; var stands = false
        /** The bodies the watched page's answers had, a few of the last. */
        val bodies = object : LinkedHashMap<String, String>() { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 40 }

        override fun arrived(url: String) {
            going?.let { going = null; answer(it, jsonOf("frameId" to "main")) }
            event("Page.frameNavigated", jsonOf("frame" to jsonOf("id" to "main", "url" to url)), id)
        }
        override fun loaded() = event("Page.loadEventFired", Cdp.EMPTY, id)
        override fun failed(why: String) { going?.let { going = null; answer(it, jsonOf("frameId" to "main", "errorText" to why)) } }
        /** iOS took the page away. */
        override fun closed(done: Boolean) = cdp.received(jsonOf("method" to Cdp.GONE).toString())
        override fun said(text: String) {
            val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            val request = o.text("id")
            when (o.text("kind")) {
                "call" -> event("Runtime.bindingCalled", jsonOf("name" to o.text("name"), "payload" to o.text("payload").orEmpty()), id)
                "request" -> if (watched) event("Network.requestWillBeSent", jsonOf("requestId" to request, "request" to jsonOf("url" to real(o.text("url")), "method" to o.text("method"), "headers" to (o.obj("headers") ?: Cdp.EMPTY))), id)
                "answer" -> if (watched && request != null) {
                    o.text("body")?.let { synchronized(bodies) { bodies[request] = it } }
                    event("Network.loadingFinished", jsonOf("requestId" to request), id)
                }
            }
        }
        fun hear() { if (!heard) { heard = true; view.listen() } }
    }
    private val pages = ConcurrentHashMap<String, Page>()

    private fun answer(id: Int, result: JsonObject) = cdp.received(jsonOf("id" to id, "result" to result).toString())
    private fun event(method: String, params: JsonObject, session: String) = cdp.received(jsonOf("method" to method, "params" to params, "sessionId" to session).toString())

    override fun close() { pages.values.forEach { it.view.close() }; pages.clear() }

    override fun send(text: String) {
        val o = Json.parseToJsonElement(text).jsonObject
        val id = (o["id"] as JsonPrimitive).content.toInt()
        val p = o.obj("params") ?: Cdp.EMPTY
        val page = o.text("sessionId")?.let { pages[it] }
        try {
            val method = o.text("method").orEmpty()
            if (method == "Page.navigate") { val at = page ?: throw IllegalStateException("no page"); return go(at, id, p.text("url").orEmpty()) }
            answer(id, does(method, p, page))
        } catch (e: Exception) { cdp.received(jsonOf("id" to id, "error" to jsonOf("message" to (e.message ?: "refused"))).toString()) }
    }

    private fun go(page: Page, id: Int, url: String) {
        if (page.stands) { page.view.blank(url.trimEnd('/')); return answer(id, jsonOf("frameId" to "main")) }
        page.going?.let { page.going = null; answer(it, jsonOf("frameId" to "main")) }
        if (url == "about:blank") return answer(id, jsonOf("frameId" to "main"))
        page.going = id
        page.view.load(url)
    }

    private fun does(method: String, p: JsonObject, page: Page?): JsonObject {
        fun here() = page ?: throw IllegalStateException("$method: no page")
        return when (method) {
            "Storage.getCookies" -> jsonOf("cookies" to Json.parseToJsonElement(views.cookies(profile)))
            "Storage.setCookies" -> { views.putCookies(profile, (p["cookies"] as JsonArray).toString()); Cdp.EMPTY }
            "Target.getTargets" -> jsonOf("targetInfos" to JsonArray(pages.keys.map { jsonOf("targetId" to it, "type" to "page") }))
            "Target.createTarget" -> jsonOf("targetId" to "p${pages.size + 1}".also { pages[it] = Page(it) })
            "Target.attachToTarget" -> jsonOf("sessionId" to p.text("targetId"))
            "Page.enable", "Runtime.enable", "Network.setBypassServiceWorker", "Browser.close" -> Cdp.EMPTY
            "Network.enable" -> { here().let { if (!it.stands && !it.watched) { it.watched = true; it.hear(); it.view.script(MIRROR) } }; Cdp.EMPTY }
            "Runtime.addBinding" -> { val name = p.text("name").orEmpty(); here().let { it.hear(); it.view.script(binding(name)) }; Cdp.EMPTY }
            "Page.addScriptToEvaluateOnNewDocument" -> { here().view.script(p.text("source").orEmpty()); Cdp.EMPTY }
            "Runtime.evaluate" -> jsonOf("result" to jsonOf("value" to here().view.ask(p.text("expression").orEmpty())?.let { Json.parseToJsonElement(it) }))
            "Network.getResponseBody" -> jsonOf("body" to (here().let { synchronized(it.bodies) { it.bodies[p.text("requestId")] } } ?: throw IllegalStateException("no body kept")))
            // What a site keeps in its storage, read from an empty page of ours ([BrowserSession.localStorage]).
            "Fetch.enable" -> { here().let { it.stands = true; it.watched = false }; Cdp.EMPTY }
            "Page.getFrameTree" -> jsonOf("frameTree" to jsonOf("frame" to jsonOf("id" to "main")))
            "Storage.getStorageKeyForFrame" -> jsonOf("storageKey" to "main")
            "DOMStorage.getDOMStorageItems" -> jsonOf("entries" to (here().view.ask("Object.keys(localStorage).map(function(k){return [k,String(localStorage.getItem(k))]})")?.let { Json.parseToJsonElement(it) } ?: JsonArray(emptyList())))
            else -> throw IllegalStateException("$method: not on a phone")
        }
    }

    companion object {
        /** One function of the page's window, as the protocol's binding: it takes a text. */
        fun binding(name: String) = "(function(){var h=webkit.messageHandlers.trackhop;window[${JsonPrimitive(name)}]=function(t){h.postMessage(JSON.stringify({kind:'call',name:${JsonPrimitive(name)},payload:String(t)}))}})();"

        /**
         * The page's requests and answers, told as they pass and not changed: what Android sees from outside its WebView,
         * which WebKit does not show. Only in a page nobody looks at. A worker's own requests are not seen.
         */
        val MIRROR = """(function(){
if(window.__trackhopSeen)return;Object.defineProperty(window,'__trackhopSeen',{value:1});
var h=webkit.messageHandlers.trackhop,n=0,mark=Math.random().toString(36).slice(2)+'-',Max=2000000;
function say(o){try{h.postMessage(JSON.stringify(o))}catch(e){}}
function abs(u){try{return new URL(u,document.baseURI).href}catch(e){return String(u)}}
function plain(x){var o={};try{new Headers(x||{}).forEach(function(v,k){o[k]=v})}catch(e){}return o}
function wanted(t){return /json|text/.test(t||'')}
var f=window.fetch;
if(f)window.fetch=function(a,b){var id=mark+(++n);
try{var r=a instanceof Request?a:null,head=r?plain(r.headers):{};if(b&&b.headers)Object.assign(head,plain(b.headers));
say({kind:'request',id:id,url:abs(r?r.url:a),method:(b&&b.method)||(r&&r.method)||'GET',headers:head})}catch(e){}
var p=f.apply(this,arguments);
p.then(function(r){if(!wanted(r.headers.get('content-type')))return say({kind:'answer',id:id});r.clone().text().then(function(t){say({kind:'answer',id:id,body:t.length<Max?t:undefined})},function(){})},function(){});
return p};
var X=XMLHttpRequest.prototype,open=X.open,send=X.send,set=X.setRequestHeader,about=new WeakMap();
X.open=function(m,u){about.set(this,{id:mark+(++n),method:String(m),url:abs(u),headers:{}});return open.apply(this,arguments)};
X.setRequestHeader=function(k,v){var o=about.get(this);if(o)o.headers[String(k).toLowerCase()]=String(v);return set.apply(this,arguments)};
X.send=function(){var x=this,o=about.get(x);if(o){say({kind:'request',id:o.id,url:o.url,method:o.method,headers:o.headers});
x.addEventListener('load',function(){var t;try{if(wanted(x.getResponseHeader('content-type')))t=x.responseType===''||x.responseType==='text'?x.responseText:x.responseType==='json'?JSON.stringify(x.response):undefined}catch(e){}
say({kind:'answer',id:o.id,body:t&&t.length<Max?t:undefined})})}
return send.apply(this,arguments)};
})();"""
    }
}

/** Only for the tests: every site is a made-up one at [at], and a request its page makes to [at]/as/<host>/… counts as one to that host. */
fun phonePretends(at: String) {
    pretended = at
    for (real in WebSites.all) WebSites.forTests[real.serviceId] = WebSite(
        real.serviceId, real.name, "$at/site/${real.serviceId}/login", "$at/site/${real.serviceId}/home",
        real.cookies?.let { WebSite.Cookies(listOf("127.0.0.1"), it.signedIn, it.keep) }, real.storage?.let { WebSite.Storage(at, it.read) }, real.request?.let { r -> { url, headers -> r(real(url)!!, headers) } },
        real.pick?.let { { all -> all.firstOrNull { it.name == "at-acbit" }?.let { jsonOf("domain" to "music.amazon.it", "cookies" to "at-acbit=${it.value}").toString() } } },
    )
    AmazonWebServerProvider.address = { "$at/site/${AmazonWebServerProvider.SERVICE}/home" }
    AppleKeyPage.musicKit = at
}
private var pretended: String? = null
/** Where a page of a site is really read: the tests' own server, when there is one. */
internal fun pretendedAddress(url: String): String = pretended?.let { "$it/as/" + url.removePrefix("https://") } ?: url
internal fun realAddress(url: String): String = real(url) ?: url
private fun real(url: String?): String? = pretended?.let { p -> url?.takeIf { it.startsWith("$p/as/") }?.let { "https://" + it.removePrefix("$p/as/") } } ?: url
