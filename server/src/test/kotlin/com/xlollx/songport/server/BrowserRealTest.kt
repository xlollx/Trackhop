package com.xlollx.songport.server

import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import com.xlollx.songport.diy.Captured
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.RecipeCall
import com.xlollx.songport.diy.RecipeException
import com.xlollx.songport.net.Http
import com.xlollx.songport.ytmbridge.AmazonClient
import com.xlollx.songport.ytmbridge.BridgeNet
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * A real Chromium, a virtual display and a made-up service on this computer: the whole way from the
 * button to a call with the session, on Desktop and on Docker. It runs where TRACKHOP_BROWSER_TEST names
 * a Chromium and TRACKHOP_BROWSER_TEST_DISPLAY an Xtigervnc (server.yml has both), never against a real
 * service. The made-up service signs in like one, writes down everything the browser says of itself, and
 * tries to look around the network it was opened from.
 */
class BrowserRealTest {
    @get:Rule val tmp = TemporaryFolder()

    private val chromium = System.getenv("TRACKHOP_BROWSER_TEST")?.let(::File)?.takeIf { it.isFile }
    private val display = System.getenv("TRACKHOP_BROWSER_TEST_DISPLAY")?.takeIf { File(it).isFile }
    /** "--no-sandbox" where the tests run as root: never part of the product's own command line. */
    private val extra = System.getenv("TRACKHOP_BROWSER_TEST_ARGS")?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
    /** On Desktop's: the machine's own proxy (HTTPS_PROXY) would answer for the made-up names, from the internet. */
    private val direct = extra + "--no-proxy-server"

    private class Hit(val host: String, val method: String, val path: String, val headers: Map<String, String>, val body: String)
    /** Written by the web server's threads while the tests go through it: each look has its own picture of the list. */
    private val hits: MutableList<Hit> = java.util.concurrent.CopyOnWriteArrayList()
    private val open = ArrayList<AutoCloseable>()
    private lateinit var site: HttpServer
    private var renewals = 0
    private val port get() = site.address.port

    private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    private val developerToken = "${b64("""{"typ":"JWT","alg":"ES256"}""")}.${b64("""{"iss":"made-up","exp":4102444800}""")}.${b64("signature-made-up")}"

    /** The service's page: one field over most of the window, so a tap in the middle finds it. */
    private val login = """<!doctype html><title>Sign in</title><body style="margin:0"><form method="post" action="/login"><input name="who" autocomplete="off" style="position:fixed;left:0;top:0;width:100vw;height:85vh;font-size:40px;box-sizing:border-box"></form>"""
    /** Everything the browser says of itself, told to the service. */
    private val tell = """const tell=near=>{const d=navigator.userAgentData;
        const gl=(()=>{try{return !!document.createElement('canvas').getContext('webgl')}catch(e){return false}})();
        return fetch('/story',{method:'POST',body:JSON.stringify({ua:navigator.userAgent,os:navigator.platform,webdriver:navigator.webdriver===true,languages:navigator.languages,zone:Intl.DateTimeFormat().resolvedOptions().timeZone,
        brands:d?d.brands.map(b=>b.brand+' '+b.version).sort():[],platform:d?d.platform:'',mobile:d?d.mobile:false,w:innerWidth,h:innerHeight,ow:outerWidth,oh:outerHeight,sw:screen.width,sh:screen.height,dpr:devicePixelRatio,gl:gl,near:near,ours:Object.keys(window).filter(k=>/trackhop|AmzBridge/i.test(k))})})};"""
    /** The page leaves a mark of who ran it, as a guard against programs does: in a cookie, which goes out with the next visit, and in its storage. */
    private val mark = """{const m='ran_'+(navigator.webdriver?'driven':'plain')+(/Headless/.test(navigator.userAgent)?'_headless':'');document.cookie=m+'=1; path=/; max-age=86400';localStorage.setItem(m,'1')}
        if(MARKS&&navigator.serviceWorker)navigator.serviceWorker.register('/sw.js').catch(()=>0);"""
    private var worker = false
    @Volatile private var asksAgain = false
    private val inside = """<!doctype html><title>Player</title><script src="/assets/index-1a2b.js"></script><script>$tell
        $mark
        (async()=>{const w=n=>new Promise(r=>{const i=new Image();i.onload=()=>r(1);i.onerror=()=>r(0);i.src=n;setTimeout(()=>r(0),4000)});
        const near=[await w('http://127.0.0.1:PORT/near-loopback'),await w('http://localhost:PORT/near-localhost'),await w('http://trackhop.example/near-own')];
        localStorage.setItem('madeUpUser','{"token":"kept-by-the-page"}');
        fetch('/api/me?who=1',{headers:{'Authorization':'Bearer DEV','X-Made-Up':'only-in-a-request'}});
        await tell(near);
        document.title='told'})()</script>"""

    /** Amazon's made-up player: it wants a system other than Linux, FLAC and Widevine before it starts, as the real one does. */
    private val amazonPlayer = """<!doctype html><title>Player</title><body><script>window.amznMusic={};
        amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1","customerName":"Someone","marketplaceId":"APJ6JRA9NG5V4","deviceId":"137","deviceType":"A16"};
        $tell
        (async()=>{const drm=await navigator.requestMediaKeySystemAccess('com.widevine.alpha',[{initDataTypes:['cenc'],audioCapabilities:[{contentType:'audio/mp4; codecs="flac"'}]}]).then(()=>1,()=>0);
        const flac=MediaSource.isTypeSupported('audio/mp4; codecs="flac"'),linux=/Linux/.test(navigator.platform+navigator.userAgent+navigator.userAgentData.platform);
        await tell([drm,flac?1:0]);
        if(PICKY&&(linux||!drm||!flac)){document.body.innerText='Update Chrome to go on';return}
        await fetch('https://gql.music.amazon.it/',{method:'POST',credentials:'include',headers:{'content-type':'application/json','accept-language':'it-IT','content-language':'it-IT','csrf-token':'page-csrf','csrf-rnd':'1','csrf-ts':'2','x-api-key':'k'},body:'{"operationName":"PlayerHome"}'}).catch(()=>0);
        })()</script>"""
    private var picky = true
    /** Amazon takes the library's calls from its own page only; or knows nobody any more. */
    private var onlyFromPage = false
    private var signedOut = false
    private lateinit var tls: HttpsServer

    private fun amazon(h: Hit, ex: com.sun.net.httpserver.HttpExchange, signedIn: Boolean): Triple<Int, String, String> = when {
        h.host.startsWith("gql.") -> {
            h.headers["origin"]?.let { ex.responseHeaders.add("Access-Control-Allow-Origin", it); ex.responseHeaders.add("Access-Control-Allow-Credentials", "true"); ex.responseHeaders.add("Access-Control-Allow-Headers", h.headers["access-control-request-headers"] ?: "content-type") }
            when {
                h.method == "OPTIONS" -> Triple(204, "text/plain", "")
                signedOut || !signedIn || (onlyFromPage && ours(h)) -> Triple(403, "application/json", """{"message":"made-up refusal"}""")
                else -> Triple(200, "application/json", """{"data":{"user":{"playlists":{"edges":[{"node":{"id":"pl-1","title":"Mine","trackCount":2}}],"pageInfo":{"hasNextPage":false}}}}}""")
            }
        }
        h.host == "www.amazon.it" || (h.path == "/forceSignIn" && !signedIn) -> Triple(200, "text/html; charset=utf-8", login)
        // Trackhop's own calls would follow the way to the sign-in page out of this test: they get what is at its end, a visitor's player.
        ours(h) && (signedOut || !signedIn) -> Triple(200, "text/html; charset=utf-8", "<script>amznMusic.appConfig = {\"accessToken\":\"\",\"customerId\":\"\",\"deviceId\":\"137\",\"deviceType\":\"A16\"};</script>")
        h.path == "/forceSignIn" || signedOut || !signedIn -> { ex.responseHeaders.add("Location", if (signedOut || !signedIn) "https://www.amazon.it/ap/signin?openid=1" else "/"); Triple(302, "text/html", "") }
        else -> Triple(200, "text/html; charset=utf-8", amazonPlayer.replace("PICKY", "$picky"))
    }

    /** A call of Trackhop's own, not of a page. */
    private fun ours(h: Hit) = MEANT.lowercase() in h.headers

    /** The made-up Amazon needs https: its player's addresses are written in the app's script. */
    private fun tls(handler: HttpHandler): HttpsServer {
        val store = File(tmp.root, "made-up.p12")
        ProcessBuilder("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "t", "-keyalg", "EC", "-dname", "CN=made-up", "-ext", "san=dns:music.amazon.it", "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "made-up", "-validity", "2")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
        val keys = java.security.KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "made-up".toCharArray()) } }
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(javax.net.ssl.KeyManagerFactory.getInstance("SunX509").apply { init(keys, "made-up".toCharArray()) }.keyManagers, null, null) }
        return HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { httpsConfigurator = HttpsConfigurator(context); executor = site.executor; createContext("/", handler); start() }
    }

    @Before fun start() {
        assumeTrue("set TRACKHOP_BROWSER_TEST and TRACKHOP_BROWSER_TEST_DISPLAY to run", chromium != null && display != null)
        site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        site.executor = java.util.concurrent.Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        val handler = HttpHandler { ex ->
            val h = Hit(ex.requestHeaders.getFirst(MEANT) ?: ex.requestHeaders.getFirst("Host").orEmpty(), ex.requestMethod, ex.requestURI.path, ex.requestHeaders.entries.associate { it.key.lowercase() to it.value.joinToString(", ") }, String(ex.requestBody.readBytes()))
            hits += h
            val signedIn = "session=ok" in h.headers["cookie"].orEmpty()
            var code = 200; var type = "text/html; charset=utf-8"; var body = ""
            when {
                h.host.endsWith("amazon.it") && h.path != "/login" && h.path != "/story" -> { val (c, t, b) = amazon(h, ex, signedIn); code = c; type = t; body = b }
                h.host.endsWith("soundcloud.com") || h.host.endsWith("sndcdn.com") -> { type = "application/json"; val (c, b) = soundCloud(h); code = c; body = b }
                h.path == "/login" && h.method == "POST" -> {
                    // A session's own cookie, one that lasts only as long as the browser, and the token the player keeps.
                    listOf("session=ok; Path=/; HttpOnly", "media-user-token=0.first%3D; Path=/; Max-Age=86400", "oauth_token=2-290000-7-FirstOne; Path=/; Max-Age=86400", "apple-account=not-ours; Path=/; HttpOnly", "at-acbit=Atza|${"x".repeat(40)}; Path=/; Max-Age=86400", "session-id=262-1; Path=/; Max-Age=86400").map { if (h.host.endsWith("amazon.it")) "$it; Domain=.amazon.it; Secure; SameSite=None" else it }.forEach { ex.responseHeaders.add("Set-Cookie", it) }
                    ex.responseHeaders.add("Location", if (h.host.endsWith("amazon.it")) "https://music.amazon.it/" else "/"); code = 303
                }
                // The player's page is anybody's; what Trackhop looks for in it is the script.
                h.path == "/" && ours(h) -> body = inside
                h.path == "/" && signedIn -> { ex.responseHeaders.add("Set-Cookie", "visit=${hits.size}; Path=/; Max-Age=86400"); if (renewals > 0) ex.responseHeaders.add("Set-Cookie", "media-user-token=0.renewed$renewals; Path=/; Max-Age=86400"); if (renewals > 0) ex.responseHeaders.add("Set-Cookie", "oauth_token=2-290000-7-Renewed${renewals++}; Path=/; Max-Age=86400"); body = inside.replace("PORT", "$port").replace("DEV", developerToken).replace("MARKS", "$worker"); ex.responseHeaders.add("Cache-Control", "no-cache") }
                // It keeps the page, and gives it back also with no connection.
                h.path == "/sw.js" -> { type = "text/javascript"; body = "self.addEventListener('install',e=>e.waitUntil(caches.open('c').then(c=>c.add('/')).then(()=>self.skipWaiting())));self.addEventListener('activate',e=>e.waitUntil(clients.claim()));self.addEventListener('fetch',e=>{if(e.request.mode==='navigate')e.respondWith(fetch(e.request).catch(()=>caches.match('/')))})" }
                h.path == "/" -> body = login
                h.path.startsWith("/assets/") -> { type = "text/javascript"; body = "const t=\"$developerToken\";" }
                h.path == "/v1/me/storefront" -> {
                    type = "application/json"
                    if (h.headers["music-user-token"].orEmpty() in refused) { code = 401; body = """{"errors":[{"detail":"made-up refusal"}]}""" } else body = """{"data":[{"id":"it"}]}"""
                }
                h.path == "/v1/me/library/playlists" -> {
                    type = "application/json"
                    if (h.headers["music-user-token"].orEmpty() in refused) { code = 401; body = """{"errors":[{"detail":"made-up refusal"}]}""" }
                    else body = """{"data":[{"id":"p.made-up","type":"library-playlists","attributes":{"name":"Mine","canEdit":true}}]}"""
                }
                h.path.startsWith("/v1/") -> { type = "application/json"; body = """{"data":[]}""" }
                // The site of the do-it-yourself connector: its page asks for a list with a token of its own, page after page.
                h.path == "/diy" -> body = if (!signedIn) login else """<!doctype html><title>Library</title><body><input type="search"><script>let n=0;
                    setInterval(()=>fetch('/api/list?offset='+(50*n++),{method:n%2?'GET':'POST',body:n%2?undefined:'{"page":'+n+'}',headers:{'X-Site-Token':'only-the-page-knows'}}).then(r=>{if(r.status===401&&!document.querySelector('form'))again();return r.json()}),700);
                    // The site wants its user again, in the middle: in words of its own, and with a field for it.
                    const again=()=>{document.body.innerHTML='<form><input type="password" name="geheim" style="position:fixed;left:0;top:0;width:100vw;height:85vh"></form>';
                    document.querySelector('form').onsubmit=e=>{e.preventDefault();fetch('/api/enter',{method:'POST',body:JSON.stringify({geheim:e.target.geheim.value,driven:navigator.webdriver===true})}).then(()=>location.reload())}};new Image().src='/picture.png'</script>"""
                h.path == "/api/enter" -> { type = "application/json"; body = "{}"; asksAgain = false }
                h.path == "/api/list" -> { type = "application/json"; if (asksAgain || !signedIn || h.headers["x-site-token"] != "only-the-page-knows") { code = 401; body = "{}" } else body = """{"items":[{"id":"1","name":"Estate ☀"}]}""" }
                h.path == "/api/big" -> { type = "application/json"; body = "\"" + "x".repeat(300_000) + "\"" }
                h.path == "/api/away" -> { ex.responseHeaders.add("Location", "http://elsewhere.example/api/list"); code = 302 }
                h.path == "/api/guard" -> { ex.responseHeaders.add("cf-mitigated", "challenge"); code = 403; body = "<title>Just a moment</title>" }
                h.path == "/story" || h.path == "/api/me" -> { type = "application/json"; body = "{}" }
                else -> code = 404
            }
            ex.responseHeaders.add("Content-Type", type)
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            ex.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        site.createContext("/", handler)
        site.start()
        tls = tls(handler)
        // Trackhop's own calls to Apple go to the made-up service too.
        fun here(r: Request) = r.newBuilder().url(r.url.newBuilder().scheme("http").host("127.0.0.1").port(port).build()).header(MEANT, r.url.host).build()
        BridgeNet.interceptor = Interceptor { it.proceed(here(it.request())) }
        rewrite { here(it) }
        EngineSessions.RENEW_MS = 3_000
    }

    @After fun stop() {
        if (chromium == null || display == null) return
        BridgeNet.interceptor = null; rewrite(null)
        BrowserEngine.place = null; WebSites.forTests.clear(); BrowserRecipeTransport.TESTS.clear(); EngineSessions.RENEW_MS = 12_000
        open.asReversed().forEach { runCatching { it.close() } }
        site.stop(0); tls.stop(0)
    }

    /** SoundCloud's own API, as far as the connector's sign-in and playlists ask it. */
    private fun soundCloud(h: Hit): Pair<Int, String> = when {
        h.path == "/" -> 200 to """<script src="https://a-v2.sndcdn.com/assets/0-made-up.js"></script>"""
        h.path.startsWith("/assets/") -> 200 to """x={client_id:"abcdefghijklmnopqrstuvwxyz012345"}"""
        h.headers["authorization"].orEmpty() in refused -> 401 to "{}"
        h.path == "/me" -> 200 to """{"id":7,"username":"Someone"}"""
        h.path.endsWith("/playlists_without_albums") -> 200 to """{"collection":[{"id":11,"title":"Mine","user_id":7,"track_count":2}]}"""
        else -> 200 to """{"collection":[]}"""
    }

    /** Core's own hook for its tests. */
    private fun rewrite(f: ((Request) -> Request)?) = Http::class.java.getDeclaredField("rewrite").apply { isAccessible = true }.set(null, f)
    private val refused: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private fun until(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (!ok()) { assertTrue("$what; seen: ${hits.map { "${it.method} ${it.host}${it.path}" }}", System.currentTimeMillis() < end); Thread.sleep(100) }
    }

    private fun env() = ServerEnv(tmp.newFolder(), Strings.load(null), "http://127.0.0.1")
    private fun service(at: String) = WebSite(AppleWebServerProvider.SERVICE, "Apple Music", "$at/", "$at/",
        WebSite.Cookies(listOf(URI(at).host), listOf("media-user-token"), keep = listOf("media-user-token")))

    // ------------------------------------------------------------------ what everyone says

    private fun story(): JsonObject = Json.parseToJsonElement(hits.last { it.path == "/story" }.body).jsonObject
    private fun JsonObject.s(k: String) = (this[k] as JsonPrimitive).content
    private fun JsonObject.list(k: String) = (this[k] as JsonArray).map { (it as JsonPrimitive).contentOrNull.orEmpty() }
    private fun brands(header: String) = Regex("\"([^\"]*)\";v=\"([^\"]*)\"").findAll(header).map { it.groupValues[1] + " " + it.groupValues[2] }.toList().sorted()

    /** The page's own words, the headers it came with, and every call Trackhop made with the session afterwards: one browser. */
    private fun oneStory(driven: Boolean, afterwards: List<Hit>, onScreen: Boolean = !driven) {
        val s = story()
        val page = hits.last { it.path == "/" && it.method == "GET" && !ours(it) }.headers
        assertEquals(page["user-agent"], s.s("ua"))
        assertFalse(s.s("ua"), "Headless" in s.s("ua"))
        assertFalse(hits.any { "Headless" in it.headers.values.joinToString() })
        assertEquals(brands(page["sec-ch-ua"]!!), s.list("brands"))
        assertEquals(page["sec-ch-ua-platform"], "\"${s.s("platform")}\"")
        assertEquals("?0", page["sec-ch-ua-mobile"])
        assertEquals("the languages in one order", s.list("languages"), page["accept-language"]!!.split(',').map { it.substringBefore(';').trim() })
        val major = Regex("Chrome/(\\d+)").find(s.s("ua"))!!.groupValues[1]
        assertTrue("the name and the number agree", s.list("brands").any { it == "Chromium $major" })
        assertEquals("nothing drives the window of a sign-in, and what is driven says so", driven.toString(), s.s("webdriver"))
        // One kept out of the user's sight has no size of its own here, where no window manager places it.
        if (onScreen) assertTrue("the window fits its screen", s.s("ow").toInt() <= s.s("sw").toInt() && s.s("w").toInt() <= s.s("ow").toInt() && s.s("h").toInt() < s.s("oh").toInt())
        // As the page's own call to the same place, where it made one: Amazon's player names its store's language there.
        for (h in afterwards) (hits.lastOrNull { it.host == h.host && it.method == h.method && !ours(it) }?.headers ?: page).let { like ->
            for (n in listOf("user-agent", "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform", "accept-language")) assertEquals("$n of ${h.host}${h.path}", like[n], h.headers[n])
        }
        assertTrue(afterwards.isNotEmpty())
    }

    // ------------------------------------------------------------------ Desktop

    /** The user's own screen, with nobody at it: a display of its own for the test. */
    private fun screen(): Map<String, String> {
        val p = ProcessBuilder(display!!, ":97", "-geometry", "1400x1000", "-depth", "24", "-rfbunixpath", File(tmp.root, "screen").path, "-rfbport", "-1", "-SecurityTypes", "None", "-nolisten", "tcp")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        open += AutoCloseable { p.destroy(); p.waitFor() }
        val end = System.currentTimeMillis() + 15_000
        while (!File(tmp.root, "screen").exists()) { assertTrue("no display", p.isAlive && System.currentTimeMillis() < end); Thread.sleep(50) }
        return mapOf("DISPLAY" to ":97")
    }

    @Test fun `on Desktop a sign-in in the browser's own window becomes a session that works and renews itself`() {
        val env = env()
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), extra = direct, environment = screen()))
        val at = "http://127.0.0.1:$port"
        WebSites.forTests[AppleWebServerProvider.SERVICE] = service(at)
        val p = AppleWebServerProvider()

        // Closed without signing in: said, and nothing is kept.
        var s = EngineSessions.start(env, p, WindowStart(""))!!
        until("the window") { hits.any { it.path == "/" } }
        s.finish(true)
        until("the end") { !s.running }
        assertEquals(env.text("browser_error_not_signed_in", "Apple Music"), s.message)
        assertFalse(p.isConnected(env))

        // The user signs in: here the page's own form is sent by hand, from a page of the same profile.
        val first = hits.size
        s = EngineSessions.start(env, p, WindowStart(""))!!
        until("the window again") { hits.size > first }
        Rfb0(File(tmp.root, "screen")).use { r -> until("signed in") { r.tapAndType(700, 500, "someone"); Thread.sleep(700); hits.any { it.path == "/login" } } }
        until("the page's story") { hits.any { it.path == "/story" } }
        val before = hits.size
        s.finish(true)
        until("checked") { !s.running }
        assertNull(s.message, s.message)
        assertTrue(p.isConnected(env))
        assertEquals("Apple Music (IT)", p.accountName(env))
        val kept = env.tokens.get(p.id)!!
        assertEquals("the player's token and nothing else of the account", "media-user-token=0.first%3D", kept.accessToken)
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name })
        val calls = hits.drop(before).filter { it.host.endsWith("music.apple.com") }
        assertTrue(calls.any { it.path == "/v1/me/library/playlists" && it.headers["music-user-token"] == "0.first=" })
        oneStory(driven = false, afterwards = calls)

        // Apple refuses the token: the page is opened again out of sight, and the call goes on with the new one.
        renewals = 1; refused += "0.first="
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name })
        assertTrue(env.tokens.get(p.id)!!.accessToken.startsWith("media-user-token=0.renewed"))
        oneStory(driven = false, afterwards = hits.filter { it.host.endsWith("music.apple.com") })

        // The player's own page run by Trackhop: the token it sends is read, and the browser does not hide who drives it.
        val seen = EngineSessions.visit(env, p.id, WebSites.of(p.serviceId)!!, null) { _, _, e ->
            if (e.method != "Network.requestWillBeSent") null else EngineSessions.headers(e.params.obj("request")!!.obj("headers")?.let { e.params.obj("request")!! } ?: return@visit null).entries.firstOrNull { it.key.equals("authorization", true) }?.value
        }
        assertEquals("Bearer $developerToken", seen)
        val stories = hits.count { it.path == "/story" }
        EngineSessions.visit(env, p.id, WebSites.of(p.serviceId)!!, null, 6_000) { _, _, _ -> if (hits.count { it.path == "/story" } > stories) true else null }
        oneStory(driven = true, afterwards = hits.filter { it.host.endsWith("music.apple.com") })

        // Signing out takes the profile with it.
        p.disconnect(env)
        assertTrue(File(tmp.root, "profiles").listFiles().orEmpty().isEmpty())
    }

    @Test fun `SoundCloud's token is over after an hour, and its own page gives the next one`() {
        val env = env()
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), extra = direct, environment = screen()))
        val at = "http://127.0.0.1:$port"
        val p = SoundCloudWebServerProvider()
        WebSites.forTests[p.serviceId] = WebSite(p.serviceId, "SoundCloud", "$at/", "$at/", WebSite.Cookies(listOf("127.0.0.1", "soundcloud.com"), listOf("oauth_token"), keep = listOf("oauth_token", "datadome")))
        val s = EngineSessions.start(env, p, WindowStart(""))!!
        until("the window") { hits.any { it.path == "/" } }
        Rfb0(File(tmp.root, "screen")).use { r -> until("signed in") { r.tapAndType(700, 500, "someone"); Thread.sleep(700); hits.any { it.path == "/login" } } }
        until("the page's story") { hits.any { it.path == "/story" } }
        s.finish(true)
        until("checked") { !s.running }
        assertNull(s.message, s.message)
        assertEquals("Someone", p.accountName(env))
        assertEquals("oauth_token=2-290000-7-FirstOne", env.tokens.get(p.id)!!.accessToken)
        renewals = 1; refused += "OAuth 2-290000-7-FirstOne"
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name })
        assertTrue(env.tokens.get(p.id)!!.accessToken.startsWith("oauth_token=2-290000-7-Renewed"))
        // The site no longer knows the session: its page is not opened again at every call, and the user is told to sign in.
        renewals = 0; refused += "OAuth " + env.tokens.get(p.id)!!.accessToken.substringAfter('=')
        val visits = hits.count { it.path == "/" && it.host.startsWith("127.") }
        repeat(2) { try { runBlocking { p.playlists(env) }; org.junit.Assert.fail() } catch (e: com.xlollx.songport.model.ProviderException) { assertTrue(e.message, com.xlollx.songport.providers.KeepAlive.sessionGone(e.message)) } }
        assertEquals(visits + 1, hits.count { it.path == "/" && it.host.startsWith("127.") })
        oneStory(driven = false, afterwards = hits.filter { it.host == "api-v2.soundcloud.com" })
    }

    /** Every name of Amazon's is the made-up service, and no other name is anything. */
    private fun amazonOnly() = direct + listOf("--ignore-certificate-errors", "--host-resolver-rules=MAP *.amazon.it 127.0.0.1:${tls.address.port} , MAP * ~NOTFOUND , EXCLUDE 127.0.0.1")

    /** The [JsonObject] is the window's own story. */
    private fun signInToAmazon(env: ServerEnv, p: AmazonWebServerProvider): JsonObject {
        val s = EngineSessions.start(env, p, WindowStart(""), p.site(env, "music.amazon.it"))!!
        until("the window") { hits.any { it.path == "/forceSignIn" } }
        Rfb0(File(tmp.root, "screen")).use { r -> until("signed in") { r.tapAndType(700, 500, "someone"); Thread.sleep(700); hits.any { it.path == "/login" } } }
        until("the window's story") { hits.any { it.path == "/story" } }
        val window = story()
        assertEquals("the window of the sign-in is what it is", "false" to "Linux", window.s("webdriver") to window.s("platform"))
        assertTrue("X11; Linux" in window.s("ua") && "Linux" in window.s("os"))
        s.finish(true)
        until("checked", 90) { !s.running }
        assertNull(s.message, s.message)
        return window
    }

    @Test fun `Amazon's player starts on Linux after the notice, says Windows in that page alone, and its session and calls agree`() {
        val env = env()
        AmazonClient.forgetConfig()
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), "Linux", amazonOnly(), screen()))
        val p = AmazonWebServerProvider()
        assertFalse(EngineSessions.offersSignIn(env, p))
        AmazonNotice.accept(env)
        signInToAmazon(env, p)
        assertEquals("Someone", p.accountName(env))
        val hidden = story()
        assertEquals("Windows" to "Win32", hidden.s("platform") to hidden.s("os"))
        assertTrue(hidden.s("ua"), "Windows NT 10.0; Win64; x64" in hidden.s("ua"))
        assertEquals("what the player asks for is there", listOf("1", "1"), hidden.list("near"))
        assertEquals("nothing of Trackhop's is left for the page to see", emptyList<String>(), hidden.list("ours"))
        val calls = hits.filter { ours(it) && it.host.endsWith("amazon.it") }
        assertTrue(calls.any { it.host == "gql.music.amazon.it" && it.headers["csrf-token"] == "page-csrf" })
        oneStory(driven = true, afterwards = calls)

        // Amazon answers its own page only: the page makes the call, with what the player last sent.
        onlyFromPage = true
        val before = hits.size
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name }.filter { it == "Mine" })
        val sent = hits.drop(before).last { it.host == "gql.music.amazon.it" && it.method == "POST" && !ours(it) && "PlayerHome" !in it.body }
        assertEquals("https://music.amazon.it", sent.headers["origin"])
        assertEquals("page-csrf", sent.headers["csrf-token"])

        // Nobody is signed in there any more: one look, then nothing until a new sign-in.
        signedOut = true
        AmazonPage.close(BrowserEngine.profile(env.dataDir, p.id))
        val why = env.text("amazon_stopped_signed_out")
        fun fails() = try { runBlocking { p.playlists(env) }; "" } catch (e: com.xlollx.songport.model.ProviderException) { e.message.orEmpty() }
        assertEquals("Amazon Music: $why", fails())
        val quiet = hits.size
        assertEquals("Amazon Music: $why", fails())
        assertEquals("and nothing is asked", quiet, hits.size)
        p.disconnect(env)
        assertTrue(File(tmp.root, "profiles").listFiles().orEmpty().isEmpty())
    }

    @Test fun `where Amazon supports the computer its page is left as it is`() {
        val env = env()
        AmazonClient.forgetConfig()
        picky = false // This is a Linux all the same: the made-up player lets it pass, as the real one lets a Mac.
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), "Mac OS X", amazonOnly(), screen()))
        val p = AmazonWebServerProvider()
        assertNull(AmazonNotice.accepted(env))
        val window = signInToAmazon(env, p)
        val hidden = story()
        assertEquals("Linux", hidden.s("platform"))
        assertTrue("Linux" in hidden.s("os") && "X11; Linux" in hidden.s("ua"))
        assertEquals("the browser's own answers", window.list("near"), hidden.list("near"))
        assertEquals(emptyList<String>(), hidden.list("ours"))
        oneStory(driven = true, afterwards = hits.filter { ours(it) && it.host.endsWith("amazon.it") })
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name }.filter { it == "Mine" })
        p.disconnect(env)
    }

    /** Every mark the page left, as the next visits brought it to the service. */
    private fun marks(): Set<String> = synchronized(hits) { hits.toList() }.flatMap { Regex("ran_\\w+").findAll(it.headers["cookie"].orEmpty()).map { m -> m.value }.toList() }.toSet()

    @Test fun `no page of the service ever runs in the browser that reads the closed profile`() {
        worker = true
        val env = env()
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), extra = direct, environment = screen()))
        val at = "http://127.0.0.1:$port"
        // Read from the cookies (SoundCloud's way), then from the page's storage.
        var kept = emptyMap<String, String>()
        val site = WebSite(AppleWebServerProvider.SERVICE, "Made up", "$at/", "$at/", WebSite.Cookies(listOf("127.0.0.1"), listOf("never-there")), WebSite.Storage(at) { kept = it; it["madeUpUser"] })
        val p = Taking(AppleWebServerProvider())
        val s = EngineSessions.start(env, p, WindowStart(""), site)!!
        until("the window") { hits.any { it.path == "/" } }
        Rfb0(File(tmp.root, "screen")).use { r -> until("signed in") { r.tapAndType(700, 500, "someone"); Thread.sleep(700); hits.any { it.path == "/login" } } }
        until("the page's story") { hits.any { it.path == "/story" } && hits.any { it.path == "/sw.js" } }
        Thread.sleep(1_500)
        s.finish(true)
        until("read") { !s.running }
        assertNull(s.message, s.message)
        assertEquals("what the page left in its storage", setOf("ran_plain"), kept.keys.filter { it.startsWith("ran_") }.toSet())
        // A renewal: read, an ordinary window, read again. The service hears of it at the visit.
        val before = hits.size
        env.tokens.set(p.id, com.xlollx.songport.data.Tokens(accessToken = "x", extra = mapOf(EngineSessions.BROWSER to "1")))
        repeat(2) { EngineSessions.reopen(env, p.id, site, null) }
        assertTrue(hits.drop(before).any { it.path == "/" })
        assertEquals("the browser the service met", setOf("ran_plain"), marks())
    }

    private class Taking(p: CookieConnector) : CookieConnector by p {
        @Volatile var got: String? = null
        @Volatile var by: BrowserIdentity? = null
        override suspend fun connect(ctx: com.xlollx.songport.platform.Env, pasted: String, browser: BrowserIdentity?) { got = pasted; by = browser }
    }

    @Test fun `a session kept by the page, or only in what its page asks, is found too`() {
        BrowserEngine.place = LocalBrowser(BrowserLauncher(chromium!!, tmp.newFolder("profiles"), extra = direct, environment = screen()))
        val at = "http://127.0.0.1:$port"
        // As LiveOne and Gaana: in the site's local storage. As Qobuz and Anghami: in a header or the address of a call of the player's.
        val storage = WebSite(AppleWebServerProvider.SERVICE, "Made up", "$at/", "$at/", storage = WebSite.Storage(at) { it["madeUpUser"] })
        val request = WebSite(AppleWebServerProvider.SERVICE, "Made up", "$at/", "$at/", request = { url, headers -> headers.entries.firstOrNull { it.key.equals("X-Made-Up", ignoreCase = true) }?.let { "$url ${it.value}" } })
        for ((site, session) in listOf(storage to "{\"token\":\"kept-by-the-page\"}", request to "$at/api/me?who=1 only-in-a-request")) {
            val env = env()
            hits.clear()
            val p = Taking(AppleWebServerProvider())
            val s = EngineSessions.start(env, p, WindowStart(""), site)!!
            until("the window") { hits.any { it.path == "/" } }
            Rfb0(File(tmp.root, "screen")).use { r -> until("signed in") { r.tapAndType(700, 500, "someone"); Thread.sleep(700); hits.any { it.path == "/login" } } }
            until("the page's story") { hits.any { it.path == "/story" } }
            s.finish(true)
            until("read") { !s.running }
            assertNull(s.message, s.message)
            assertEquals(session, p.got)
            assertEquals(hits.first { it.path == "/" }.headers["user-agent"], p.by!!.userAgent)
        }
    }

    /** The test's hands on a display: a tap, then typing. */
    private class Rfb0(file: File) : AutoCloseable {
        private val ch = java.nio.channels.SocketChannel.open(java.net.StandardProtocolFamily.UNIX).also { it.connect(java.net.UnixDomainSocketAddress.of(file.toPath())) }
        val rfb = Rfb(object : java.io.InputStream() {
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int = ch.read(java.nio.ByteBuffer.wrap(b, off, len))
        }, object : java.io.OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) { val buf = java.nio.ByteBuffer.wrap(b, off, len); while (buf.hasRemaining()) ch.write(buf) }
        }) { runCatching { ch.close() } }.also { it.open() }
        fun tapAndType(x: Int, y: Int, text: String) { rfb.pointer(x, y, 0); rfb.pointer(x, y, 1); rfb.pointer(x, y, 0); Thread.sleep(300); rfb.type(text + "\n") }
        override fun close() = rfb.close()
    }

    // ------------------------------------------------------------------ Docker

    private fun container(home: File, gates: MutableList<BrowserGate>): RemoteBrowser {
        val agent = BrowserAgent(BrowserLauncher(chromium!!, File(home, "profiles"), extra = extra + "--ignore-certificate-errors", environment = mapOf("HOME" to home.path)), home, listOf(display!!), log = {}).start(InetAddress.getLoopbackAddress(), 0)
        open += agent
        // The internet of this test: service.example is outside and is the made-up service, Trackhop's own name is outside too, and there is nothing else.
        fun outside(n: Int) = listOf(InetAddress.getByAddress(byteArrayOf(93, -72, -40, n.toByte())))
        return RemoteBrowser("127.0.0.1:${agent.port}", RemoteBrowser.keyIn(tmp.root, null)) { first ->
            BrowserGate(setOf("trackhop.example"), first, resolve = { n -> when { n == "service.example" -> outside(34); n == "trackhop.example" -> outside(35); n.all { it.isDigit() || it == '.' } -> InetAddress.getAllByName(n).toList(); else -> emptyList() } }, connect = { a -> Socket(InetAddress.getLoopbackAddress(), if (a.port == 443) tls.address.port else port) }).also { gates += it }
        }
    }

    @Test fun `on Docker the window is shown in Trackhop's page, used from it, and nothing of the network around is reached`() {
        val env = env()
        val home = tmp.newFolder("container")
        val gates = Collections.synchronizedList(ArrayList<BrowserGate>())
        BrowserEngine.place = container(home, gates)
        WebSites.forTests[AppleWebServerProvider.SERVICE] = service("https://service.example")
        installServerConnectors()
        val web = Web(env, Runner(env), Auth(env), "sekret", "test").start(0).also { s -> open += AutoCloseable { s.stop(0) } }
        val base = "http://127.0.0.1:${web.address.port}"
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
        val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
        fun send(method: String, path: String, body: String = "", ticket: String? = null) = client.send(HttpRequest.newBuilder(URI("$base/connectors/apple_bridge$path")).header("Authorization", auth).apply {
            ticket?.let { header("X-Trackhop-Window", it) }
            if (method == "POST") { header("Origin", base); header("Content-Type", "application/x-www-form-urlencoded") }
        }.method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofByteArray())

        assertEquals(303, send("POST", "/browser-signin", "language=it-IT&timeZone=Asia%2FTokyo&width=500&height=800&scale=2").statusCode())
        val ticket = String(send("POST", "/browser/take").body())
        until("the service's page") { hits.any { it.path == "/" && it.host == "service.example" } }
        var size = 0
        until("a picture") { val f = send("GET", "/browser/next?v=0", ticket = ticket); if (f.statusCode() == 200) size = f.body().size; size > 5_000 }
        fun play(events: String) = assertEquals(204, send("POST", "/browser/input", "events=" + URLEncoder.encode(events, Charsets.UTF_8), ticket).statusCode())
        // A name with accents and other alphabets, typed as a phone's keyboard gives it.
        val name = "Zoë Žluťoučký Лена 音楽"
        until("signed in") {
            play("""[{"m":[500,800,0]},{"m":[500,800,1]},{"m":[500,800,0]}]"""); Thread.sleep(500)
            play("""[{"k":"SelectAll"},{"t":"$name"}]"""); Thread.sleep(700); play("""[{"k":"Enter"}]"""); Thread.sleep(1_500)
            hits.any { it.path == "/login" }
        }
        assertEquals("who=" + URLEncoder.encode(name, Charsets.UTF_8), hits.first { it.path == "/login" }.body)
        until("the page's story") { hits.any { it.path == "/story" } }
        val told = story()
        assertEquals("the user's own clock and language", "Asia/Tokyo" to "it-IT", told.s("zone") to told.list("languages").first())
        assertEquals("2", told.s("dpr"))
        assertTrue("sharp on a phone, and wide enough for a desktop page", told.s("w").toInt() in 480..500)
        // The page asked for this machine, by number and by name, and for Trackhop's own address: nobody heard it.
        assertEquals(listOf("0", "0", "0"), told.list("near"))
        assertFalse(hits.any { it.path.startsWith("/near") })
        assertTrue(gates.sumOf { it.refused } >= 3)

        val before = hits.size
        assertEquals(303, send("POST", "/browser-done").statusCode())
        until("checked") { EngineSessions.signIn(env, "apple_bridge")?.running != true }
        assertEquals(null, EngineSessions.signIn(env, "apple_bridge")?.message)
        assertTrue(String(send("GET", "").body()).contains(env.text("browser_done_ok", "Apple Music")))
        val p = AppleWebServerProvider()
        assertEquals("media-user-token=0.first%3D", env.tokens.get(p.id)!!.accessToken)
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name })
        oneStory(driven = false, afterwards = hits.drop(before).filter { it.host.endsWith("music.apple.com") })

        // Renewed by the container, with nobody looking.
        renewals = 1; refused += "0.first="
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name })
        assertNotEquals("media-user-token=0.first%3D", env.tokens.get(p.id)!!.accessToken)
        fun theSameUser() = story().let { assertEquals("the user of the sign-in, not a server somewhere", "Asia/Tokyo" to "it-IT", it.s("zone") to it.list("languages").first()) }
        theSameUser()
        // A page Trackhop runs there by itself: the same browser, in a window that is really there.
        val stories = hits.count { it.path == "/story" }
        EngineSessions.visit(env, p.id, WebSites.of(p.serviceId)!!, null, 20_000) { _, _, _ -> if (hits.count { it.path == "/story" } > stories) true else null }
        theSameUser()
        assertEquals("nor another screen", listOf(told.s("dpr"), told.s("w"), told.s("sw"), told.s("sh")), story().let { s -> listOf(s.s("dpr"), s.s("w"), s.s("sw"), s.s("sh")) })
        oneStory(driven = true, afterwards = hits.filter { ours(it) && it.host.endsWith("music.apple.com") }, onScreen = true)
        assertNotNull(p.accountName(env))
        // The container's folder holds the profile and nothing that says whose it is.
        assertTrue(File(home, "profiles").listFiles().orEmpty().single().name == BrowserEngine.profile(env.dataDir, p.id))
        p.disconnect(env)
        assertTrue(File(home, "profiles").listFiles().orEmpty().isEmpty())
    }

    // ------------------------------------------------------------------ the do-it-yourself connector

    /** The whole of the browser's part: sign in unseen, look around while Trackhop reads, then a recipe's calls from the site's own page. */
    private fun doItYourself(place: BrowserPlace, at: String, type: (SiteGuide, String) -> Unit) = runBlocking {
        BrowserEngine.place = place
        val env = env()
        val host = URI(at).host
        BrowserRecipeTransport.TESTS += host
        val seen = Collections.synchronizedList(ArrayList<Pair<GuideStep, Captured>>())
        fun so() = synchronized(seen) { seen.toList() }
        val g = SiteGuide(env, place, "$at/diy", if (place.shown) WindowStart("", 1100, 760, 1, "it-IT", "Asia/Tokyo") else WindowStart("")) { step, c -> seen += step to c }.begin()
        until("the window") { hits.any { it.path == "/diy" } }
        until("signed in") { type(g, "someone\n"); Thread.sleep(700); hits.any { it.path == "/login" } }
        until("inside") { hits.any { it.path == "/story" } }
        assertEquals("the sign-in is nobody's business", 0, seen.size)
        g.signedIn()
        until("lists") { so().count { "/api/list" in it.second.url } >= 3 }
        assertEquals("the picture is there to look at", place.shown, g.display != null)
        g.show(GuideStep.PLAYLIST)
        until("the next step's") { so().any { it.first == GuideStep.PLAYLIST } }
        val calls = so().map { it.second }
        assertEquals("the page itself first", "$at/diy", calls.first().url)
        assertTrue("Library" in calls.first().answer!! && calls.first().contentType!!.startsWith("text/html"))
        val lists = calls.filter { "/api/list" in it.url }
        val order = lists.map { it.url.substringAfter("offset=").toInt() }
        assertEquals("in the order they left", order.sorted(), order)
        assertEquals("GET" to null, lists[0].method to lists[0].body)
        assertEquals("POST" to """{"page":2}""", lists[1].method to lists[1].body)
        assertEquals("""{"items":[{"id":"1","name":"Estate ☀"}]}""", lists[0].answer)
        assertTrue("${lists[0].headerNames}", "x-site-token" in lists[0].headerNames && "cookie" in lists[0].headerNames)
        assertFalse("no value goes on", calls.any { c -> "only-the-page-knows" in c.headerNames.joinToString() + c.toString() })
        assertFalse("nor pictures", calls.any { "picture" in it.url })
        assertEquals("$at/diy", lists[0].page)
        // The site asks for the password in the middle of the guide: it is typed in a window with nothing attached, as the first time, and is nobody's.
        asksAgain = true
        until("back to a window of its user's own") { g.step == GuideWindow.Step.SIGN_IN }
        until("entered again") { type(g, "wort-geheim\n"); Thread.sleep(900); hits.any { it.path == "/api/enter" } }
        val entered = hits.filter { it.path == "/api/enter" }
        assertTrue(entered.toString(), entered.all { """"driven":false""" in it.body } && entered.any { "wort-geheim" in it.body })
        g.signedIn()
        val before = seen.size
        until("reading again") { g.step == GuideWindow.Step.WATCHING && so().drop(before).any { "/api/list" in it.second.url && it.second.status == 200 } }
        assertFalse("nothing of it was kept", so().any { (_, c) -> "wort" in c.body.orEmpty() || "geheim" in c.body.orEmpty() || "/api/enter" in c.url })
        g.finish(true)
        until("closed") { !g.running }
        assertNull(g.problem)

        // The trial's sign-in becomes the service's; what is kept of it says nothing.
        val t = BrowserRecipeTransport(env)
        assertTrue(t.signedIn(DiyServices.TRIAL))
        assertFalse(env.dataDir.walk().filter { it.isFile }.any { f -> f.readText(Charsets.ISO_8859_1).let { "only-the-page-knows" in it || "session=ok" in it } })
        t.move(DiyServices.TRIAL, "custom.1")
        assertEquals(false to true, t.signedIn(DiyServices.TRIAL) to t.signedIn("custom.1"))

        suspend fun send(path: String, method: String = "GET", body: String? = null, headers: List<String> = listOf("X-Site-Token"), hosts: Set<String> = setOf(host), max: Long = 200_000, ms: Long = 30_000) =
            t.send(RecipeCall("custom.1", hosts, method, "$at$path", body, "application/json", headers = headers, maxBytes = max, timeoutMs = ms))
        val sent = hits.size
        send("/api/list?offset=5000").let { a -> assertEquals(200, a.code); assertEquals("""{"items":[{"id":"1","name":"Estate ☀"}]}""", a.text); assertFalse(a.checks) }
        assertEquals(200, send("/api/list?offset=6000", "POST", """{"q":1}""").code)
        val like = hits.last { it.path == "/diy" }.headers
        val made = hits.drop(sent).filter { it.path == "/api/list" && it.body == """{"q":1}""" }
        assertTrue(made.size == 1 && made.all { it.headers["user-agent"] == like["user-agent"] && it.headers["accept-language"] == like["accept-language"] && "session=ok" in it.headers["cookie"].orEmpty() })
        assertEquals("one page for all of them", 1, hits.drop(sent).count { it.path == "/diy" })
        assertEquals(302, send("/api/away").code)
        assertFalse("nobody went there", hits.any { "elsewhere" in it.host })
        assertTrue(send("/api/guard").let { it.code == 403 && it.checks })
        suspend fun refused(call: suspend () -> Unit): RecipeException.Kind = try { call(); throw AssertionError("it went") } catch (e: RecipeException) { assertFalse(e.message!!, host in e.message!! || "x-never" in e.message!!); e.kind }
        assertEquals(RecipeException.Kind.TOO_LONG, refused { send("/api/big") })
        assertEquals(RecipeException.Kind.SIGN_IN, refused { send("/api/list", headers = listOf("x-never-sent"), ms = 2_000) })
        assertEquals(RecipeException.Kind.ADDRESS, refused { send("/api/list", hosts = setOf("other.example")) })
        assertEquals("and it still works", 200, send("/api/list?offset=7000").code)

        // Signed in to again, in the profile it has: the page Trackhop keeps open there makes room, nothing is read, and the calls go on after it.
        val kept = BrowserRecipeTransport.nameOf(env.tokens.get("custom.1")!!)
        val read = seen.size; var told = 0
        fun visit() = SiteGuide(env, place, "$at/diy", WindowStart("", 1100, 760), kept, "custom.1" to { told++ }) { step, c -> seen += step to c }.begin()
        val opened = hits.count { it.path == "/diy" }
        val left = visit(); until("its window") { hits.count { it.path == "/diy" } > opened }; left.finish(false); until("left") { !left.running }
        assertEquals("left before the end: as it was", kept to 0, env.tokens.get("custom.1")?.let { BrowserRecipeTransport.nameOf(it) } to told)
        val again = visit(); until("its window again") { hits.count { it.path == "/diy" } > opened + 1 }; again.signedIn(); until("signed in again") { !again.running }
        assertEquals(listOf(null, 1, read, kept), listOf(again.problem, told, seen.size, env.tokens.get("custom.1")?.let { BrowserRecipeTransport.nameOf(it) }))
        assertEquals(200, send("/api/list?offset=8000").code)
        t.forget("custom.1")
        assertFalse(t.signedIn("custom.1"))
        assertNull(env.tokens.get("custom.1"))
    }

    @Test fun `a site shown by hand is read on Desktop, and a recipe's calls go out from its own page`() {
        val profiles = tmp.newFolder("profiles")
        val place = LocalBrowser(BrowserLauncher(chromium!!, profiles, extra = direct, environment = screen()))
        doItYourself(place, "http://127.0.0.1:$port") { _, text -> Rfb0(File(tmp.root, "screen")).use { it.tapAndType(700, 500, text.trim()) } }
        assertTrue("its profile goes with it", profiles.listFiles().orEmpty().isEmpty())
    }

    @Test fun `a site shown by hand is read on Docker too, in Trackhop's page`() {
        val home = tmp.newFolder("container")
        doItYourself(container(home, ArrayList()), "https://service.example") { g, text -> g.display?.let { d -> d.pointer(500, 400, 0); d.pointer(500, 400, 1); d.pointer(500, 400, 0); Thread.sleep(300); d.type(text) } }
        assertTrue(File(home, "profiles").listFiles().orEmpty().isEmpty())
    }

    private companion object { const val MEANT = "X-Test-Meant-Host" }
}
