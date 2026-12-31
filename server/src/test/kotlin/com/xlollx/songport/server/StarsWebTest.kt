package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.BulkEdit
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.sync.SyncProfiles
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** "Copy star ratings" towards Plex on the pages and the API (#80): what five stars mean there is said, and the stars given there change only with a tick. */
class StarsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val replaced get() = env.store.data.settings.starsReplace
    private fun job() = env.store.job("a")!!

    @Before fun start() {
        installServerConnectors()
        val data = tmp.newFolder("data")
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nSong,Band\n")
        env.store.updateSettings { it.copy(connectors = listOf("csv", "plex"), connectorsInit = true) }
        // An address nobody answers at: nothing here is to be asked of a Plex server.
        env.tokens.set("plex", Tokens("a-token", userName = "plex", extra = mapOf("url" to "http://127.0.0.1:9", "machine" to "m")))
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        env.store.update { d -> d.copy(jobs = listOf(SyncJob("a", "Alpha", PlaylistRef("csv", "In", "In"), PlaylistRef("plex", "9", "Mine")), SyncJob("b", "Bravo", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Out", "Out")))) }
    }

    @After fun stop() = server.stop(0)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun post(path: String, vararg f: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(f.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) })).build(), HttpResponse.BodyHandlers.ofString())
    private val box = """<input type="checkbox" name="stars-plex""""

    @Test fun theEditorSaysWhatFiveStarsMeanAndChangesThemOnlyWithATick() {
        val form = get("/syncs/a/edit")
        assertTrue(form, form.contains("five stars also means") && form.contains("Replace the stars I gave on Plex") && form.contains("$box>"))
        assertFalse("nothing of it for a sync between files", get("/syncs/b/edit").contains("stars-plex"))
        assertFalse("no other sync copies stars there", form.contains("This reaches"))
        env.store.update { d -> d.copy(jobs = d.jobs + job().copy(id = "c", name = "Charlie", copyRatings = true)) }
        assertTrue(get("/syncs/a/edit").contains("This reaches 1 other sync to Plex too: Charlie."))
        // Copied, without the tick: the stars given on Plex are not to change.
        val sent = arrayOf("editor" to "1", "name" to "Alpha", "schedule" to "MANUAL", "ratings" to "1", "copyRatings" to "on", "starsOf-plex" to "1")
        assertEquals(303, post("/syncs/a/schedule", *sent).statusCode())
        assertTrue(job().copyRatings); assertEquals(emptySet<String>(), replaced)
        assertEquals(303, post("/syncs/a/schedule", *sent, "stars-plex" to "on").statusCode())
        assertEquals(setOf("plex"), replaced)
        get("/syncs/a/edit").let { assertTrue(it.contains("$box checked>")); assertFalse("said once", it.contains("This reaches")) }
        // A form without the line leaves the choice alone; so does one that copies no stars.
        post("/syncs/a/schedule", "name" to "Alpha", "schedule" to "MANUAL"); assertEquals(setOf("plex"), replaced)
        post("/syncs/a/schedule", "name" to "Alpha", "schedule" to "MANUAL", "ratings" to "1", "starsOf-plex" to "1"); assertEquals(setOf("plex"), replaced)
        assertEquals(303, post("/syncs/a/schedule", *sent).statusCode())
        assertEquals(emptySet<String>(), replaced)
    }

    @Test fun severalSyncsAtOnceAndTheWholeLibrarySayItToo() {
        val edit = post("/syncs/bulk", "action" to "edit", "job" to "a", "job" to "b")
        assertTrue(edit.body(), edit.body().contains("$box>") && edit.body().contains("five stars also means"))
        assertEquals(303, post("/syncs/bulk", "action" to "edit-apply", "job" to "a", "job" to "b", "ratings" to "own", "starsOf-plex" to "1", "stars-plex" to "on").statusCode())
        assertTrue(job().copyRatings); assertEquals(setOf("plex"), replaced)
        // Left as they are: nothing is said about the stars there.
        post("/syncs/bulk", "action" to "edit-apply", "job" to "a", "job" to "b", "ratings" to "", "starsOf-plex" to "1"); assertEquals(setOf("plex"), replaced)
        // A profile that turns the copying on says it as well.
        env.store.update { d -> SyncProfiles.save(d, SyncProfile("p", "Stars", ratings = BulkEdit.Ratings.OWN)) }
        assertTrue(post("/syncs/bulk", "action" to "profile", "job" to "a", "profile" to "p").body().contains("five stars also means"))
        assertTrue(get("/connectors/csv").contains("$box checked>"))
    }

    @Test fun theSettingsOfTheApiNameTheAccounts() {
        val token = Api.newToken(env)
        fun patch(body: String) = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/settings")).header("Authorization", "Bearer $token").header("Content-Type", "application/json").method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
        patch("""{"replaceStars":["plex"]}""").body().let { assertTrue(it, it.contains(""""replaceStars":["plex"]""")) }
        assertEquals(setOf("plex"), replaced)
        patch("""{"replaceStars":"csv"}""").let { assertEquals(it.body(), 400, it.statusCode()) }
        assertEquals(setOf("plex"), replaced)
        assertEquals(200, patch("""{"replaceStars":""}""").statusCode())
        assertEquals(emptySet<String>(), replaced)
    }
}
