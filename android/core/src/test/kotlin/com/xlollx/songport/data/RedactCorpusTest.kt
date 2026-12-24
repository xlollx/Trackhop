package com.xlollx.songport.data

import com.xlollx.songport.net.ServiceHosts
import com.xlollx.songport.net.Http
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * The lines of redact/private.tsv, in the forms the code, OkHttp, Android and the services really
 * write, lose what is private; those of redact/readable.txt stay as they are.
 */
class RedactCorpusTest {
    /** The user's servers as typed (one with a port, one with a path) and an extra header's value (#135). */
    private val servers = listOf("http://music.rossi-casa.example.org:4533", "https://jf.rossi-casa.example.org/jellyfin")
    private val secrets = listOf("cf-access-9f8e7d6c5b4a")
    /** The names the app knows: here, a notification channel's. */
    private val people = listOf("Telefono di Paolo")

    private fun resource(name: String) = javaClass.getResource("/redact/$name")!!.readText().whole().lines().filter { it.isNotBlank() && !it.startsWith("#") }

    private class Row(val kind: String, val what: String, val pieces: List<String>, val line: String)
    private val rows = resource("private.tsv").map { l -> l.split("\t").let { Row(it[0], it[1], it[2].split("||"), it[3].replace("\\n", "\n")) } }

    private fun clean(s: String) = Redact.text(s, servers, secrets, people)

    @Test fun whatIsPrivateIsGone() {
        val leaks = rows.filter { it.kind == "hide" }.mapNotNull { r ->
            val out = clean(r.line)
            r.pieces.filter { it in out }.takeIf { it.isNotEmpty() }?.let { "${r.what}: $it in\n    $out" }
        }
        assertTrue(rows.size.toString(), rows.count { it.kind == "hide" } > 80)
        assertEquals("", leaks.joinToString("\n"))
    }

    /** Names of playlists and songs are left in the app's report, and its texts say so: when this changes, so must they. */
    @Test fun whatTheReportSaysItKeepsIsKept() {
        for (r in rows.filter { it.kind != "hide" }) { val out = clean(r.line); assertTrue("${r.what}: $out", r.pieces.all { it in out }) }
    }

    @Test fun whatADeveloperNeedsStays() {
        val changed = resource("readable.txt").filter { clean(it) != it }.map { "$it\n -> ${clean(it)}" }
        assertEquals("", changed.joinToString("\n"))
    }

    /** All lines at once give what each gives alone, and a cleaned report cleaned again (the one sent to the server) does not change. */
    @Test fun cleaningTwiceChangesNothing() {
        val all = rows.map { it.line } + resource("readable.txt")
        val once = clean(all.joinToString("\n"))
        assertEquals(all.joinToString("\n") { clean(it) }, once)
        assertEquals(once, clean(once))
        assertEquals("\n\na\n", clean("\n\na\n"))
        assertEquals("", clean(""))
    }

    // ------------------------------------------------------------------ any server, any form

    /** The ways an error, a log or a library writes a server's host. */
    private fun forms(host: String, port: Int): List<String> = listOf(
        "Failed to connect to $host/93.41.12.7:$port", "Unable to resolve host \"$host\": No address", "Hostname $host not verified: subjectAltNames: [$host, *.$host]",
        "GET http://$host:$port/rest/ping.view -> 200", "https:\\/\\/$host\\/api", "url=https%3A%2F%2F$host%3A$port%2Frest", "java.net.UnknownHostException: $host",
        "$host:$port: no answer", "Home ($host:$port): off", "via wss://u:p@$host/socket", "\"$host\"", "CN=$host, O=x", "host=$host", "$host.", "sub.$host is down", "<$host>", "$host",
    )

    @Test fun noSavedServerIsLeftInAnyCaseOrForm() {
        val rnd = Random(2416)
        fun label() = String(CharArray(4 + rnd.nextInt(8)) { "abcdefghijklmnopqrstuvwxyz0123456789"[if (it == 0) rnd.nextInt(26) else rnd.nextInt(36)] })
        val ends = listOf("org", "it", "casa", "duckdns.org", "synology.me", "ts.net", "co.uk", "lan", "local", "zz")
        val hosts = List(300) { (1..1 + rnd.nextInt(3)).joinToString(".") { label() } + "." + ends[rnd.nextInt(ends.size)] } + List(40) { label() + "x" } +
            listOf("93.41.12.7", "192.168.1.20", "bücher.example", "xn--bcher-kva.example", "nas_rossi.lan", "a.b.it")
        val leaks = ArrayList<String>()
        for (h in hosts) {
            val port = 1000 + rnd.nextInt(60000)
            val typed = listOf("http://$h:$port", "https://$h", "https://$h/music/", "$h:$port", "HTTPS://${h.uppercase()}")[rnd.nextInt(5)]
            for (f in forms(h, port)) for (line in listOf(f, f.replace(h, h.uppercase()), f.replace(h, h.replaceFirstChar { it.uppercase() }))) {
                val out = Redact.text("2026-12-22 09:00:00 [net] $line", listOf(typed))
                if (out.contains(h, ignoreCase = true)) leaks += "$typed: $line -> $out"
            }
        }
        assertEquals("", leaks.take(20).joinToString("\n"))
    }

    /** Nobody told of it: any host that is not a service's goes, wherever an address or a network error names it. */
    @Test fun aServerNobodyKnowsOfIsHiddenToo() {
        for (h in listOf("music.rossi.it", "nas.famiglia-rossi.casa", "rossi.duckdns.org", "93.41.12.7", "2001:b07:a5c:1234::1"))
            for (line in listOf("GET https://${if (':' in h) "[$h]" else h}:4533/rest -> 200", "Failed to connect to $h/93.41.12.7:4533", "Unable to resolve host \"$h\"")) {
                val out = Redact.text(line)
                assertFalse(out, h in out || "93.41" in out)
            }
        // A service's own stays, whatever its case and its subdomain.
        for (h in listOf("api.spotify.com", "music.apple.com", "API.Deezer.com", "app.plex.tv", "ntfy.sh")) assertEquals("Unable to resolve host \"$h\"", Redact.text("Unable to resolve host \"$h\""))
        assertFalse(ServiceHosts.known("spotify.com.rossi.it") || ServiceHosts.known("notspotify.com"))
    }

    /** One list for a redirect and for a report. */
    @Test fun everyParameterThatCarriesACredentialIsHidden() {
        for (p in Http.CREDENTIAL_PARAMS + Http.CREDENTIAL_PARAMS.map { it.uppercase() } + listOf("code", "sig", "si", "pt")) {
            val out = Redact.text("GET https://ws.audioscrobbler.com/2.0/?v=1&$p=Zq9value&format=json -> 200")
            assertFalse(out, "Zq9value" in out)
            assertTrue(out, "?v=1&" in out && "&format=json -> 200" in out)
        }
    }

    /** A server named as a program or a word of the log is hidden as a host, not everywhere. */
    @Test fun aServerCalledNavidromeDoesNotSpoilTheLog() {
        val out = Redact.text("[navidrome] Navidrome: Failed to connect to navidrome/172.18.0.3:4533", listOf("http://navidrome:4533"))
        assertEquals("[navidrome] Navidrome: Failed to connect to [server]/[server]", out)
        // A fixed service's address given as a channel's does not hide the service.
        assertEquals("api.telegram.org [hidden]", Redact.text("api.telegram.org x-secret-1", listOf("https://ntfy.sh"), listOf("x-secret-1")))
        assertEquals("ntfy.sh: 429", Redact.text("ntfy.sh: 429", listOf("https://hooks.slack.com/services/T0/B0/x")))
    }

    @Test fun wordsOfTheLogAreNeverTakenForAPersonOrAKey() {
        val line = "[spotify] playlists: 41 listed for the user, token renewed"
        assertEquals(line, Redact.text(line, emptyList(), listOf("token", "user"), listOf("Spotify", "playlists", "admin", "me")))
        assertEquals("[x] [user] and [user]'s list, anna2", Redact.text("[x] Anna and ANNA's list, anna2", people = listOf("anna")))
    }

    /** Several MB in seconds: about 0.5 s here for 5 MB, 3 s before. */
    @Test(timeout = 20_000) fun aLogOfSeveralMegabytesIsCleanedInSeconds() {
        val some = (rows.map { it.line } + resource("readable.txt")).joinToString("\n")
        val big = buildString { while (length < 5_000_000) append(some).append('\n') }
        val out = clean(big)
        assertFalse("rossi-casa" in out)
        // A line of a megabyte with nothing in it to stop a search.
        clean("a".repeat(1_000_000)); clean("a.".repeat(500_000)); clean("a@".repeat(300_000)); clean("/a b".repeat(200_000)); clean("user X".repeat(100_000))
    }
}
