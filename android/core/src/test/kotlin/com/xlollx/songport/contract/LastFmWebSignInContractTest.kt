package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
import com.xlollx.songport.providers.LastFmWebSession
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * #134: the app's "Sign in on last.fm (website)" and keeping that session alive. What the sign-in
 * page's cookie jar gives becomes the stored `webCookies` header; the sign-in is seen as done from
 * the cookies and the address; a new sign-in by name keeps the session; the cookies the site
 * rotates are kept; a 403 is answered once silently before "sign in again"; the keep-alive uses the
 * session gently. Placeholder cookies only.
 */
class LastFmWebSignInContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private val cookies = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER"
    private val track = listOf(Track("x", "Get Lucky", listOf("Daft Punk")))

    private suspend fun refused(block: suspend () -> Unit): ProviderException =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: ProviderException) { e }

    private fun stored() = env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES]

    @Before fun on() { LastFmWeb.enabled = true; LastFmProvider.refusedBuildKey = null }
    @After fun off() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null }

    // ------------------------------------------------------------------ cookie jar → webCookies

    @Test fun theJarBecomesOneCookieHeader() {
        // www.last.fm's answer and .last.fm's: each name once (the first, the host's own), empty ones out.
        val h = LastFmWebSession.cookieHeader(
            "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER; lfmjs=1; empty=",
            "csrftoken=OTHER-PLACEHOLDER; lfmanon=0",
            null,
        )
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER; lfmjs=1; lfmanon=0", h)
        // The format LastFmWebLove reads.
        assertEquals("SESSION-PLACEHOLDER", LastFmWebLove.cookie(h, LastFmWebLove.SESSION_COOKIE))
        assertEquals("CSRF-PLACEHOLDER", LastFmWebLove.cookie(h, LastFmWebLove.CSRF_COOKIE))
        assertTrue(LastFmWebLove.signedIn(h))
        assertEquals("", LastFmWebSession.cookieHeader(null, ""))
    }

    @Test fun signedInFromTheCookiesAndTheAddress() {
        assertFalse(LastFmWebSession.signedIn("csrftoken=CSRF-PLACEHOLDER", "https://www.last.fm/home"))
        assertFalse(LastFmWebSession.signedIn(cookies, "https://www.last.fm/login"))
        assertFalse(LastFmWebSession.signedIn(cookies, "https://www.last.fm/login?next=/home"))
        assertFalse(LastFmWebSession.signedIn(cookies, "https://www.last.fm/it/login"))
        assertTrue(LastFmWebSession.signedIn(cookies, "https://www.last.fm/user/fixtureuser"))
        assertTrue(LastFmWebSession.signedIn(cookies, "https://www.last.fm/home"))
        assertTrue(LastFmWebSession.isLoginPage(LastFmWebSession.LOGIN_URL))
        assertFalse(LastFmWebSession.isLoginPage("https://example.com/login"))
        assertTrue(LastFmWebSession.landedOnLogin("http://127.0.0.1:1234/login?next=/settings"))
        assertFalse(LastFmWebSession.landedOnLogin("http://127.0.0.1:1234/settings"))
    }

    @Test fun theUserFromTheRedirectOrTheHeader() {
        assertEquals("fixtureuser", LastFmWebSession.userFromUrl("https://www.last.fm/user/fixtureuser"))
        assertEquals("Fixture_User", LastFmWebSession.userFromUrl("https://www.last.fm/de/user/Fixture_User/loved?page=2"))
        assertNull(LastFmWebSession.userFromUrl("https://www.last.fm/home"))
        assertNull(LastFmWebSession.userFromUrl("https://example.com/user/fixtureuser"))
        // The header's own profile link; another user's link on the page is not taken.
        val page = """<a href="/user/someoneelse" class="chartlist-name">x</a>
            <a class="auth-link" href="/user/fixtureuser" title="Your profile"><img alt=""></a>"""
        assertEquals("fixtureuser", LastFmWebSession.userFromPage(page))
        assertEquals("fixtureuser", LastFmWebSession.userFromPage("""<a href="https://www.last.fm/user/fixtureuser" data-analytics-label="profile">"""))
        assertNull(LastFmWebSession.userFromPage("""<a href="/user/someoneelse">x</a><a class="auth-link" href="/login">Log in</a>"""))
        assertNull(LastFmWebSession.userFromPage(null))
    }

    @Test fun rotatedCookiesAreMerged() {
        val merged = LastFmWebSession.merge(
            "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER; old=1",
            listOf("csrftoken=CSRF-NEW; expires=Wed, 08 Dec 2027 10:00:00 GMT; Max-Age=31449600; Path=/; SameSite=Lax; Secure",
                "old=; expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/", "lfmanon=0; Path=/"),
        )
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-NEW; lfmanon=0", merged)
    }

    // ------------------------------------------------------------------ the account

    @Test fun theWebSessionAloneMakesAnAccount() = runBlocking {
        assertEquals("fixtureuser", lf.signInWeb(env, "fixtureuser", cookies))
        val t = env.tokens.get("lastfm")!!
        assertEquals("fixtureuser", t.userName)
        assertEquals(cookies, t.extra[LastFmWebLove.COOKIES])
        assertTrue(lf.isConnected(env)); assertTrue(lf.isConfigured(env)); assertTrue(lf.canLove(env))
        // No key: reading from the public pages, loving through the session.
        assertTrue(lf.readsFromWeb(env))
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, track)
        assertCall(next(), "POST", "www.last.fm", "/user/fixtureuser/loved")
        noMoreRequests()
        assertFalse("cookies in the log", env.logs.any { it.contains("PLACEHOLDER") })
    }

    @Test fun theWebSessionJoinsAnAccountAndKeepsItsName() = runBlocking {
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser", extra = mapOf("sk" to "SK1", LastFmWebSession.ENDED to "1")))
        // The page did not say who: the account's name.
        assertEquals("fixtureuser", lf.signInWeb(env, null, cookies))
        val t = env.tokens.get("lastfm")!!
        assertEquals("SK1", t.extra["sk"]); assertEquals(cookies, t.extra[LastFmWebLove.COOKIES]); assertNull(t.extra[LastFmWebSession.ENDED])
        // Another user on the site: refused, nothing changed.
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
        val other = refused { lf.signInWeb(env, "intruder", cookies) }
        assertEquals("lastfm_web_signin_other_user(intruder,fixtureuser)", other.message)
        assertEquals(LastFmProvider.OTHER_USER, other.code)
        assertNull(stored())
        // No session cookie, or no name anywhere: refused.
        assertEquals("lastfm_web_cookies_missing", refused { lf.signInWeb(env, "fixtureuser", "csrftoken=CSRF-PLACEHOLDER") }.message)
        env.tokens.clear("lastfm")
        assertEquals("lastfm_web_signin_no_name", refused { lf.signInWeb(env, null, cookies) }.message)
        // Not where only the official APIs are allowed.
        LastFmWeb.enabled = false
        try { lf.signInWeb(env, "fixtureuser", cookies); fail() } catch (_: ProviderException) { }
        assertNull(env.tokens.get("lastfm"))
    }

    /** The 2.3.5 report: a new sign-in by name dropped the web session. Kept now, for the same user only. */
    @Test fun aNameOnlySignInAgainKeepsTheWebSession() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        html("no-loved.html")
        lf.login(env, "", "FixtureUser", "")
        assertEquals(cookies, stored())
        next()
        // Another user: the earlier one's session is not carried over.
        html("no-loved.html")
        lf.login(env, "", "someoneelse", "")
        assertNull(stored())
        next(); noMoreRequests()
    }

    @Test fun aPasswordSignInAgainKeepsTheWebSession() = runBlocking {
        BuildDefaults.values = mapOf("LASTFM_API_KEY" to "LFKEY", "LASTFM_SHARED_SECRET" to "SECRET")
        lf.signInWeb(env, "fixtureuser", cookies)
        json("""{"user":{"name":"fixtureuser"}}""")
        json("""{"session":{"name":"fixtureuser","key":"SK2"}}""")
        lf.login(env, "", "fixtureuser", "hunter2")
        assertEquals(cookies, stored()); assertEquals("SK2", env.tokens.get("lastfm")!!.extra["sk"])
        next(); next(); noMoreRequests()
    }

    // ------------------------------------------------------------------ renewal

    @Test fun cookiesTheSiteRotatesAreSavedBack() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        json("""{"result": true}""", 200, "Set-Cookie" to "csrftoken=CSRF-ROTATED; Max-Age=31449600; Path=/")
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, track + Track("y", "One More Time", listOf("Daft Punk")))
        assertEquals("CSRF-PLACEHOLDER", next().form()["csrfmiddlewaretoken"])
        // The second write already uses the rotated cookie, and it is what the account keeps.
        val second = next()
        assertEquals("CSRF-ROTATED", second.form()["csrfmiddlewaretoken"])
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-ROTATED", second.getHeader("Cookie"))
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-ROTATED", stored())
        noMoreRequests()
    }

    @Test fun a403IsRefreshedSilentlyAndSentOnceMore() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        json("""{"detail":"CSRF"}""", 403)
        text("""<input type="hidden" name="csrfmiddlewaretoken" value="MASKED-PLACEHOLDER">""", 200, "text/html",
            "Set-Cookie" to "sessionid=SESSION-RENEWED; Path=/; HttpOnly")
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, track)
        next()
        val page = next()
        assertCall(page, "GET", "www.last.fm", "/user/fixtureuser/loved")
        assertEquals(cookies, page.getHeader("Cookie"))
        val again = next()
        assertEquals("MASKED-PLACEHOLDER", again.form()["csrfmiddlewaretoken"])
        assertEquals("sessionid=SESSION-RENEWED; csrftoken=CSRF-PLACEHOLDER", again.getHeader("Cookie"))
        noMoreRequests()
        assertEquals("sessionid=SESSION-RENEWED; csrftoken=CSRF-PLACEHOLDER", stored())
        assertFalse(lf.webSessionEnded(env))
    }

    /** Refused again after the refresh: dropped, and the account says "sign in again" (it reads on by name). */
    @Test fun refusedTwiceEndsTheSessionAndAsksToSignInAgain() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        json("{}", 403)
        text("""<input type="hidden" name="csrfmiddlewaretoken" value="MASKED-PLACEHOLDER">""", 200)
        json("{}", 403)
        assertEquals("lastfm_web_session_expired", refused { lf.addTracks(env, MusicProvider.LIKED_ID, track) }.message)
        next(); next(); next(); noMoreRequests()
        assertNull(stored())
        assertTrue(lf.webSessionEnded(env))
        assertTrue(lf.isConnected(env))
        assertEquals("fixtureuser", env.tokens.get("lastfm")!!.userName)
        // The next keep-alive says it once (the "sign in again" notification), with no request; then nothing.
        assertEquals(KeepAlive.EXPIRED, lf.keepAlive(env))
        assertNull(lf.keepAlive(env))
        assertTrue(lf.webSessionEnded(env))
        noMoreRequests()
        // A new web sign-in ends the "sign in again".
        lf.signInWeb(env, "fixtureuser", cookies)
        assertFalse(lf.webSessionEnded(env))
    }

    /** The refresh lands on the sign-in form: the session is gone, no second write. */
    @Test fun aRefreshSentToTheSignInFormEndsAtOnce() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        json("{}", 403)
        text("", 302, "text/html", "Location" to "/login?next=/user/fixtureuser/loved")
        text("<form>login</form>", 200)
        assertEquals("lastfm_web_session_expired", refused { lf.addTracks(env, MusicProvider.LIKED_ID, track) }.message)
        next(); next(); next(); noMoreRequests()
        assertTrue(lf.webSessionEnded(env))
    }

    // ------------------------------------------------------------------ keep-alive

    @Test fun theKeepAliveUsesTheSessionAndKeepsItsCookies() = runBlocking {
        lf.signInWeb(env, "fixtureuser", cookies)
        text("<html>settings</html>", 200, "text/html", "Set-Cookie" to "csrftoken=CSRF-KEPT; Path=/")
        assertEquals(KeepAlive.RENEWED, lf.keepAlive(env))
        val r = next()
        assertCall(r, "GET", "www.last.fm", LastFmWebLove.PROBE_PATH)
        assertEquals(cookies, r.getHeader("Cookie"))
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-KEPT", stored())
        // A browser check or a throttle: not renewed this time, nothing dropped.
        text("", 429)
        assertEquals(KeepAlive.State.FAILED, lf.keepAlive(env)!!.state)
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-KEPT", stored())
        next()
        // Sent to the sign-in form: ended, said once by the keep-alive.
        text("", 302, "text/html", "Location" to "/login?next=/settings")
        text("<form>login</form>", 200)
        assertEquals(KeepAlive.EXPIRED, lf.keepAlive(env))
        next(); next()
        assertTrue(lf.webSessionEnded(env))
        // Nothing to keep alive any more: no request.
        assertNull(lf.keepAlive(env))
        noMoreRequests()
        assertFalse("cookies in the log", env.logs.any { it.contains("PLACEHOLDER") || it.contains("CSRF-KEPT") })
    }

    @Test fun noKeepAliveWithoutAWebSessionOrWhereNotAllowed() = runBlocking {
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
        assertNull(lf.keepAlive(env))
        lf.signInWeb(env, "fixtureuser", cookies)
        LastFmWeb.enabled = false
        assertNull(lf.keepAlive(env))
        noMoreRequests()
    }

    private fun html(name: String) = text(javaClass.getResource("/lastfm/$name")!!.readText(), 200, "text/html; charset=utf-8")
}
