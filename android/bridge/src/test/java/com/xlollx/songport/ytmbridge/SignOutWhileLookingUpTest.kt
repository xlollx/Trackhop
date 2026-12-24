package com.xlollx.songport.ytmbridge

import android.app.Application
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A sign-out made while something that takes its time (the account's name, a renewal in a hidden
 * page) is still under way: what comes back late never brings the session back, nor names the next
 * account after the one before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class SignOutWhileLookingUpTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val sessions = listOf(DeezerBridge.session, AppleBridge.session, GaanaBridge.session, QobuzBridge.session)
    private val renewals = listOf(AppleBridge.renewal, GaanaBridge.renewal)
    private val realPages = renewals.map { it.hiddenPage }
    private val deezerUser = """{"error":[],"results":{"USER":{"USER_ID":1234567,"BLOG_NAME":"dzuser","LOVEDTRACKS_ID":"9001"},"checkForm":"tok-1","SESSION_ID":"s1"}}"""

    @Before fun setUp() {
        BridgeMock.start()
        app = RuntimeEnvironment.getApplication()
        sessions.forEach { it.clear(app) }
        Session.clear(app); AmazonSession.clear(app)
        renewals.forEach { it.forget() }
        DeezerWebClient.forget()
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }
        BridgeMock.stop()
        renewals.forEachIndexed { i, r -> r.hiddenPage = realPages[i]; r.forget() }
        sessions.forEach { it.clear(app) }
        Session.clear(app); AmazonSession.clear(app)
    }

    /** Deezer answers who the account is, after [meanwhile]. */
    private fun deezerAnswers(meanwhile: () -> Unit) {
        BridgeMock.fixed = { meanwhile(); MockResponse().setBody(deezerUser).setHeader("Set-Cookie", "sid=fr0123456789abcdef; path=/; domain=.deezer.com") }
    }

    private fun lookUp(turn: Int) = WebLoginActivity.nameAccount(app, WebLoginActivity.DEEZER, "", DeezerBridge.session, turn)

    @Test fun theNameIsKeptWhenNothingHappenedMeanwhile() {
        val turn = DeezerBridge.session.signIn(app, "arl=one")
        assertNull(DeezerBridge.session.account(app))
        deezerAnswers {}
        lookUp(turn)
        assertEquals("dzuser", DeezerBridge.session.account(app))
        assertEquals("arl=one", DeezerBridge.session.cookies(app))
    }

    @Test fun aSignOutDuringTheLookupStays() {
        val turn = DeezerBridge.session.signIn(app, "arl=one")
        deezerAnswers { DeezerBridge.session.clear(app) }
        lookUp(turn)
        assertFalse(DeezerBridge.session.isConnected(app))
        assertEquals("nothing of the account is left", emptyMap<String, Any?>(), DeezerBridge.session.stored(app))
    }

    @Test fun anotherSignInDuringTheLookupKeepsItsOwnSession() {
        val turn = DeezerBridge.session.signIn(app, "arl=one")
        deezerAnswers { DeezerBridge.session.signIn(app, "arl=two") }
        lookUp(turn)
        assertEquals("arl=two", DeezerBridge.session.cookies(app))
        assertNull("the first account's name is not the second's", DeezerBridge.session.account(app))
    }

    @Test fun aSignOutWhileAHiddenPageRenewsTheSessionStays() {
        val old = "Ao" + "t".repeat(60)
        val new = "An" + "v".repeat(60)
        AppleBridge.session.signIn(app, "media-user-token=$old")
        AppleBridge.renewal.hiddenPage = { _, _, _ ->
            AppleBridge.session.clear(app)
            HiddenSessionPage.Result(mapOf("userToken" to new, "jar" to "media-user-token=$new"), null)
        }
        assertFalse(AppleBridge.renewal.renew(app, "", old))
        assertEquals(emptyMap<String, Any?>(), AppleBridge.session.stored(app))

        assertNull(GaanaBridge.keep(app, "tk_" + "a1B2".repeat(12), fromPage = true))
        GaanaBridge.renewal.hiddenPage = { _, _, _ ->
            GaanaBridge.session.clear(app)
            HiddenSessionPage.Result(mapOf(GaanaWebClient.TOKEN to "tk_" + "z9Y8".repeat(12)), null)
        }
        assertFalse(GaanaBridge.renewal.renew(app, "", null))
        assertEquals(emptyMap<String, Any?>(), GaanaBridge.session.stored(app))
    }

    @Test fun aSessionTriedAndRefusedIsNotSwappedForTheOneSignedOutOf() {
        val s = QobuzBridge.session
        s.save(app, "arl=before", "me")
        val before = s.snapshot(app)
        s.clear(app)
        s.save(app, "arl=tried", null)
        val tried = s.turn.now
        s.clear(app) // signed out while the other one was being tried
        assertFalse(s.takeBack(app, tried, before))
        assertFalse(s.isConnected(app))
        // Not signed out: what was kept before comes back.
        s.save(app, "arl=tried", null)
        assertTrue(s.takeBack(app, s.turn.now, before))
        assertEquals("arl=before", s.cookies(app))
    }

    @Test fun youTubeMusicAndAmazonToo() {
        val turn = Session.signIn(app, "SAPISID=aaa; HSID=1")
        Session.clear(app)
        assertFalse(Session.name(app, turn, "first@example.com"))
        assertNull(Session.account(app))
        assertTrue(Session.name(app, Session.signIn(app, "SAPISID=bbb; HSID=2"), "second@example.com"))
        assertEquals("second@example.com", Session.account(app))

        val amazon = AmazonSession.turn.next { AmazonSession.save(app, "at-main=x", "music.amazon.it", null) }
        AmazonSession.clear(app)
        assertFalse(AmazonSession.turn.during(amazon) { AmazonSession.saveAccount(app, "Someone") })
        assertNull(AmazonSession.account(app))
        assertFalse(AmazonSession.isConnected(app))
    }
}
