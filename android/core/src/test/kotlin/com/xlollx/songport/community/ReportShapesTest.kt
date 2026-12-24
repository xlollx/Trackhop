package com.xlollx.songport.community

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.data.whole
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedCollection
import com.xlollx.songport.shared.SharedGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** What the review of 23/12/2026 (V2) found left in a report, and what a developer must still read in it. */
class ReportShapesTest {
    private val now = 1_766_400_000_000L
    private val time = "2026-12-22 09:00:00"
    private val env = ContractEnv()

    @Before fun setUp() {
        Providers.install(Providers.engineFactories(), singletons = listOf(LocalFilesProvider))
        env.tokens.set("jellyfin", Tokens("0123456789abcdef0123456789abcdef", userName = "Giulia Bianchi", extra = mapOf("url" to "https://jf.rossi-casa.example.org/jellyfin")))
        env.tokens.set("subsonic", Tokens("pw-Navidrome-1", userName = "mario", extra = mapOf("url" to "http://music.rossi-casa.example.org:4533")))
        Notify.put(env, Notify.Channel("n1", Notify.Kind.NTFY, "Telefono di Paolo", true, setOf(Notify.Event.FAILED), mapOf("server" to "https://ntfy.sh", "topic" to "famiglia-rossi-musica-9x7q")))
        fun job(id: String, name: String, from: String, to: String) = SyncJob(id, name, PlaylistRef(from, "5AbCdEfGhIjKlMnOp$id", name), PlaylistRef(to, "tgt$id-987654", name))
        env.store.update { d ->
            d.copy(
                jobs = listOf(job("j1", "Compleanno di Marta", "spotify", "youtube"), job("j2", "Per Giulia ❤", "deezer", "koel"), job("j3", "Yo", "tidal", "deezer")),
                reports = listOf(SyncReport("r1", "j1", "Compleanno di Marta", now - 3_600_000, 1000, sourceCount = 214)),
                groups = listOf(SharedGroup("grp-7f3a", "Estate", "c", "m", "")),
                collections = listOf(SharedCollection("col-91bc", SharedGroup("lst-55de", "Famiglia", "c", "m", ""), seen = setOf("1122334455"))),
            )
        }
        val own = PluginManifests.parse(
            """{"manifest": 1, "id": "net.rossimarta.mixes", "kind": "web", "name": "Marta Mixes", "version": "1.0.0", "description": "A test.", "author": "Tests", "license": "MIT",
                "source": "https://github.com/example/x", "official": false, "notice": "Unofficial.", "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true},
                "auth": {"type": "none"}, "web": {"base": "https://mixes.rossimarta.net/v1"}}""",
        ) as PluginManifests.Parsed.Ok
        PluginStore(File(env.dataDir, "plugins"), env.tokens).install(PluginInstaller.Candidate(own.manifest, own.manifest.web.base, false), setOf(Capability.PLAYLISTS))
    }

    @After fun tearDown() = Providers.install(emptyList())

    private fun built(log: List<String> = emptyList(), addOn: List<String>? = null, hide: Boolean = true) =
        ReportText.build(env, ReportText.Source("2.6.0", "Trackhop 2.6.0 (260)", "play", "Android 15 · samsung SM-S918B", { log }, addOn = { addOn?.let { ReportText.AddOnLog(it) } }), ReportText.Choice(hideNames = hide), now)
    private fun line(said: String, area: String = "engine", hide: Boolean = true) = built(listOf("$time [$area] $said"), hide = hide).text.substringAfter("\nLog:\n").removePrefix("$time [$area] ")

    private class Row(val kind: String, val what: String, val pieces: List<String>, val area: String, val line: String)
    private val rows = javaClass.getResource("/community/shapes.tsv")!!.readText().whole().replace("<ZW>", "\u200B").replace("<LRM>", "\u200E").replace("<SHY>", "\u00AD").lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { l -> l.split('\t').let { Row(it[0], it[1], it[2].split("||"), it[3], it[4]) } }

    @Test fun nothingOfTheReviewsLinesLeaves() {
        assertTrue("${rows.size}", rows.size > 130)
        val wrong = rows.flatMap { r ->
            val raw = listOf("$time [${r.area}] ${r.line}")
            // The plugin app's lines are cleaned as Trackhop's own.
            listOf(built(raw) to "\nLog:\n", built(addOn = raw) to "\nLog of the add-on:\n").mapNotNull { (b, head) ->
                assertTrue(r.what, head in b.text)
                val out = b.text.substringAfter(head)
                val left = r.pieces.filter { out.contains(it, ignoreCase = true) }
                val pointed = b.points.map { b.text.substring(it) }
                when {
                    r.kind == "gone" && left.isNotEmpty() -> "${r.what}: $left in\n   $out"
                    // When a form is told at last, its row says "gone".
                    r.kind != "gone" && left.isEmpty() -> "${r.what} no longer stays:\n   $out"
                    r.kind == "seen" && left.any { l -> pointed.none { l in it } } -> "${r.what}: $left not pointed at, only $pointed, in\n   $out"
                    else -> null
                }
            }
        }.distinct()
        assertEquals("", wrong.joinToString("\n"))
    }

    /** C-1: whatever a service answers that is not JSON is only its length, from Trackhop and from the plugin app. */
    @Test fun aPageOrATextIsItsLength() {
        val before = "503 from music.amazon.it/EU/api/x: no error header; territory sent IT, player's IT; body: "
        assertEquals("$before[50 characters]; sent: cookie,csrf", line("$before<html><p>Ciao, Giovanna - Bergamo 24121</p></html>; sent: cookie,csrf", "amazon"))
        assertEquals("$before[52 characters]; sent: cookie", line("${before}Access denied for giovanna.brambilla, session 4f9a..; sent: cookie", "amazon"))
        assertEquals("$before[52 characters]", line("${before}Access denied for giovanna.brambilla, session 4f9a..", "amazon"))
        assertEquals("$before{message: \"Not eligible\"}; sent: cookie", line("$before{\"message\":\"Not eligible\",\"customerId\":\"A2\"}; sent: cookie", "amazon"))
        for (kept in listOf("${before}empty; sent: cookie", "$before[1234 characters, text/html]; sent: cookie")) assertEquals(kept, line(kept, "amazon"))
    }

    /** C-3: an unlisted playlist opens with its id, whoever has it. */
    @Test fun aPlaylistsIdIsThePersons() {
        val id = "[a playlist id]"
        assertEquals("shared $id, $id, $id and $id", line("shared grp-7f3a, col-91bc, lst-55de and 1122334455"))
        for ((said, out) in listOf(
            "playlist 3cEYpjA9oz9GiPac4AsH4n is private: 403" to "playlist $id is private: 403",
            "GET https://api.spotify.com/v1/playlists/3cEYpjA9oz9GiPac4AsH4n/tracks" to "GET https://api.spotify.com/v1/playlists/$id/tracks",
            "spotify:playlist:3cEYpjA9oz9GiPac4AsH4n" to "spotify:playlist:$id",
            "browse VLPLrAXtmErZgOeiKm4sgNOknGvNjby9efdf twice" to "browse $id twice",
            "music.apple.com/it/pl.u-aZb0k2vTPmK9xW shared" to "music.apple.com/it/$id shared",
            // What a service publishes says nothing of anybody.
            "playlist 37i9dQZF1DXcBWIGoYBM5M read" to "playlist 37i9dQZF1DXcBWIGoYBM5M read",
            "list OLAK5uy_kX3w9LpZ7uT2mQe8RvY5nHc1Jd4Fs6G read" to "list OLAK5uy_kX3w9LpZ7uT2mQe8RvY5nHc1Jd4Fs6G read",
            "PLAYLIST_NOT_FOUND_ERROR from the service" to "PLAYLIST_NOT_FOUND_ERROR from the service",
            "track 3cEYpjA9oz9GiPac4AsH4n not found" to "track 3cEYpjA9oz9GiPac4AsH4n not found",
        )) assertEquals(out, line(said))
        assertEquals("with the names shown, the ids too", "playlist 3cEYpjA9oz9GiPac4AsH4n is private", line("playlist 3cEYpjA9oz9GiPac4AsH4n is private", hide = false))
    }

    /** C-5: a name at home is a host where servers speak; a service, a word or a call is not. */
    @Test fun aServerAtHomeWithoutAnAddress() {
        for ((said, out) in listOf(
            "raspberrypi is down" to "[host] is down", "nas.rossi:4533 refused" to "[host]:4533 refused", "musica.casarossi timed out" to "[host] timed out", "certificate for NAS.Rossi.IT not trusted" to "certificate for [host] not trusted",
            "server is down" to "server is down", "Spotify is down" to "Spotify is down", "connection refused" to "connection refused", "api.deezer.com timed out" to "api.deezer.com timed out",
            "tracks.list timed out" to "tracks.list timed out", "AmazonClient.call timed out" to "AmazonClient.call timed out", "Wi-Fi is down" to "Wi-Fi is down",
        )) assertEquals(out, line(said, "navidrome"))
        assertEquals("a word of the engine's", "everything is down", line("everything is down"))
    }

    /** C-7: the text is one a store build shows. */
    @Test fun thePluginAppIsNotNamedInAnyForm() {
        val t = line("Bridge, bridge, BRIDGE, Bridges, ytmbridge, com.xlollx.songport.ytmbridge, spotify_bridge, AmazonBridge; boom @ BridgePlugin.call:120 < YtmBridgeService.onBind:3", "crash")
        assertFalse(t, t.contains("bridge", ignoreCase = true))
        assertEquals("add-on, add-on, add-on, add-ons, addon, com.xlollx.songport.addon, spotify_web, AmazonAddOn; boom @ AddOnPlugin.call:120 < YtmAddOnService.onBind:3", t)
        assertEquals("a song's own word", "Cambridge Singers, abridged", ReportShapes.noBridge("Cambridge Singers, abridged"))
    }

    /** A service can answer anything, and a line of the log can hold it: the page must neither end in an error nor keep a person waiting. */
    @Test fun aVeryLongLineNeitherFailsNorHangs() {
        val units = listOf("a.", "я.", "a.b", "a-", "1-", "1:", "a?", "?a=", "http://a", "\\", "\\n", "{}", "{\"message\":\"a\\n", "[user] R", "playlist a", "certificate for a.a", "a.a: removed ", "body: x; sent: ", "HTTP 500: x ", "Ab ", "a@", "555 ", "Aa1Aa1Aa+", "Aa1Aa1Aa.", "%2B", "[user].a", "a: ", " @ a.b:1", " < a.b:1", "\u00e9", "\u200b", "\"", "<p>")
        // One after which a pattern goes on, or one that holds all of it as its value.
        val starts = listOf("", "peer ", "/media/mario/", "{\"message\":\"", "HTTP 500: ", "plugin ", "boom @ A.b:1 < ")
        val slow = ArrayList<String>()
        for (n in listOf(8_000, 100_000)) for (u in units) for (start in starts) {
            var failed: Throwable? = null
            val from = System.nanoTime()
            // Half of the stack a thread has by itself.
            val t = Thread(null, { runCatching { line(start + u.repeat(n / u.length), "navidrome") }.onFailure { failed = it } }, "report", 512 * 1024L)
            t.isDaemon = true
            t.start(); t.join(20_000)
            val ms = (System.nanoTime() - from) / 1_000_000
            if (failed != null || ms > 3_000) slow += "'$start' and '$u', $n characters: ${failed?.javaClass?.simpleName ?: "$ms ms"}"
        }
        assertEquals("", slow.joinToString("\n"))
        // A log of nothing else.
        val from = System.nanoTime()
        built(List(ReportText.MAX_LINES) { i -> units[i % units.size].let { "$time [navidrome] ${starts[i % starts.size]}${it.repeat(8_000 / it.length)}" } })
        val ms = (System.nanoTime() - from) / 1_000_000
        println("A report of ${ReportText.MAX_LINES} very long lines: $ms ms")
        assertTrue("$ms ms", ms < 20_000)
    }

    /** What is past the length that is read is not in the text, not even the half of a word. */
    @Test fun aLongLineIsCutBetweenTwoWords() {
        val body = "word ".repeat(790)
        val t = line("HTTP 500: ${body}Zx9Qv7Lm2Kp4Rt6Wn8Yb3Cd5Ef7Gh9 giulia.bianchi and more ".padEnd(9_000, 'z'))
        assertTrue(t, Regex("""HTTP 500: \[\d{4} characters]""").matches(t))
        val long = line("one two ${"three ".repeat(2_000)}")
        assertTrue(long, long.startsWith("one two three ") && long.length <= ReportText.MAX_LINE)
    }

    /** The plain lines of Redact's own test: what a developer needs is there after these rules too. */
    @Test fun whatADeveloperNeedsStays() {
        val plain = javaClass.getResource("/redact/readable.txt")!!.readText().whole().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val changed = plain.filter { ReportShapes.clean(it, 0, "engine") != it }.map { "$it\n -> ${ReportShapes.clean(it, 0, "engine")}" }
        assertEquals("", changed.joinToString("\n"))
    }
}
