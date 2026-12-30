package com.xlollx.songport.server

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** "Open music links on…" on Docker, Desktop and the iPhone app: the settings row, the page a link is given to, the API's three ways. */
class OpenOnWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var f: PhoneFixture

    @Before fun start() { data = tmp.newFolder("data"); f = PhoneFixture(data).settled(); LocalKey.write(data, f.base.substringAfterLast(':').toInt()) }
    @After fun stop() { f.close(); LocalKey.reset() }

    private fun to(path: String) = f.get(path).headers().firstValue("Location").orElse("")
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8")
    }
    private val song = "https://tidal.com/browse/track/987"

    @Test fun pickedOnceInSettingsLinksGoThere() {
        assertTrue("name=\"openOn\"" in f.get("/settings").body())
        // Nothing picked: the page asks where, and goes nowhere by itself.
        assertEquals("", to("/tools/openlink?link=${q(song)}"))
        assertEquals(303, f.post("/settings", "action=open-on&openOn=tidal").statusCode())
        assertEquals("tidal", f.env.store.data.settings.openOn)
        assertTrue("TIDAL: the music links that arrive in Trackhop open there." in f.get("/settings").body())
        assertEquals(song, to("/tools/openlink?link=${q(song)}"))
        assertEquals("another service, this once", "https://open.spotify.com/track/abc123", to("/tools/openlink?link=${q("https://open.spotify.com/track/abc123")}&on=spotify"))
        f.post("/settings", "action=open-on&openOn=")
        assertEquals("", f.env.store.data.settings.openOn)
    }

    @Test fun whatIsNotThereIsSaidAndNoOtherAddressIsFollowed() {
        f.env.store.updateSettings { it.copy(openOn = "tidal") }
        val gone = f.get("/tools/openlink?link=${q("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")}")
        assertEquals(200, gone.statusCode())
        assertTrue(gone.body(), "class=\"card err\"" in gone.body() && "/tools/addlink?link=" in gone.body())
        for (bad in listOf("https://bad.example/", "javascript:alert(1)", "\"><script>x</script>")) {
            val r = f.get("/tools/openlink?link=${q(bad)}")
            assertEquals(bad, 200, r.statusCode())
            assertFalse(bad, "<script>x" in r.body())
        }
        // The address is made here from the song's number, not the one that only mentions the service.
        assertEquals(song, to("/tools/openlink?link=${q("https://bad.example/tidal.com/browse/track/987")}"))
    }

    @Test fun theApiTheCommandLineAndTheAssistants() {
        assertEquals("no service picked yet", 1, cli("open-link", song).first)
        assertEquals(0, cli("settings", "set", "openOn", "TIDAL").first)
        assertEquals("tidal", f.env.store.data.settings.openOn)
        assertEquals(1, cli("settings", "set", "openOn", "gramophone").first)
        assertEquals(0 to song, cli("open-link", song).let { it.first to it.second.trim() })
        assertTrue(cli("open-link", song, "--json").second.contains("\"how\""))
        assertEquals(1, cli("open-link", "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M").first)
        val args: JsonObject = buildJsonObject { put("link", "https://open.spotify.com/track/abc123"); put("service", "spotify") }
        val (failed, said) = Mcp.run(Cli.Client(f.base, Api.newToken(f.env)), Mcp.callFor("open_link_on", args))
        assertTrue(said, !failed && "https://open.spotify.com/track/abc123" in said)
        assertEquals(0, cli("settings", "set", "openOn", "off").first)
        assertEquals("", f.env.store.data.settings.openOn)
    }

    private fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}
