package com.xlollx.songport.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Socket

/** The sign-in review of 03/12/2026: which callbacks complete a sign-in, and the loopback that never crashes. */
class SignInChecksTest {
    private val now = 1_000_000_000L

    @Test fun aCallbackNeedsTheSignInsStateUnlessItCameFromTheInAppPage() {
        val v = { got: String?, inApp: Boolean -> AuthFlow.verdict("S1", got, now - 60_000, now, inApp) }
        assertEquals(AuthFlow.Verdict.OK, v("S1", false))
        assertEquals(AuthFlow.Verdict.STATE_MISMATCH, v("other", false))
        assertEquals(AuthFlow.Verdict.STATE_MISMATCH, v("other", true))
        // Another app opening songport://callback#access_token=… with no state: refused.
        assertEquals(AuthFlow.Verdict.STATE_MISMATCH, v(null, false))
        // Deezer's own redirect seen by the in-app page, which may lack it: taken.
        assertEquals(AuthFlow.Verdict.OK, v(null, true))
    }

    @Test fun aSignInWaitsFifteenMinutesAtMost() {
        assertEquals(AuthFlow.Verdict.NONE_PENDING, AuthFlow.verdict("S1", "S1", now - AuthFlow.PENDING_MS - 1, now, false))
        assertEquals(AuthFlow.Verdict.NONE_PENDING, AuthFlow.verdict("S1", null, 0, now, true))
        assertEquals(AuthFlow.Verdict.OK, AuthFlow.verdict("S1", "S1", now - AuthFlow.PENDING_MS + 1, now, false))
    }

    @Test fun theLoopbackTakesOnlyTheRedirectWithItsState() {
        assertEquals(mapOf("code" to "C", "state" to "S"), LoopbackServer.redirectParams("GET /?code=C&state=S HTTP/1.1", "S"))
        assertEquals(mapOf("error" to "access_denied", "state" to "S"), LoopbackServer.redirectParams("GET /?error=access_denied&state=S HTTP/1.1", "S"))
        assertNull(LoopbackServer.redirectParams("GET /?code=C HTTP/1.1", "S"))
        assertNull(LoopbackServer.redirectParams("GET /?code=C&state=X HTTP/1.1", "S"))
        assertNull(LoopbackServer.redirectParams("GET /favicon.ico HTTP/1.1", "S"))
        assertNull(LoopbackServer.redirectParams("POST /?code=C&state=S HTTP/1.1", "S"))
        assertNull(LoopbackServer.redirectParams("garbage", "S"))
    }

    @Test fun aSilentOrStrayConnectionNeitherCrashesNorEndsTheWait() = runBlocking {
        val server = LoopbackServer.open(LoopbackServer.Texts("Done", "Back to the app", "Failed", "Try again"))
        val port = server.port
        Thread {
            // A connection that sends nothing, one that asks something else, then the browser's redirect.
            val silent = Socket("127.0.0.1", port)
            Socket("127.0.0.1", port).use { it.getOutputStream().write("GET /favicon.ico HTTP/1.1\r\n\r\n".toByteArray()); it.getInputStream().readBytes() }
            Socket("127.0.0.1", port).use { it.getOutputStream().write("GET /?code=C&state=WRONG HTTP/1.1\r\n\r\n".toByteArray()); it.getInputStream().readBytes() }
            Socket("127.0.0.1", port).use { it.getOutputStream().write("GET /?code=C&state=S HTTP/1.1\r\n\r\n".toByteArray()); it.getInputStream().readBytes() }
            silent.close()
        }.start()
        assertEquals(mapOf("code" to "C", "state" to "S"), server.awaitRedirect("S", timeoutMs = 60_000))
    }

    @Test fun aClosedPortEndsTheWaitQuietly() = runBlocking {
        val server = LoopbackServer.open(LoopbackServer.Texts("Done", "Back", "Failed", "Again"))
        Thread { Thread.sleep(300); server.close() }.start()
        assertEquals(emptyMap<String, String>(), server.awaitRedirect("S", timeoutMs = 60_000))
    }
}
