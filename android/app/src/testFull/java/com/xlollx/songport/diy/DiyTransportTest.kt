package com.xlollx.songport.diy

import android.content.Context
import com.xlollx.songport.net.Connectivity
import com.xlollx.songport.ytmbridge.WebEngine
import com.xlollx.songport.ytmbridge.WebEngine.Once
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.UnknownHostException

/** What the browser's transport refuses to send, and what it makes of what comes back. The browser is made up; the names lead where each test says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DiyTransportTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val leads = HashMap<String, String>()
    private val sent = mutableListOf<String>()
    private val carried = mutableListOf<Map<String, String>>()
    private var opened = 0
    private var next: Once = Once.Answer(200, "{}", "", false)
    private lateinit var config: WebEngine.Config
    private var wentTo: String? = null
    private val dns = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByName(leads[hostname] ?: throw UnknownHostException(hostname))) }

    private val transport by lazy {
        DiyTransport(ctx, DiyReach(dns), headersMs = 300) { c ->
            config = c
            object : DiyTransport.Browser {
                override val landed get() = wentTo
                override fun open(ctx: Context): Boolean { opened++; return true }
                override fun once(ctx: Context, call: RecipeCall, headers: Map<String, String>): Once { sent += call.url; carried += headers; return next }
                override fun reset() = Unit
            }
        }
    }

    @Before fun setUp() {
        ctx.getSharedPreferences("diy_web", Context.MODE_PRIVATE).edit().clear().commit()
        leads["www.blue.example"] = "93.184.216.34"; leads["api.blue.example"] = "93.184.216.35"
        Connectivity.simulate(true)
        transport.signed("custom.1")
    }
    @After fun tearDown() = Connectivity.simulate(null)

    private fun call(url: String = "https://api.blue.example/me", start: String = "https://www.blue.example/library", service: String = "custom.1", headers: List<String> = emptyList()) =
        RecipeCall(service, setOf("www.blue.example", "api.blue.example"), "GET", url, headers = headers, start = start)
    private fun kind(c: RecipeCall = call()): RecipeException.Kind? = runCatching { runBlocking { transport.send(c) } }.exceptionOrNull()?.let { (it as RecipeException).kind }
    private fun nothingLeft() = assertTrue("$sent, $opened", sent.isEmpty() && opened == 0)

    @Test fun aPublicSiteIsAsked() {
        assertEquals(200, runBlocking { transport.send(call()) }.code)
        assertEquals(listOf("https://api.blue.example/me"), sent)
    }

    @Test fun aNameThatLeadsHomeIsNotAsked() {
        for (home in listOf("192.168.1.10", "10.0.0.2", "172.16.4.4", "127.0.0.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "::1", "fe80::1", "fd00::1", "::ffff:192.168.1.10")) {
            leads["api.blue.example"] = home
            assertFalse(home, DiyReach(dns).allows("https", "api.blue.example"))
        }
        leads["api.blue.example"] = "192.168.1.10"
        assertEquals(RecipeException.Kind.ADDRESS, kind())
        nothingLeft()
    }

    @Test fun norWhenThePageItIsMadeFromLeadsHome() {
        leads["www.blue.example"] = "192.168.1.10"
        assertEquals(RecipeException.Kind.ADDRESS, kind())
        nothingLeft()
    }

    @Test fun norAHostThatIsNotTheRecipes() {
        leads["other.example"] = "93.184.216.36"
        for (u in listOf("https://other.example/me", "https://127.0.0.1/", "https://192.168.1.10/", "http://api.blue.example/me", "https://api.blue.example.other.example/", "https://localhost/")) assertEquals(u, RecipeException.Kind.ADDRESS, kind(call(u)))
        nothingLeft()
    }

    @Test fun aRedirectIsNotFollowedWhereverItLeads() {
        // The browser says it was sent on and stops there, to 127.0.0.1 or to another site alike: it does not even learn where.
        next = Once.Redirected
        assertEquals(RecipeException.Kind.SIGN_IN, kind())
        assertEquals("asked once, and nothing after", 1, sent.size)
        val script = WebEngine.Scripts.fetchOnce("X", "1", "GET", "https://api.blue.example/me", emptyMap(), null, true, 1_000)
        assertTrue("redirect: 'manual'" in script && "'opaqueredirect'" in script)
        assertFalse("'follow'" in script)
        // And were an answer to come from elsewhere all the same, it is not the site's.
        for (from in listOf("https://127.0.0.1/x", "https://other.example/x")) { next = Once.Answer(200, "{}", from, false); assertEquals(from, RecipeException.Kind.SIGN_IN, kind()) }
    }

    @Test fun theHiddenPageStaysOnItsSite() {
        kind()
        val stay = config.stay!!
        for (fine in listOf("https://www.blue.example/x", "https://api.blue.example/", "https://login.blue.example/")) assertTrue(fine, stay(fine))
        for (no in listOf("https://127.0.0.1/", "https://192.168.1.10/x", "https://other.example/", "http://www.blue.example/", "https://xblue.example/", "https://localhost/", "intent://x")) assertFalse(no, stay(no))
        wentTo = "https://accounts.other.example/login"; next = Once.Failed(started = true)
        assertEquals("its page went to sign in elsewhere", RecipeException.Kind.SIGN_IN, kind())
    }

    @Test fun whatTheHiddenPageAsksDoesNotReachHomeEither() {
        val r = DiyReach(dns)
        leads["cdn.example"] = "93.184.216.40"; leads["tricky.example"] = "192.168.1.1"
        assertTrue(r.allows("https", "cdn.example"))
        assertTrue("within the page itself", r.allows("data", null))
        for ((s, h) in listOf("https" to "tricky.example", "https" to "192.168.1.1", "https" to "127.0.0.1", "https" to "nas.local", "http" to "cdn.example", "ws" to "cdn.example", "file" to null)) assertFalse("$s $h", r.allows(s, h))
    }

    @Test fun aNameThatBeginsToLeadHomeIsSeenAtTheNextCall() {
        var now = 0L
        val r = DiyReach(dns, { now })
        assertTrue(r.allows("https", "api.blue.example"))
        leads["api.blue.example"] = "192.168.1.10"
        now += 1_200
        assertFalse(r.allows("https", "api.blue.example"))
    }

    /** What the site's page sends to one of its hosts is sent to that one alone. */
    @Test fun aHeadersValueIsForItsOwnHost() {
        val url = android.net.Uri.parse("https://www.blue.example/lists")
        kind()
        config.watch!!(object : android.webkit.WebResourceRequest {
            override fun getUrl() = url
            override fun isForMainFrame() = false
            override fun isRedirect() = false
            override fun hasGesture() = false
            override fun getMethod() = "GET"
            override fun getRequestHeaders() = mapOf("Authorization" to "Bearer blue-1")
        })
        carried.clear()
        for (u in listOf("https://api.blue.example/me", "https://www.blue.example/me")) runBlocking { transport.send(call(u, headers = listOf("authorization"))) }
        assertEquals(listOf(emptyMap(), mapOf("authorization" to "Bearer blue-1")), carried.toList())
    }

    @Test fun noSignInNoCall() { assertEquals(RecipeException.Kind.SIGN_IN, kind(call(service = "custom.2"))); nothingLeft() }
}
