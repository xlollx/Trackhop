package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Google's client file read by the page, and the folders of the settings: a path to type here, a window to choose in on a phone. */
class FormsForPhonesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.load("en"), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }
    @After fun stop() { FolderPick.chooser = null; server.stop(0) }

    private fun ask(path: String, body: String? = null, type: String = "application/x-www-form-urlencoded"): HttpResponse<String> {
        val r = HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth)
        if (body != null) r.header("Origin", base).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body))
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString())
    }
    private fun send(text: String) = ask("/connectors/youtube/client-file",
        "--x\r\nContent-Disposition: form-data; name=\"file\"; filename=\"client.json\"\r\nContent-Type: application/json\r\n\r\n$text\r\n--x--\r\n", "multipart/form-data; boundary=x")

    @Test fun googlesClientFileFillsBothValues() {
        ask("/connectors/add", "service=youtube")
        assertTrue("/connectors/youtube/client-file" in ask("/connectors/youtube").body())
        assertTrue("err=" in send("""{"something":"else"}""").headers().firstValue("Location").get())
        assertNull(env.store.data.settings.clientIds["youtube"])
        assertTrue("ok=" in send("""{"installed":{"client_id":"1-madeup.apps.googleusercontent.com","client_secret":"made-up"}}""").headers().firstValue("Location").get())
        assertEquals("1-madeup.apps.googleusercontent.com", env.store.data.settings.clientIds["youtube"])
        assertEquals("made-up", env.store.data.settings.clientSecrets["youtube"])
    }

    @Test fun aFolderIsTypedHereAndChosenOnAPhone() {
        ask("/connectors/add", "service=clonehero")
        val here = ask("/connectors/clonehero").body()
        assertTrue("""type="text" name="folder"""" in here && """placeholder="/songs"""" in here)
        assertFalse("data-folder" in here)
        assertEquals(404, ask("/folder", "").statusCode())
        val songs = tmp.newFolder("My songs")
        FolderPick.chooser = { done -> done(songs.path) }
        val phone = ask("/connectors/clonehero").body()
        assertTrue("""data-folder="choose"""" in phone && """type="text" name="folder"""" !in phone)
        ask("/folder", "")
        assertEquals("at ${songs.path}", ask("/folder").body())
        ask("/connectors/clonehero/clonehero-folder", "folder=" + java.net.URLEncoder.encode(songs.path, "UTF-8"))
        assertEquals(songs.path, env.store.data.settings.cloneHeroFolder)
        assertTrue("<b>My songs</b>" in ask("/connectors/clonehero").body())
    }

    /** The watched folder on a phone: chosen, shown by its name, and still the same one when iOS gives it another address. */
    @Test fun thePhonesWatchedFolder() {
        val lists = tmp.newFolder("My lists")
        java.io.File(lists, "Road.csv").writeText("title,artist\nSong one,Someone\n")
        FolderPick.chooser = { done -> done(lists.path) }
        val before = ask("/connectors/csv").body()
        assertTrue("""data-folder="choose"""" in before && """id="watchfolder"""" !in before)
        ask("/files/watched", "folder=" + java.net.URLEncoder.encode(lists.path, "UTF-8"))
        assertEquals(lists.path, env.store.data.settings.watchedFolder)
        ask("/files/watched", "action=look&folder=" + java.net.URLEncoder.encode(lists.path, "UTF-8"))
        val after = ask("/connectors/csv").body()
        assertTrue("<b>My lists</b>" in after && """data-folder="stop"""" in after && "<b>Road</b>" in after)
        val known = com.xlollx.songport.sync.FolderWatch.state(env).files
        assertEquals(setOf("Road.csv"), known.keys)
        val now = java.io.File(tmp.root, "elsewhere/My lists").apply { parentFile.mkdirs() }
        assertTrue(lists.renameTo(now))
        com.xlollx.songport.sync.FolderWatch.moved(env, now.path)
        assertEquals(now.path, env.store.data.settings.watchedFolder)
        assertEquals(known, com.xlollx.songport.sync.FolderWatch.state(env).files)
    }
}
