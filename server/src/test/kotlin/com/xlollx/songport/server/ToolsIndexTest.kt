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
        "/playlists/news", "/settings/plugins",
        "/playlists", "/tools/export", "/tools/rules", "/tools/where", "/tools/addlink", "/connectors/csv", "/tools/songs", "/tools/notfound", "/tools/wanted", "/tools/shared",
        "/tools/hopback", "/tools/poster", "/tools/alerts", "/tools/releases", "/tools/roast", "/tools/ai",
        "/tools/records", "/tools/myrecords", "/tools/concerts", "/tools/venues", "/tools/diary", "/tools/setlists",
        "/tools/lifetime", "/tools/stats", "/tools/telegram", "/tools/statistics", "/tools/compat", "/tools/overlap", "/tools/listened",
        "/tools/scan", "/tools/twins", "/tools/dedupe", "/tools/unplayable", "/tools/aisongs", "/tools/coverage", "/tools/playing", "/tools/moved", "/tools/mbtags", "/tools/vanished", "/tools/matches", "/tools/nolyrics", "/tools/lyrics",
        "/tools/backup", "/tools/timemachine", "/tools/api", "/tools/devicelogs",
    )

    @Before fun on() {
        Features.v2 = true
        com.xlollx.songport.providers.Providers.install(com.xlollx.songport.providers.Providers.engineFactories())
    }

    @After fun stop() {
        servers.forEach { it.stop(0) }
        Features.v2 = Features.START
    }

    /** A Navidrome signed in to (nobody answers there): a service to choose, so that the tools that work on one are in sight. */
    private val navidrome: (ServerEnv) -> Unit = { env ->
        env.store.updateSettings { it.copy(connectors = listOf("subsonic"), connectorsInit = true) }
        env.tokens.set("subsonic", com.xlollx.songport.data.Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:9")))
    }

    private fun tools(permissions: Set<String>? = null, edition: Html.Edition = Html.Edition.SERVER, at: String = "/tools", set: (ServerEnv) -> Unit = navidrome): String {
        val data = tmp.newFolder()
        val env = ServerEnv(data, Strings.load(null), "http://127.0.0.1", permissions).also(set)
        val server = Web(env, Runner(env), Auth(env), "sekret", "test", edition).start(0).also { servers += it }
        val r = client.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$at"))
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, r.statusCode())
        return r.body()
    }

    /** The tools in sight (not those only the box finds), each by its page; "Manage", "Transfer", "New playlist from…" and "Universal link" are four ways into one. */
    private fun tileHrefs(page: String) = Regex("""<li><a class="card tool(?: off)?" href="([^"?]+)""").findAll(page).map { it.groupValues[1].replace(Regex("^/playlists/(?!news).*"), "/playlists") }.toList()
        .let { l -> l.filter { it != "/playlists" } + l.filter { it == "/playlists" }.also { same -> assertEquals(4, same.size) }.take(1) }

    @Test fun theAdminSeesEveryToolOnce() {
        val hrefs = tileHrefs(tools())
        assertEquals(everyTool.sorted(), hrefs.sorted())
        assertEquals("each tool once", hrefs.size, hrefs.toSet().size)
    }

    /**
     * What the page listed before 2.6.0 (its groups Most used, Discover, Records & concerts, Stats… are gone) is in sight on
     * a phone, where Discover is a tab of its own, and Tools' box finds each of them.
     */
    @Test fun nothingOfTheOldPageIsLost() {
        val before = everyTool + listOf(NewPipeWeb.PAGE)
        val page = tools(); val discover = tools(at = "/discover")
        val links = Regex("""href="([^"?]+)""")
        fun Sequence<MatchResult>.all() = map { it.groupValues[1] }.toSet()
        val found = Regex("""<li[^>]*><a class="card tool(?: off)?" href="([^"?]+)""").findAll(page.substringAfter("id=\"tool-list\"")).all()
        // On a phone the Discover group of this page shows only while something is typed (PhoneLook).
        val inSight = Regex("""<li><a class="card tool(?: off)?" href="([^"?]+)""").findAll(page.substringBefore("data-g=\"discover\"")).all() +
            links.findAll(discover).all() + links.findAll(tools(at = "/connectors/csv")).all()
        assertEquals("the box finds them all", emptyList<String>(), before - found)
        assertEquals("each has its place on a phone", emptyList<String>(), before - inSight)
    }

    @Test fun lyricsStayTheAdminsOnAServer() {
        val others = everyTool - "/tools/lyrics" - "/settings/plugins"
        // A person of a shared server who is not an admin (every other permission).
        assertEquals(others.sorted(), tileHrefs(tools(Permissions.DEFAULT)).sorted())
        // Desktop: never. The plugins are there: its one person is the admin.
        assertEquals((others + "/settings/plugins").sorted(), tileHrefs(tools(edition = Html.Edition.DESKTOP)).sorted())
        // A co-admin does.
        assertTrue(tileHrefs(tools(setOf(Permissions.ADMIN))).contains("/tools/lyrics"))
    }

    @Test fun groupsFoldWithAButtonThatSaysSo() {
        val page = tools()
        val groups = Regex("""<section class="tgroup(?: tg-disc| tg-svc)?" data-g="([a-z0-9-]+)" aria-labelledby="tg-\1"><h2 class="[a-z0-9-]+" id="tg-\1"><button type="button" class="tg-btn" aria-expanded="true" aria-controls="tgl-\1">(?:<span aria-hidden="true">.*?</span></span>)?([^<]+) <span class="count">(\d+)""")
            .findAll(page).map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3].toInt()) }.toList()
        // The service chosen (by its name), the app's groups of what holds for all, then what only a server has, and Discover, which is a tab of its own on a phone.
        val service = groups.first().second
        assertTrue(service, service.contains("Navidrome"))
        assertEquals(listOf(service, "Your music", "Web plugins", "Move and copy", "Create", "Safety", "Automation", "Discover"), groups.map { it.second })
        for ((id, _, count) in groups) {
            assertTrue(id, page.contains("""<div class="tg-list" id="tgl-$id">"""))
            val list = page.substringAfter("""id="tgl-$id">""").substringBefore("</ul>")
            assertEquals(id, count, Regex("""<li>""").findAll(list).count())
        }
        // Each tile: its icon (a drawing, no emoji), its name, one line, the longer text as its title.
        assertTrue(page.contains("""href="/tools/backup" title="Your set-up""") && page.contains("""<svg class="ti" aria-hidden="true""""))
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

    /** The names and the order of ui/ToolsScreen.kt; the server's own come last in their group. */
    @Test fun theAppsToolsWithItsNamesInItsOrder() {
        val page = tools()
        fun names(group: String) = Regex("""<span class="tn">([^<]+)""").findAll(page.substringAfter("id=\"tgl-$group\">").substringBefore("</ul>")).map { it.groupValues[1].trim() }.toList()
        // Under the service chosen, what works on it; its logo once, by its name.
        assertEquals(listOf("Manage playlists and library", "Repeats across playlists", "Export a playlist", "New playlist from…", "Remove duplicates", "Duplicate playlists", "Unplayable tracks", "AI-made songs", "How much of my music is there?", "After tidying your files", "MusicBrainz tags", "Synced lyrics"), names("service"))
        assertFalse("no logo on a row", Regex("""<span class="td">[^<]*</span><span""").containsMatchIn(page))
        assertTrue("what holds for every service comes after", page.indexOf("id=\"tgl-service\"") < page.indexOf("""<h2 class="tpart">All services</h2>""") && page.indexOf("""<h2 class="tpart">""") < page.indexOf("id=\"tgl-music\""))
        assertEquals(listOf("Where is this song?", "Add the song that is playing", "Trackhop in numbers", "Missing on my server", "Export the songs not found", "Mark as listened", "Statistics", "Lyrics"), names("music"))
        assertEquals(listOf("Transfer many playlists", "Playlists by rules", "Telegram chat", "File playlists", "Songs from a text", "Playlists for NewPipe", "Saved matches", "Add a song from a link"), names("move"))
        assertEquals(listOf("Playlist generator", "Shared playlists"), names("create"))
        assertEquals(listOf("Backup &amp; restore", "Playlist time machine", "News about your playlists"), names("safety"))
    }

    /** Nothing connected: said once, with the way there and the names of the tools that wait for it; only Transfer, which is no tool of one service, says it on its row. */
    @Test fun withNoServiceTheToolsSayWhatTheyNeed() {
        val none = tools(set = { env -> env.store.updateSettings { it.copy(connectors = listOf("spotify")) } })
        assertTrue(none, "Go to Accounts" in none && "Manage playlists and library · Repeats across playlists · " in none)
        assertTrue("the part of a service is not there", Regex("""<section class="tgroup" hidden data-g="service"""").containsMatchIn(none))
        assertEquals(1, Regex("""<li><a class="card tool off"""").findAll(none).count())
        assertTrue("the box finds them", none.contains("""<li data-find hidden><a class="card tool off" href="/tools/dedupe""""))
    }
}
