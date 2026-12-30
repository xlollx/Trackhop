package com.xlollx.songport.sync

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionKeepAliveTest {
    @Test fun scheduledOnlyWhileAKeptAliveConnectorIsThere() {
        assertTrue(SessionKeepAlive.wanted(listOf("spotify", "soundcloud")))
        assertTrue(SessionKeepAlive.wanted(listOf("ytm")))
        assertTrue(SessionKeepAlive.wanted(listOf("deezer_web", "ytm@2")))
        // 2.2.3: every session is kept alive, the official sign-ins and the other web connectors too.
        assertTrue(SessionKeepAlive.wanted(listOf("spotify")))
        assertTrue(SessionKeepAlive.wanted(listOf("amazon")))
        assertTrue(SessionKeepAlive.wanted(listOf("tidal@2")))
        assertFalse(SessionKeepAlive.wanted(listOf("lastfm", "listenbrainz", "local", "playlisturl")))
        // 2.3: a personal server too, so a sign-in it ended (a 401) says "sign in again".
        assertTrue(SessionKeepAlive.wanted(listOf("jellyfin")))
        assertTrue(SessionKeepAlive.wanted(listOf("subsonic@2")))
        assertFalse(SessionKeepAlive.wanted(emptyList()))
    }

    /** #134: Last.fm's website session is kept alive where the build has it (GitHub, F-Droid), never in the store builds. */
    @Test fun theLastFmWebSessionIsKeptAliveWhereAllowed() {
        val was = com.xlollx.songport.providers.LastFmWeb.enabled
        try {
            com.xlollx.songport.providers.LastFmWeb.enabled = false
            assertFalse(SessionKeepAlive.wanted(listOf("lastfm", "lastfm@2")))
            assertTrue(SessionKeepAlive.officialPlan(listOf("lastfm")).isEmpty())
            com.xlollx.songport.providers.LastFmWeb.enabled = true
            assertTrue(SessionKeepAlive.wanted(listOf("lastfm")))
            assertEquals(listOf("lastfm", "lastfm@2"), SessionKeepAlive.officialPlan(listOf("lastfm", "lastfm@2", "lastfm", "listenbrainz")))
            // Through the official side (MusicProvider.keepAlive), not a connector plugin's method.
            assertTrue(SessionKeepAlive.plan(listOf("lastfm")).isEmpty())
        } finally { com.xlollx.songport.providers.LastFmWeb.enabled = was }
    }

    @Test fun thePlanNamesEachConnectorItsMethodAndAccount() {
        val plan = SessionKeepAlive.plan(listOf("spotify", "soundcloud", "ytm", "ytm@2", "ytm"))
        assertEquals(listOf("soundcloud", "ytm", "ytm@2"), plan.map { it.connectorId })
        assertEquals(listOf("soundcloud.keepAlive", "keepAlive", "keepAlive"), plan.map { it.target.method })
        assertEquals(listOf("", "", "2"), plan.map { it.slot })
        assertEquals(listOf("SoundCloud", "YouTube Music", "YouTube Music"), plan.map { it.target.name })
        // SoundCloud serves one account: an extra one is not asked for.
        assertTrue(SessionKeepAlive.plan(listOf("soundcloud@2")).isEmpty())
    }

    @Test fun theRenewalWaitsForTheNetworkAndABatteryNotLow() {
        val c = Scheduler.keepAliveConstraints()
        assertEquals(NetworkType.CONNECTED, c.requiredNetworkType)
        assertTrue(c.requiresBatteryNotLow())
        assertFalse(c.requiresCharging())
        assertTrue(SessionKeepAlive.EVERY_HOURS in 12..24)
    }

    @Test fun anExpiryIsToldOnce() {
        assertFalse("a live session", SessionKeepAlive.shouldNotify(null, null))
        assertTrue("a new expiry", SessionKeepAlive.shouldNotify("1000", null))
        assertFalse("already told", SessionKeepAlive.shouldNotify("1000", "1000"))
        // Signed in again, then expired again: a new expiry, told again.
        assertTrue(SessionKeepAlive.shouldNotify("2000", "1000"))
    }

    @Test fun whatAKeepAliveAnswerSaysOfTheSession() {
        assertNull(SessionKeepAlive.expiryOf(null, false))
        assertEquals("1000", SessionKeepAlive.expiryOf("1000", false))
        assertEquals(SessionKeepAlive.GONE, SessionKeepAlive.expiryOf(null, true))
    }

    @Test fun theWordsOfASessionGoneForGood() {
        listOf(
            "YouTube Music rejected the session (401): sign out of YouTube Music and sign in again",
            "Spotify did not hand out a token: the Spotify web session has expired: sign in again",
            "the Deezer web session has expired: sign out of Deezer and sign in again",
            "the SoundCloud web session has expired: sign out of SoundCloud and sign in again",
            "the Qobuz session has ended: sign in again",
            "the Anghami session has ended: sign in again",
            "Amazon Music no longer accepts the session (401; again after renewing it; player ran). Accounts, Amazon Music: disconnect and connect again.",
            "the Amazon session no longer opens the player (it asked to sign in again). Sign out of Amazon Music and sign in again.",
            "Amazon Music served the player to a signed-out visitor: the Amazon session has expired.",
        ).forEach { assertTrue(it, SessionKeepAlive.sessionGone(it)) }
        listOf(
            null,
            "YouTube Music refused the signed-in request (403): too many requests. Trackhop will wait and retry; if it persists, sign out of YouTube Music and sign in again",
            "Spotify did not hand out a token in time (timed out): the web player was slow to load, trying again",
            "YouTube Music did not answer within 40s",
            "SoundCloud blocked these requests as unusual activity: wait a while",
        ).forEach { assertFalse(it.toString(), SessionKeepAlive.sessionGone(it)) }
    }

    private class Memory : SessionKeepAlive.Memory {
        val map = HashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    @Test fun eachConnectorIsToldOncePerExpiry() {
        val m = Memory()
        val told = ArrayList<String>()
        fun call(id: String, method: String, error: String? = null, expiredAt: String? = null) =
            SessionKeepAlive.afterCall(m, id, method, error, expiredAt) { told += id; true }
        val gone = "YouTube Music rejected the session (401): sign out of YouTube Music and sign in again"

        // A sync finds YouTube Music's session gone: told; the next calls of the run, and the next runs, are not.
        call("ytm", "tracks", gone)
        call("ytm", "add", gone)
        call("ytm", "playlists", gone)
        assertEquals(listOf("ytm"), told)
        // Its other account and another connector are told on their own.
        call("ytm@2", "tracks", gone)
        call("qobuz_web", "qobuz.tracks", "the Qobuz session has ended: sign in again")
        assertEquals(listOf("ytm", "ytm@2", "qobuz_web"), told)
        // A throttle, or an anonymous search that works, tells and ends nothing.
        call("ytm", "search")
        call("ytm", "tracks", "YouTube Music refused the signed-in request (403): too many requests")
        assertEquals(3, told.size)
        // Signed in again: the library answers, and the next expiry is told again.
        assertTrue(call("ytm", "playlists"))
        assertFalse("nothing was told any more", call("ytm", "playlists"))
        call("ytm", "tracks", gone)
        assertEquals(listOf("ytm", "ytm@2", "qobuz_web", "ytm"), told)
        // A sign-out (or a start over) ends it too.
        assertTrue(call("qobuz_web", "qobuz.disconnect"))
        call("qobuz_web", "qobuz.tracks", "the Qobuz session has ended: sign in again")
        assertEquals(5, told.size)
        assertTrue(call("ytm@2", "disconnect"))
    }

    @Test fun soundCloudIsToldOncePerExpiryItDates() {
        val m = Memory()
        val told = ArrayList<String>()
        val expired = "the SoundCloud web session has expired: sign out of SoundCloud and sign in again"
        fun call(expiredAt: String?) = SessionKeepAlive.afterCall(m, "soundcloud", "soundcloud.tracks", expired, expiredAt) { told += expiredAt.orEmpty(); true }
        call("1000")
        call("1000")
        assertEquals(listOf("1000"), told)
        // Signed in again, then expired again: a new expiry, told again.
        call("2000")
        assertEquals(listOf("1000", "2000"), told)
    }

    @Test fun aNotificationThatCouldNotBePostedIsTriedAgain() {
        val m = Memory()
        var posted = 0
        var allowed = false
        repeat(2) { SessionKeepAlive.tell(m, "deezer_bridge", SessionKeepAlive.GONE) { if (allowed) posted++; allowed } }
        assertEquals(0, posted)
        allowed = true
        repeat(2) { SessionKeepAlive.tell(m, "deezer_bridge", SessionKeepAlive.GONE) { if (allowed) posted++; allowed } }
        assertEquals(1, posted)
    }

    @Test fun everyWebConnectorWithASessionIsKeptAliveWithItsSlots() {
        val plan = SessionKeepAlive.plan(listOf(
            "amazon", "spotify_bridge", "spotify_bridge@2", "deezer_bridge@2", "qobuz_web", "apple_bridge@3",
            "anghami_web", "gaana_web", "audiomack_web", "qqmusic_web", "liveone_web@2", "amazon@2", "spotify", "tidal",
        ))
        assertEquals(
            listOf("amazon", "spotify_bridge", "spotify_bridge@2", "deezer_bridge@2", "qobuz_web", "apple_bridge@3", "anghami_web", "gaana_web", "audiomack_web", "qqmusic_web", "liveone_web@2"),
            plan.map { it.connectorId },
        )
        assertEquals(
            listOf("amazon.keepAlive", "spotify.keepAlive", "spotify.keepAlive", "deezer.keepAlive", "qobuz.keepAlive", "apple.keepAlive", "anghami.keepAlive", "gaana.keepAlive", "audiomack.keepAlive", "qqmusic.keepAlive", "liveone.keepAlive"),
            plan.map { it.target.method },
        )
        assertEquals(listOf("", "", "2", "2", "", "3", "", "", "", "", "2"), plan.map { it.slot })
        // Amazon Music serves one account: an extra one is not asked for. Official sign-ins are not web connectors.
        assertTrue(plan.none { it.connectorId == "amazon@2" || it.connectorId == "spotify" || it.connectorId == "tidal" })
    }

    @Test fun theOfficialSignInsRenewedAreEachAccountOnce() {
        assertEquals(
            listOf("spotify", "tidal", "tidal@2", "youtube", "deezer", "apple", "subsonic"),
            SessionKeepAlive.officialPlan(listOf("spotify", "tidal", "tidal@2", "spotify", "youtube", "deezer", "apple", "ytm", "deezer_bridge", "subsonic", "apple_bridge")),
        )
    }

    private class Run {
        val told = ArrayList<Triple<String, String, String>>()
        val working = ArrayList<String>()
        var pauses = 0
        val asked = ArrayList<String>()
    }

    @Test fun aRunHandlesRenewedExpiredAndErrorAnswers() = kotlinx.coroutines.runBlocking {
        val r = Run()
        val answers = mapOf(
            "soundcloud" to SessionKeepAlive.Answer(null, "1700000000000", false),
            "ytm" to SessionKeepAlive.Answer(null, null, true),
            "amazon" to SessionKeepAlive.Answer(null, null, false),
            "qobuz_web" to SessionKeepAlive.Answer("unknown method qobuz.keepAlive", null, false),
        )
        val official = mapOf(
            "spotify" to ("Spotify" to com.xlollx.songport.providers.KeepAlive.RENEWED),
            "tidal" to ("TIDAL" to com.xlollx.songport.providers.KeepAlive.EXPIRED),
            "deezer" to ("Deezer" to com.xlollx.songport.providers.KeepAlive.NOT_SIGNED_IN),
            "youtube" to ("YouTube" to com.xlollx.songport.providers.KeepAlive(com.xlollx.songport.providers.KeepAlive.State.FAILED, "timeout")),
        )
        val lines = SessionKeepAlive.run(
            listOf("soundcloud", "ytm", "amazon", "qobuz_web", "spotify", "tidal", "deezer", "youtube"),
            bridge = { p -> r.asked += p.target.method; answers[p.connectorId] },
            official = { id -> r.asked += id; official[id] },
            expired = { id, name, expiry -> r.told += Triple(id, name, expiry) },
            working = { r.working += it },
            pause = { r.pauses++ },
        )
        assertEquals(
            listOf(Triple("soundcloud", "SoundCloud", "1700000000000"), Triple("ytm", "YouTube Music", SessionKeepAlive.GONE), Triple("tidal", "TIDAL", SessionKeepAlive.GONE)),
            r.told,
        )
        assertEquals(listOf("spotify"), r.working)
        // One call per account, a pause between two calls; an account not signed in costs nothing.
        assertEquals(listOf("soundcloud.keepAlive", "keepAlive", "amazon.keepAlive", "qobuz.keepAlive", "spotify", "tidal", "deezer", "youtube"), r.asked)
        assertEquals(6, r.pauses)
        assertEquals(listOf("soundcloud: session gone", "ytm: session gone", "amazon: kept", "qobuz_web: skipped", "spotify: renewed", "tidal: signed out by the service", "youtube: not renewed this time"), lines)
    }

    @Test fun withoutTheConnectorOnlyTheOfficialSignInsAreRenewed() = kotlinx.coroutines.runBlocking {
        val r = Run()
        SessionKeepAlive.run(
            listOf("amazon", "spotify"),
            bridge = null,
            official = { id -> r.asked += id; "Spotify" to com.xlollx.songport.providers.KeepAlive.RENEWED },
            expired = { id, name, expiry -> r.told += Triple(id, name, expiry) },
            working = { r.working += it },
            pause = { r.pauses++ },
        )
        assertEquals(listOf("spotify"), r.asked)
        assertEquals(0, r.pauses)
        assertTrue(r.told.isEmpty())
    }

    @Test fun aConnectorThatFailsIsSkipped() = kotlinx.coroutines.runBlocking {
        val r = Run()
        val lines = SessionKeepAlive.run(
            listOf("deezer_bridge"),
            bridge = { throw IllegalStateException("no connector") },
            official = { null },
            expired = { id, name, expiry -> r.told += Triple(id, name, expiry) },
            working = { r.working += it },
            pause = { r.pauses++ },
        )
        assertEquals(listOf("deezer_bridge: skipped"), lines)
        assertTrue(r.told.isEmpty())
    }

    @Test fun reconnectRenewsThroughTheConnectorOrTheOfficialSignIn() = kotlinx.coroutines.runBlocking {
        val KA = com.xlollx.songport.providers.KeepAlive
        fun web(a: SessionKeepAlive.Answer?) = suspend { SessionKeepAlive.renewNow("qobuz_web@2", { p -> assertEquals("2", p.slot); a }, { error("not official") }) }
        assertEquals(KA.RENEWED, web(SessionKeepAlive.Answer(null, null, false, renewed = true))())
        assertEquals(KA.EXPIRED, web(SessionKeepAlive.Answer(null, null, true))())
        assertEquals(KA.NOT_SIGNED_IN, web(SessionKeepAlive.Answer(null, null, false, connected = false))())
        // Signed in, not renewed now, no error (SoundCloud's token still fresh, YouTube Music renewed a moment ago): it works.
        assertEquals(KA.RENEWED, web(SessionKeepAlive.Answer(null, null, false, renewed = false, connected = true))())
        // An older connector without the method: not renewed, nothing signed out.
        val old = web(SessionKeepAlive.Answer("unknown method qobuz.keepAlive", null, false))()
        assertFalse(KA.needsSignIn(old))
        // A failed call (an outage) or no connection: nothing signed out.
        assertFalse(KA.needsSignIn(web(SessionKeepAlive.Answer(null, null, false, problem = "HTTP 503"))()))
        assertFalse(KA.needsSignIn(web(SessionKeepAlive.Answer(null, null, false, problem = "no internet", offline = true))()))
        // No connector at all: nothing signed out.
        assertFalse(KA.needsSignIn(SessionKeepAlive.renewNow("amazon", null) { error("not official") }))
        // An official account: its own renewal.
        assertEquals(KA.RENEWED, SessionKeepAlive.renewNow("tidal@2", { error("no connector call") }) { KA.RENEWED })
    }

    @Test fun reconnectFromTheMenuRenewsSignsOutOrLeavesAllAsItIs() = kotlinx.coroutines.runBlocking {
        val KA = com.xlollx.songport.providers.KeepAlive
        suspend fun flow(k: com.xlollx.songport.providers.KeepAlive): List<String> {
            val done = ArrayList<String>()
            val step = SessionKeepAlive.reconnectFlow({ k }, signOut = { done += "signed out" }, signIn = { done += "sign-in opened" }, say = { done += "said ${it.name}" })
            done += "ended ${step.name}"
            return done
        }
        // Renewed: the short message and nothing else.
        assertEquals(listOf("said RENEWED", "ended RENEWED"), flow(KA.RENEWED))
        // Not renewable: signed out, then the service's sign-in.
        val signIn = listOf("said SIGN_IN", "signed out", "sign-in opened", "ended SIGN_IN")
        assertEquals(signIn, flow(KA.EXPIRED))
        assertEquals(signIn, flow(KA.NOT_SIGNED_IN))
        // Not renewed this time (out of reach, an outage, an older connector): nothing signed out.
        val nothing = listOf("said OFFLINE", "ended OFFLINE")
        assertEquals(nothing, flow(KA.failed(java.net.UnknownHostException("api.tidal.com"))))
        assertEquals(nothing, flow(KA.failed(IllegalStateException("unknown method qobuz.keepAlive"))))
        assertEquals(nothing, flow(KA.failed(com.xlollx.songport.model.ProviderException("TIDAL: access not renewed (HTTP 503), try again later"))))
    }
}
