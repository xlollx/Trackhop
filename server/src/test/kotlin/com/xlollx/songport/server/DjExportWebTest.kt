package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.util.zip.ZipInputStream

/** Tools › For your DJ program, the page and POST /tools/dj: only the person's own files, and the others listed. */
class DjExportWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        val data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings.load("en"), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        File(data, "csv").mkdirs()
        // The set came from a streaming service: no path. The library was brought in with its paths.
        File(data, "csv/Friday.csv").writeText("title,artist\nTide,Nora Vale\nNot <here>,Mina\nLamp,Mina\n")
        File(data, "csv/All.csv").writeText("title,artist,album,duration_ms,isrc,path\nLamp,Mina,,,,/music/Mina/lamp.mp3\nTide,Nora Vale,,,,/music/Nora/tide.mp3\n")
    }

    @After fun stop() { server.stop(0) }

    private fun call(method: String, path: String, body: String? = null, type: String = "application/x-www-form-urlencoded", bearer: Boolean = false): HttpResponse<ByteArray> = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", if (bearer) "Bearer $token" else auth).header("Origin", base).header("Accept-Language", "en").header("Content-Type", type)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofByteArray(),
    )
    private fun api(body: String) = call("POST", "/api/v1/tools/dj", body, "application/json", bearer = true)
    private fun text(r: HttpResponse<ByteArray>) = String(r.body())
    private fun zip(b: ByteArray): Map<String, String> = ZipInputStream(b.inputStream()).use { z -> generateSequence { z.nextEntry }.associate { it.name to String(z.readBytes()) } }
    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    /** The page of what was found for Friday. */
    private fun found(): String {
        val to = call("POST", "/tools/dj", "service=csv&playlist=Friday.csv").headers().firstValue("Location").get()
        repeat(200) { val p = text(call("GET", to)); if ("With a file" in p) return p; Thread.sleep(50) }
        error("nothing found: " + text(call("GET", to)))
    }

    @Test fun thePageSaysHowManyAreInAndGivesTheFile() {
        assertTrue(text(call("GET", "/tools/dj")).contains("Nothing is downloaded"))
        val p = found()
        assertTrue(p, "With a file: 2. Without: 1." in p && "Not &lt;here&gt;" in p && "value=\"/music\"" in p)
        // "Change" goes back to the playlists of the same service.
        assertTrue(p, "href=\"/tools/dj?service=csv\"" in p)
        val t = Regex("name=\"t\" value=\"(\\w+)\"").find(p)!!.groupValues[1]
        val r = call("GET", "/tools/dj/file?t=$t&format=rekordbox&from=${q("/music")}&to=${q("D:\\Set")}")
        assertEquals(200, r.statusCode())
        val files = zip(r.body())
        assertEquals(setOf("Friday.xml", "Songs without a file.txt"), files.keys)
        assertTrue(files.getValue("Friday.xml").contains("file://localhost/D:/Set/Nora/tide.mp3"))
        assertTrue(files.getValue("Songs without a file.txt").contains("Not <here>"))
        // A folder that is not whole: back to the page, with what was written.
        val back = call("GET", "/tools/dj/file?t=$t&format=traktor&from=${q("/music")}&to=Set&disk=Mine").headers().firstValue("Location").get()
        val again = text(call("GET", back))
        assertTrue(again, "Write the whole folder" in again && "value=\"Set\"" in again && "value=\"Mine\"" in again && Regex("value=\"traktor\" checked").containsMatchIn(again))
        assertEquals(404, call("GET", "/tools/dj/file?t=nothing").statusCode())
    }

    @Test fun theApiCountsThenMakes() {
        val r = Json.parseToJsonElement(text(api("""{"service":"csv","playlist":"Friday"}"""))).jsonObject
        assertEquals(listOf("3", "2", "0", "/music"), listOf("songs", "withFile", "inPart", "folder").map { r.getValue(it).jsonPrimitive.content })
        assertEquals("Not <here>", r.getValue("without").jsonArray.single().jsonObject.getValue("title").jsonPrimitive.content)
        val look = r.getValue("look").jsonPrimitive.content
        for ((format, name) in listOf("rekordbox" to "Friday.xml", "serato" to "Friday.crate", "traktor" to "Friday.nml")) {
            val f = api("""{"look":"$look","format":"$format"}""")
            assertEquals("2" to "1", f.headers().firstValue("X-Trackhop-With-File").get() to f.headers().firstValue("X-Trackhop-Without-File").get())
            assertTrue(name in zip(f.body()).keys)
        }
        assertEquals(400, api("""{"look":"$look","format":"engine"}""").statusCode())
        assertEquals(400, api("""{"look":"$look","format":"serato","to":"Music"}""").statusCode())
        assertEquals(404, api("""{"look":"gone","format":"serato"}""").statusCode())
        assertEquals(400, api("""{"service":"csv","playlist":"Friday","servers":["plex"]}""").statusCode())
    }

    @Test fun withoutAnyFileNothingIsMade() {
        File(tmp.root, "data/csv/All.csv").delete()
        val p = found()
        assertTrue(p, "With a file: 0. Without: 3." in p && "None of these songs has a file" in p)
        assertFalse("/tools/dj/file" in p)
        assertEquals(409, api("""{"service":"csv","playlist":"Friday","format":"serato"}""").statusCode())
    }
}
