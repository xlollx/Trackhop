package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.NewPipeBackup
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Playlists for NewPipe on the page, in the API and on the command line: a copy is made, the backup given stays. */
class NewPipeWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private lateinit var backup: File
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings.load("it"), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nKitchen demo,Band\nBasement loop,Other Band\n")
        // No YouTube account here: one song has its match from a sync before, the other has none.
        val first = runBlocking { LocalFilesProvider.tracks(env, "In") }.first()
        env.store.putMatches(mapOf(FileStore.cacheKey("csv", first.id, "youtube") to "abcdefghij1"))
        val db = File(tmp.root, "newpipe.db")
        DriverManager.getConnection("jdbc:sqlite:${db.path}").use { c ->
            c.createStatement().use { st ->
                File("../android/core/src/test/resources/newpipe/9.sql").readLines().filter { it.isNotBlank() && !it.startsWith("--") }.forEach { st.execute(it) }
                st.execute("PRAGMA user_version=9")
                st.execute("INSERT INTO streams (service_id,url,title,stream_type,duration,uploader) VALUES (0,'https://www.youtube.com/watch?v=zzzzzzzzzzz','Mine','VIDEO_STREAM',9,'Me')")
                st.execute("INSERT INTO playlists (name,is_thumbnail_permanent,thumbnail_stream_id,display_index) VALUES ('In',0,1,0)")
                st.execute("INSERT INTO playlist_stream_join VALUES (1,1,0)")
            }
        }
        backup = File(tmp.root, "NewPipeData-1.zip")
        ZipOutputStream(backup.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("newpipe.db")); z.write(db.readBytes()); z.closeEntry()
            z.putNextEntry(ZipEntry("preferences.json")); z.write("{}".toByteArray()); z.closeEntry()
        }
    }

    @After fun stop() { server.stop(0); ServerPlugins.storeRules = false }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
    private fun HttpResponse<ByteArray>.text() = String(body(), Charsets.UTF_8)

    private fun form(file: ByteArray, vararg fields: Pair<String, String>): String {
        val b = "xXbOuNdArYXx"; val o = ByteArrayOutputStream()
        fields.forEach { (k, v) -> o.write("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray()) }
        o.write("--$b\r\nContent-Disposition: form-data; name=\"backup\"; filename=\"b.zip\"\r\nContent-Type: application/zip\r\n\r\n".toByteArray()); o.write(file); o.write("\r\n--$b--\r\n".toByteArray())
        val r = client.send(HttpRequest.newBuilder(URI("$base/tools/newpipe")).header("Authorization", auth).header("Origin", base).header("Content-Type", "multipart/form-data; boundary=$b")
            .POST(HttpRequest.BodyPublishers.ofByteArray(o.toByteArray())).build(), HttpResponse.BodyHandlers.ofByteArray())
        return r.headers().firstValue("Location").orElse("")
    }

    private fun api(query: String, body: ByteArray): Pair<Int, JsonObject> {
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/tools/newpipe?$query")).header("Authorization", "Bearer $token").POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }

    private fun check(zip: ByteArray) {
        assertEquals(listOf(NewPipeBackup.Added("In", 1), NewPipeBackup.Added("In (2)", 1)), NewPipeBackup.playlists { zip.inputStream() })
        val db = File(tmp.root, "out.db")
        ZipInputStream(zip.inputStream()).use { z -> z.nextEntry; db.writeBytes(z.readBytes()); assertEquals("preferences.json", z.nextEntry.name) }
        DriverManager.getConnection("jdbc:sqlite:${db.path}").use { c -> c.createStatement().use { st ->
            st.executeQuery("PRAGMA integrity_check").use { it.next(); assertEquals("ok", it.getString(1)) }
            st.executeQuery("SELECT s.url FROM playlist_stream_join j JOIN streams s ON s.uid=j.stream_id WHERE j.playlist_id=2").use { it.next(); assertEquals("https://www.youtube.com/watch?v=abcdefghij1", it.getString(1)) }
        } }
    }

    @Test fun thePageMakesACopyToDownload() {
        val before = backup.readBytes()
        // With the other apps, on the page of the File playlists, in the person's language; Back leads there again.
        val files = get("/connectors/csv").text()
        assertTrue(files, files.contains("<h3>Altre app</h3>") && files.contains("""<a href="/tools/newpipe"><b>Playlist per NewPipe</b></a>"""))
        assertEquals("the apps it reads are said once", 1, Regex("InnerTune").findAll(files).count())
        assertTrue(get("/tools/newpipe").text().contains("""<a class="back" href="/connectors/csv">"""))
        assertTrue(get("/tools/newpipe").text().contains("Esporta database"))
        val page = get("/tools/newpipe?service=csv").text()
        assertTrue(page, page.contains("""name="pl:In"""") && page.contains("nessun account YouTube") && page.contains("Conserva il tuo backup"))
        val task = form(before, "service" to "csv", "pl:In" to "on")
        assertTrue(task, task.startsWith("/tools/task/"))
        var done = ""
        for (i in 1..200) { done = get(task).text(); if (done.contains("newpipe?get=")) break; Thread.sleep(50) }
        assertTrue(done, done.contains("In (2), brani: 1") && done.contains("Basement loop") && done.contains("Conserva il tuo backup"))
        val link = Regex("""/tools/newpipe\?get=[0-9a-f-]+""").find(done)!!.value
        val file = get(link)
        assertEquals("application/zip", file.headers().firstValue("Content-Type").get())
        check(file.body())
        assertTrue(get("/tools/newpipe?get=other").headers().firstValue("Location").get().contains("err="))
        assertTrue("not a backup", form("hello".toByteArray(), "service" to "csv", "pl:In" to "on").contains("err="))
        assertTrue("no playlist ticked", form(before, "service" to "csv").contains("err="))
    }

    @Test fun theApiAnswersWithTheNewBackup() {
        val (code, r) = api("service=csv&playlist=In", backup.readBytes())
        assertEquals(r.toString(), 200, code)
        check(Base64.getDecoder().decode(r["backup"]!!.jsonPrimitive.content))
        assertEquals("Basement loop", r["leftOut"]!!.jsonArray.single().jsonObject["title"]!!.jsonPrimitive.content)
        // Kept for a call of its own instead: only the last one, and only by its name.
        val kept = api("service=csv&playlist=In&keep=true", backup.readBytes()).second
        assertFalse(kept.toString(), "backup" in kept)
        fun file(name: String) = client.send(HttpRequest.newBuilder(URI("$base/api/v1/tools/newpipe/$name")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        val name = kept["file"]!!.jsonPrimitive.content
        check(file(name).body())
        api("service=csv&playlist=In&keep=true", backup.readBytes())
        assertEquals(404, file(name).statusCode())
        assertEquals(404, api("service=csv&playlist=Nope", backup.readBytes()).first)
        assertEquals(404, api("service=nope&playlist=In", backup.readBytes()).first)
        assertEquals(400, api("service=csv", backup.readBytes()).first)
        assertEquals(400, api("service=csv&playlist=In", "hello".toByteArray()).first)
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token) + args, emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data }
        return code to out.toString("UTF-8")
    }

    @Test fun theCommandLineNeverWritesOverAFile() {
        val before = backup.readBytes()
        val (code, said) = cli("newpipe", backup.path, "csv", "In")
        assertEquals(said, 0, code)
        assertTrue(said, said.contains("In (2): 1 songs") && said.contains("Basement loop") && said.contains("Keep ${backup.path}"))
        assertArrayEquals(before, backup.readBytes())
        val made = File(tmp.root, "NewPipeData-1-Trackhop.zip")
        check(made.readBytes())
        assertEquals("already there", 2, cli("newpipe", backup.path, "csv", "In").first)
        assertEquals("the backup itself", 2, cli("newpipe", backup.path, "csv", "In", "--save-as", backup.path).first)
        assertArrayEquals(before, backup.readBytes())
    }

    /** What Grayjay reads: a playlist is its name, then the address of each video, a line each. */
    private fun checkGrayjay(zip: ByteArray) = ZipInputStream(zip.inputStream()).use { z ->
        val kept = generateSequence { z.nextEntry }.associate { it.name to String(z.readBytes(), Charsets.UTF_8) }
        assertEquals("""["In\nhttps://www.youtube.com/watch?v=abcdefghij1"]""", kept["stores/Playlists"])
    }

    @Test fun grayjayHasAFileOfItsOwnAndNeedsNoBackup() {
        assertTrue(get("/connectors/csv").text().contains("""<a href="/tools/grayjay"><b>Playlist per Grayjay</b></a>"""))
        val page = get("/tools/grayjay?service=csv").text()
        assertTrue(page, page.contains("""<a class="back" href="/connectors/csv">""") && page.contains("""name="pl:In"""") && page.contains("Import Data") && !page.contains("""type="file"""") && !page.contains("Conserva il tuo backup"))
        val sent = client.send(HttpRequest.newBuilder(URI("$base/tools/grayjay")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("service=csv&pl%3AIn=on")).build(), HttpResponse.BodyHandlers.ofString()).headers().firstValue("Location").orElse("")
        assertTrue(sent, sent.startsWith("/tools/task/"))
        var done = ""
        for (i in 1..200) { done = get(sent).text(); if (done.contains("grayjay?get=")) break; Thread.sleep(50) }
        assertTrue(done, done.contains("In, brani: 1") && done.contains("Basement loop"))
        val file = get(Regex("""/tools/grayjay\?get=[0-9a-f-]+""").find(done)!!.value)
        assertTrue(file.headers().firstValue("Content-Disposition").get().contains("Grayjay-Trackhop.zip"))
        checkGrayjay(file.body())
        // The API, with no body, and the command.
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/tools/grayjay?service=csv&playlist=In")).header("Authorization", "Bearer $token").POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(r.body(), 200, r.statusCode())
        checkGrayjay(Base64.getDecoder().decode(Json.parseToJsonElement(r.body()).jsonObject["backup"]!!.jsonPrimitive.content))
        val to = File(tmp.root, "g.zip")
        val (code, said) = cli("grayjay", "csv", "In", "--save-as", to.path)
        assertEquals(said, 0, code)
        assertTrue(said, said.contains("In: 1 songs") && said.contains("In Grayjay:") && !said.contains("Keep "))
        checkGrayjay(to.readBytes())
        assertEquals("already there", 2, cli("grayjay", "csv", "In", "--save-as", to.path).first)
        val search = get("/connectors/add?q=grayj").text()
        assertTrue(search, search.contains("""<a href="/tools/grayjay"><b>Grayjay</b></a>""") && !search.contains("<b>NewPipe</b>"))
    }

    /** No sync can write in NewPipe: who looks for it among the services is told so, and sent to what can. */
    @Test fun theSearchOfAServiceLeadsToIt() {
        for (typed in listOf("newpipe", "New%20Pipe", "newp")) {
            val page = get("/connectors/add?q=$typed").text()
            assertTrue(page, page.contains("""<a href="/tools/newpipe"><b>NewPipe</b></a>""") && page.contains("non con una sync"))
            assertFalse("it was found", page.contains("Nessun servizio"))
        }
        for (typed in listOf("spotify", "ne", "newpipes")) assertFalse(typed, get("/connectors/add?q=$typed").text().contains("<b>NewPipe</b>"))
        assertFalse(get("/connectors/add").text().contains("NewPipe"))
    }

    @Test fun theStorePackageHasNoneOfIt() {
        ServerPlugins.storeRules = true
        for (page in listOf("/tools", "/connectors/csv")) get(page).text().let { assertFalse(page, it.contains("NewPipe") || it.contains("Grayjay", ignoreCase = true)) }
        assertFalse(get("/connectors/add?q=newpipe").text().contains("NewPipe"))
        assertEquals(404, get("/tools/newpipe").statusCode())
        assertEquals(404, get("/tools/grayjay").statusCode())
        assertFalse(get("/connectors/add?q=grayjay").text().contains("Grayjay"))
        assertEquals(404, api("service=csv&playlist=In", backup.readBytes()).first)
        assertTrue(ApiDocs.CALLS.none { it.path.startsWith("/tools/newpipe") || it.path.startsWith("/tools/grayjay") })
    }

    /** The command line is a program of its own: it knows the store's package by where it is installed. */
    @Test fun theCommandLineOfTheStorePackageDoesNotNameIt() {
        assertTrue(cli("help").second.contains("newpipe"))
        val before = System.getProperty("jpackage.app-path")
        System.setProperty("jpackage.app-path", """C:\Program Files\WindowsApps\Trackhop_2.6.0.0_x64__abc\trackhop.exe""")
        try {
            for (words in listOf(listOf("help"), listOf("completion", "bash"), listOf("completion", "zsh"), listOf("completion", "fish"))) cli(*words.toTypedArray()).let { (code, said) ->
                assertEquals(0, code); assertFalse("$words", said.contains("newpipe", ignoreCase = true) || said.contains("grayjay", ignoreCase = true)); assertTrue(said.contains("roast"))
            }
            assertEquals(2, cli("help", "newpipe").first)
            val (code, said) = cli("newpipe", backup.path, "csv", "In")
            assertEquals(2, code); assertTrue(said, said.contains("unknown command"))
        } finally { if (before == null) System.clearProperty("jpackage.app-path") else System.setProperty("jpackage.app-path", before) }
    }
}
