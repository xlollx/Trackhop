package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** An exported chat on the page, in the API and on the command line: its songs, and nothing else of it anywhere. All invented. */
class ChatWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings.load("en"), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        File(data, "csv").mkdirs()
    }

    @After fun stop() { server.stop(0); ServerPlugins.storeRules = false }

    private fun song(id: Int, artist: String, title: String) =
        """{"id":$id,"type":"message","date_unixtime":"${1_600_000_000 + id}","from":"Zelda Invented","media_type":"audio_file","performer":"$artist","title":"$title","duration_seconds":200,"text":""}"""
    private fun words(id: Int, text: String) = """{"id":$id,"type":"message","date_unixtime":"${1_600_000_000 + id}","from":"Zelda Invented","text":"$text"}"""
    private val telegram = """{"name":"Zelda's shelf","type":"private_group","id":7,"messages":[
        ${song(1, "Harbour Lights Club", "Slow Ferry")},
        ${words(2, "Dinner at eight, call 555 0100")},
        ${words(3, "Paper Owls - Tall Grass")},
        {"id":4,"type":"message","date_unixtime":"1600000004","from":"Zelda Invented","media_type":"audio_file","title":"Untitled idea","duration_seconds":30,"text":""},
        ${song(5, "Harbour Lights Club", "Slow Ferry")}]}"""
    private val whatsApp = "24/12/23, 10:15 - Zelda: hello\n24/12/23, 10:16 - Zelda: Northern Kettle - Second Snow\n24/12/23, 10:17 - Bob: Paper Owls - Tall Grass\n"

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()

    private fun upload(name: String, body: HttpRequest.BodyPublisher): String {
        val b = "xXbOuNdArYXx"
        val parts = HttpRequest.BodyPublishers.concat(
            HttpRequest.BodyPublishers.ofString("--$b\r\nContent-Disposition: form-data; name=\"other\"\r\n\r\nfield\r\n--$b\r\nContent-Disposition: form-data; name=\"chat\"; filename=\"$name\"\r\nContent-Type: application/octet-stream\r\n\r\n"),
            body, HttpRequest.BodyPublishers.ofString("\r\n--$b--\r\n"),
        )
        return client.send(HttpRequest.newBuilder(URI("$base/tools/chat")).header("Authorization", auth).header("Origin", base).header("Content-Type", "multipart/form-data; boundary=$b").POST(parts).build(), HttpResponse.BodyHandlers.ofString())
            .headers().firstValue("Location").orElse("")
    }

    private fun result(task: String): String {
        assertTrue(task, task.startsWith("/tools/task/"))
        var page = ""
        repeat(100) { if (!page.contains("songs-found") && !page.contains("name=\"song\"")) { Thread.sleep(50); page = get(task) } }
        return page
    }

    private fun api(path: String, body: String): Pair<Int, JsonObject> {
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }
    private fun JsonObject.titles() = this["songs"]!!.jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }

    /** Every file the server wrote, its log included, and what it said last. */
    private fun nothingOfTheChat() = data.walkTopDown().filter { it.isFile }.forEach { f -> val s = f.readText(); for (w in listOf("Zelda", "555 0100", "Dinner")) assertFalse("${f.name}: $w", w in s) }

    @Test fun thePageListsTheSongsOfAChatAndKeepsNothingElse() {
        val first = get("/tools/songs")
        assertTrue(first, first.contains("action=\"/tools/chat\"") && first.contains("result.json"))
        val page = result(upload("result.json", HttpRequest.BodyPublishers.ofString(telegram)))
        val rows = Regex("""name="song" value="([^"]*)"( checked)?""").findAll(page).toList()
        assertEquals("an audio file without an artist is not ticked", listOf(true, true, false), rows.map { it.groupValues[2].isNotEmpty() })
        assertTrue(page, page.contains("Slow Ferry") && page.contains("Messages read: 5") && page.contains("audio files: 3"))
        assertFalse(page, "Zelda" in page || "Dinner" in page)
        nothingOfTheChat()
        val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("_chat.txt")); z.write(whatsApp.toByteArray()); z.closeEntry() } }.toByteArray()
        assertTrue(result(upload("chat.zip", HttpRequest.BodyPublishers.ofByteArray(zip))).let { it.contains("Second Snow") && it.contains("Tall Grass") && !it.contains("Bob") })
    }

    @Test fun whatIsNoChatIsSaid() {
        for (s in listOf("", "<!DOCTYPE html><html><body>Exported Data</body></html>", "Paper Owls - Tall Grass")) assertTrue(s, upload("messages.html", HttpRequest.BodyPublishers.ofString(s)).startsWith("/tools/songs?err="))
        assertEquals(400, api("tools/chat", "Paper Owls - Tall Grass").first)
        val empty = result(upload("result.json", HttpRequest.BodyPublishers.ofString("""{"name":"x","type":"x","messages":[${words(1, "nothing here")}]}""")).also { Thread.sleep(300) })
        assertTrue(empty, empty.contains("No song found in this chat"))
    }

    /** Larger than any form the server takes: read as it comes. */
    @Test fun aChatOfManyMegabytesPasses() {
        val line = (words(3, "Just words, and more of them. ".repeat(20)) + ",\n").toByteArray()
        val n = 60_000
        val body = HttpRequest.BodyPublishers.ofInputStream {
            java.io.SequenceInputStream(java.util.Collections.enumeration(listOf(
                """{"name":"x","type":"x","messages":[""".byteInputStream(),
                object : InputStream() {
                    var left = n.toLong() * line.size
                    override fun read(): Int = if (left <= 0) -1 else line[((n.toLong() * line.size - left--) % line.size).toInt()].toInt() and 255
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (left <= 0) return -1
                        val at = ((n.toLong() * line.size - left) % line.size).toInt(); val k = minOf(len, line.size - at)
                        System.arraycopy(line, at, b, off, k); left -= k; return k
                    }
                },
                (song(9, "Paper Owls", "Tall Grass") + "]}").byteInputStream(),
            )))
        }
        assertTrue("over the limit of a form", n.toLong() * line.size > 40_000_000)
        assertTrue(result(upload("result.json", body)).contains("Tall Grass"))
    }

    @Test fun theApiListsThenSaves() {
        val (code, r) = api("tools/chat", telegram)
        assertEquals(r.toString(), 200, code)
        assertEquals(listOf("Slow Ferry", "Tall Grass", "Untitled idea"), r.titles())
        assertEquals("200000", r["songs"]!!.jsonArray[0].jsonObject["durationMs"]!!.jsonPrimitive.content)
        assertEquals(listOf("5", "3", "0", "1", "1"), listOf("messages", "audio", "links", "names", "chats").map { r["read"]!!.jsonObject[it]!!.jsonPrimitive.content })
        assertEquals("looking saves nothing", 0, File(data, "csv").listFiles()!!.size)
        val (made, saved) = api("files/chat?name=Shelf", telegram)
        assertEquals(saved.toString(), 201, made)
        assertEquals("Shelf.csv", saved["name"]!!.jsonPrimitive.content); assertEquals("2", saved["tracks"]!!.jsonPrimitive.content)
        assertTrue(File(data, "csv/Shelf.csv").readText().let { it.indexOf("Slow Ferry") < it.indexOf("Tall Grass") && "Untitled" !in it })
        assertEquals("3", api("files/chat?name=All&all=true", telegram).second["tracks"]!!.jsonPrimitive.content)
        nothingOfTheChat()
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token) + args, emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data }
        return code to out.toString("UTF-8")
    }

    @Test fun theCommandLineTellsAChatFromAText() {
        val chat = File(tmp.root, "result.json").apply { writeText(telegram) }
        cli("songs", chat.path).let { (code, out) -> assertEquals(out, 0, code); assertTrue(out, "  Harbour Lights Club - Slow Ferry  x2" in out && "? Untitled idea" in out && "Messages read: 5" in out && "Zelda" !in out) }
        val txt = File(tmp.root, "chat.txt").apply { writeText(whatsApp) }
        cli("songs", txt.path, "--save-as", "Kettle").let { (code, out) -> assertEquals(out, 0, code); assertTrue(out, "Saved Kettle.csv: 2 songs" in out) }
        assertTrue("never to an AI", cli("songs", chat.path, "--ask-ai").let { it.first == 2 && "never sent to an AI" in it.second })
        val text = File(tmp.root, "text.txt").apply { writeText("What do you play?\nPaper Owls - Tall Grass") }
        cli("songs", text.path).let { (code, out) -> assertEquals(out, 0, code); assertTrue(out, "Tall Grass" in out && "Messages read" !in out) }
    }
}
