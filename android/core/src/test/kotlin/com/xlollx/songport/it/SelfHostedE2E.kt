package com.xlollx.songport.it

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SongMarks
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.sync.PlaylistFiles
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files

/**
 * End to end against a real server, the scenarios of the "e2e-servers" workflow: a playlist file is
 * synced to the server by the file paths of songs with no tags, with the wrong tags; songs the
 * server lacks end in the Wanted list; and after its library changed (the files converted, a new
 * scan) the target playlist that lost its entries is rebuilt, as the user confirms it.
 *
 * Skipped unless the server is given (SONGPORT_IT_<SERVER>_URL, _USER, _PASS) and started with
 * SONGPORT_IT_EXTRA=1 (scripts/live_servers.sh); the last scenario also needs SONGPORT_IT_DIR, the
 * folder the server reads its music from, and ffmpeg. Navidrome and Gonic are connected as "subsonic",
 * the id the app gives them, so that the Wanted list counts them as the user's own server.
 */
@RunWith(Parameterized::class)
class SelfHostedE2E(private val server: LiveServer) : LiveServersIT.Harness() {
    companion object {
        private val NAVIDROME = LiveServer("NAVIDROME", "Navidrome", { SubsonicProvider("subsonic") }, listsIsrc = true)
        private val GONIC = LiveServer("GONIC", "Gonic", { SubsonicProvider("subsonic") }, listsIsrc = true)
        private val JELLYFIN = LiveServer("JELLYFIN", "Jellyfin", { JellyfinProvider("jellyfin") })
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun servers() = listOf(NAVIDROME, JELLYFIN, GONIC)
        private const val BULK = "Bulk/Bulk Band/Bulk Album"
    }

    private val p by lazy { connect(server).single() }
    private val dir: File? = System.getenv("SONGPORT_IT_DIR")?.takeIf { it.isNotBlank() }?.let { File(it, "media") }

    /** A playlist file as a player writes it ({dir}: where its music is), imported as the app imports a picked file. */
    private fun importFile(name: String, text: String): String {
        val root = Files.createTempDirectory("songport-e2e").toFile()
        val f = File(root, name)
        f.writeText(text.replace("{dir}", root.path))
        LocalFilesProvider.importFile(ctx, f.name, PlaylistFiles.decode(f.readBytes()))
        return runBlocking { LocalFilesProvider.playlists(ctx) }.single { it.name == f.nameWithoutExtension }.id
    }

    private fun needExtra() = assumeTrue("start the server with SONGPORT_IT_EXTRA=1", dir?.resolve("Untagged")?.isDirectory == true)

    @Test fun listsAndSearches() = runBlocking {
        val before = p.playlists(ctx)
        println("$server: ${before.size} playlists to start with")
        val pl = newPlaylist(p, "E2E $run list")
        assertTrue("created playlist listed", p.playlists(ctx).any { it.id == pl.id })
        assertEquals("fresh playlist is empty", 0, p.tracks(ctx, pl.id).size)
        val a = song(p, "Metallica", "Battery"); val b = song(p, "Daft Punk", "Digital Love")
        p.addTracks(ctx, pl.id, listOf(a, b))
        assertEquals(listOf(a.id, b.id), p.tracks(ctx, pl.id).map { it.id })
        p.removeTracks(ctx, pl.id, listOf(p.tracks(ctx, pl.id).first { it.id == a.id }))
        assertEquals(listOf(b.id), p.tracks(ctx, pl.id).map { it.id })
        // The files report where they are, for the match by path.
        assertTrue("$server gives the file path of a song", !song(p, "Metallica", "Battery").path.isNullOrBlank())
    }

    /** Stars and play counts set and read back ([SongMarks]), as the copy between servers does; the song is left as it was. */
    @Test fun starsAndPlaysAreSetAndReadBack() = runBlocking {
        val m = SongMarks.of(p)!!
        val a = song(p, "Metallica", "Battery")
        val all = m.markedSongs(ctx)
        assertEquals("$server: the whole library, each song once", all.map { it.track.id }.distinct().size, all.size)
        assertEquals(listOf("Battery"), all.filter { it.track.id == a.id }.map { it.track.title })
        val before = m.marked(ctx, a.id, album = false)
        m.markStars(ctx, a.id, 4)
        assertEquals("$server: four stars", 4, m.marked(ctx, a.id, album = false).stars)
        assertEquals("$server: the stars in the listing", 4, m.markedSongs(ctx).single { it.track.id == a.id }.stars)
        assertEquals("$server: the plays as they were", before.plays, m.marked(ctx, a.id, album = false).plays)
        val albums = m.markedAlbums(ctx)
        println("E2E: $server: ${all.size} songs, ${albums.size} albums")
        albums.firstOrNull()?.let { al ->
            m.markStars(ctx, al.track.id, 3)
            assertEquals("$server: an album's stars", 3, m.marked(ctx, al.track.id, album = true).stars)
        }
        if (m.setsPlays) {
            m.markPlays(ctx, a.id, 17)
            m.marked(ctx, a.id, album = false).let { assertEquals("$server: plays set, stars kept", 17 to 4, it.plays to it.stars) }
            val top = (p as com.xlollx.songport.providers.PlayCounts).topPlays(ctx, 5).plays
            assertTrue("$server: among the most played", top.any { it.track.id == a.id && it.plays == 17 })
        }
    }

    /** What a search for [title] answers, with the files' paths: for the log, to see why a song was or was not found. */
    private suspend fun probe(title: String) {
        val found = runCatching { p.search(ctx, Track(id = "q", title = title, artists = emptyList(), album = "", durationMs = 0)) }
        println("$server: search \"$title\" -> " + found.fold({ r -> r.joinToString { "[${it.artists.firstOrNull()} | ${it.title} | ${it.album} | ${it.path}]" } }, { "error ${it.message}" }))
    }

    /**
     * An M3U of paths: two files with no tags at all and two tagged ones; a second run does nothing.
     * Jellyfin finds all four (it reports the real path of the files). Not the untagged ones elsewhere:
     * Navidrome names them "[Unknown Artist]/[Unknown Album]/01 Hit The Lights.mp3" in its answers, whatever
     * their folders are, so the tail of the path (PathMatch) differs from the playlist file's "Untagged/Nameless
     * Album/01 Hit The Lights.mp3"; Gonic's search does not return untagged files at all.
     */
    @Test fun matchesByPath() = runBlocking {
        needExtra()
        listOf("01 Hit The Lights", "Hit The Lights", "02 Fade To Black", "Fade To Black", "Nameless Album").forEach { probe(it) }
        val m3u = "#EXTM3U\n" +
            "{dir}/music/Untagged/Nameless Album/01 Hit The Lights.mp3\n" +
            "{dir}/music/Untagged/Nameless Album/02 Fade To Black.flac\n" +
            "{dir}/music/Metallica/Master of Puppets/01 Battery.mp3\n" +
            "{dir}/music/Beyoncé/Renaissance/01 Café Noir.flac\n"
        val fileId = importFile("E2E paths $run.m3u", m3u)
        val engine = SyncEngine(ctx)
        val pre = if (p.canCreatePlaylists) null else newPlaylist(p, "E2E $run target").id
        val j = job(LocalFilesProvider, fileId, p, pre, mirror = true)
        val first = engine.run(j)
        val why = "error=${first.error} notes=${first.notes} unmatched=${first.unmatched} review=${first.reviewTracks.size}"
        assertEquals(why, null, first.error)
        // Jellyfin gives real paths; Navidrome a made-up "[Unknown Artist]/[Unknown Album]/file" one, matched by file name (23-path-fallback). Gonic does not return untagged files at all.
        val untaggedFound = server.key != "GONIC"
        val expectedAdded = if (untaggedFound) 4 else 2
        assertEquals(why, expectedAdded, first.added)
        assertEquals(why, 4 - expectedAdded, first.unmatched.size)
        val target = ctx.store.job(j.id)!!.target.playlistId!!
        if (pre == null) keep(p, target)
        val listed = p.tracks(ctx, target)
        val text = listed.map { "${it.title} ${it.path.orEmpty()}" }
        assertEquals(text.toString(), expectedAdded, listed.size)
        (listOf("Battery", "Café Noir") + if (untaggedFound) listOf("Hit The Lights", "Fade To Black") else emptyList()).forEach { w ->
            assertTrue("$server: $w in the target: $text", text.any { it.contains(w, ignoreCase = true) })
        }
        val again = engine.run(ctx.store.job(j.id)!!)
        assertEquals("second run: ${again.notes} ${again.error}", 0, again.added + again.removed)
    }

    /**
     * A file whose tags in the playlist file differ from the server's (the EXTINF line says another artist
     * and title): only observed, the log says whether the file's path alone found it.
     */
    @Test fun wrongTagsObserved() = runBlocking {
        needExtra()
        val fileId = importFile("E2E wrong tags $run.m3u", "#EXTM3U\n#EXTINF:8,Somebody Else - A Wrong Title\n{dir}/music/Metallica/Master of Puppets/01 Battery.mp3\n")
        val pre = if (p.canCreatePlaylists) null else newPlaylist(p, "E2E $run target").id
        val j = job(LocalFilesProvider, fileId, p, pre, mirror = true)
        val r = SyncEngine(ctx).run(j)
        ctx.store.job(j.id)!!.target.playlistId?.let { if (pre == null) keep(p, it) }
        println("$server: wrong tags, right path: added=${r.added} unmatched=${r.unmatched} error=${r.error}")
        assertEquals(null, r.error)
    }

    /** What the server lacks is in the Wanted list, once, until the user says they got it. */
    @Test fun wantedList() = runBlocking {
        val m3u = "#EXTM3U\n" +
            "#EXTINF:8,Metallica - Battery\nmusic/Metallica/Master of Puppets/01 Battery.mp3\n" +
            "#EXTINF:200,Nonexistent Band - Ghost Song\nmusic/Nonexistent Band/Nothing/01 Ghost Song.mp3\n" +
            "#EXTINF:200,Pretend Artist - Not On The Server\nmusic/Pretend Artist/Nothing/01 Not On The Server.mp3\n"
        val fileId = importFile("E2E wanted $run.m3u", m3u)
        val pre = if (p.canCreatePlaylists) null else newPlaylist(p, "E2E $run target").id
        val j = job(LocalFilesProvider, fileId, p, pre, mirror = true)
        val r = SyncEngine(ctx).run(j)
        val why = "error=${r.error} notes=${r.notes} unmatched=${r.unmatched}"
        assertEquals(why, null, r.error)
        assertEquals(why, 1, r.added)
        assertEquals(why, 2, r.unmatched.size)
        val target = ctx.store.job(j.id)!!.target.playlistId!!
        if (pre == null) keep(p, target)
        // The first call only learns what is already missing; the list has it all the same.
        Wanted.refresh(ctx.store)
        val wants = Wanted.list(ctx.store.data)
        assertEquals("wanted: $wants", setOf("Ghost Song", "Not On The Server"), wants.map { it.title }.toSet())
        assertEquals("wanted: $wants", listOf(j.id), wants.flatMap { it.syncs }.map { it.syncId }.distinct())
        assertEquals(1, Wanted.mark(ctx.store, listOf(wants.first { it.title == "Ghost Song" }.id), got = true))
        assertEquals(listOf("Not On The Server"), Wanted.list(ctx.store.data).map { it.title })
        assertEquals(2, Wanted.list(ctx.store.data, filter = Wanted.Filter(withGot = true)).size)
    }

    /**
     * The library changes under a synced playlist: its 24 files are converted (new files, new ids) and
     * the server scans. The target loses its entries; the run stops and says so (or repairs it at once,
     * as a server that keeps count of the lost entries lets it), the user's confirmation rebuilds it.
     */
    @Test fun libraryChangedRebuilds() = runBlocking {
        needExtra()
        val bulk = File(dir!!, BULK)
        val songs = (1..24).map { "%02d".format(it) }
        val m3u = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:3,Bulk Band - Bulk Song $it\nmusic/$BULK/$it Bulk Song $it.mp3\n" }
        val fileId = importFile("E2E bulk $run.m3u", m3u)
        val engine = SyncEngine(ctx)
        val pre = if (p.canCreatePlaylists) null else newPlaylist(p, "E2E $run target").id
        val j = job(LocalFilesProvider, fileId, p, pre, mirror = true)
        val first = engine.run(j)
        assertEquals("error=${first.error} notes=${first.notes} unmatched=${first.unmatched}", 24, first.added)
        val target = ctx.store.job(j.id)!!.target.playlistId!!
        if (pre == null) keep(p, target)
        assertEquals(24, p.tracks(ctx, target).size)
        val oldIds = p.tracks(ctx, target).map { it.id }.toSet()

        // The library changes: every file converted to FLAC next to the MP3, which goes.
        for (n in songs) {
            val mp3 = File(bulk, "$n Bulk Song $n.mp3")
            // Another album: Navidrome keeps a song's id when only its file changes (same tags), the album makes it a new one.
            ffmpeg("-i", mp3.path, "-map_metadata", "0", "-metadata", "album=Bulk Album Remastered", "-c:a", "flac", File(bulk, "$n Bulk Song $n.flac").path)
            assertTrue(mp3.delete())
        }
        val scanned = System.currentTimeMillis()
        var left = -1
        for (round in 0 until 30) {
            scan()
            delay(6_000)
            left = p.tracks(ctx, target).size
            println("$server: round $round: ${left} entries listed, last scan ${p.lastScan(ctx)}, flac found: ${runCatching { song(p, "Bulk Band", "Bulk Song 01").path }.getOrNull()}")
            if (left < 12) break
        }
        println("$server: after the scan the playlist lists $left of 24 (library scanned since $scanned: ${p.lastScan(ctx)})")
        println("$server: old ids ${oldIds.take(2)}, new id of song 1: ${song(p, "Bulk Band", "Bulk Song 01").id}")
        assertTrue("$server: the playlist keeps its entries although their files are gone ($left)", left < 12)

        var r = engine.run(ctx.store.job(j.id)!!)
        println("$server: run after the change: error=${r.error} added=${r.added} shrunkFrom=${r.targetShrunkFrom} emptied=${r.targetEmptied} notes=${r.notes}")
        if (r.error != null) {
            assertTrue("stopped for the library change, not for something else: ${r.error}", r.error!!.contains("error_target_library_changed"))
            assertEquals(24, r.targetShrunkFrom)
            assertTrue(r.targetEmptied)
            ctx.store.confirmTargetShrink(j.id)   // "Sync anyway" in the preview
            r = engine.run(ctx.store.job(j.id)!!)
            println("$server: confirmed run: error=${r.error} added=${r.added} notes=${r.notes}")
        }
        assertEquals("error=${r.error} notes=${r.notes} unmatched=${r.unmatched}", null, r.error)
        val now = p.tracks(ctx, target)
        assertEquals("rebuilt: ${names(now)}", songs.map { "Bulk Band – Bulk Song $it" }, names(now))
        assertTrue("new ids after the conversion", now.none { it.id in oldIds })
        val again = engine.run(ctx.store.job(j.id)!!)
        assertEquals("after the rebuild: ${again.notes} ${again.error}", 0, again.added + again.removed)
    }

    // ------------------------------------------------------------------ the library on disk, the server's scan

    private fun ffmpeg(vararg args: String) {
        val proc = ProcessBuilder(listOf("ffmpeg", "-nostdin", "-loglevel", "error", "-y") + args).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        assertEquals("ffmpeg ${args.toList()}: $out", 0, proc.waitFor())
    }

    private val http = HttpClient.newHttpClient()
    private fun send(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null): String {
        val b = HttpRequest.newBuilder(URI(url)).method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (k, v) -> b.header(k, v) }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString()).body()
    }

    /** Asks the server to scan its library now, as its own page's button does. */
    private fun scan() {
        val url = server.env("URL"); val user = server.env("USER"); val pass = server.env("PASS")
        if (server.key == "JELLYFIN") {
            val auth = "MediaBrowser Client=\"e2e\", Device=\"e2e\", DeviceId=\"e2e\", Version=\"1\""
            val login = send("POST", "$url/Users/AuthenticateByName", mapOf("Authorization" to auth, "Content-Type" to "application/json"), "{\"Username\":\"$user\",\"Pw\":\"$pass\"}")
            val token = Regex("\"AccessToken\":\"([^\"]+)\"").find(login)?.groupValues?.get(1)
            assertNotNull("Jellyfin login: $login", token)
            send("POST", "$url/Library/Refresh", mapOf("Authorization" to "$auth, Token=\"$token\""))
        } else {
            fun q(s: String) = URLEncoder.encode(s, "UTF-8")
            send("GET", "$url/rest/startScan?u=${q(user)}&p=${q(pass)}&v=1.16.1&c=e2e&f=json")
        }
    }
}
