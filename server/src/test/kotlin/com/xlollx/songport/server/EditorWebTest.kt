package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpResponse

/**
 * The form of a sync as the app's editor (EditorWeb.kt, MultiEditorWeb.kt), used as a phone's browser would, with no
 * script: each button sends the fields of its form, and what was typed is still there after every page in between.
 */
class EditorWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")) }
    @After fun stop() = f.close()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun unh(s: String) = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    private fun attr(tag: String, name: String) = Regex("\\b$name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)?.let(::unh)
    private fun HttpResponse<String>.to() = headers().firstValue("Location").orElse("")
    private fun said(r: HttpResponse<String>) = URLDecoder.decode(r.to(), "UTF-8")

    /** The form of [html] that holds [with], as a browser sends it. */
    private inner class Form(val html: String, with: String) {
        val text = Regex("(?s)<form\\b.*?</form>").findAll(html).map { it.value }.firstOrNull { with in it } ?: throw AssertionError("no form with $with in $html")
        val fields = Regex("(?s)<input\\b[^>]*>|<select\\b[^>]*>.*?</select>").findAll(text).mapNotNull { m ->
            val head = m.value.substringBefore('>') + ">"
            val name = attr(head, "name") ?: return@mapNotNull null
            if (m.value.startsWith("<select")) {
                val o = Regex("<option\\b[^>]*>").findAll(m.value).map { it.value }.toList()
                return@mapNotNull (o.firstOrNull { " selected" in it } ?: o.firstOrNull())?.let { name to attr(it, "value").orEmpty() }
            }
            val ticks = attr(head, "type") in listOf("checkbox", "radio")
            if (ticks && " checked" !in head || " disabled" in head) null else name to (attr(head, "value") ?: if (ticks) "on" else "")
        }.toMutableList()
        operator fun get(name: String) = fields.lastOrNull { it.first == name }?.second
        fun all(name: String) = fields.filter { it.first == name }.map { it.second }
        fun set(name: String, value: String?): Form { fields.removeAll { it.first == name }; if (value != null) fields += name to value; return this }
        fun query(vararg more: Pair<String, String>) = (fields + more).joinToString("&") { enc(it.first) + "=" + enc(it.second) }
        /** The button with [name] and [value], pressed: where it leads, with every field. */
        fun press(name: String, value: String): String {
            val b = Regex("<button\\b[^>]*>").findAll(text).map { it.value }.firstOrNull { attr(it, "name") == name && attr(it, "value") == value } ?: throw AssertionError("no button $name=$value in $text")
            val at = attr(b, "formaction") ?: attr(text.substringBefore('>') + ">", "action")!!
            return open("$at?${query(name to value)}")
        }
        fun send(): HttpResponse<String> = f.post(attr(text.substringBefore('>') + ">", "action")!!, query())
    }
    private fun open(at: String): String = f.get(at).also { assertEquals("$at ${it.to()}", 200, it.statusCode()) }.body()
    private fun editor(html: String) = Form(html, "method=\"post\"")
    private fun jobs() = f.env.store.data.jobs

    @Test fun aNewSyncIsMadeByChoosingItsTwoPlaylists() {
        val first = editor(open("/syncs/new")).set("name", "Trip \"&\" <b>back")
        // The source: the services in a row, one opened by itself; another one, then its playlist.
        var page = first.press("pick", "src")
        assertTrue(page, "class=\"strip\"" in page && "<h1>Source" in page)
        page = Form(page, "class=\"tile-s").press("svc", "tidal")
        assertTrue("the playlists with their length", Regex("value=\"Road songs\"[^>]*>.*?<b>Road songs</b><small>7 tracks").containsMatchIn(page))
        page = Form(page, "class=\"plr").press("srcPlaylist", "Road songs")
        assertTrue("the field shows it", Regex("class=\"pf\"[^>]*value=\"src\".*?<b>Road songs</b>.*?TIDAL · 7 tracks").containsMatchIn(page))
        // The target, with the name typed at the start still there.
        page = editor(page).also { assertEquals("Trip \"&\" <b>back", it["name"]) }.press("pick", "dst")
        page = Form(page, "class=\"tile-s").press("svc", "deezer")
        page = Form(page, "class=\"plr").press("dstPlaylist", "Old favourites")
        val form = editor(page)
        assertEquals(listOf("tidal", "Road songs", "deezer", "Old favourites", "Trip \"&\" <b>back"), listOf("src", "srcPlaylist", "dst", "dstPlaylist", "name").map { form[it] })
        assertFalse("nothing typed is ever markup", "<b>back" in page)
        assertEquals(303, form.send().statusCode())
        val job = jobs().last()
        assertEquals("Trip \"&\" <b>back", job.name)
        assertEquals(listOf("tidal", "Road songs", "deezer", "Old favourites"), listOf(job.source.provider, job.source.playlistId, job.target.provider, job.target.playlistId))
    }

    /** The phone's controls (a switch, chips) and the wide window's (menus) are in one form: the one that changed counts. */
    @Test fun aPhonesControlsAndAMenuSayTheSame() {
        fun made(change: Form.() -> Unit): SyncJob {
            assertEquals(303, editor(open("/syncs/new?src=spotify&srcPlaylist=Road+songs&dst=deezer&dstPlaylist=Old+favourites")).apply(change).send().statusCode())
            return jobs().last()
        }
        assertEquals("Old favourites", made { }.target.playlistId)
        val new = made { set("p.new", "on"); set("newName", "Road two") }
        assertEquals("Road two", new.target.playlistName); assertTrue(new.target.playlistId != "Old favourites")
        assertTrue("the menu's exact copy", made { set("changes", "mirror") }.mirrorRemovals)
        assertTrue("the phone's switch", made { set("p.mirror", "on") }.mirrorRemovals)
        assertEquals(60, com.xlollx.songport.sync.Timing.interval(made { set("p.when", "60") }))
        assertEquals(360, com.xlollx.songport.sync.Timing.interval(made { set("every", "360") }))
        val days = made { set("p.when", "days"); fields += "day" to "2"; fields += "day" to "5" }
        assertEquals(listOf(2, 5), days.days)
        val styled = made { set("color", "green"); set("tags", "genre=metal, kids") }
        assertEquals("green", styled.color); assertEquals(mapOf("genre" to "metal", "kids" to ""), styled.tags)
    }

    @Test fun aSyncThereAlreadyCanChangeItsTwoPlaylists() {
        f.env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == "road") it.copy(mirrorRemovals = true, sourceVersion = "seen") else it }) }
        var page = open("/syncs/road/edit")
        page = editor(page).set("name", "Roads").press("pick", "dst")
        page = Form(page, "class=\"tile-s").press("svc", "tidal")
        page = Form(page, "class=\"plr").press("dstPlaylist", "New this week")
        val form = editor(page)
        assertEquals("Roads", form["name"])
        val sent = form.send()
        // An exact copy of a playlist with songs of its own is asked first; the yes sends the same form.
        val answer = if (sent.statusCode() == 200) Form(sent.body(), "name=\"exactOk\"").send() else sent
        assertTrue(said(answer), "ok=" in said(answer))
        val job = f.env.store.job("road")!!
        assertEquals(listOf("Roads", "tidal", "New this week"), listOf(job.name, job.target.provider, job.target.playlistId))
        assertNull("what the last run knew was about another playlist", job.sourceVersion)
        assertTrue(job.mirrorRemovals)
        // One playlist onto itself is refused, and the sync stays as it was.
        val same = f.post("/syncs/road/schedule", "src=spotify&srcPlaylist=Road+songs&dst=spotify&dstPlaylist=Road+songs&every=1440&at=09%3A00&name=Roads")
        assertTrue(said(same), "err=" in said(same))
        assertEquals("tidal", f.env.store.job("road")!!.target.provider)
        // A name nobody lists is not one that can be chosen.
        f.post("/syncs/road/schedule", "src=spotify&srcPlaylist=..%2F..%2Fsecret&dst=tidal&dstPlaylist=New+this+week&every=1440&at=09%3A00&name=Roads")
        assertEquals("Road songs", f.env.store.job("road")!!.source.playlistId)
    }

    @Test fun thePageThatChoosesSearches() {
        val q = "src=spotify&srcPlaylist=Road+songs&pick=dst&svc=deezer"
        val found = open("/syncs/new/pick?$q&q=favour")
        assertTrue("<b>Old favourites</b>" in found && "<b>New this week</b>" !in found)
        assertTrue("name=\"srcPlaylist\" value=\"Road songs\"" in found)
        val none = open("/syncs/new/pick?$q&q=" + enc("\"><script>x"))
        assertFalse(none, "<script>x" in none)
        assertFalse("<b>Old favourites</b>" in none)
    }

    /** The playlists of a new multi sync, one at a time, two of one service among them. */
    @Test fun aNewMultiSyncIsMadeOnePlaylistAtATime() {
        var page = open("/multi/new")
        page = Form(page.substringAfter("<div class=\"ph\"><form").let { "<form$it" }, "name=\"pick\"").set("name", "Everywhere").press("pick", "start")
        page = open(Regex("class=\"nway-pick\" href=\"([^\"]*svc=spotify)\"").find(page)!!.groupValues[1].let(::unh))
        page = Form(page, "class=\"plr").press("srcPlaylist", "Road songs")
        fun add(service: String, playlist: String) {
            page = editor(page).press("pick", "add")
            page = open(Regex("class=\"nway-pick\" href=\"([^\"]*svc=$service)\"").find(page)!!.groupValues[1].let(::unh))
            val name = Regex("class=\"plr[^>]*name=\"(pl[^\"]*)\"").find(page)!!.groupValues[1]
            page = Form(page, "class=\"plr").press(name, playlist)
        }
        add("deezer", "Road songs"); add("tidal", ""); add("deezer", "Old favourites")
        var form = editor(page)
        assertEquals(listOf("deezer", "tidal", "deezer#2"), form.all("target").distinct())
        assertEquals("Everywhere", form["name"])
        // A playlist that is in cannot be chosen again.
        val again = open(Regex("class=\"nway-pick\" href=\"([^\"]*svc=deezer)\"").find(form.press("pick", "add"))!!.groupValues[1].let(::unh))
        assertTrue(again, Regex("value=\"Road songs\" disabled").containsMatchIn(again) && "Can’t be used here" in again)
        // One's own page: what happens when it changes; then one is taken out.
        page = Form(form.press("item", "deezer#2"), "class=\"card\"").set("way.deezer#2", "two_way").let { open("/multi/new?" + it.query()) }
        page = Form(editor(page).press("item", "tidal"), "class=\"card\"").press("drop", "tidal")
        form = editor(page)
        assertEquals(listOf("deezer", "deezer#2"), form.all("target").distinct())
        assertEquals("two_way", form["way.deezer#2"])
        form.set("color", "purple").set("tags", "gym")
        val made = form.send()
        assertTrue(said(made), made.to().startsWith("/multi/") && "ok=" in said(made))
        val group = f.env.store.data.groups.single { it.name == "Everywhere" }
        val members = f.runner.let { com.xlollx.songport.shared.Nway.members(f.env.store.data.jobs, group.id) }
        assertEquals(setOf("spotify" to "Road songs", "deezer" to "Road songs", "deezer" to "Old favourites"), members.map { it.playlist.provider to it.playlist.playlistId }.toSet())
        members.first().down.let { assertEquals("purple", it.color); assertEquals(mapOf("gym" to ""), it.tags) }
        val until = System.currentTimeMillis() + 30_000
        while (f.runner.isGroupRunning(group.id) && System.currentTimeMillis() < until) Thread.sleep(50)
    }

    /** "Edit" of a multi sync: the name, the colour, the schedule and on or off are saved together. */
    @Test fun aMultiSyncsEditorSavesItsOptions() {
        val group = f.env.store.data.groups.single()
        val until = System.currentTimeMillis() + 30_000
        while (f.runner.isGroupRunning(group.id) && System.currentTimeMillis() < until) Thread.sleep(50)
        val form = Form(open("/multi/${group.id}/edit"), "/schedule\"").set("name", "Rainy nights").set("color", "teal").set("p.when", "360").set("enabled", null)
        assertTrue(said(form.send()).contains("ok="))
        val d = f.env.store.data
        assertEquals("Rainy nights", d.groups.single().name)
        val mine = com.xlollx.songport.shared.Nway.jobsOf(d, group.id)
        assertTrue(mine.none { it.enabled } && mine.any { it.color == "teal" })
        assertEquals(360, com.xlollx.songport.sync.Timing.interval(mine.first()))
        // A script that knows only the older page's fields still works.
        assertTrue(said(f.post("/multi/${group.id}/schedule", "name=Rainy+nights&every=1440&at=09%3A00")).contains("ok="))
        assertTrue(com.xlollx.songport.shared.Nway.jobsOf(f.env.store.data, group.id).all { it.enabled })
        assertEquals("teal", com.xlollx.songport.shared.Nway.jobsOf(f.env.store.data, group.id).first { it.color != null }.color)
    }

    @Test fun matchesReadTheWholePlaylistWhenAsked() {
        val before = open("/syncs/road/matches")
        assertTrue("Read the playlist" in before && "Every song remembered between" in before)
        assertFalse("a song no run reported", "Rooftop" in before)
        assertEquals("/syncs/road/matches?filter=not_found", f.post("/syncs/road/matches", "action=read&filter=not_found").to())
        val until = System.currentTimeMillis() + 30_000
        var after = open("/syncs/road/matches")
        while ("Rooftop" !in after && System.currentTimeMillis() < until) { Thread.sleep(50); after = open("/syncs/road/matches") }
        assertTrue(after, "Rooftop" in after && "Read the playlist" !in after)
        // Seven songs in the playlist: seven rows.
        assertEquals(7, after.substringAfter("<tbody>").substringBefore("</tbody>").split("<tr>").size - 1)
        // Reading an address starts nothing.
        open("/syncs/old/matches?action=read"); Thread.sleep(200)
        assertTrue("Read the playlist" in open("/syncs/old/matches"))
    }
}
