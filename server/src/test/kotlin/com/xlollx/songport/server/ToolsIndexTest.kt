package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** GET /tools: every tool's tile at its address, the groups that fold, the filter box, and what a person who may not sees. */
class ToolsIndexTest {
    @get:Rule val tmp = TemporaryFolder()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val servers = mutableListOf<HttpServer>()

    /** Every tool shown to the admin of a server with the release switch on (Recent transfers and Plex only when there is something for them). */
    private val everyTool = listOf(
        "/playlists/news",
        "/playlists", "/tools/export", "/tools/rules", "/tools/where", "/tools/addlink", "/connectors/csv", "/tools/songs", "/tools/notfound", "/tools/wanted", "/tools/shared",
        "/tools/hopback", "/tools/poster", "/tools/alerts", "/tools/releases", "/tools/roast", "/tools/ai",
        "/tools/records", "/tools/myrecords", "/tools/concerts", "/tools/venues", "/tools/diary", "/tools/setlists",
        "/tools/lifetime", "/tools/stats", "/tools/telegram", "/tools/statistics", "/tools/compat", "/tools/overlap", "/tools/listened",
        "/tools/scan", "/tools/twins", "/tools/dedupe", "/tools/unplayable", "/tools/aisongs", "/tools/mbtags", "/tools/vanished", "/tools/matches", "/tools/nolyrics", "/tools/lyrics",
        "/tools/backup", "/tools/timemachine", "/tools/api", "/tools/devicelogs",
    )

    @Before fun on() { Features.v2 = true }

    @After fun stop() {
        servers.forEach { it.stop(0) }
        Features.v2 = Features.START
    }

    private fun tools(permissions: Set<String>? = null, edition: Html.Edition = Html.Edition.SERVER): String {
        val data = tmp.newFolder()
        val env = ServerEnv(data, Strings.load(null), "http://127.0.0.1", permissions)
        val server = Web(env, Runner(env), Auth(env), "sekret", "test", edition).start(0).also { servers += it }
        val r = client.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}/tools"))
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, r.statusCode())
        return r.body()
    }

    /** The tiles in sight: one that only the box finds is hidden in the markup ([theBoxFindsWhatOpensFromAnotherPage]). */
    private fun tileHrefs(page: String) = Regex("""<li><a class="card tool" href="([^"]+)"""").findAll(page).map { it.groupValues[1] }.toList()

    @Test fun theAdminSeesEveryToolOnce() {
        val hrefs = tileHrefs(tools())
        assertEquals(everyTool.sorted(), hrefs.sorted())
        assertEquals("each tool once (the most used are not repeated in their group)", hrefs.size, hrefs.toSet().size)
    }

    @Test fun lyricsStayTheAdminsOnAServer() {
        val others = everyTool - "/tools/lyrics"
        // A person of a shared server who is not an admin (every other permission).
        assertEquals(others.sorted(), tileHrefs(tools(Permissions.DEFAULT)).sorted())
        // Desktop: never.
        assertEquals(others.sorted(), tileHrefs(tools(edition = Html.Edition.DESKTOP)).sorted())
        // A co-admin does.
        assertTrue(tileHrefs(tools(setOf(Permissions.ADMIN))).contains("/tools/lyrics"))
    }

    @Test fun groupsFoldWithAButtonThatSaysSo() {
        val page = tools()
        val groups = Regex("""<section class="tgroup" data-g="([a-z0-9-]+)" aria-labelledby="tg-\1"><h2 id="tg-\1"><button type="button" class="tg-btn" aria-expanded="true" aria-controls="tgl-\1">([^<]+) <span class="count">(\d+)""")
            .findAll(page).map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3].toInt()) }.toList()
        assertEquals(listOf("Move", "Discover", "Records &amp; concerts", "Stats", "Clean up", "Backup &amp; automation"), groups.map { it.second })
        for ((id, _, count) in groups) {
            assertTrue(id, page.contains("""<div class="tg-list" id="tgl-$id">"""))
            val list = page.substringAfter("""id="tgl-$id">""").substringBefore("</ul>")
            assertEquals(id, count, Regex("""<li>""").findAll(list).count())
        }
        // The most used, on top.
        assertTrue(page.contains("""<h2 id="tg-pinned">Most used</h2>"""))
        // Each tile: its icon (a line drawing, no emoji), its name, one line, the longer text as its title.
        assertTrue(page.contains("""<a class="card tool" href="/tools/dedupe" title="The tracks a playlist has more than once, and the extra copies removed."><svg class="ti" aria-hidden="true""""))
        // Folded groups are remembered in this browser, and a refused storage changes nothing.
        assertTrue(page.contains("localStorage.getItem(K)"))
        assertTrue(page.contains("try{localStorage.setItem"))
    }

    @Test fun theFilterBoxShowsOnlyWithScripts() {
        val page = tools()
        // Hidden in the markup (no script: every tile, no box), the script shows it.
        assertTrue(page.contains("""<div class="tools-find" hidden>"""))
        assertTrue(page.contains("""<input type="search" id="tool-q" placeholder="Find a tool" autocomplete="off" aria-controls="tool-list">"""))
        assertTrue(page.contains("""<label for="tool-q" class="sr">Find a tool</label>"""))
        assertTrue(page.contains("""<p class="muted" id="tool-none" role="status" hidden>No tool matches.</p>"""))
        assertEquals("no other tile is hidden in the markup", listOf("/tools/newpipe"), Regex("""<li[^>]* hidden><a class="card tool" href="([^"]+)"""").findAll(page).map { it.groupValues[1] }.toList())
    }

    /** Playlists for NewPipe opens from the File playlists: no tile of its own, not counted, but typed in the box it is there. */
    @Test fun theBoxFindsWhatOpensFromAnotherPage() {
        val page = tools()
        assertTrue(page, page.contains("""<li data-find hidden><a class="card tool" href="/tools/newpipe""""))
        assertTrue("shown only while something is typed", page.contains("li.hidden=!hit||!t&&li.hasAttribute('data-find')"))
    }
}
