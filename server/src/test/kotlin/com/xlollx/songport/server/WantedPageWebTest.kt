package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Wanted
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
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Tools > Missing on my server: the songs first, and "Where the list goes" on a page of its own. */
class WantedPageWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() = server.stop(0)

    private fun get(path: String): String = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()

    private fun post(vararg fields: Pair<String, String>, json: Boolean = false): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base/tools/wanted")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .apply { if (json) header("Accept", "application/json") }
            .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun song(title: String, album: String = "Takk") = Track("id-$title", title, listOf("Sigur Rós"), album = album, durationMs = 268_000)
    private fun job(id: String, name: String, enabled: Boolean = true) = SyncJob(id, name, PlaylistRef("spotify", id, id), PlaylistRef("subsonic", id, id), enabled = enabled)
    private fun report(id: String, vararg songs: Track) = SyncReport("r-$id", id, id, 1_780_000_000_000L, 1000, sourceCount = 9, unmatched = songs.map { it.title }, unmatchedTracks = songs.toList())

    /** Two syncs to a server: one song only in each, one missing from both. */
    private fun two() = env.store.update {
        it.copy(jobs = listOf(job("a", "Liked <songs>"), job("b", "Dance")), reports = listOf(report("a", song("Glósóli"), song("Both")), report("b", song("Both"), song("Sæglópur", "Other"))))
    }

    private fun ids(page: String, name: String = "tick") = Regex("""class="wt-c" name="$name" value="([^"]+)"""").findAll(page).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    @Test fun theSongsComeFirstEachOnceUnderItsSync() {
        two()
        val page = get("/tools/wanted")
        assertTrue(page, page.contains("""<b class="wt-n" id="wt-n">3</b>"""))
        assertEquals("a song missing from two syncs is there once", 3, ids(page).toSet().size)
        assertEquals(3, ids(page).size)
        // The sync's name is said once, on its heading; a song of another one too says so.
        assertEquals(1, Regex("""<h2 class="wt-t">[^<]*Liked &lt;songs&gt;""").findAll(page).count())
        assertEquals(1, Regex("""<h2 class="wt-t">[^<]*Dance""").findAll(page).count())
        assertTrue(page, page.contains("also for Dance"))
        assertTrue(page, page.contains("<b>Glósóli</b><small>Sigur Rós · Takk</small>"))
        // The settings are not on it any more: one row leads to them.
        assertFalse(page.contains("""id="folder"""") || page.contains("""id="lidarr""""))
        assertTrue(page, page.contains("""href="/tools/wanted/where"""") && page.contains("Not set up yet"))
        // Everything one could do with a song is still there.
        assertTrue(page.contains("https://bandcamp.com/search?q=") && page.contains("https://www.qobuz.com/") && page.contains("4:28"))
        assertTrue(page.contains("""href="/tools/notfound""""))
    }

    @Test fun byAlbumTheHeadingIsTheAlbumAndTheSongsSayTheirSyncs() {
        two()
        val page = get("/tools/wanted?view=albums")
        assertTrue(page, page.contains("""<h2 class="wt-t">Sigur Rós — Takk</h2>"""))
        assertTrue(page, page.contains("<b>Both</b><small>From Liked &lt;songs&gt;, Dance</small>"))
        assertTrue("an album is bought whole", page.contains("item_type=a"))
        assertTrue("the choice stays with the tick", page.contains("""<input type="hidden" name="view" value="albums">"""))
    }

    @Test fun openedFromASyncItIsThatSyncsList() {
        two()
        val page = get("/tools/wanted?sync=b")
        assertEquals(2, ids(page).size)
        assertTrue(page, Regex("""<h2 class="wt-t">[^<]*Dance""").containsMatchIn(page) && page.contains("also for Liked &lt;songs&gt;"))
        assertTrue(page.contains("""<option value="b" selected>"""))
        assertTrue(page.contains("""href="/tools/wanted/where?sync=b""""))
        assertTrue("a download keeps the choice", page.contains("""href="/tools/wanted?sync=b&amp;format=csv""""))
        assertTrue(get("/tools/wanted/where?sync=b").contains("""<input type="hidden" name="sync" value="b">"""))
    }

    @Test fun aTickWithoutJavaScriptComesBackToTheSamePlace() {
        two()
        assertTrue("no song ticked: the bar is hidden", get("/tools/wanted").contains("""id="wt-bar" hidden"""))
        val id = ids(get("/tools/wanted?sync=a")).first()
        val back = post("sync" to "a", "tick" to id).headers().firstValue("Location").get()
        assertTrue(back, back.startsWith("/tools/wanted?sync=a&ok="))
        assertEquals(listOf(id), Wanted.list(env.store.data, filter = Wanted.Filter(withGot = true)).filter { it.got }.map { it.id })
        val page = get("/tools/wanted")
        assertEquals(2, ids(page).size)
        assertTrue(page, page.contains("""id="wt-bar">""") && page.contains("""value="rescan""""))
        // The Got chip shows it, and takes it back.
        val got = get("/tools/wanted?all=true")
        assertEquals(listOf(id), ids(got, "untick"))
        assertTrue(got, got.contains("""role="checkbox" aria-checked="true""""))
        assertTrue(post("all" to "true", "untick" to id).headers().firstValue("Location").get().startsWith("/tools/wanted?all=true&ok="))
        assertTrue(Wanted.list(env.store.data, filter = Wanted.Filter(withGot = true)).none { it.got })
    }

    @Test fun theScriptsTickAnswersWithTheNewNumbers() {
        two()
        val id = ids(get("/tools/wanted")).first()
        val r = post("action" to "tick", "id" to id, json = true)
        assertEquals(200, r.statusCode())
        assertTrue(r.body(), r.body().contains(""""n":"2"""") && r.body().contains("To get 2") && r.body().contains("Got 1") && r.body().contains(""""b":"1 got""""))
        val undone = post("action" to "untick", "id" to id, json = true).body()
        assertTrue(undone, undone.contains(""""n":"3"""") && undone.contains(""""b":"""""))
    }

    @Test fun aGroupIsTickedAndClearedWhole() {
        two()
        assertTrue(get("/tools/wanted").contains("""name="group" value="sync:a""""))
        post("group" to "sync:a")
        assertEquals(listOf("Sæglópur"), Wanted.list(env.store.data).map { it.title })
        // On the Got list the same button takes them back.
        post("all" to "true", "group" to "sync:a")
        assertEquals(3, Wanted.list(env.store.data).size)
        // What is not on the page is not touched: of the sync's list opened alone, its own songs only.
        post("sync" to "b", "group" to "sync:b")
        assertEquals(listOf("Glósóli"), Wanted.list(env.store.data).map { it.title })
        assertEquals(303, post("group" to "sync:nothing").statusCode())
    }

    @Test fun whenNothingIsMissingItSaysWhy() {
        val none = get("/tools/wanted")
        assertTrue(none, none.contains("No sync to your own server yet") && none.contains("""class="button" href="/""""))
        assertTrue("the folder can be set in advance", none.contains("""href="/tools/wanted/where""""))
        env.store.update { it.copy(jobs = listOf(job("a", "A", enabled = false)), reports = listOf(report("a", song("Glósóli")))) }
        val off = get("/tools/wanted")
        assertTrue(off, off.contains("Your syncs to your server are turned off") && off.contains("""class="button" href="/""""))
        assertEquals(0, ids(off).size)
        // Opened from the sync that is off, its songs are there, and a tick is kept.
        val its = ids(get("/tools/wanted?sync=a"))
        assertEquals(1, its.size)
        post("sync" to "a", "tick" to its.single())
        assertEquals(0, ids(get("/tools/wanted?sync=a")).size)
        env.store.update { it.copy(jobs = listOf(job("a", "A")), reports = listOf(SyncReport("r", "a", "A", 1_780_000_000_000L, 1000, sourceCount = 9))) }
        assertTrue(get("/tools/wanted").contains("Nothing missing"))
    }

    @Test fun whereTheListGoesHoldsTheFolderAndLidarr() {
        two()
        val where = get("/tools/wanted/where")
        assertTrue(where, where.contains("""id="folder"""") && where.contains("""id="lidarr"""") && where.contains("""name="persync"""") && where.contains("""name="usedata"""") && where.contains("""value="lidarr-send""""))
        assertTrue(where, where.contains("No folder set") && where.contains("Not connected"))
        assertFalse("both closed", where.contains(" open>"))
        assertTrue(get("/tools/wanted/where?open=folder").contains("""data-of="folder" open>"""))
        val dir = tmp.newFolder("lists")
        val saved = post("action" to "folder", "folder" to dir.path, "format" to "csv").headers().firstValue("Location").get()
        assertTrue(saved, saved.startsWith("/tools/wanted/where?open=folder&ok=") && saved.endsWith("#folder"))
        assertTrue(File(dir, "trackhop-missing.csv").isFile)
        val page = get("/tools/wanted")
        assertTrue(page, page.contains("Saved and sent by itself") && page.contains("${dir.path} · after every sync · written "))
        // What is wrong with it is on the row, in words, and its settings open by themselves.
        dir.deleteRecursively(); dir.writeText("a file")
        WantedFolderServer.run(env)
        assertNotNull(WantedFolderServer.problem(env))
        assertTrue(get("/tools/wanted").contains("""class="card wt-w bad""""))
        assertTrue(get("/tools/wanted/where").contains("""data-of="folder" open>"""))
        // Emptied, it is not set up any more, and nothing is wrong.
        post("action" to "folder", "folder" to "")
        assertTrue(get("/tools/wanted").contains("Not set up yet"))
        assertNull(env.store.data.settings.wantedFolder.takeIf { it.isNotEmpty() })
    }

    /** Thousands of songs: a page of a sane size, in a sane time. */
    @Test fun aLongListIsStillAPage() {
        env.store.update { it.copy(jobs = listOf(job("a", "A")), reports = listOf(report("a", *Array(3000) { i -> song("Song $i", "Album ${i / 10}") }))) }
        get("/tools/wanted")
        val at = System.nanoTime()
        val page = get("/tools/wanted")
        val ms = (System.nanoTime() - at) / 1_000_000
        assertEquals(3000, ids(page).size)
        assertTrue("$ms ms", ms < 5_000)
    }
}
