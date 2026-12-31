package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** What's new (WhatsNewWeb.kt) and How to (HowToWeb.kt), as in the app: when the sheet opens, and guides that are true of these pages in every language. */
class GuidesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private var app: Launched? = null
    private var pages: com.sun.net.httpserver.HttpServer? = null
    private val http = HttpClient.newHttpClient()

    @After fun stop() { pages?.stop(0); app?.stop(); app = null; ServerPlugins.storeRules = false }

    private fun start(dir: File, store: Boolean = false) {
        stop()
        app = launch(Config(mapOf("SONGPORT_DATA" to dir.path, "SONGPORT_PORT" to "0")), Html.Edition.SERVER, officialOnly = store)
        pages = app!!.web.start(0)
    }

    private val base get() = "http://127.0.0.1:${pages!!.address.port}"
    private fun get(path: String, tag: String = "en"): HttpResponse<String> =
        http.send(HttpRequest.newBuilder(URI(base + path)).header("Accept-Language", tag).build(), HttpResponse.BodyHandlers.ofString())
    private fun gotIt() = assertEquals(303, http.send(
        HttpRequest.newBuilder(URI(base + WhatsNew.PATH)).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base).POST(HttpRequest.BodyPublishers.ofString("")).build(),
        HttpResponse.BodyHandlers.ofString(),
    ).statusCode())

    private fun told() = "class=\"wn-sheet\"" in get("/").body()

    /** A data folder as an older Trackhop leaves it. */
    private fun older(name: String): File = tmp.newFolder(name).also { start(it); app!!.env.keyValues("ui").clear(); stop() }

    @Test fun afterAnUpdateItOpensOnceOverTheFirstPage() {
        val dir = older("updated")
        start(dir)
        val home = get("/").body()
        assertTrue(home, "What's new in Trackhop ${WhatsNew.newest}" in home && "Matches that make more sense" in home && "Got it" in home)
        assertFalse("the other pages are left alone", "wn-sheet" in get("/tools").body())
        gotIt()
        assertFalse(told())
        start(dir)
        assertFalse("nor at the next start", told())
        // What was seen is a release's number: the next one with an entry opens it again.
        app!!.env.keyValues("ui")["whatsNew"] = "2.5"
        assertTrue(told())
        get(WhatsNew.PATH)
        assertFalse("read from Settings, it is read", told())
    }

    @Test fun aNewTrackhopIsToldNothing() {
        val dir = tmp.newFolder("new")
        start(dir)
        Welcome.done(app!!.env)
        assertFalse(told())
        start(dir)
        assertFalse(told())
        assertTrue("Settings has it", "href=\"${WhatsNew.PATH}\"" in get("/settings").body() && "Playlists that make themselves" in get(WhatsNew.PATH).body())
    }

    @Test fun theStoresPackageNamesNoUnofficialService() {
        start(tmp.newFolder("full"))
        assertTrue("sign in with the browser" in get(WhatsNew.PATH).body())
        assertTrue("quick routes of Spotify" in get("/settings/howto/accounts").body())
        start(tmp.newFolder("store"), store = true)
        assertFalse("sign in with the browser" in get(WhatsNew.PATH).body())
        assertFalse("quick routes of Spotify" in get("/settings/howto/accounts").body())
    }

    /** A release the app tells about is told here too. */
    @Test fun theNewestReleaseIsTheAppsOwn() {
        val source = File("../android/app/src/main/java/com/xlollx/songport/ui/WhatsNew.kt").readText()
        assertEquals(Regex("""Release\(\s*"([0-9.]+)"""").find(source)!!.groupValues[1], WhatsNew.newest)
        // Each of its highlights and lines too, but for the line that speaks of the app's screens alone.
        val told = Regex("R\\.string\\.(whats_new_26_[a-z_]+)").findAll(source.substringAfter("\"2.6\",").substringBefore("Release(")).map { it.groupValues[1] }.toList()
        val items = WhatsNew.releases.first().items
        assertEquals("a highlight of the app's that WhatsNewWeb.kt lacks", told.filter { it.endsWith("_title") }, items.filter { !it.own }.map { "whats_new_${it.key}_title" })
        val ours = told.filter { "_more_" in it }.toSet() - "whats_new_26_more_titles" - "whats_new_26_more_late"
        val own = Regex("whats_new_26_more_[a-z_]+").findAll(File("../android/app/src/full/java/com/xlollx/songport/ui/OwnWhatsNew.kt").readText()).map { it.value }.toSet()
        fun here() = items.flatMap { WhatsNew.more(it) }.toSet()
        try {
            showPlugins(false)
            assertEquals("no word of the plugins while they are off", ours + own - "whats_new_26_more_plugins", here())
            showPlugins(true)
            assertEquals(ours + own, here())
            showPlugins(false)
        } finally { showPlugins(null) }
        ServerPlugins.storeRules = true
        assertEquals("the store's package says what the Play build does", ours, here())
        val texts = Strings.english
        for (item in WhatsNew.releases.first().items) for (key in listOf("whats_new_${item.key}_title", "whats_new_${item.key}_body") + WhatsNew.more(item)) assertTrue(key, texts.has(key))
    }

    @Test fun theGuidesSayWhatIsTrueHereInEveryLanguage() {
        start(tmp.newFolder("guides"))
        val shape = HashMap<String, List<String>>()
        for (tag in Language.ALL) for (g in HowTo.Guide.ALL) {
            val page = get("${HowTo.PATH}/${g.id}", tag).body().substringAfter("<div class=\"howto\">").substringBefore("</div>")
            val where = "$tag ${g.id}: $page"
            assertFalse(where, "Android" in page || "%1" in page || "%2" in page || "howto_" in page || "<p># " in page || "<p></p>" in page)
            // The same lines, of the same kind, in each language: a line left out or replaced by its number is the same line everywhere.
            val kinds = Regex("<(h2|p|li)>").findAll(page).map { it.groupValues[1] }.toList()
            assertEquals(where, shape.getOrPut(g.id) { kinds }, kinds)
            if (tag == "en") {
                assertTrue(where, kinds.size >= 4)
                for (phone in listOf("this phone", "Hold ", "Wi‑Fi", "SD card", "Service keys", "on the phone,", "Add connector", "battery", "Log ›")) assertFalse("$phone in $where", phone in page)
            }
        }
    }

    @Test fun theSearchFindsAGuideByItsWords() {
        start(tmp.newFolder("search"))
        fun found(q: String, tag: String = "en") = Regex("href=\"${HowTo.PATH}/([a-z-]+)\"").findAll(get("${HowTo.PATH}?q=" + java.net.URLEncoder.encode(q, Charsets.UTF_8), tag).body()).map { it.groupValues[1] }.toList()
        assertEquals(HowTo.Guide.ALL.map { it.id }, found(""))
        assertEquals(listOf("alexa"), found("bluetooth  ECHO"))
        assertTrue("accents and capitals do not count", "backups" in found("PLAYLÍST", "it"))
        val none = get("${HowTo.PATH}?q=%3Cb%3Ezzz").body()
        assertTrue(none, "No guide mentions “&lt;b&gt;zzz”" in none && "<b>zzz" !in none)
        assertEquals("one that does not exist leads to the list", 303, get("${HowTo.PATH}/nothing").statusCode())
    }
}
