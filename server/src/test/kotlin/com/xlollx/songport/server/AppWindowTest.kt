package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The pages inside the iPhone app (Auth.appRedirect): for its own window only, and each sign-in comes back to the app as on Android. */
class AppWindowTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var auth: Auth
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    @Before fun start() {
        Auth.appRedirect = "songport://callback"
        installServerConnectors()
        env = ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://127.0.0.1:0")
        env.store.updateSettings { it.copy(clientIds = mapOf("tidal" to "my-client")) }
        auth = Auth(env)
        server = Web(env, Runner(env), auth, null, "test", Html.Edition.DESKTOP).start(0, loopbackOnly = true)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() { Auth.appRedirect = null; server.stop(0) }

    private fun get(path: String, cookie: String? = null): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI(if (path.startsWith("http")) path else base + path)).apply { cookie?.let { header("Cookie", it) } }.build(), HttpResponse.BodyHandlers.ofString())
    private fun window(): String = get(LocalOwner.openUrl(base)).headers().firstValue("Set-Cookie").get().substringBefore(';')

    @Test fun onlyTheAppsWindowSeesThePages() {
        for (path in listOf("/", "/settings", "/health", "/logo.svg", "/api/v1/status", "/unlock/x")) assertEquals(path, 403, get(path).statusCode())
        val cookie = window()
        assertEquals(200, get("/", cookie).statusCode())
        assertEquals(403, get("/", "owner=made-up").statusCode())
    }

    @Test fun aCookieAnotherAppMayHaveSeenOpensNothingAnyMore() {
        val seen = window()
        LocalOwner.renew()
        assertEquals(403, get("/", seen).statusCode())
        assertEquals(200, get("/", window()).statusCode())
    }

    @Test fun theIPhonesOwnSettingsAreOnlyInItsApp() {
        val cookie = window()
        assertTrue(get("/settings", cookie).body().contains("This iPhone"))
        assertEquals("ask", PhoneSettings.longSync(env))
        PhoneSettings.save(env, mapOf("lock" to "on", "long" to "keep"))
        assertTrue(env.store.data.settings.appLock)
        assertEquals("keep", PhoneSettings.longSync(env))
        // Anything else a page may send is not a choice.
        PhoneSettings.save(env, mapOf("long" to "made up"))
        assertFalse(env.store.data.settings.appLock)
        assertEquals("keep", PhoneSettings.longSync(env))
        assertFalse(get("/settings", cookie).body().contains("Go on outside Trackhop"))
        // iOS 26 and later: a sync goes on off the screen, so nothing is asked and nothing has to stop.
        PhoneSettings.goesOn = true
        try {
            val page = get("/settings", cookie).body()
            assertTrue(page.contains("Go on outside Trackhop") && page.contains("Keep the screen on"))
            assertFalse(page.contains("Ask me each time") || page.contains("Stop when I leave Trackhop"))
        } finally { PhoneSettings.goesOn = false }
        Auth.appRedirect = null
        assertFalse(get("/settings", cookie).body().contains("This iPhone"))
    }

    /** With the app closed no schedule runs: a new sync starts by hand unless the person asks for more, and the page says why. */
    @Test fun aNewSyncIsStartedByHand() {
        val web = Web(env, Runner(env), auth, null, "test", Html.Edition.DESKTOP)
        assertTrue(web.timingFields(null).contains("""<option value="0" selected>"""))
        assertTrue(web.timingFields(null).contains("only while Trackhop is open"))
        Auth.appRedirect = null
        assertTrue(web.timingFields(null).contains("""<option value="1440" selected>"""))
        assertTrue(web.timingFields(null).let { "Trackhop is open" !in it && "time: " in it })
    }

    /** Every sentence of the app in each of the 12 languages, with the same places to fill; and none of them on a computer. */
    @Test fun theAppSpeaksTheTwelveLanguages() {
        fun texts(tag: String) = Strings.load(tag)
        val names = java.io.File("src/phone/connector-texts/values/strings.xml").readText().let { t -> Regex("name=\"(ios_[^\"]+)\"").findAll(t).map { it.groupValues[1] }.toList() }
        assertTrue(names.size > 50 && names.toSet().size == names.size)
        fun places(s: String) = Regex("%[0-9][$]s").findAll(s).map { it.value }.toSet()
        for (tag in Language.ALL.drop(1)) {
            val folder = java.io.File("src/phone/connector-texts/values-" + tag.replace("-", "-r") + "/strings.xml").inputStream().use(Strings::parse)
            for (n in names) assertTrue("$tag $n", folder.has(n) && places(folder.text(n)) == places(Strings.english.text(n)))
        }
        env.keyValues("ui")["language"] = "it"
        val cookie = window()
        assertTrue(get("/settings", cookie).body().let { "Questo iPhone" in it && "Tieni lo schermo acceso" in it && "questo computer" !in it })
        Auth.appRedirect = null
        assertTrue(get("/settings", cookie).body().let { "Questo iPhone" !in it && "questo computer" in it })
    }

    @Test fun whatOnlyAnotherDeviceCouldUseIsNotOffered() {
        val cookie = window()
        val tools = get("/tools", cookie).body()
        assertFalse(tools.contains("/tools/api\"") || tools.contains("/tools/devicelogs\""))
        assertTrue(tools.contains("/tools/backup\""))
        Auth.appRedirect = null
        assertTrue(get("/tools", cookie).body().contains("/tools/api\""))
    }

    /** Desktop's window hands a link to another site to the system's browser by a script of its own; the app sees every link itself. */
    @Test fun aLinkToAnotherSiteIsLeftToTheApp() {
        val cookie = window()
        assertFalse(get("/", cookie).body().contains("trackhop-external:"))
        Auth.appRedirect = null
        assertTrue(get("/", cookie).body().contains("trackhop-external:"))
    }

    @Test fun anAnswerInTheSystemsBrowserGoesOnToTheApp() {
        val r = get("/callback?code=a%2Bb&state=s")
        assertEquals(302, r.statusCode())
        assertEquals("songport://callback?code=a%2Bb&state=s", r.headers().firstValue("Location").get())
        // The app's own window ends it here: nobody asked for this one.
        assertFalse(get("/callback?code=a&state=s", window()).headers().firstValue("Location").orElse("").startsWith("songport:"))
    }

    @Test fun aSignInAsksForTheAppsAddress() {
        fun redirect(url: String) = URLDecoder.decode(Regex("redirect_uri=([^&]+)").find(url)!!.groupValues[1], Charsets.UTF_8)
        assertEquals("songport://callback", redirect(auth.begin(com.xlollx.songport.providers.TidalProvider(), base)!!))
        Auth.appRedirect = null
        assertTrue(redirect(auth.begin(com.xlollx.songport.providers.TidalProvider(), base)!!).startsWith("http"))
    }
}
