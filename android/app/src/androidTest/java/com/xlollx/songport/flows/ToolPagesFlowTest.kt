package com.xlollx.songport.flows

import com.xlollx.songport.ui.VenuesKept
import com.xlollx.songport.ui.MyRecordsKept
import com.xlollx.songport.ui.RECORD_SEARCH_TAG
import com.xlollx.songport.ui.RecordsKept
import com.xlollx.songport.ui.DiaryKept
import com.xlollx.songport.ui.ConcertsKept
import com.xlollx.songport.sync.Venues
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import com.xlollx.songport.sync.Concerts
import com.xlollx.songport.sync.ConcertDiary
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.sync.LrcLib
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.LyricsSong
import com.xlollx.songport.sync.ServerLocks
import com.xlollx.songport.sync.Setlists
import com.xlollx.songport.ui.AiDraft
import com.xlollx.songport.ui.SetlistsKept
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The tools' own pages (Remove duplicates, Export, Recent transfers, Setlists, the generator, New playlist from…, MusicBrainz
 * tags, Synced lyrics, My server, File playlists): each does what it did whatever its look, and is kept as a picture in light,
 * dark and at 200% text (ui-out/failures/preview-tools-*.png).
 */
@RunWith(AndroidJUnit4::class)
class ToolPagesFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)

    @Before fun nothingKept() = instr.runOnMainSync { clear() }

    @After fun phoneBack() {
        shell("wm density reset"); shell("settings put system font_scale 1.0")
        instr.runOnMainSync { clear() }
        ServerLocks.clear(env)
        assertEquals("", broken.joinToString("\n"))
    }

    private fun clear() {
        SetlistsKept.run { pick = null; result = null; open = null; sendFor = null; sent = null; artists = null; browsed = null; stopped = null }
        AiDraft.run { prompt = ""; seeds = ""; name = ""; mixArtists = ""; keyless = null }
    }

    private fun narrow() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
    }

    /** The service the tools work on: the first that is connected. */
    private fun only(vararg ids: String) {
        FakeWorld.connected.clear(); FakeWorld.connected += ids
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = ids.toList(), connectorsInit = true) } }
    }

    private fun mode(mode: String) = instr.runOnMainSync { store.updateSettings { it.copy(themeMode = mode) } }

    private fun openTool(title: Int) {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(title))
    }

    private fun down() {
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.15f) }
        compose.waitForIdle()
    }

    /** Words the largest text broke over two lines, on any page a test opened. */
    private val broken = ArrayList<String>()

    /** The page [reach] comes to, as pictures: light, dark, and light at 200% text. [long]: its lower part too. */
    private fun pictures(name: String, long: Boolean = false, reach: () -> Unit) {
        narrow(); mode("LIGHT"); reach(); snapshot("tools-$name")
        mode("DARK"); compose.waitForIdle(); Thread.sleep(600); snapshot("tools-$name-dark")
        mode("LIGHT")
        if (long) { down(); Thread.sleep(600); snapshot("tools-$name-end") }
        shell("settings put system font_scale 2.0")
        reach(); Thread.sleep(300); snapshot("tools-$name-big"); broken += brokenWords(name)
        shell("settings put system font_scale 1.0")
    }

    private fun pick(playlist: String) {
        waitText(s(R.string.editor_choose_playlist))
        click(s(R.string.editor_choose_playlist))
        waitText(playlist)
        click(playlist)
        waitGone(s(R.string.editor_choose_playlist))
    }

    @Test
    fun theDuplicatesAreShownThenTakenOut() {
        val twice = FakeWorld.songs("spotify", 0 until 6)
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist("6GymDoublesFakeList0006", "Gym", (twice + twice.take(3).map { it.copy(id = it.id + "b") } + twice[1].copy(id = "third")).toMutableList())
        pictures("dedupe-start") { openTool(R.string.tools_dedupe_title); waitText(s(R.string.editor_choose_playlist)) }
        pictures("dedupe") {
            openTool(R.string.tools_dedupe_title)
            pick("Gym")
            click(s(R.string.tools_dedupe_scan))
            waitText(s(R.string.tools_dedupe_remove, 4))
            waitText("Hail to the King", substring = true)
        }
        openTool(R.string.tools_dedupe_title)
        pick("Gym")
        click(s(R.string.tools_dedupe_scan))
        waitText(s(R.string.tools_dedupe_remove, 4))
        click(s(R.string.tools_dedupe_remove, 4))
        waitFor("the copies gone") { FakeWorld.playlist("spotify", "Gym")!!.tracks.size == 6 }
        waitText(s(R.string.tools_dedupe_done, 4))
        // Looked at again: none. The button rests until the line of the removal has gone.
        waitFor("the button to look again") { compose.onAllNodes(hasText(s(R.string.tools_dedupe_scan)) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        click(s(R.string.tools_dedupe_scan))
        waitText(s(R.string.tools_dedupe_none))
        snapshot("tools-dedupe-none")
    }

    @Test
    fun aPlaylistIsExportedInAnyFormat() = pictures("export") {
        openTool(R.string.tools_export_title)
        pick("Road Trip")
        click(s(R.string.tools_export_save))
        waitText(s(R.string.export_format, "XSPF"))
        clickAway()
        waitGone(s(R.string.export_format, "XSPF"))
    }

    private fun clickAway() { shell("input keyevent 4"); compose.waitForIdle() }

    @Test
    fun theRecentTransfersSayHowTheyWentAndGo() {
        val now = System.currentTimeMillis()
        fun transfer(id: String, name: String, to: String, ago: Long, report: Boolean = true) = SyncJob(
            id, name, PlaylistRef(LocalFilesProvider.id, "f-$id", name), PlaylistRef(to, "t-$id", name), lastReportId = if (report) "r-$id" else null, oneOff = true, createdEpoch = now - ago,
        )
        val gone = listOf(FakeWorld.song("spotify", 5), FakeWorld.song("spotify", 6))
        instr.runOnMainSync {
            store.update { d ->
                d.copy(
                    jobs = listOf(
                        transfer("a", "Metallica, Milan 2026-06-12", "spotify", 60_000L * 5), transfer("b", "Iron Maiden · Legacy of the Beast Tour · Stadio Olimpico, Rome 2026-05-30", "deezer", 3_600_000L * 5),
                        transfer("c", "Slipknot, Berlin 2026-06-01", "deezer", 3_600_000L * 30, report = false),
                    ),
                    reports = listOf(
                        SyncReport(id = "r-a", jobId = "a", jobName = "a", startedEpoch = now, durationMs = 1, sourceCount = 18, added = 18),
                        SyncReport(id = "r-b", jobId = "b", jobName = "b", startedEpoch = now, durationMs = 1, sourceCount = 16, added = 11, unmatched = gone.map { it.toString() }, unmatchedTracks = gone, reviewTracks = listOf(MatchReview(FakeWorld.song("spotify", 1), FakeWorld.song("deezer", 1), 0.8))),
                    ),
                )
            }
        }
        pictures("recent") {
            openTool(R.string.recent_transfers_title)
            waitText("Metallica, Milan 2026-06-12")
            waitText(s(R.string.setlists_summary, 18, 0, 0))
            waitText(s(R.string.review_now, 3))
        }
        openTool(R.string.recent_transfers_title)
        waitText("Metallica, Milan 2026-06-12")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.delete))).onFirst(), "Delete")
        waitFor("the newest gone") { store.data.jobs.map { it.id } == listOf("b", "c") }
        waitGone("Metallica, Milan 2026-06-12")
    }

    @Test
    fun aConcertsSongsAreReadAndSent() {
        fun set(id: String, artist: String, date: String, venue: String, city: String, tour: String, vararg songs: Setlists.Song) = Setlists.Setlist(id, artist, date, venue, city, "IT", tour, "https://www.setlist.fm/setlist/$id.html", songs.toList())
        val songs = arrayOf(
            Setlists.Song("The Ecstasy of Gold", tape = true), Setlists.Song("Creeping Death"), Setlists.Song("Harvester of Sorrow"), Setlists.Song("Whiskey in the Jar", by = "Thin Lizzy"),
            Setlists.Song("Nothing Else Matters"), Setlists.Song("One", encore = 1), Setlists.Song("Enter Sandman", encore = 1),
        )
        val found = Setlists.Result(
            listOf(
                Setlists.ArtistSetlists("Metallica", listOf(set("aa11", "Metallica", "2026-06-12", "San Siro", "Milan", "M72 World Tour", *songs), set("aa12", "Metallica", "2026-06-10", "Olympiastadion", "Munich", "M72 World Tour", *songs.drop(1).toTypedArray()))),
                Setlists.ArtistSetlists("Iron Maiden", listOf(set("bb11", "Iron Maiden", "2026-05-30", "Stadio Olimpico", "Rome", "", *songs.take(4).toTypedArray()))),
                Setlists.ArtistSetlists("Judas Priest", emptyList()),
            ), total = 3, hasKey = true, ownKey = true, quotaHit = false, keyRefused = false,
        )
        pictures("setlists", long = true) {
            // The page empties what an other playlist found: the find is put there once it stands.
            instr.runOnMainSync { SetlistsKept.result = null; SetlistsKept.open = null; SetlistsKept.sendFor = null }
            launch(tabIntent(MainActivity.TAB_DISCOVER))
            waitListed(s(R.string.discover_setlists_title))
            click(s(R.string.discover_setlists_title))
            waitText(s(R.string.setlists_intro))
            snapshot("tools-setlists-start")
            instr.runOnMainSync { SetlistsKept.result = found }
            waitText("San Siro · Milan")
            click("San Siro · Milan", substring = true)
            waitText("Creeping Death", substring = true)
            waitText("Whiskey in the Jar", substring = true)
        }
        click(s(R.string.setlists_make))
        waitText(s(R.string.setlists_make_go))
    }

    @Test
    fun theGeneratorIsFilledIn() {
        pictures("ai", long = true) {
            instr.runOnMainSync { AiDraft.keyless = true }
            openTool(R.string.ai_title)
            waitText(s(R.string.lb_mode_keyless))
            waitText(s(R.string.lb_seed_artists))
        }
        click(s(R.string.lb_mode_ai))
        waitText(s(R.string.ai_setup))
        snapshot("tools-ai-own")
    }

    @Test
    fun newPlaylistsFromOthers() {
        pictures("make") { openTool(R.string.tools_make_title); pick("Road Trip"); waitText(s(R.string.tools_make_run)) }
        openTool(R.string.tools_make_title)
        pick("Road Trip")
        click(s(R.string.tools_make_split))
        waitText(s(R.string.tools_make_split_artist_desc))
        click(s(R.string.tools_make_split_artist_desc), substring = true)
        waitText(s(R.string.tools_make_pick_artists))
        snapshot("tools-make-split")
        down(); Thread.sleep(500); snapshot("tools-make-split-2")
        down(); Thread.sleep(500); snapshot("tools-make-split-3")
        click(s(R.string.tools_make_sort))
        waitText(s(R.string.tools_make_then))
        click(s(R.string.tools_make_preview))
        waitText(s(R.string.tools_make_after))
        waitText("Chop Suey!", substring = true)
        snapshot("tools-make-sort")
        val before = FakeWorld.playlists.getValue("spotify").size
        click(s(R.string.tools_make_run))
        waitFor("the sorted copy made") { FakeWorld.playlists.getValue("spotify").size == before + 1 }
    }

    /** Jellyfin's own songs: some with tags, one with lyrics. */
    private fun library() {
        val songs = (0 until 9).map { FakeWorld.song("jellyfin", it) }
        FakeWorld.library = songs.mapIndexed { i, t -> LyricsSong(if (i % 3 == 0) t.copy(mbids = listOf("mb-$i")) else t, hasLyrics = i == 0) }
        only("jellyfin")
    }

    @Test
    fun theSongsWithoutTagsAreListed() {
        library()
        pictures("mbtags") {
            openTool(R.string.tools_mbtags_title)
            click(s(R.string.tools_mbtags_scan))
            waitText("Hail to the King", substring = true)
        }
        FakeWorld.library = FakeWorld.library!!.filter { it.track.mbids.isNotEmpty() }
        click(s(R.string.tools_mbtags_scan))
        waitText(s(R.string.tools_mbtags_all, 3))
    }

    @Test
    fun theSongsWithoutLyricsAreListedAndLookedUp() {
        library()
        pictures("lyrics") {
            openTool(R.string.tools_lyrics_title)
            waitText(s(R.string.tools_lyrics_privacy))
            click(s(R.string.tools_mbtags_scan))
            waitText("Hail to the King", substring = true)
            waitText(s(R.string.tools_lyrics_lookup))
        }
        // An archive that does not answer: said once, and the list stays with its button.
        click(s(R.string.tools_lyrics_lookup))
        waitText("LRCLIB is not answering", substring = true, ms = 60_000)
        // One that has some of them: what was found, song by song.
        val real = LrcLib.api
        val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        try {
            thread(isDaemon = true, name = "fake-lyrics") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { c -> thread(isDaemon = true) { runCatching { c.use(::lyrics) } } } }
            Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
            LrcLib.api = "http://127.0.0.1:${socket.localPort}"
            waitNode("the button again", hasText(s(R.string.tools_lyrics_lookup)) and isEnabled())
            click(s(R.string.tools_lyrics_lookup))
            waitText(s(R.string.tools_lyrics_found, 2, 1, 5), ms = 90_000)
            snapshot("tools-lyrics-found")
            mode("DARK"); compose.waitForIdle(); Thread.sleep(600); snapshot("tools-lyrics-found-dark")
        } finally { LrcLib.api = real; socket.close() }
    }

    /** LRCLIB's answers: two songs with synced lyrics, one with plain ones, none for the rest. */
    private fun lyrics(s: Socket) {
        val asked = s.getInputStream().bufferedReader().let { r -> r.readLine().orEmpty().also { while (!r.readLine().isNullOrEmpty()) Unit } }
        val out = when {
            "/api/get" !in asked -> "[]"
            "Hail" in asked || "Numb" in asked -> """{"instrumental":false,"syncedLyrics":"[00:01.00] A line","plainLyrics":"A line"}"""
            "Chop" in asked -> """{"instrumental":false,"plainLyrics":"A line"}"""
            else -> null
        }
        val bytes = (out ?: "{}").toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 ${if (out == null) "404 Not Found" else "200 OK"}\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
    }

    /** The pages of a playlist's artists (Discover), each with what it would have read: the tests have no network. */
    @Test
    fun theArtistsPagesShowWhatTheyFound() {
        val milan = Concerts.Event("Metallica", "M72 World Tour", "2027-06-12", "20:30", "Milan", "San Siro", "IT", "https://example.org/1", Concerts.Source.TICKETMASTER)
        val rome = Concerts.Event("Iron Maiden", "Legacy of the Beast", "2027-06-20", null, "Rome", "Stadio Olimpico, a venue with a long name", "IT", "https://example.org/2", Concerts.Source.MUSICBRAINZ)
        fun openPage(tile: Int, tab: Int? = null) { launch(tabIntent(MainActivity.TAB_DISCOVER)); waitDiscover(); clickTile(s(tile)); if (tab != null) click(s(tab)) }
        val club = Venues.Venue("mb:1", "Alcatraz", "Milan", "IT")
        try {
            instr.runOnMainSync {
                ConcertsKept.work.show("p", Concerts.Result("IT", listOf(
                    Concerts.ArtistDates("Metallica", listOf(milan, milan.copy(date = "2027-06-14", time = null)), emptyList()), Concerts.ArtistDates("Iron Maiden", listOf(rome), emptyList()),
                    Concerts.ArtistDates("Judas Priest", emptyList(), listOf(Concerts.Link("Ticketmaster", "https://example.org/3"))),
                ), 3, ticketmaster = true, ownKey = true, quotaHit = false, keyRefused = false))
                RecordsKept.work.show("p", Records.Result(listOf(Records.ArtistRecords("Metallica", listOf(
                    Records.Record("Master of Puppets", 1986, listOf(Records.Format.VINYL, Records.Format.CD), "https://example.org/4", 1, forSale = 12, lowestPrice = 18.5, currency = "EUR"),
                    Records.Record("A Record with a Very Long Name, Remastered and Expanded for Its Anniversary", 2017, listOf(Records.Format.CASSETTE), "https://example.org/5", 2),
                ), emptyList(), listOf(Records.Search("eBay", "https://example.org/6")), "https://example.org/7", merch = emptyList(), shopRecords = emptyList())), 1, token = false, tokenRefused = false, slowedDown = false, currency = "EUR", at = System.currentTimeMillis()))
                store.updateSettings { it.copy(followedVenues = listOf(club), concertCity = "") }
            }
            pictures("concerts", long = true) { openPage(R.string.discover_concerts_title); waitText("San Siro", substring = true) }
            pictures("records", long = true) { openPage(R.string.discover_records_title); waitText("Master of Puppets") }
            // As the page asks for them: the venues, the city, the country.
            Concerts.saveCountry(env, "IT")
            instr.runOnMainSync { VenuesKept.upcoming.show("mb:1||IT", Venues.Upcoming(listOf(Venues.Night(milan.copy(venue = "Alcatraz"), club), Venues.Night(rome, null)), 0, true)) }
            pictures("venues") {
                openPage(R.string.discover_concerts_title, R.string.venues_tab)
                waitText("Iron Maiden")
            }
            Setlists.saveKey(env, "KEY")
            ConcertDiary.saveUser(env, "tester")
            val songs = listOf(Setlists.Song("One"), Setlists.Song("Battery"))
            ConcertDiary.keep(env, ConcertDiary.Diary("tester", listOf(
                Setlists.Setlist("63de4613", "Metallica", "2026-07-12", "Ippodromo SNAI San Siro", "Milan", songs = songs), Setlists.Setlist("1bd6f9c4", "Metallica", "2025-06-08", "Visarno Arena", "Florence", songs = songs),
            ), System.currentTimeMillis()))
            pictures("diary") { openPage(R.string.discover_concerts_title, R.string.diary_tab_attended); waitText(s(R.string.diary_top_artist, "Metallica", 2)) }
        } finally {
            instr.runOnMainSync { ConcertsKept.work.clear(); RecordsKept.work.clear(); VenuesKept.upcoming.clear(); DiaryKept.work.clear() }
            ConcertDiary.saveUser(env, ""); Setlists.saveKey(env, "")
        }
    }

    /** My records with a collection and a wantlist read before: Discogs cannot be reached here. */
    @Test
    fun myRecordsShowTheCollectionAndTheWantlist() {
        val long = "A Record with a Very Long Name, Remastered and Expanded for Its Anniversary"
        val owned = listOf(Discogs.Item(1, "Kid A", "Radiohead", 2000, instance = 11, folder = 1), Discogs.Item(2, "Mezzanine", "Massive Attack", 1998, instance = 12, folder = 1), Discogs.Item(3, long, "A Small Orchestra", 2017, instance = 13, folder = 1), Discogs.Item(4, "Dummy", "Portishead", 1994, instance = 14, folder = 1))
        val found = listOf(Discogs.Item(77, "Amnesiac", "Radiohead", 2001, formats = listOf("Vinyl")), Discogs.Item(1, "Kid A", "Radiohead", 2000, formats = listOf("CD")))
        Records.saveToken(env, "TOKEN")
        Discogs.keep(env, Discogs.Collection("tester", owned, Discogs.Value("€40.10", median = "€61.00", maximum = "€96.50"), at = System.currentTimeMillis()))
        Discogs.keep(env, Discogs.Wantlist("tester", listOf(Discogs.Item(5, "Homogenic", "Björk", 1997), Discogs.Item(6, long, "A Small Orchestra", 2017)), markets = mapOf("5" to Discogs.Market(12, 18.5, "EUR")), at = System.currentTimeMillis()))
        fun openPage(tab: Int) { launch(tabIntent(MainActivity.TAB_DISCOVER)); waitDiscover(); clickTile(s(R.string.discover_myrecords_title)); click(s(tab)) }
        try {
            pictures("myrecords", long = true) { openPage(R.string.myrecords_tab_collection); waitText("Kid A") }
            pictures("wantlist", long = true) { openPage(R.string.myrecords_tab_wantlist); waitText("Homogenic · Björk") }
            pictures("myrecords-search") {
                openPage(R.string.myrecords_tab_collection)
                compose.onNode(hasTestTag(RECORD_SEARCH_TAG)).performTextReplacement("radiohead")
                compose.runOnUiThread { MyRecordsKept.search.show("radiohead", found) }
                waitText("Amnesiac · Radiohead")
            }
        } finally {
            instr.runOnMainSync { MyRecordsKept.collection.clear(); MyRecordsKept.wants.clear(); MyRecordsKept.search.clear() }
            Records.saveToken(env, "")
        }
    }

    @Test
    fun theServersSyncsRunFromHere() {
        val asked = CopyOnWriteArrayList<String>()
        val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        try {
            thread(isDaemon = true, name = "fake-trackhop") { while (!socket.isClosed) runCatching { socket.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use { serve(it, asked) } } } } }
            Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
            ServerLocks.save(env, ServerLocks.Config("http://127.0.0.1:${socket.localPort}", "a-token"))
            pictures("server") {
                openTool(R.string.server_title)
                waitText("Metal, the long way round, everything since 1970 in one list")
                waitText(s(R.string.review_now, 6))
            }
            clickDesc(s(R.string.run_now))
            waitFor("the run asked for") { asked.any { it.startsWith("POST") && it.endsWith("/syncs/one/run") } }
        } finally { socket.close() }
    }

    private fun serve(s: Socket, asked: MutableList<String>) {
        val input = s.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) append(c.toChar()) } }
        val (method, target) = line().split(' ').let { it[0] to it.getOrElse(1) { "" } }
        while (line().isNotEmpty()) Unit
        asked += "$method $target"
        val at = System.currentTimeMillis() - 3_600_000
        fun sync(id: String, name: String, from: String, to: String, rest: String) =
            """{"id":"$id","name":"$name","source":{"service":"spotify","serviceName":"Spotify","playlist":"$from"},"target":{"service":"jellyfin","serviceName":"Jellyfin","playlist":"$to"},$rest}"""
        val out = if (target.endsWith("/syncs")) listOf(
            sync("one", "Metal, the long way round, everything since 1970 in one list", "Metal since 1970", "Metal", """"timing":"Every 6 hours","enabled":true,"running":false,"lastRun":$at,"lastResult":{"id":"r1","started":$at,"ok":true,"added":12,"removed":1,"notFound":4,"toCheck":2,"rejected":0}"""),
            sync("two", "Chill Evening", "Chill Evening", "Chill", """"timing":"Every day at 07:30","enabled":true,"running":true"""),
            sync("three", "Workout", "Workout", "Workout", """"timing":"Every hour","enabled":true,"running":false,"lastRun":$at,"lastResult":{"id":"r3","started":$at,"ok":false,"error":"Jellyfin does not answer","added":0,"removed":0,"notFound":0,"toCheck":0,"rejected":0}"""),
            sync("four", "Old songs", "Old Favourites", "Old", """"timing":"By hand","enabled":false,"running":false"""),
        ).joinToString(",", "[", "]") else "{}"
        val bytes = out.toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(bytes); flush() }
    }

    @Test
    fun theFilesCardSaysWhatIsThere() {
        pictures("files-empty") { openTool(R.string.files_title); waitText(s(R.string.csv_empty)); waitText(s(R.string.paste_list)) }
        LocalFilesProvider.importTracks(env, "Road Trip", FakeWorld.songs("spotify", 0 until 8))
        LocalFilesProvider.importTracks(env, "Chill Evening", FakeWorld.songs("spotify", 8 until 13))
        pictures("files") { openTool(R.string.files_title); waitText(s(R.string.files_summary, 2, 13)); waitText(s(R.string.csv_import)) }
        click(s(R.string.paste_list))
        waitNode("the list's field", hasSetTextAction())
        clickAway()
        click(s(R.string.files_manage))
        waitText("Chill Evening")
        assertEquals(2, compose.onAllNodes(hasText("Road Trip") or hasText("Chill Evening")).fetchSemanticsNodes().size)
        assertTrue(exists("Road Trip"))
    }
}
