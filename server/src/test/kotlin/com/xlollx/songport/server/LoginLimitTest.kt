package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** The password limit (blocker 1 of the Docker/Desktop review of 03/12/2026): per client behind a proxy, and a wait instead of a lock-out. */
class LoginLimitTest {
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test fun theClientIsTheOneATrustedProxyNames() {
        // A proxy on this machine, the LAN or Docker's network: the client it adds last.
        assertEquals("203.0.113.7", ClientAddress.of(ip("127.0.0.1"), "203.0.113.7", null))
        assertEquals("203.0.113.7", ClientAddress.of(ip("172.17.0.1"), "198.51.100.9, 203.0.113.7", null))
        // A chain of proxies on the private network: the last address that is not one of them.
        assertEquals("203.0.113.7", ClientAddress.of(ip("10.0.0.2"), "203.0.113.7, 10.0.0.5", null))
        // Only private ones (a client on the LAN): the last.
        assertEquals("192.168.1.20", ClientAddress.of(ip("192.168.1.2"), "192.168.1.20", null))
        assertEquals("203.0.113.8", ClientAddress.of(ip("::1"), null, "203.0.113.8"))
        assertEquals(ip("2001:db8::1").hostAddress, ClientAddress.of(ip("fd00::2"), "2001:db8::1", null))
        assertEquals("203.0.113.7", ClientAddress.of(ip("100.100.1.1"), "203.0.113.7:51234", null))
        // No header, or one that is no address (never looked up): the connection's.
        assertEquals("127.0.0.1", ClientAddress.of(ip("127.0.0.1"), null, null))
        assertEquals("127.0.0.1", ClientAddress.of(ip("127.0.0.1"), "evil.example", "dead.beef"))
        // A client on the internet naming someone else: not believed.
        assertEquals("198.51.100.4", ClientAddress.of(ip("198.51.100.4"), "203.0.113.7", "203.0.113.7"))
    }

    @Test fun guessesWaitLongerEachTimeAndOnlyForThatClientAndAccount() {
        var now = 1_000_000L
        val limit = LoginLimit { now }
        repeat(LoginLimit.FREE - 1) { limit.failed("A", "admin", "guess$it") }
        assertEquals(0, limit.waitMs("A", "admin"))
        limit.failed("A", "admin", "guess-last")
        assertEquals(1_000, limit.waitMs("A", "admin"))
        assertEquals("another client", 0, limit.waitMs("B", "admin"))
        assertEquals("another account", 0, limit.waitMs("A", "anna"))
        now += 1_000
        assertEquals(0, limit.waitMs("A", "admin"))
        limit.failed("A", "admin", "next")
        assertEquals(2_000, limit.waitMs("A", "admin"))
        // Never a lock-out for good: the wait has a ceiling.
        repeat(40) { limit.failed("A", "admin", "many$it") }
        assertEquals(LoginLimit.MAX_WAIT_MS, limit.waitMs("A", "admin"))
        now += LoginLimit.MAX_WAIT_MS
        assertEquals(0, limit.waitMs("A", "admin"))
        limit.succeeded("A", "admin")
        limit.failed("A", "admin", "typo")
        assertEquals(0, limit.waitMs("A", "admin"))
    }

    @Test fun aClientNamingItselfAnewEachTimeStillMakesTheAccountWaitButNotItsOwner() {
        var now = 1_000_000L
        val limit = LoginLimit { now }
        limit.succeeded("owner-home", "admin")
        // Behind a gateway that adds no header of its own, a guesser can send a new X-Forwarded-For each time.
        repeat(LoginLimit.ACCOUNT_FREE) { limit.failed("fake$it", "admin", "guess$it") }
        assertEquals(1_000, limit.waitMs("fake-next", "admin"))
        assertEquals("where the owner signed in before", 0, limit.waitMs("owner-home", "admin"))
        repeat(30) { limit.failed("fake-more$it", "admin", "more$it") }
        assertEquals("never more than a minute", LoginLimit.ACCOUNT_MAX_WAIT_MS, limit.waitMs("owner-phone", "admin"))
        // A name nobody has is not counted for it.
        repeat(30) { limit.failed("fake-x$it", "nobody", "x$it", accountExists = false) }
        assertEquals(0, limit.waitMs("fake-y", "nobody"))
    }

    @Test fun theSameWrongPasswordAgainIsNoNewGuess() {
        val limit = LoginLimit()
        repeat(100) { limit.failed("monitor", "admin", "stale") }
        assertEquals(0, limit.waitMs("monitor", "admin"))
    }

    @Test fun manyClientsTryingOnceDoNotGrowWithoutEnd() {
        var now = 0L
        val limit = LoginLimit { now }
        repeat(3_000) { now += 60_000; limit.failed("c$it", "admin", "x") }
        assertTrue(limit.size.toString(), limit.size <= 1_001)
    }
}
