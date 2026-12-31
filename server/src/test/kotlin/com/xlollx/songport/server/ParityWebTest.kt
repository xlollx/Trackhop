package com.xlollx.songport.server

import com.xlollx.songport.sync.Discogs
import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The pages of the app's features brought to Desktop and Docker in 2.2: plain forms and links, no JavaScript. */
class ParityWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        Features.v2 = true
        base = "http://127.0.0.1:${server.address.port}"
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nSong,Band\nOther Song,Other Band\n")
        File(data, "csv/Out.csv").writeText("title,artist\n")
    }

    @After fun stop() { server.stop(0); Features.v2 = Features.START }

    private fun get(path: String) =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, vararg fields: Pair<String, String>) =
        client.send(
            HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })).build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun location(r: HttpResponse<String>) = r.headers().firstValue("Location").orElse("")

    /** The page a background task ends on, once it is done. */
    private fun taskPage(path: String): String {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val body = get(path).body()
            if (!body.contains("<progress")) return body
            Thread.sleep(100)
        }
        throw AssertionError("$path never finished")
    }

    private fun sync(id: String = "s1") = SyncJob(id, "Mine", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Out", "Out")).also { env.store.upsertJob(it) }

    @Test fun aSyncStoppedByTheDaysLimitSaysItGoesOnAndCanBeToldNotTo() {
        sync("s1")
        assertFalse(get("/syncs/s1").body().contains("/syncs/s1/continue"))
        val now = System.currentTimeMillis()
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "s1", "Mine", now - 1000, 10, sourceCount = 250, added = 100, searchInterrupted = true,
            dailyStop = com.xlollx.songport.model.DailyStop("youtube", now + 3_600_000)))
        for (page in listOf("/", "/syncs/s1")) assertTrue(page, get(page).body().contains("resume_stop"))
        assertEquals(303, post("/syncs/s1/continue", "on" to "false").statusCode())
        assertTrue(env.store.data.dailyResume["s1"]!!.off)
        assertTrue(get("/syncs/s1").body().let { it.contains("resume_off_line") && it.contains("resume_on") })
        post("/syncs/s1/continue", "on" to "true")
        assertFalse(env.store.data.dailyResume["s1"]!!.off)
    }

    @Test fun aSyncsPageSetsItsMatchingAndKeepsTheOrder() {
        sync()
        val page = get("/syncs/s1").body()
        assertTrue(page.contains("How close a match must be"))
        assertTrue(page.contains("name=\"keepOrder\""))
        val saved = post("/syncs/s1/schedule", "name" to "Mine", "every" to "1440", "at" to "09:00", "changes" to "add",
            "matching" to "1", "strictness" to "1", "explicit" to "-1", "studioOnly" to "on", "keepOrder" to "on")
        assertEquals(303, saved.statusCode())
        val job = env.store.job("s1")!!
        assertEquals(1, job.policy.strictness)
        assertEquals(-1, job.policy.explicit)
        assertTrue(job.policy.studioOnly && !job.policy.sameAlbum && job.keepOrder)
        // A form without the part (an older page) leaves them as they are.
        post("/syncs/s1/schedule", "name" to "Mine", "every" to "1440", "changes" to "add")
        assertTrue(env.store.job("s1")!!.keepOrder)
    }

    /** Synology Audio Station as the destination is experimental: the new and the edit form need an "I understand". */
    @Test fun aSyncWithSynologyAsDestinationNeedsTheAcknowledgment() {
        // New sync: the warning and the required tick on the form; a post without it is refused, nothing made.
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        val form = get("/syncs/new?src=csv&dst=synology").body()
        assertTrue(form, form.contains("synology_write_warning_title") && form.contains("name=\"synologyAck\" required"))
        assertTrue(get("/syncs/new?src=csv&dst=csv").body().let { !it.contains("synologyAck") })
        val refused = post("/syncs", "src" to "csv", "dst" to "synology", "srcPlaylist" to "In", "dstPlaylist" to "Mine", "every" to "1440")
        // Refused with the form as it was sent, so only the box is left to tick.
        assertEquals(400, refused.statusCode())
        assertTrue(refused.body(), refused.body().contains("synology_write_warning_body") && refused.body().contains("""value="In" selected"""))
        assertTrue(env.store.data.jobs.isEmpty())
        // Edit: the same on a sync that writes to Synology; its changes are not saved until it is ticked.
        env.store.upsertJob(SyncJob("syn", "Old", PlaylistRef("csv", "In", "In"), PlaylistRef("synology", "pl1", "Mine")))
        assertTrue(get("/syncs/syn").body().contains("name=\"synologyAck\" required"))
        val no = post("/syncs/syn/schedule", "name" to "New", "every" to "1440", "changes" to "add")
        assertTrue(location(no), location(no).contains("err="))
        assertEquals("Old", env.store.job("syn")!!.name)
        val yes = post("/syncs/syn/schedule", "name" to "New", "every" to "1440", "changes" to "add", "synologyAck" to "on")
        assertTrue(location(yes), location(yes).contains("ok="))
        assertEquals("New", env.store.job("syn")!!.name)
        // Any other destination is unchanged: no tick asked, none needed.
        sync()
        assertTrue(location(post("/syncs/s1/schedule", "name" to "Mine2", "every" to "1440", "changes" to "add")).contains("ok="))
    }

    @Test fun thePreviewSaysWhatARunWouldDoAndChangesNothing() {
        sync()
        assertTrue(get("/syncs/s1").body().contains("/syncs/s1/preview"))
        val started = post("/syncs/s1/preview")
        assertEquals(303, started.statusCode())
        assertTrue(location(started), location(started).startsWith("/tools/task/"))
        val result = taskPage(location(started))
        assertTrue(result, result.contains("Will add (2)"))
        assertTrue(result, result.contains("action=\"/settings/blocklist\"") && result.contains("blacklist_track") && result.contains("blacklist_artist"))
        assertTrue(result, result.contains("Nothing was changed"))
        assertEquals("title,artist\n", File(data, "csv/Out.csv").readText())
    }

    @Test fun theServicesAreFoundAndFilteredAsInTheApp() {
        for (s in listOf("jellyfin", "subsonic", "deezer_bridge", "csv")) post("/connectors/add", "service" to s)
        val all = get("/connectors").body()
        assertTrue(all.contains("Find a service"))
        val web = get("/connectors?kind=web").body()
        assertTrue(web, web.contains("/connectors/deezer_bridge") && !web.contains("/connectors/jellyfin\""))
        val official = get("/connectors?kind=official").body()
        assertTrue(!official.contains("/connectors/deezer_bridge\"") && official.contains("/connectors/jellyfin\""))
        val found = get("/connectors?q=jelly").body()
        assertTrue(found.contains("/connectors/jellyfin\"") && !found.contains("/connectors/subsonic\""))
        assertTrue(get("/connectors?q=nothing-like-it").body().contains("No service matches"))
    }

    @Test fun theWeeklyUnplayableCheckIsTurnedOnFromItsCard() {
        assertEquals(303, post("/tools/unplayable", "action" to "weekly", "weekly" to "on").statusCode())
        assertTrue(env.store.data.settings.unplayableCheck)
        assertEquals(303, post("/tools/unplayable", "action" to "weekly").statusCode())
        assertTrue(!env.store.data.settings.unplayableCheck)
        val now = post("/tools/unplayable", "action" to "weekly", "now" to "1")
        assertTrue(location(now).startsWith("/tools/task/"))
        assertTrue(taskPage(location(now)).contains("No connected service can tell"))
    }

    @Test fun aLongToFixListIsSearchedAndFiltered() {
        sync()
        val lost = (1..9).map { com.xlollx.songport.model.Track("x$it", "Lost Song $it", listOf("Nobody $it")) }
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "s1", "Mine", 1_780_000_000_000, 10, unmatched = lost.map { it.toString() }, unmatchedTracks = lost, rejected = mapOf("x2" to "no")))
        fun rows(q: String) = Regex("form=\"tofix\"[^>]*aria-label=\"Select (Lost Song \\d)").findAll(get("/tofix$q").body()).map { it.groupValues[1] }.toList()
        assertEquals(9, rows("").size)
        assertEquals(listOf("Lost Song 7"), rows("?q=nobody+7"))
        assertEquals(listOf("Lost Song 2"), rows("?why=refused&only=s1"))
        assertEquals(emptyList<String>(), rows("?q=elsewhere"))
        assertTrue(get("/tofix?q=elsewhere").body().contains("No track here matches"))
        // Select all ticks what is shown, and an action comes back to it.
        assertEquals(1, Regex("name=\"key\"[^>]* checked").findAll(get("/tofix?q=nobody+7&tick=all").body()).count())
        val key = com.xlollx.songport.sync.ToFix.items(env.store.data).first { it.track.id == "x7" }.key
        val back = location(post("/tofix", "action" to "later", "key" to key, "q" to "nobody 7"))
        assertTrue(back, back.startsWith("/tofix?q=nobody+7&ok="))
    }

    @Test fun toFixIsAPageWithBoxesAndButtons() {
        sync()
        assertTrue(get("/tofix").body().contains("Nothing to fix"))
        val missing = com.xlollx.songport.model.Track("x1", "Lost Song", listOf("Nobody"))
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "s1", "Mine", 1_780_000_000_000, 10, unmatched = listOf(missing.toString()), unmatchedTracks = listOf(missing)))
        assertTrue(get("/").body().contains("To fix (1)"))
        val page = get("/tofix").body()
        assertTrue(page.contains("Lost Song") && page.contains("form=\"tofix\"") && page.contains("Choose another song"))
        val key = com.xlollx.songport.sync.ToFix.items(env.store.data).single().key
        assertEquals(303, post("/tofix", "action" to "later", "key" to key).statusCode())
        assertTrue(get("/tofix").body().contains("Later (1)"))
        assertTrue(location(post("/tofix", "action" to "ignore")).contains("err="))
        assertEquals(303, post("/tofix", "action" to "back", "key" to key).statusCode())
        assertEquals(303, post("/tofix", "action" to "ignore", "key" to key).statusCode())
        assertTrue(get("/tofix").body().contains("Nothing to fix"))
    }

    @Test fun savedSchedulesOnTheirPageAndOnASyncsPage() {
        sync(); sync("s2")
        assertTrue(get("/settings").body().contains("/settings/schedules"))
        assertEquals(303, post("/settings/schedules", "name" to "Weekend", "every" to "1440", "at" to "10:00", "day" to "6", "day" to "7").statusCode())
        val s = env.store.data.settings.savedSchedules.single()
        assertEquals(listOf(6, 7), s.days)
        // A sync's page offers it; picked, the sync follows it.
        assertTrue(get("/syncs/s1").body().contains("name=\"scheduleId\""))
        post("/syncs/s1/schedule", "name" to "Mine", "every" to "60", "changes" to "add", "scheduleId" to s.id)
        assertEquals(s.id, env.store.job("s1")!!.scheduleId)
        assertEquals("10:00", env.store.job("s1")!!.at)
        assertTrue(get("/settings/schedules").body().contains("1 sync"))
        // Several syncs from Select › Edit.
        assertTrue(post("/syncs/bulk", "action" to "edit", "job" to "s1", "job" to "s2").body().contains("Apply to 2 syncs"))
        assertEquals(303, post("/syncs/bulk", "action" to "edit-apply", "job" to "s1", "job" to "s2", "when" to "saved:${s.id}", "pick" to "teal", "changes" to "mirror").statusCode())
        assertEquals(s.id, env.store.job("s2")!!.scheduleId)
        assertTrue(env.store.job("s2")!!.mirrorRemovals)
        assertEquals("teal", env.store.job("s1")!!.label)
        // Deleted: the syncs keep the timing.
        post("/settings/schedules", "action" to "delete", "id" to s.id)
        assertEquals(null, env.store.job("s1")!!.scheduleId)
        assertEquals("10:00", env.store.job("s1")!!.at)
    }

    @Test fun aRecentTransferSaysTheSongsTheServiceRefused() {
        env.store.upsertJob(com.xlollx.songport.sync.Setlists.job("t2", "Muse at Wembley", "In", PlaylistRef("csv", null, "")))
        val lost = com.xlollx.songport.model.Track("x", "Lost", listOf("Nobody"))
        val kept = com.xlollx.songport.model.Track("y", "Kept", listOf("Somebody"))
        env.store.addReport(com.xlollx.songport.model.SyncReport("rt2", "t2", "Muse at Wembley", System.currentTimeMillis(), 10, sourceCount = 5, added = 2,
            unmatched = listOf(lost.toString()), unmatchedTracks = listOf(lost, kept), rejected = mapOf("y" to "Item not found in library")))
        val page = get("/tools/transfers").body()
        // Rejected, as the review says, not "already there".
        assertTrue(page, page.contains("· 1 already there · 1 not found · 1 rejected by "))
    }

    @Test fun recentTransfersAndASetlistLink() {
        assertTrue(get("/tools/transfers").body().contains("No transfers"))
        env.store.upsertJob(com.xlollx.songport.sync.Setlists.job("t1", "Muse at Forum", "In", PlaylistRef("csv", null, "")))
        assertTrue(get("/tools").body().contains("/tools/transfers"))
        assertTrue(get("/tools/transfers").body().contains("Muse at Forum"))
        // Not on the home page: it is not a sync.
        assertTrue(!get("/").body().contains("Muse at Forum"))
        assertEquals(303, post("/tools/transfers", "action" to "delete", "id" to "t1").statusCode())
        assertEquals(null, env.store.job("t1"))
        Features.v2 = true
        assertTrue(get("/tools/setlists").body().contains("A setlist.fm link"))
        assertTrue(location(get("/tools/setlists?link=https://example.org/nothing")).contains("err="))
    }

    /** Every tool that works on a playlist asks for it in one field, service and playlist together, and loses nothing typed in its form. */
    @Test fun aToolsPlaylistIsChosenOnOnePage() {
        Features.v2 = true
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        // The page, another field of its form, and the name the choice comes back under.
        val tools = listOf(
            Triple("/tools/dedupe", "", "playlist"), Triple("/tools/concerts", "artists=Muse", "playlist"),
            Triple("/tools/records", "kind=merch", "playlist"), Triple("/tools/setlists", "artists=Muse", "playlist"), Triple("/tools/poster", "layout=bold", "playlist"),
        )
        for ((page, typed, into) in tools) {
            val field = Regex("""<button class="pf" formaction="([^"]+)" formmethod="get" formnovalidate name="choose" value="([^"]+)">""").find(get("$page?$typed").body()) ?: throw AssertionError("$page has no field")
            assertEquals(page to "playlist", field.groupValues[1] to field.groupValues[2])
            val choose = get("$page?choose=playlist&svc=csv&$typed").body()
            val rows = choose.substringAfter("data-list>").substringBefore("</form>")
            assertTrue("$page: $rows", """name="$into" value="In"""" in rows && """name="service" value="csv"""" in rows && "name=\"choose\"" !in rows)
            typed.split('=').takeIf { it.size == 2 }?.let { (k, v) -> assertTrue("$page keeps $k", """<input type="hidden" name="$k" value="$v">""" in rows) }
            val back = get("$page?service=csv&$into=In&$typed")
            assertEquals(page, 200, back.statusCode())
            if (page != "/tools/dedupe") assertTrue(page, """<input type="hidden" name="playlist" value="In">""" in back.body())
        }
        // Two of them in one form: each keeps the other.
        val second = get("/tools/compat?a=csv&pa=In&choose=pb&svc=csv").body().substringAfter("data-list>").substringBefore("</form>")
        assertTrue(second, """name="pb" value="Out"""" in second && """name="a" value="csv"""" in second && """name="pa" value="In"""" in second && """name="b" value="csv"""" in second)
        val both = get("/tools/compat?a=csv&pa=In&b=csv&pb=Out").body()
        assertTrue(both, """name="pa" value="In"""" in both && """name="pb" value="Out"""" in both)
        // Only what can be changed, where the tool changes it, and nothing for a playlist that is not there.
        assertTrue("<button disabled>" in get("/tools/concerts?service=csv&playlist=Nope").body())
    }

    @Test fun theNewToolsPages() {
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        val tools = get("/tools").body()
        for (t in listOf("/tools/scan", "/tools/twins")) assertTrue(t, tools.contains(t))
        val scan = post("/tools/scan", "service" to "csv")
        assertTrue(location(scan), location(scan).startsWith("/tools/task/") || location(scan).contains("err="))
        assertTrue(get("/tools/twins").body().contains("Duplicate playlists"))
        assertTrue(location(post("/tools/twins", "service" to "csv", "action" to "delete")).contains("err="))
        // New playlist from one: on the playlist's page.
        assertTrue(get("/playlists/csv/In").body().contains("New playlist from this one"))
        val made = post("/playlists/csv/In", "action" to "make", "op" to "shuffle", "name" to "Mixed")
        assertTrue(location(made).startsWith("/tools/task/"))
        taskPage(location(made))
        assertTrue(File(data, "csv/Mixed.csv").isFile)
    }

    @Test fun aLongPlaylistDrawsTheSplitBySongsOnlyWhenAskedFor() {
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        File(data, "csv/Long.csv").writeText("title,artist\n" + (1..500).joinToString("") { "Song $it,Band ${it % 7}\n" })
        val plain = get("/playlists/csv/Long").body()
        assertFalse(plain.contains("<table class=\"mk-grid\"") || plain.contains("name=\"song0\""))
        assertTrue(plain.contains("/playlists/csv/Long?split=songs#make") && plain.contains("Show all 500"))
        // Asked for: all of them, the card open and "Split" by "songs" already chosen.
        val asked = get("/playlists/csv/Long?split=songs").body()
        assertTrue(asked.contains("name=\"song499\" value=\"5\"") && asked.contains("id=\"make\" open"))
        assertTrue(asked.contains("name=\"op\" value=\"split\" checked") && asked.contains("name=\"splitby\" value=\"songs\" checked"))
        assertFalse(asked.contains("name=\"op\" value=\"copy\" checked"))
    }

    @Test fun splitByPartsWithAPreviewOnThePlaylistPage() {
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        val page = get("/playlists/csv/In").body()
        // "Split by" asks one thing: artist, album, songs or every N, each saying what it makes.
        assertTrue(page.contains("name=\"splitby\" value=\"artist\"") && page.contains("name=\"splitby\" value=\"songs\"") && page.contains("name=\"preview\""))
        assertTrue(page, page.contains("One playlist per artist") && page.contains("In · Band"))
        // The artists with their songs, the biggest ticked; each song a row of part buttons; the rest kept by default.
        assertTrue(page.contains("name=\"artist\" value=\"Band\" data-n=\"1\" checked") && page.contains("name=\"song1\" value=\"2\""))
        assertTrue(page.contains("name=\"rest\" value=\"part\" checked"))
        val byArtist = post("/playlists/csv/In", "action" to "make", "op" to "split", "splitby" to "artist", "artist" to "Band", "rest" to "part", "preview" to "1")
        assertEquals(200, byArtist.statusCode())
        assertTrue(byArtist.body(), byArtist.body().contains("This will create 2 playlists") && byArtist.body().contains("In · Band") && byArtist.body().contains("In · the rest") && byArtist.body().contains("Create 2 playlists"))
        val bySongs = post("/playlists/csv/In", "action" to "make", "op" to "split", "splitby" to "songs", "song0" to "", "song1" to "2", "part2" to "Second", "rest" to "part")
        taskPage(location(bySongs))
        assertTrue(File(data, "csv/Second.csv").readText().contains("Other Song") && File(data, "csv/In · the rest.csv").readText().contains("Song"))
        // Nothing ticked, no answer to "Split by", one part and nothing else: said in words, nothing made.
        assertTrue(location(post("/playlists/csv/In", "action" to "make", "op" to "split", "splitby" to "album", "rest" to "part")).contains("err="))
        assertTrue(location(post("/playlists/csv/In", "action" to "make", "op" to "split", "rest" to "part")).contains("err="))
        assertTrue(location(post("/playlists/csv/In", "action" to "make", "op" to "split", "splitby" to "artist", "artist" to "Band", "rest" to "drop")).contains("err="))
        val every = post("/playlists/csv/In", "action" to "make", "op" to "split", "splitby" to "size", "size" to "1", "name" to "Each", "preview" to "1")
        assertTrue(every.body(), every.body().contains("Each · part 2"))
        // The form before "Split by" still works: preview, before and after on one page, nothing made; its form makes the same.
        val pv = post("/playlists/csv/In", "action" to "make", "op" to "splitby", "part1" to "Bands", "pick" to "1:a:Band", "pick" to "", "rest" to "on", "preview" to "1")
        assertEquals(200, pv.statusCode())
        val body = pv.body()
        assertTrue(body, body.contains("Before") && body.contains("After") && body.contains("Bands") && body.contains("In (rest)"))
        assertFalse(File(data, "csv/Bands.csv").exists())
        assertTrue(body.contains("name=\"pick\" value=\"1:a:Band\""))
        val made = post("/playlists/csv/In", "action" to "make", "op" to "splitby", "part1" to "Bands", "pick" to "1:a:Band", "rest" to "on")
        assertTrue(location(made), location(made).startsWith("/tools/task/"))
        taskPage(location(made))
        assertTrue(File(data, "csv/Bands.csv").readText().contains("Song"))
        assertTrue(File(data, "csv/In (rest).csv").readText().contains("Other Song"))
        assertTrue(location(post("/playlists/csv/In", "action" to "make", "op" to "splitby")).contains("err="))
        val grouped = post("/playlists/csv/In", "action" to "make", "op" to "sort", "by" to "artist", "then" to "title", "preview" to "1")
        assertEquals(200, grouped.statusCode())
    }

    @Test fun aScanPageSavesItsOwnScanNotALaterOne() {
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        File(data, "csv/B.csv").writeText("title,artist\nSong,Band\n")
        val first = taskPage(location(post("/tools/scan", "service" to "csv")))
        val scan = Regex("name=\"scan\" value=\"([^\"]+)\"").find(first)!!.groupValues[1]
        taskPage(location(post("/tools/scan", "service" to "csv")))
        assertTrue(location(post("/tools/scan", "service" to "csv", "action" to "save", "list" to "repeats", "scan" to scan)).contains("err="))
        val latest = taskPage(location(post("/tools/scan", "service" to "csv")))
        val now = Regex("name=\"scan\" value=\"([^\"]+)\"").find(latest)!!.groupValues[1]
        assertTrue(location(post("/tools/scan", "service" to "csv", "action" to "save", "list" to "repeats", "scan" to now)).contains("ok="))
    }

    @Test fun aCompatibilityPageMakesItsOwnComparisonNotALaterOne() {
        File(data, "csv/B.csv").writeText("title,artist\nSong,Band\n")
        File(data, "csv/C.csv").writeText("title,artist\nOther Song,Other Band\n")
        val first = taskPage(location(post("/tools/compat", "a" to "csv", "pa" to "In", "b" to "csv", "pb" to "B")))
        val cmp = Regex("name=\"cmp\" value=\"([^\"]+)\"").find(first)!!.groupValues[1]
        val second = taskPage(location(post("/tools/compat", "a" to "csv", "pa" to "In", "b" to "csv", "pb" to "C")))
        assertTrue(location(post("/tools/compat", "action" to "make", "cmp" to cmp)).contains("err="))
        val now = Regex("name=\"cmp\" value=\"([^\"]+)\"").find(second)!!.groupValues[1]
        assertTrue(location(post("/tools/compat", "action" to "make", "cmp" to now)).startsWith("/tools/task/"))
    }

    @Test fun aPlaylistPastedOnTheFilePage() {
        assertTrue(get("/connectors/csv").body().contains("Paste a playlist"))
        val r = post("/files/text", "name" to "Pasted", "text" to "Moderat - A New Error\nBonobo - Kerala")
        assertTrue(location(r), location(r).contains("ok="))
        assertTrue(File(data, "csv/Pasted.csv").readText().contains("Moderat"))
        assertTrue(location(post("/files/text", "name" to "X", "text" to "")).contains("err="))
    }

    @Test fun theArtistsOfADiscoverSearchArePicked() {
        Features.v2 = true
        val page = get("/tools/concerts?service=csv&playlist=In&pick=1").body()
        assertTrue(page, page.contains("value=\"Band\"") && page.contains("value=\"Other Band\""))
        val narrowed = get("/tools/concerts?service=csv&playlist=In&pick=1&find=oth").body()
        assertTrue(!narrowed.contains("value=\"Band\"") && narrowed.contains("value=\"Other Band\""))
        assertTrue(get("/tools/concerts?service=csv&playlist=In&pick=1&find=Muse").body().contains("Add “Muse”"))
        assertEquals(setOf("Band", "Muse"), ArtistPicks.of(listOf("Band"), " Muse ,"))
        assertEquals(null, ArtistPicks.of(emptyList(), ""))
        val tracks = listOf(com.xlollx.songport.model.Track("1", "S", listOf("Björk")), com.xlollx.songport.model.Track("2", "T", listOf("Other")))
        assertEquals(listOf("Björk", "Muse"), ArtistPicks.chosen(tracks, setOf("bjork", "Muse")))
    }

    private fun twoCopiesOfAnAlbum() {
        com.xlollx.songport.sync.Records.saveToken(env, "TOKEN")
        Discogs.keep(env, Discogs.Collection("tester", listOf(
            Discogs.Item(1810187, "Kid A", "Radiohead", 2000, instance = 11, folder = 1),
            Discogs.Item(28461, "Mezzanine", "Massive Attack", 1998, instance = 12, folder = 1),
            Discogs.Item(28461, "Mezzanine", "Massive Attack", 1998, instance = 13, folder = 1),
        ), at = System.currentTimeMillis()))
    }

    @Test fun removingFromMyRecordsAsksFirstAndNamesOnlyWhatWasTicked() {
        twoCopiesOfAnAlbum()
        val page = get("/tools/myrecords").body()
        assertTrue(page.contains("name=\"find\"")); assertTrue(page.contains("value=\"28461:13:1\""))
        // The question: the one copy ticked (not its twin), and the way out; nothing is sent to Discogs or changed.
        val ask = post("/tools/myrecords", "action" to "remove-ask", "pick" to "28461:13:1")
        assertEquals(200, ask.statusCode())
        assertTrue(ask.body(), ask.body().contains("Remove 1 record from your collection?") && ask.body().contains("Mezzanine") && !ask.body().contains("Kid A"))
        assertTrue(ask.body().contains("value=\"28461:13:1\"") && !ask.body().contains("value=\"28461:12:1\"") && ask.body().contains("Cancel"))
        assertEquals(3, Discogs.keptCollection(env)!!.items.size)
        // Nothing ticked, or a copy the list does not have: no question, a message.
        assertTrue(location(post("/tools/myrecords", "action" to "remove-ask")).contains("err="))
        assertTrue(location(post("/tools/myrecords", "action" to "remove", "pick" to "999:1:1")).contains("err="))
        assertEquals(3, Discogs.keptCollection(env)!!.items.size)
    }

    @Test fun aDiscussionPastedIsGoneThroughThenSaved() {
        assertTrue(get("/tools/songs").body().contains("<textarea"))
        val task = location(post("/tools/songs", "text" to "Velmora - A Slow Ferry\nTolvane - Meridda <b>\nThis one - so good"))
        assertTrue(task, task.startsWith("/tools/task/"))
        var page = ""
        repeat(100) { if (!page.contains("name=\"song\"")) { Thread.sleep(50); page = get(task).body() } }
        assertTrue("escaped", !page.contains("Meridda <b>") && page.contains("Meridda &lt;b&gt;"))
        val rows = Regex("""name="song" value="([^"]*)"( checked)?""").findAll(page).toList()
        assertEquals("a line that may be no song is not ticked", listOf(true, true, false), rows.map { it.groupValues[2].isNotEmpty() })
        val fields = rows.take(2).map { "song" to it.groupValues[1].replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&amp;", "&") }
        assertTrue(location(post("/tools/songs", "step" to "save", "name" to "Thread", *fields.toTypedArray())).startsWith("/connectors/csv?ok="))
        val csv = File(data, "csv/Thread.csv").readText()
        assertTrue(csv, csv.contains("A Slow Ferry") && csv.contains("Velmora") && csv.contains("Meridda") && !csv.contains("so good"))
        assertTrue("a page's address alone is not opened", location(post("/tools/songs", "text" to "https://www.reddit.com/r/Music/s/abc")).startsWith("/tools/songs?err="))
        assertTrue(location(post("/tools/songs", "step" to "save", "song" to "not json")).startsWith("/tools/songs?err="))
    }
}
