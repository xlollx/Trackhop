package com.xlollx.songport.contract

import com.xlollx.songport.data.Redact
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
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
 * #134: loving and unloving through the last.fm website's own call, with the signed-in web session
 * ([LastFmWebLove]), where there is no working API key. Placeholder cookies only.
 */
class LastFmWebLoveContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private val cookies = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER; lfmanon=0"
    private val tracks = listOf(Track("x", "Get Lucky", listOf("Daft Punk", "Pharrell")), Track("y", "Zitti & buoni", listOf("Måneskin")))

    private fun withWebSession(extra: Map<String, String> = emptyMap()) =
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser", extra = mapOf(LastFmWebLove.COOKIES to cookies) + extra))

    private suspend fun refused(block: suspend () -> Unit): ProviderException =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: ProviderException) { e }

    @Before fun on() { LastFmWeb.enabled = true; LastFmProvider.refusedBuildKey = null }
    @After fun off() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null }

    @Test fun lovesAndUnlovesAsTheSiteDoes() = runBlocking {
        withWebSession()
        assertTrue(lf.canLove(env))
        json("""{"result": true}"""); json("""{"result": true}"""); json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, tracks)
        lf.removeTracks(env, MusicProvider.LIKED_ID, tracks.take(1))
        val a = next()
        assertCall(a, "POST", "www.last.fm", "/user/fixtureuser/loved")
        assertEquals(mapOf("csrfmiddlewaretoken" to "CSRF-PLACEHOLDER", "action" to "love", "track" to "Get Lucky", "artist" to "Daft Punk", "ajax" to "1"), a.form())
        assertEquals("XMLHttpRequest", a.getHeader("X-Requested-With"))
        assertEquals("https://www.last.fm", a.getHeader("Origin"))
        assertEquals("https://www.last.fm/user/fixtureuser/loved", a.getHeader("Referer"))
        assertEquals(cookies, a.getHeader("Cookie"))
        assertTrue(a.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals("Zitti & buoni", next().form()["track"])
        assertEquals("unlove", next().form()["action"])
        noMoreRequests()
        // Paced: at least a second between two writes, from one call to the next too.
        assertEquals(listOf(LastFmWebLove.GAP_MS, LastFmWebLove.GAP_MS), pauses)
        assertFalse("cookies in the log: ${env.logs}", env.logs.any { it.contains("PLACEHOLDER") })
    }

    /** Not confirmed (sent twice): that track is not added, the others go on. */
    @Test fun resultFalseIsNotAddedAndTheRestGoesOn() = runBlocking {
        withWebSession()
        json("""{"result": false}"""); json("""{"result": false}"""); json("""{"result": true}""")
        val e = try { lf.addTracks(env, MusicProvider.LIKED_ID, tracks); fail(); throw AssertionError() } catch (e: com.xlollx.songport.model.TracksRefused) { e }
        assertEquals(mapOf("x" to "lastfm_web_love_failed(Get Lucky)"), e.refused)
        assertEquals("Get Lucky", next().form()["track"]); assertEquals("Get Lucky", next().form()["track"]); assertEquals("Zitti & buoni", next().form()["track"])
        noMoreRequests()
    }

    /** A 403: the page's own CSRF token is tried once, then the session is dropped and the user told to sign in again. */
    @Test fun aRefusedSessionIsDropped() = runBlocking {
        withWebSession()
        json("""{"detail":"CSRF"}""", 403)
        text("""<form><input type="hidden" name="csrfmiddlewaretoken" value="MASKED-PLACEHOLDER"></form>""", 200)
        json("""{"detail":"CSRF"}""", 403)
        assertEquals("lastfm_web_session_expired", refused { lf.addTracks(env, MusicProvider.LIKED_ID, tracks.take(1)) }.message)
        next()
        val page = next()
        assertEquals("GET", page.method); assertEquals(cookies, page.getHeader("Cookie"))
        assertEquals("MASKED-PLACEHOLDER", next().form()["csrfmiddlewaretoken"])
        noMoreRequests()
        assertNull(env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])
        assertEquals("fixtureuser", env.tokens.get("lastfm")!!.userName)
        assertFalse(lf.canLove(env))
    }

    private fun challenge() = javaClass.getResource("/lastfm/challenge.html")!!.readText()

    /**
     * A 403 that is the site's browser check refuses this client, not the session: the tracks wait for
     * the next run and the session stays. It used to be read again (the page comes, with the same
     * cookies) and dropped, at every sync.
     */
    @Test fun aBrowserCheckIsNotTheSessionsEnd() = runBlocking {
        withWebSession()
        text(challenge(), 403)
        text("""<form><input type="hidden" name="csrfmiddlewaretoken" value="CSRF-PLACEHOLDER"></form>""", 200)
        val e = try { lf.addTracks(env, MusicProvider.LIKED_ID, tracks); fail(); throw AssertionError() } catch (e: com.xlollx.songport.model.AddsLimited) { e }
        assertEquals(setOf("x", "y"), e.notAdded)
        assertEquals("POST", next().method)
        noMoreRequests()
        assertEquals(cookies, env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])
        assertTrue(lf.canLove(env))
    }

    /** The same check met on the page read again after a refused call: the session stays there too. */
    @Test fun aBrowserCheckOnThePageReadAgainIsNotTheSessionsEnd() = runBlocking {
        withWebSession()
        json("""{"detail":"CSRF"}""", 403)
        text(challenge(), 403)
        val e = try { lf.addTracks(env, MusicProvider.LIKED_ID, tracks); fail(); throw AssertionError() } catch (e: com.xlollx.songport.model.AddsLimited) { e }
        assertEquals(setOf("x", "y"), e.notAdded)
        next(); assertEquals("GET", next().method)
        noMoreRequests()
        assertEquals(cookies, env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])
    }

    /**
     * A session ended on the site: the write is sent on to the sign-in form, whose page confirms
     * nothing. The session is over, said once; each track used to be sent twice and listed as not added.
     */
    @Test fun aWriteSentOnToTheSignInFormEndsTheSession() = runBlocking {
        withWebSession()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(302).setHeader("Location", "/login?next=/user/fixtureuser/loved"))
        text("<html><body><form action=\"/login\" method=\"post\"></form></body></html>", 200)
        assertEquals("lastfm_web_session_expired", refused { lf.addTracks(env, MusicProvider.LIKED_ID, tracks) }.message)
        assertEquals("POST", next().method)
        assertEquals("/login", next().pathOnly())
        noMoreRequests()
        assertNull(env.tokens.get("lastfm")!!.extra[LastFmWebLove.COOKIES])
        assertFalse(lf.canLove(env))
    }

    @Test fun thePageTokenCanSaveTheCall() = runBlocking {
        withWebSession()
        json("{}", 403)
        text("""<input type='hidden' name='csrfmiddlewaretoken' value='MASKED-PLACEHOLDER'>""", 200)
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, tracks.take(1))
        next(); next(); next(); noMoreRequests()
    }

    @Test fun aRateLimitStopsAtOnce() = runBlocking {
        withWebSession()
        text("", 429, "text/html", "Retry-After" to "1")
        assertEquals("lastfm_web_refused(429)", refused { lf.addTracks(env, MusicProvider.LIKED_ID, tracks) }.message)
        next(); noMoreRequests()
    }

    /** A working key with an API session keeps to the API; the web session is for when there is none. */
    @Test fun theApiFirstWhenItWorks() = runBlocking {
        BuildDefaults.values = mapOf("LASTFM_API_KEY" to "LFKEY", "LASTFM_SHARED_SECRET" to "SECRET")
        withWebSession(mapOf("sk" to "SK1"))
        json("{}")
        lf.addTracks(env, MusicProvider.LIKED_ID, tracks.take(1))
        assertEquals("ws.audioscrobbler.com", next().host())
        // Refused on the way: the web session takes over.
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, tracks.take(1))
        assertEquals("ws.audioscrobbler.com", next().host()); assertEquals("www.last.fm", next().host())
        noMoreRequests()
    }

    /** Where the unofficial sources are not allowed (Play, AppGallery, Microsoft Store), the session is never used. */
    @Test fun notWhereOnlyOfficialApisAreAllowed() = runBlocking {
        withWebSession()
        LastFmWeb.enabled = false
        assertFalse(lf.canLove(env))
        assertNull(lf.webCookies(env))
        try { lf.addTracks(env, MusicProvider.LIKED_ID, tracks); fail() } catch (_: ProviderException) { }
        noMoreRequests()
    }

    @Test fun savingTheSessionNeedsBothCookies() = runBlocking {
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
        assertEquals("lastfm_web_cookies_missing", refused { lf.saveWebSession(env, "csrftoken=CSRF-PLACEHOLDER") }.message)
        lf.saveWebSession(env, cookies)
        assertEquals(cookies, lf.webCookies(env))
        assertEquals("fixtureuser", env.tokens.get("lastfm")!!.userName)
    }

    @Test fun theCookiesAreRedacted() {
        val t = Redact.text("Cookie: $cookies\nsent csrfmiddlewaretoken=MASKED-PLACEHOLDER&action=love; sessionid=SESSION-PLACEHOLDER")
        assertFalse(t, t.contains("PLACEHOLDER"))
    }
}
