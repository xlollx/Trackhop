package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.CsvCodec
import com.sun.net.httpserver.HttpServer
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
import java.io.PrintStream
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** "Update from file" (#267) on the page, by the API and from the command line. */
class FileUpdateWebTest {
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

    private fun m3u(songs: Iterable<Int>) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Band $it - Song $it\nMusic/Band $it/Song $it.mp3\n" }
    private fun m3u(vararg songs: Int) = m3u(songs.toList())
    private fun files() = File(data, "csv").list()!!.sorted()
    private fun songs(name: String) = CsvCodec.parse(File(data, "csv/$name.csv").readText()).map { it.title.removePrefix("Song ").toInt() }

    private fun send(path: String, type: String, body: ByteArray): String = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    ).headers().firstValue("Location").orElse("")
    private fun post(path: String, vararg form: Pair<String, String>) =
        send(path, "application/x-www-form-urlencoded", form.joinToString("&") { (k, v) -> java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8") }.toByteArray())
    private fun upload(name: String, text: String, update: String? = null): String {
        val b = "xXbOuNdArYXx"
        val field = update?.let { "--$b\r\nContent-Disposition: form-data; name=\"update\"\r\n\r\n$it\r\n" }.orEmpty()
        return send("/files", "multipart/form-data; boundary=$b", (field + "--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n\r\n$text\r\n--$b--\r\n").toByteArray())
    }
    private fun get(path: String): String = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun said(to: String) = URLDecoder.decode(to, "UTF-8")
    /** The form of the page at [to] sent as it is, with [more]. */
    private fun go(to: String, action: String, vararg more: Pair<String, String>): String {
        val fields = Regex("""<input type="(hidden|checkbox)" name="([tuv][^"]*)" value="([^"]*)"( checked)?""").findAll(get(to))
            .filter { it.groupValues[1] == "hidden" || it.groupValues[4].isNotEmpty() }.map { it.groupValues[2] to it.groupValues[3] }.toList()
        return post("/files/update", *fields.toTypedArray(), "action" to action, *more)
    }

    @Test fun lookedAtThenUpdatedThenTakenBack() {
        assertTrue(said(upload("Road.m3u8", m3u(1, 2, 3))).contains("ok="))
        env.store.upsertJob(SyncJob("j", "Road", PlaylistRef("csv", "Road", "Road"), PlaylistRef("csv", null, "Copy")))
        assertTrue(get("/connectors/csv").contains("/files/update?f=Road"))
        assertTrue(get("/files/update?f=Road").contains("""name="update" value="Road""""))
        // Whatever the new file is called.
        val to = upload("export-0412.m3u8", m3u(3, 1, 4, 5), update = "Road")
        assertTrue(to, to.startsWith("/files/update?t="))
        val page = get(to)
        assertTrue(page, page.contains("Added: 2 · Removed: 1 · The same: 2") && page.contains("Band 4 – Song 4") && page.contains("Band 2 – Song 2"))
        assertFalse("nothing to make a second playlist of", page.contains("Make a new one"))
        assertEquals("looking changes nothing", listOf(1, 2, 3), songs("Road"))
        val done = go(to, "update")
        assertTrue(done, said(done).contains("“Road” updated. Added: 2, removed: 1."))
        assertEquals(listOf(3, 1, 4, 5), songs("Road"))
        assertEquals("Road", env.store.job("j")!!.source.playlistId)
        assertTrue("one tap back, right there", get(done).substringBefore("Playlists saved inside").let { it.contains("Undo the last update") })
        assertTrue(said(go(to, "update")).contains("no longer here"))
        assertTrue(said(post("/files/Road.csv", "action" to "undo")).contains("as it was before"))
        assertEquals(listOf(1, 2, 3), songs("Road"))
        assertFalse(get("/connectors/csv").contains("Undo the last update"))
        assertEquals(listOf("Road.csv"), files())
    }

    @Test fun aNewImportOfTheSameNameAsks() {
        upload("Road.m3u8", m3u(1, 2, 3))
        val to = upload("Road.m3u8", m3u(1, 2, 3, 4))
        assertEquals("never written over in silence", listOf("Road.csv"), files())
        val page = get(to)
        assertTrue(page, page.contains("There is already a playlist called “Road”") && page.contains("Update the existing one") && page.contains("Make a new one"))
        assertTrue(said(go(to, "new")).contains("Added Road (2): 4 tracks"))
        assertTrue(said(go(to, "new")).contains("no longer here"))
        assertEquals(listOf("Road (2).csv", "Road.csv"), files())
        assertEquals(listOf(1, 2, 3), songs("Road"))
        go(upload("Road.m3u8", m3u(1, 2, 3, 4)), "update")
        assertEquals(listOf(1, 2, 3, 4), songs("Road"))
        assertTrue(get(upload("Road.m3u8", m3u(1, 2, 3, 4))).let { it.contains("nothing to update") && it.contains("Make a new one") && !it.contains("Update the existing one") })
        // A list pasted under a name that is here.
        val pasted = post("/files/text", "name" to "Road", "text" to "Band 1 - Song 1\nBand 9 - Song 9")
        assertTrue(get(pasted), get(pasted).contains("Added: 1 · Removed: 3 · The same: 1"))
        assertTrue(said(post("/files/text", "name" to "Beach", "text" to "Band 1 - Song 1")).contains("ok="))
    }

    @Test fun aFileThatIsNoGoodChangesNothingAndSaysWhy() {
        upload("Road.m3u8", m3u(1, 2, 3))
        val before = File(data, "csv/Road.csv").readBytes().toList()
        said(upload("Road.m3u8", "", update = "Road")).let { assertTrue(it, it.contains("No songs found in Road.m3u8: “Road” stays as it is.")) }
        assertTrue(said(upload("Road.xspf", "<?xml version=\"1.0\"?><playlist xmlns=\"http://xspf.org/ns/0/\"><trackList><track><title>Song 1</title>", update = "Road")).contains("ends before its list does"))
        assertTrue(said(upload("Road.m3u8", m3u(1), update = "Gone")).contains("“Gone” is no longer here"))
        assertTrue(said(upload("Road.m3u8", m3u(1), update = "../secret")).contains("is no longer here"))
        assertEquals(before, File(data, "csv/Road.csv").readBytes().toList())
        assertEquals(0, File(data, "uploads").list().orEmpty().size)
    }

    @Test fun anotherPlaylistAndABigDropNeedATick() {
        upload("Road.m3u8", m3u(1..40))
        val other = upload("Beach.m3u8", m3u(101..140), update = "Road")
        assertTrue(get(other).contains("it may be another playlist. Nothing has been changed."))
        assertTrue("without the tick it asks again", said(go(other, "update")).contains("it may be another playlist"))
        val fewer = upload("Road.m3u8", m3u(1..20), update = "Road")
        assertTrue(get(fewer).contains("Songs that would go: 20 of 40"))
        assertTrue(said(go(fewer, "update")).contains("Songs that would go: 20 of 40"))
        assertEquals(40, songs("Road").size)
        go(fewer, "update", "u:0" to "1")
        assertEquals((1..20).toList(), songs("Road"))
    }

    @Test fun aPlaylistThatChangedMeanwhileIsShownAgain() {
        upload("Road.m3u8", m3u(1, 2, 3))
        val to = upload("Road.m3u8", m3u(1, 2, 4), update = "Road")
        val shown = Regex("name=\"v:0\" value=\"([^\"]*)\"").find(get(to))!!.groupValues[1]
        kotlinx.coroutines.runBlocking { LocalFilesProvider.addTracks(env, "Road", listOf(com.xlollx.songport.model.Track("", "Song 9", listOf("Band 9")))) }
        val again = post("/files/update", "t" to to.substringAfter("t="), "u:0" to "1", "v:0" to shown, "action" to "update")
        assertTrue(again, again.startsWith("/files/update?t=") && said(again).contains("changed meanwhile"))
        assertEquals(listOf(1, 2, 3, 9), songs("Road"))
        go(to, "update")
        assertEquals(listOf(1, 2, 4), songs("Road"))
    }

    private fun library(vararg lists: Pair<String, List<Int>>): String {
        fun dict(body: String) = "<dict>$body</dict>"
        return """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE plist PUBLIC "-//Apple Computer//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0">""" +
            dict("<key>Tracks</key>" + dict(lists.flatMap { it.second }.distinct().joinToString("") { "<key>$it</key>" + dict("<key>Track ID</key><integer>$it</integer><key>Name</key><string>Song $it</string><key>Artist</key><string>Band $it</string>") }) +
                "<key>Playlists</key><array>" + lists.joinToString("") { (n, s) ->
                    dict("<key>Name</key><string>$n</string><key>Playlist Items</key><array>" + s.joinToString("") { dict("<key>Track ID</key><integer>$it</integer>") } + "</array>")
                } + "</array>") + "</plist>"
    }

    @Test fun ofALibraryTheOnesAlreadyHereAreUpdatedWhereTicked() {
        upload("Road.m3u8", m3u(1, 2)); upload("Beach.m3u8", m3u(7, 8))
        val lib = library("Beach" to listOf(7, 8, 9), "Rain" to listOf(5), "Road" to listOf(2, 1))
        val to = upload("Library.xml", lib)
        assertTrue(get(to).contains("Update the playlists of the same name already here: Beach, Road"))
        val t = to.substringAfter("t=")
        val body = "t=$t&p=0&p=1&p=2&same=1"
        val next = send("/files/library", "application/x-www-form-urlencoded", body.toByteArray())
        assertTrue(next, next.startsWith("/files/update?t=") && said(next).contains("Added Rain: 1 tracks"))
        assertEquals(listOf("Beach.csv", "Rain.csv", "Road.csv"), files())
        assertTrue(get(next).let { it.contains("Beach") && it.contains("Added: 1 · Removed: 0 · The same: 2") && it.contains("only their order") })
        assertTrue(said(go(next, "update")).contains("“Beach” updated. Added: 1, removed: 0.\n“Road” updated. Added: 0, removed: 0."))
        assertEquals(listOf(listOf(7, 8, 9), listOf(2, 1)), listOf(songs("Beach"), songs("Road")))
        // Without the tick, second playlists as ever.
        send("/files/library", "application/x-www-form-urlencoded", "t=${upload("Library.xml", lib).substringAfter("t=")}&p=0".toByteArray())
        assertTrue("Beach (2).csv" in files())
        // One playlist updated from the whole library.
        assertTrue(get(upload("Library.xml", library("Beach" to listOf(1), "Road" to listOf(1, 2, 3)), update = "Road")).contains("Added: 1 · Removed: 0 · The same: 2"))
        assertTrue(said(upload("Library.xml", library("Beach" to listOf(1), "Snow" to listOf(1)), update = "Road")).contains("has several playlists and none is called “Road”"))
    }

    private fun api(method: String, path: String, body: String = ""): Pair<Int, String> = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
    ).let { it.statusCode() to it.body() }
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val p = PrintStream(out, true, "UTF-8")
        return Cli.run(listOf("--url", base, "--token", token) + args, emptyMap(), p, p) { data } to out.toString("UTF-8")
    }

    @Test fun byTheApiAndTheCommandLine() {
        assertEquals(201, api("PUT", "files/Road.m3u8", m3u(1..12)).first)
        assertEquals("as before 2.6.0: a second playlist", 201, api("PUT", "files/Road.m3u8", m3u(1)).first)
        assertEquals(listOf("Road (2).csv", "Road.csv"), files())
        val seen = api("PUT", "files/new.m3u8?update=Road&preview=true", m3u(2..13))
        assertEquals(seen.second, 200, seen.first)
        assertTrue(seen.second, seen.second.contains(""""added":1,"removed":1,"same":11,"updated":false"""))
        assertEquals((1..12).toList(), songs("Road"))
        assertTrue(api("PUT", "files/new.m3u8?update=Road.csv", m3u(2..13)).second.contains(""""updated":true"""))
        assertEquals((2..13).toList(), songs("Road"))
        assertEquals(400, api("PUT", "files/new.m3u8?update=Road", "").first)
        assertEquals(409, api("PUT", "files/new.m3u8?update=Road", m3u(101..120)).first)
        assertEquals(404, api("PUT", "files/new.m3u8?update=Beach", m3u(1)).first)
        assertEquals((2..13).toList(), songs("Road"))
        assertEquals(200, api("POST", "files/Road.csv/undo").first)
        assertEquals(409, api("POST", "files/Road.csv/undo").first)
        assertEquals((1..12).toList(), songs("Road"))

        val f = File(tmp.root, "mine.m3u8").apply { writeText(m3u(3..14)) }
        cli("import", f.path, "--update", "Road", "--preview").let { assertTrue(it.second, it.first == 0 && it.second.contains("Would update Road.csv: +2 added, 2 removed, 10 the same") && it.second.contains("  + Band 14 – Song 14")) }
        assertEquals((1..12).toList(), songs("Road"))
        assertEquals(0, cli("import", f.path, "--update", "Road").first)
        assertEquals((3..14).toList(), songs("Road"))
        f.writeText(m3u(50..60))
        assertTrue(cli("import", f.path, "--update", "Road").let { it.first != 0 && it.second.contains("another playlist") })
        assertEquals(0, cli("import", f.path, "--update", "Road", "--anyway").first)
        assertEquals((50..60).toList(), songs("Road"))
        assertEquals(0, cli("files", "undo", "Road").first)
        assertEquals((3..14).toList(), songs("Road"))
    }
}
