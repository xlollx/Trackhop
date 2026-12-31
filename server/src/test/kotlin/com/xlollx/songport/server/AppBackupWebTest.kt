package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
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

/** The backup of another music app where playlist files are added: its playlists to tick on the page, and by the API and the command line. */
class AppBackupWebTest {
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

    @After fun stop() { server.stop(0); ServerPlugins.storeRules = false }

    private fun db(name: String, vararg sql: String) = File(tmp.root, name).also { f -> DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c -> c.createStatement().use { st -> sql.forEach { st.execute(it) } } } }

    private val backup by lazy {
        db(
            "vimusic_1.db",
            "CREATE TABLE Song (id TEXT NOT NULL, title TEXT NOT NULL, artistsText TEXT, durationText TEXT, likedAt INTEGER, PRIMARY KEY(id))",
            "CREATE TABLE Playlist (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL)",
            "CREATE TABLE SongPlaylistMap (songId TEXT NOT NULL, playlistId INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(songId, playlistId))",
            "INSERT INTO Song VALUES ('bbbbbbbbbb1','Slow Ferry','Harbour Lights Club','3:07',NULL),('bbbbbbbbbb2','Tall Grass','Paper Owls','2:01',7)",
            "INSERT INTO Playlist (name) VALUES ('Road trip'),('Evening')", "INSERT INTO SongPlaylistMap VALUES ('bbbbbbbbbb1',1,0),('bbbbbbbbbb2',1,1),('bbbbbbbbbb2',2,0)",
        )
    }

    private fun send(path: String, type: String, body: ByteArray) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString())
    private fun upload(f: File): String {
        val b = "xXbOuNdArYXx"
        val body = "--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${f.name}\"\r\n\r\n".toByteArray() + f.readBytes() + "\r\n--$b--\r\n".toByteArray()
        return send("/files", "multipart/form-data; boundary=$b", body).headers().firstValue("Location").orElse("")
    }
    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun files() = File(data, "csv").list()!!.sorted()

    @Test fun thePageOffersItsPlaylists() {
        assertTrue(get("/connectors/csv").contains("Metrolist"))
        val to = upload(backup)
        assertTrue(to, to.startsWith("/files/library?t="))
        val page = get(to)
        assertTrue(page, page.contains("Liked songs") && page.contains("Road trip") && page.contains("Evening"))
        send("/files/library", "application/x-www-form-urlencoded", "t=${to.substringAfter("t=")}&p=1".toByteArray())
        assertEquals(listOf("Road trip.csv"), files())
        assertTrue(File(data, "csv/Road trip.csv").readText().let { it.indexOf("Slow Ferry") in 0 until it.indexOf("Tall Grass") })
        val no = upload(db("other.db", "CREATE TABLE notes (id INTEGER PRIMARY KEY)"))
        assertTrue(no, no.startsWith("/connectors/csv?err=") && no.contains("finds+no+playlists"))
        ServerPlugins.storeRules = true
        assertTrue("not named in the Microsoft Store's package", !get("/connectors/csv").contains("Metrolist"))
    }

    @Test fun theCommandLineTakesTheOnesNamed() {
        val out = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token, "import", backup.path, "--playlists", "Evening"), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data }
        assertEquals(out.toString("UTF-8"), 0, code)
        assertEquals(listOf("Evening.csv"), files())
        val id = com.xlollx.songport.sync.CsvCodec.parse(File(data, "csv/Evening.csv").readText()).single().id
        assertEquals("bbbbbbbbbb2", env.store.cachedMatch("csv", id, "ytm"))
    }
}
