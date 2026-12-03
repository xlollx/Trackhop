package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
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
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** "Start from scratch" (DataReset.kt): only Trackhop's own data folder, only after confirmation, only from this computer. */
class DataResetTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File
    private lateinit var data: File
    private lateinit var outside: File
    private var server: HttpServer? = null
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val exited = CountDownLatch(1)

    @Before fun setUp() {
        home = tmp.newFolder("home")
        data = File(home, ".local/share/trackhop").also { it.mkdirs() }
        File(data, "store.json").writeText("{}")
        File(data, "tokens.json").writeText("{}")
        File(data, "csv").mkdirs(); File(data, "csv/a.csv").writeText("a")
        outside = File(home, "Documents").also { it.mkdirs() }
        File(outside, "keep.txt").writeText("mine")
        DataReset.exit = { exited.countDown() }
    }

    @After fun tearDown() {
        server?.stop(0)
        DataReset.exit = { Runtime.getRuntime().halt(0) }
    }

    // ------------------------------------------------------------------ the folder rules

    @Test fun theDockerDataFolderIsAllowedButTheRootAndTopLevelFoldersAreNot() {
        val home = java.nio.file.Path.of("/root")
        assertFalse(DataReset.tooBroad(java.nio.file.Path.of("/data"), home))
        assertTrue(DataReset.tooBroad(java.nio.file.Path.of("/"), home))
        assertTrue(DataReset.tooBroad(java.nio.file.Path.of("/home"), java.nio.file.Path.of("/home/ada")))
        assertTrue(DataReset.tooBroad(java.nio.file.Path.of("/var"), home))
        assertFalse(DataReset.tooBroad(java.nio.file.Path.of("/srv/trackhop"), home))
    }

    @Test fun wipeEmptiesTheFolderAndNothingElse() {
        val link = File(data, "link")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertNull(DataReset.refusal(data, home))
        val n = DataReset.wipe(data, home)
        assertTrue(n >= 4)
        assertTrue(data.isDirectory)
        assertEquals(0, data.list()!!.size)
        // The link was removed as a link: what it pointed at is there.
        assertEquals("mine", File(outside, "keep.txt").readText())
    }

    @Test fun foldersThatAreNotTrackhopsAreRefused() {
        // The home, a folder above it, the root, a folder not named for Trackhop, a folder without its files.
        File(home, "store.json").writeText("{}")
        assertNotNull(DataReset.refusal(home, home))
        assertNotNull(DataReset.refusal(home.parentFile, home))
        assertNotNull(DataReset.refusal(File("/"), home))
        assertNotNull(DataReset.refusal(outside, home))
        File(outside, "store.json").writeText("{}")
        assertNotNull("named for something else", DataReset.refusal(outside, home))
        val empty = File(home, "trackhop-empty/trackhop").also { it.mkdirs() }
        assertNotNull("no Trackhop file in it", DataReset.refusal(empty, home))
        assertNotNull(DataReset.refusal(File(home, "missing/trackhop"), home))
        try { DataReset.wipe(outside, home); throw AssertionError("wiped a folder that is not Trackhop's") } catch (e: IllegalStateException) { /* expected */ }
        assertEquals("mine", File(outside, "keep.txt").readText())
        assertTrue(File(home, "store.json").exists())
    }

    // ------------------------------------------------------------------ the page and the API

    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String

    private fun start(edition: Html.Edition = Html.Edition.DESKTOP, permissions: Set<String>? = null, account: Html.Account? = null) {
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1:1", permissions)
        val s = Web(env, Runner(env), Auth(env), null, "test", edition, account = account).start(0)
        server = s
        token = Api.newToken(env)
        base = "http://127.0.0.1:${s.address.port}"
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
    private fun api(body: String?, vararg headers: String) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/reset")).apply { if (headers.isNotEmpty()) headers(*headers) }
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.ofString(body ?: "")).build(), HttpResponse.BodyHandlers.ofString())
    private fun intact() = File(data, "store.json").exists() && File(data, "csv/a.csv").exists()

    @Test fun thePageExplainsWhatGoesOffersABackupAndNeedsTheWord() {
        start()
        assertTrue(get("/settings").body().contains("Start from scratch"))
        val page = get("/settings/reset").body()
        assertTrue(page.contains(data.canonicalPath) && page.contains("cannot be undone") && page.contains("download=1") && page.contains("RESET"))
        // Without the word, without the box, with the wrong word: nothing happens.
        for (body in listOf("", "confirm=RESET", "understood=on", "confirm=reset&understood=on", "confirm=yes&understood=on")) {
            val r = post("/settings/reset", body)
            assertEquals(body, 303, r.statusCode())
            assertTrue(URLDecoder.decode(r.headers().firstValue("Location").get(), Charsets.UTF_8).contains("Nothing was deleted"))
            assertTrue(body, intact())
        }
        assertFalse(exited.await(300, TimeUnit.MILLISECONDS))
        // A form from another site is refused as for every page.
        val cross = client.send(HttpRequest.newBuilder(URI("$base/settings/reset")).header("Origin", "https://evil.example").header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("confirm=RESET&understood=on")).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(403, cross.statusCode())
        assertTrue(intact())
    }

    @Test fun confirmedItDeletesOnlyTheDataFolderAndStops() {
        start()
        val r = post("/settings/reset", "confirm=RESET&understood=on")
        assertEquals(200, r.statusCode())
        assertTrue(r.body().contains("Trackhop is closing"))
        assertTrue("the process is told to stop", exited.await(5, TimeUnit.SECONDS))
        assertEquals(0, data.list()!!.size)
        assertEquals("mine", File(outside, "keep.txt").readText())
    }

    @Test fun thePageIsDesktopsAndAPersonsOwn() {
        start(Html.Edition.SERVER)
        assertEquals(404, get("/settings/reset").statusCode())
        assertFalse(get("/settings").body().contains("Start from scratch"))
        server!!.stop(0)
        // Not an admin on a shared server, or an account of it: refused and nothing deleted.
        start(permissions = setOf(Permissions.API))
        assertEquals(403, get("/settings/reset").statusCode())
        assertEquals(403, post("/settings/reset", "confirm=RESET&understood=on").statusCode())
        server!!.stop(0)
        start(account = Html.Account("ann", false))
        assertEquals(403, post("/settings/reset", "confirm=RESET&understood=on").statusCode())
        assertTrue(intact())
        assertFalse(exited.await(300, TimeUnit.MILLISECONDS))
    }

    @Test fun theApiNeedsTheWordAndThisComputer() {
        start()
        assertEquals(400, api(null).statusCode())
        assertEquals(400, api("""{"confirm":"yes"}""").statusCode())
        assertEquals(400, api("{}").statusCode())
        // Through a proxy (which shows as 127.0.0.1 too): refused.
        for (h in listOf("X-Forwarded-For", "Forwarded", "X-Real-IP")) {
            val r = api("""{"confirm":"RESET"}""", h, "203.0.113.7")
            assertEquals(h, 403, r.statusCode())
        }
        assertTrue(intact())
        val ok = api("""{"confirm":"RESET"}""")
        assertEquals(ok.body(), 200, ok.statusCode())
        assertTrue(exited.await(5, TimeUnit.SECONDS))
        assertEquals(0, data.list()!!.size)
        assertEquals("mine", File(outside, "keep.txt").readText())
    }

    @Test fun theApiRefusesWhereThePageDoes() {
        start(permissions = setOf(Permissions.API))
        assertEquals(403, api("""{"confirm":"RESET"}""").statusCode())
        assertTrue(intact())
    }
}
