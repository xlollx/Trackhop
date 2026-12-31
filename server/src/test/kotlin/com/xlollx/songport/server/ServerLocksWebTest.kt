package com.xlollx.songport.server

import com.xlollx.songport.sync.ServerLocks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLDecoder
import java.net.URLEncoder

/** Settings › Coordinate with my server on Desktop: the pair is tried and kept, the token is never shown again; a server has no such row. */
class ServerLocksWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture

    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")).settled() }
    @After fun stop() { ServerLocksWeb.desktop = false; ServerLocks.clear(f.env); f.close() }

    private fun save(address: String, token: String, more: String = "") =
        f.post("/settings", "action=server-locks&address=${URLEncoder.encode(address, "UTF-8")}&token=$token$more").headers().firstValue("Location").get().let { URLDecoder.decode(it, "UTF-8") }

    @Test fun onlyADeviceTakesTurnsWithAServer() {
        assertFalse("Coordinate with my server" in f.get("/settings").body())
        save(f.base, "anything")
        assertNull("a server keeps nothing", ServerLocks.config(f.env)); assertNull(f.env.targetCoordinator)
    }

    @Test fun thePairIsTriedKeptAndRemoved() {
        ServerLocksWeb.desktop = true
        assertTrue("Coordinate with my server" in f.get("/settings").body())
        assertNull(f.env.targetCoordinator)
        val token = Api.newToken(f.env)
        save(f.base, token).let { assertTrue(it, "ok=Connected" in it) }
        assertNotNull(f.env.targetCoordinator)
        f.get("/settings").body().let { assertTrue(f.base in it); assertFalse("the token is not in the page", token in it) }
        // Left empty, the token stays for the same address; it is never sent to another one.
        save("${f.base}/", "").let { assertTrue(it, "ok=Connected" in it) }
        save("http://127.0.0.1:1", "").let { assertTrue(it, "err=" in it) }
        assertEquals(f.base to token, ServerLocks.config(f.env)!!.let { it.address to it.token })
        save(f.base, "wrong").let { assertTrue(it, "err=The server did not accept the token" in it) }
        save("http://127.0.0.1:1", token).let { assertTrue(it, "err=No answer from the server" in it && "this computer" in it) }
        save("", "", "&off=1")
        assertNull(ServerLocks.config(f.env)); assertNull(f.env.targetCoordinator)
    }
}
