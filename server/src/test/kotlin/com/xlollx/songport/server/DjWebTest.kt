package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.sync.CsvCodec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The files of DJ programs on the server: brought in by the page and the API. */
class DjWebTest {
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
    }

    @After fun stop() { server.stop(0) }

    private fun send(path: String, type: String, body: ByteArray, language: String = "en"): String = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Accept-Language", language).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    ).headers().firstValue("Location").orElse("").let { URLDecoder.decode(it, "UTF-8") }
    private fun upload(name: String, bytes: ByteArray, language: String = "en"): String {
        val b = "xXbOuNdArYXx"
        return send("/files", "multipart/form-data; boundary=$b", "--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n\r\n".toByteArray() + bytes + "\r\n--$b--\r\n".toByteArray(), language)
    }
    private fun api(method: String, path: String, body: ByteArray): Pair<Int, String> = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").method(method, HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString(),
    ).let { it.statusCode() to it.body() }
    private fun titles(name: String) = CsvCodec.parse(File(data, "csv/$name.csv").readText()).map { it.title }

    private fun record(name: String, body: ByteArray) = ByteArrayOutputStream().also { o -> DataOutputStream(o).run { writeBytes(name); writeInt(body.size); write(body) } }.toByteArray()
    private fun crate(vararg paths: String) = record("vrsn", "1.0/Serato ScratchLive Crate".toByteArray(Charsets.UTF_16BE)) +
        paths.map { record("otrk", record("ptrk", it.toByteArray(Charsets.UTF_16BE))) }.fold(ByteArray(0)) { a, b -> a + b }
    private val set = "#\tTrack Title\tArtist\tTime\r\n2\tLamp\tMina\t04:00\r\n1\tTide\tNora Vale\t05:00\r\n"
    private fun nml(vararg lists: Pair<String, List<String>>) = "<NML VERSION=\"19\"><COLLECTION ENTRIES=\"0\"></COLLECTION><PLAYLISTS><NODE TYPE=\"FOLDER\" NAME=\"\$ROOT\"><SUBNODES COUNT=\"${lists.size}\">" +
        lists.joinToString("") { (n, keys) -> "<NODE TYPE=\"PLAYLIST\" NAME=\"$n\"><PLAYLIST TYPE=\"LIST\">" + keys.joinToString("") { "<ENTRY><PRIMARYKEY TYPE=\"TRACK\" KEY=\"$it\"/></ENTRY>" } + "</PLAYLIST></NODE>" } + "</SUBNODES></NODE></PLAYLISTS></NML>"

    @Test fun thePageTakesTheListsOfEveryProgram() {
        assertTrue(upload("Set.txt", byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + set.toByteArray(Charsets.UTF_16LE)).contains("ok="))
        assertEquals(listOf("Tide", "Lamp"), titles("Set"))
        assertTrue(upload("Friday.crate", crate("Music/Nora Vale - Tide.mp3", "Music/Mina - Lamp.mp3")).contains("ok="))
        assertEquals(listOf("Tide", "Lamp"), titles("Friday"))
        assertTrue(upload("One.nml", nml("One" to listOf("C:/:M/:Mina - Glass.mp3")).toByteArray()).contains("ok="))
        assertEquals(listOf("Glass"), titles("One"))
        // Several playlists: to tick, as in a rekordbox collection.
        assertTrue(upload("collection.nml", nml("A" to listOf("C:/:M/:Mina - Glass.mp3"), "B" to listOf("C:/:M/:Mina - Lamp.mp3")).toByteArray()).startsWith("/files/library?t="))
    }

    @Test fun whatCannotBeReadIsSaidAndAddsNothing() {
        val cut = crate("Music/Nora Vale - Tide.mp3").let { it.copyOf(it.size - 4) }
        assertTrue(upload("Friday.crate", cut).contains("incomplete"))
        assertTrue(upload("Friday.crate", "hello".toByteArray()).contains("This is not a Serato crate."))
        assertTrue(upload("Friday.crate", "hello".toByteArray(), "it").contains("Questa non è una crate di Serato."))
        assertTrue(upload("Set.txt", "#\tCover\tTitel\tInterpret\r\n1\t\tTide\tNora\r\n".toByteArray()).contains("not in English"))
        assertTrue(File(data, "csv").list().orEmpty().isEmpty())
        api("PUT", "files/Friday.crate", cut).let { (code, text) -> assertEquals(400, code); assertTrue(text, text.contains("incomplete")) }
    }

    @Test fun theApiTakesThemToo() {
        assertEquals(201, api("PUT", "files/Friday.crate", crate("Music/Nora Vale - Tide.mp3")).first)
        val (code, text) = api("POST", "files/collection.nml", nml("A" to listOf("C:/:M/:Mina - Glass.mp3"), "B" to listOf("C:/:M/:Mina - Lamp.mp3")).toByteArray())
        assertEquals(text, 201, code)
        assertEquals(listOf("Glass"), titles("A"))
        assertEquals(listOf("Lamp"), titles("B"))
    }
}
