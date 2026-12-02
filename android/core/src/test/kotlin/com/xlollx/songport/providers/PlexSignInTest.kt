package com.xlollx.songport.providers

import com.xlollx.songport.contract.ContractTest
import com.xlollx.songport.providers.PlexSignIn.Connection
import com.xlollx.songport.providers.PlexSignIn.PinState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Sign in with Plex": plex.tv's answers as recorded, the polling with a fake clock, the addresses chosen. */
class PlexSignInTest : ContractTest() {
    @org.junit.After fun forgetAddresses() = com.xlollx.songport.net.ServerAddresses.reset()

    // POST /api/v2/pins?strong=true as plex.tv answered (location trimmed).
    private val pinJson = """{"id":1128974757,"code":"fulk04pi4d4yilw4agdv2hfxr","product":"Trackhop","trusted":false,
        "qr":"https://plex.tv/api/v2/pins/qr/fulk04pi4d4yilw4agdv2hfxr","clientIdentifier":"trackhop-x","expiresIn":1800,
        "createdAt":"2026-12-02T08:53:27Z","expiresAt":"2026-12-02T09:23:27Z","authToken":null,"newRegistration":null}"""

    private val resourcesJson = """[
      {"name":"Living room","product":"Plex Media Server","provides":"server","clientIdentifier":"m1","owned":true,"accessToken":"srv-owned",
       "connections":[
        {"protocol":"http","address":"192.168.1.10","port":32400,"uri":"http://192.168.1.10:32400","local":true,"relay":false},
        {"protocol":"https","address":"192.168.1.10","port":32400,"uri":"https://192-168-1-10.abc.plex.direct:32400","local":true,"relay":false},
        {"protocol":"https","address":"84.1.2.3","port":32400,"uri":"https://84-1-2-3.abc.plex.direct:32400","local":false,"relay":false},
        {"protocol":"https","address":"10.9.9.9","port":8443,"uri":"https://10-9-9-9.abc.plex.direct:8443","local":false,"relay":true}]},
      {"name":"Pixel","product":"Plexamp","provides":"player,pubsub-player","clientIdentifier":"p1","owned":true,"connections":[{"uri":"http://10.0.0.5:32500","local":true,"relay":false}]},
      {"name":"Friend's","product":"Plex Media Server","provides":"server","clientIdentifier":"m2","owned":false,"accessToken":"srv-shared",
       "connections":[{"protocol":"https","address":"5.6.7.8","port":32400,"uri":"https://5-6-7-8.def.plex.direct:32400/","local":false,"relay":false}]},
      {"name":"No way in","provides":"server","clientIdentifier":"m3","owned":true,"connections":[]}
    ]"""

    @Test fun readsThePin() {
        val p = PlexSignIn.parsePin(pinJson)
        assertEquals(1128974757L, p.id)
        assertEquals("fulk04pi4d4yilw4agdv2hfxr", p.code)
        assertEquals(1_800_000L, p.expiresInMs)
    }

    @Test fun aPinIsWaitingUntilItHasAnAuthToken() {
        assertEquals(PinState.Waiting, PlexSignIn.parsePinState(200, pinJson))
        assertEquals("tok", (PlexSignIn.parsePinState(200, pinJson.replace("\"authToken\":null", "\"authToken\":\"tok\"")) as PinState.Approved).token)
        assertEquals(PinState.Expired, PlexSignIn.parsePinState(404, """{"errors":[{"code":1020}]}"""))
    }

    @Test fun listsServersNotPlayersOwnedFirstWithTheirOwnTokens() {
        val s = PlexSignIn.parseServers(resourcesJson)
        assertEquals(listOf("Living room", "Friend's"), s.map { it.name })
        assertEquals("srv-owned", s[0].token)
        assertEquals("srv-shared", s[1].token)
        assertEquals(4, s[0].connections.size)
    }

    @Test fun localIsHomeAndRemoteIsAway() {
        val s = PlexSignIn.parseServers(resourcesJson)
        // Home: the local https (plex.direct); away: the remote, never the relay while a remote one exists.
        assertEquals("https://192-168-1-10.abc.plex.direct:32400" to "https://84-1-2-3.abc.plex.direct:32400", PlexSignIn.addressesOf(s[0]))
        // Only a remote connection: it is home, no away.
        assertEquals("https://5-6-7-8.def.plex.direct:32400" to null, PlexSignIn.addressesOf(s[1]))
    }

    @Test fun relayIsAwayOnlyWithoutARemoteConnection() {
        val s = PlexSignIn.Server("x", "m", true, null, listOf(Connection("http://192.168.1.2:32400", true, false), Connection("https://r.plex.direct:8443", false, true)))
        assertEquals("http://192.168.1.2:32400" to "https://r.plex.direct:8443", PlexSignIn.addressesOf(s))
        assertNull(PlexSignIn.addressesOf(PlexSignIn.Server("x", "m", true, null, emptyList())))
    }

    @Test fun theAuthPageUrlCarriesTheClientAndTheCode() {
        assertEquals("https://app.plex.tv/auth#?clientID=trackhop-1&code=abc&context%5Bdevice%5D%5Bproduct%5D=Trackhop", PlexSignIn.authUrl("trackhop-1", "abc"))
    }

    @Test fun theClientIdentifierIsMadeOnceAndKept() {
        val a = PlexSignIn.clientId(env)
        assertTrue(a.startsWith("trackhop-") && a.length > 20)
        assertEquals(a, PlexSignIn.clientId(env))
    }

    // ---- polling, with a fake clock

    private class FakeApi(val states: MutableList<() -> PinState>) : PlexSignIn.Api {
        var polls = 0
        override suspend fun createPin(clientId: String) = PlexSignIn.parsePin("""{"id":1,"code":"c","expiresIn":60}""")
        override suspend fun pin(id: Long, code: String, clientId: String): PinState { polls++; return states.removeAt(0)() }
        override suspend fun servers(token: String, clientId: String) = emptyList<PlexSignIn.Server>()
    }

    private class Clock { var now = 0L; val waits = ArrayList<Long>(); suspend fun sleep(ms: Long) { waits += ms; now += ms } }
    private val pin = PlexSignIn.Pin(1, "c", 60_000)

    @Test fun pollsUntilApprovedThenStops() = runBlocking {
        val c = Clock()
        val api = FakeApi(mutableListOf({ PinState.Waiting }, { PinState.Waiting }, { PinState.Approved("T") }))
        assertEquals("T", PlexSignIn.waitForToken(pin, "id", 0, { c.now }, c::sleep, 1000, api))
        assertEquals(3, api.polls)
        assertEquals(listOf(1000L, 1000L), c.waits)
    }

    @Test fun givesUpWhenThePinRunsOut() = runBlocking {
        val c = Clock()
        val api = FakeApi(MutableList(100) { { PinState.Waiting } })
        assertNull(PlexSignIn.waitForToken(pin, "id", 0, { c.now }, c::sleep, 10_000, api))
        assertEquals(6, api.polls)
    }

    @Test fun plexSayingExpiredEndsItAtOnce() = runBlocking {
        val c = Clock()
        assertNull(PlexSignIn.waitForToken(pin, "id", 0, { c.now }, c::sleep, 1000, FakeApi(mutableListOf({ PinState.Expired }))))
    }

    @Test fun aFewFailuresInARowAreTolerated() = runBlocking {
        val c = Clock()
        val boom = { throw java.io.IOException("offline") }
        val api = FakeApi(mutableListOf(boom, boom, { PinState.Approved("T") }))
        assertEquals("T", PlexSignIn.waitForToken(pin, "id", 0, { c.now }, c::sleep, 1000, api))
        // A success in between starts the count again; five in a row is an error.
        val bad = FakeApi(MutableList(10) { boom })
        val e = runCatching { PlexSignIn.waitForToken(pin, "id", 0, { c.now }, c::sleep, 1000, bad) }.exceptionOrNull()
        assertTrue(e is java.io.IOException)
        assertEquals(5, bad.polls)
    }

    // ---- over the wire (plex.tv stand-in)

    @Test fun createsAPinAsPlexAsks() = runBlocking {
        json(pinJson, 201)
        val pin = PlexSignIn.api.createPin("trackhop-abc")
        assertEquals("fulk04pi4d4yilw4agdv2hfxr", pin.code)
        val r = next()
        assertEquals("POST", r.method)
        assertEquals("/api/v2/pins?strong=true", r.path)
        assertEquals("trackhop-abc", r.getHeader("X-Plex-Client-Identifier"))
        assertEquals("Trackhop", r.getHeader("X-Plex-Product"))
    }

    @Test fun signsInToThePickedServerWithBothAddressesAndItsToken() = runBlocking {
        json("""{"MediaContainer":{"machineIdentifier":"m1"}}""")
        val p = PlexProvider()
        val s = PlexSignIn.parseServers(resourcesJson)[0]
        p.loginWithServer(env, s, "account-token")
        val t = env.tokens.get(p.id)!!
        assertEquals("srv-owned", t.accessToken)
        assertEquals("m1", t.extra["machine"])
        assertEquals("https://192-168-1-10.abc.plex.direct:32400", t.extra["url"])
        assertEquals("https://84-1-2-3.abc.plex.direct:32400", p.awayAddress(env))
        assertEquals("srv-owned", next().getHeader("X-Plex-Token"))
    }
}
