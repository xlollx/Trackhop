package com.xlollx.songport.server

import com.xlollx.songport.sync.Discogs
import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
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

/** The commands of the app's features brought to Desktop and Docker in 2.2 (CliParity.kt), against a real server as on Desktop. */
class ParityCliTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var data: File
    private lateinit var env: ServerEnv

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        File(data, "csv").mkdirs()
        File(data, "csv/Road trip.csv").writeText("title,artist\nSong One,Band A\nSong Two,Band B\n")
        env.store.upsertJob(SyncJob("j1", "Road trip", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "Road trip copy")))
        env.store.upsertJob(SyncJob("j2", "Other", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "Other copy")))
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
    }

    private class Ran(val code: Int, val out: String, val err: String) {
        override fun toString() = "code $code\nout: $out\nerr: $err"
    }

    private fun cli(vararg args: String): Ran {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return Ran(code, out.toString("UTF-8").replace("\r\n", "\n"), err.toString("UTF-8").replace("\r\n", "\n"))
    }

    @Test fun matchingAndOrderFromTheCommandLine() {
        val r = cli("edit", "Road trip", "--strictness", "strict", "--studio-only", "--keep-order")
        assertEquals(r.toString(), 0, r.code)
        val job = env.store.job("j1")!!
        assertEquals(1, job.policy.strictness)
        assertTrue(job.policy.studioOnly && job.keepOrder)
        assertEquals(1, cli("edit", "Road trip", "--strictness", "very").code)
    }

    @Test fun newPlaylistSplitByPartsAndPreviewFromTheCommandLine() {
        val pv = cli("newfrom", "csv", "Road trip", "split", "--part", "A=artist:Band A", "--rest", "--preview")
        assertEquals(pv.toString(), 0, pv.code)
        assertTrue(pv.out, pv.out.contains("Before:") && pv.out.contains("  A (1 songs)") && pv.out.contains("Road trip (rest) (1 songs)"))
        assertTrue(!File(data, "csv/A.csv").exists())
        val made = cli("newfrom", "csv", "Road trip", "split", "--part", "A=artist:Band A", "--part", "B=song:Song Two", "--wait")
        assertEquals(made.toString(), 0, made.code)
        assertTrue(File(data, "csv/A.csv").readText().contains("Song One") && File(data, "csv/B.csv").readText().contains("Song Two"))
        assertEquals(0, cli("newfrom", "csv", "Road trip", "sort", "--by", "artist", "--then", "title", "--name", "Two", "--wait").code)
        assertEquals(0, cli("newfrom", "csv", "Road trip", "group", "--by", "album", "--name", "G", "--wait").code)
        assertTrue(File(data, "csv/Two.csv").isFile && File(data, "csv/G.csv").isFile)
        assertEquals(2, cli("newfrom", "csv", "Road trip", "split", "--part", "A=genre:pop").code)
    }

    @Test fun servicesAreFound() {
        assertEquals(0, cli("services", "--kind", "official").code)
        assertTrue(cli("services", "nothing-like-it").out.contains("No service matches"))
    }

    @Test fun theWeeklyUnplayableCheck() {
        assertTrue(cli("unplayable", "weekly", "on").out.contains(": on"))
        assertTrue(env.store.data.settings.unplayableCheck)
        assertTrue(cli("unplayable", "weekly", "off").out.contains(": off"))
        val now = cli("unplayable", "weekly", "now", "--wait")
        assertEquals(now.toString(), 0, now.code)
        assertTrue(cli("unplayable", "weekly").out.contains("No connected service"))
        assertEquals(2, cli("unplayable").code)
    }

    @Test fun toFixFromTheCommandLine() {
        assertTrue(cli("tofix").out.contains("Nothing to fix"))
        val missing = com.xlollx.songport.model.Track("x1", "Lost Song", listOf("Nobody"))
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "j1", "Road trip", 1_780_000_000_000, 10, unmatched = listOf(missing.toString()), unmatchedTracks = listOf(missing)))
        val shown = cli("tofix").out
        assertTrue(shown.contains("1. Nobody - Lost Song"))
        assertTrue(cli("tofix", "later", "1", "--list", code(shown)).out.contains("0 left to fix.\n  Nobody - Lost Song"))
        assertTrue(cli("tofix").out.contains("Later"))
        assertTrue(cli("tofix", "back", "all").out.contains("1 left"))
        // The code of the list before it was set aside is good again: the list is the same.
        assertTrue(cli("tofix", "ignore", "1", "--list", code(shown)).out.contains("0 left"))
        assertEquals(1, cli("tofix", "use", "7").code)
    }

    /** The code under a numbered list. */
    private fun code(shown: String) = Regex("--list ([0-9a-f]{8})").find(shown)!!.groupValues[1]

    @Test fun aNumberOfOneOrderOfToFixIsRefusedInTheOther() {
        // Two syncs to TIDAL with one to Deezer between them: by service the two of TIDAL stand together, so rows 2 and 3 change places.
        fun track(id: String, artist: String) = com.xlollx.songport.model.Track(id, "Song $id", listOf(artist))
        fun report(id: String, job: String, name: String, t: com.xlollx.songport.model.Track) =
            com.xlollx.songport.model.SyncReport(id, job, name, 1_780_000_000_000, 10, unmatched = listOf(t.toString()), unmatchedTracks = listOf(t))
        fun job(id: String, name: String, to: String) = com.xlollx.songport.model.SyncJob(id, name, com.xlollx.songport.model.PlaylistRef("spotify", id, name), com.xlollx.songport.model.PlaylistRef(to, id, name))
        env.store.upsertJob(job("ja", "A", "tidal")); env.store.upsertJob(job("jb", "B", "deezer")); env.store.upsertJob(job("jc", "C", "tidal"))
        env.store.addReport(report("ra", "ja", "A", track("1", "Zed"))); env.store.addReport(report("rb", "jb", "B", track("2", "Ann"))); env.store.addReport(report("rc", "jc", "C", track("3", "Cat")))
        val byService = cli("tofix", "--by", "service")
        assertTrue(byService.out, byService.out.contains("--by service --list "))
        val bySync = cli("tofix").out
        assertTrue(bySync + byService.out, code(bySync) != code(byService.out))
        val wrong = cli("tofix", "ignore", "2", "--list", code(byService.out))
        assertEquals(wrong.toString(), 2, wrong.code)
        assertTrue(wrong.err, wrong.err.contains("Nothing was done"))
        assertEquals(3, com.xlollx.songport.sync.ToFix.count(env.store.data))
        val named = Regex("  2\\. (.+?)  \\[").find(byService.out)!!.groupValues[1]
        val done = cli("tofix", "ignore", "2", "--by", "service", "--list", code(byService.out))
        assertTrue(done.toString(), done.out.contains("2 left to fix.\n  $named"))
        assertEquals("", done.err)
        // By its number alone it is a row of the list as it is now, told once on the error stream and never with --json.
        val bare = cli("tofix", "later", "1")
        assertEquals(bare.toString(), 0, bare.code)
        assertTrue(bare.err, bare.err.contains("--list <code>") && bare.err.trim().lines().size == 1)
        assertFalse(bare.out, bare.out.contains("--list"))
        assertEquals("", cli("--json", "tofix", "back", "1").err)
        assertEquals(2, com.xlollx.songport.sync.ToFix.count(env.store.data))
        // An assistant names them by their key.
        val api = Cli.Client("http://127.0.0.1:${server.address.port}", LocalKey.read(data)!!.second)
        fun mcp(keys: String) = Mcp.run(api, Mcp.callFor("fix_songs", kotlinx.serialization.json.Json.parseToJsonElement("""{"action":"ignore","keys":["$keys"]}""") as kotlinx.serialization.json.JsonObject))
        val key = com.xlollx.songport.sync.ToFix.items(env.store.data).first().key
        assertTrue(mcp(key).first)
        assertEquals(1, com.xlollx.songport.sync.ToFix.count(env.store.data))
    }

    /** As in 2.4.5, for the scripts and assistants that have it. */
    @Test fun toFixTakesARowsNumberAlone() {
        val songs = (1..6).map { com.xlollx.songport.model.Track("x$it", "Song $it", listOf("Nobody")) }
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "j1", "Road trip", 1_780_000_000_000, 10, unmatched = songs.map { it.toString() }, unmatchedTracks = songs))
        fun left() = com.xlollx.songport.sync.ToFix.items(env.store.data).size
        assertEquals(0, cli("tofix", "later", "2").code)
        assertEquals(0, cli("tofix", "back", "1").code)
        assertEquals(0, cli("tofix", "ignore", "1", "2").code)
        assertEquals(4, left())
        assertEquals(1, cli("tofix", "ignore", "5").code)
        val api = Cli.Client("http://127.0.0.1:${server.address.port}", LocalKey.read(data)!!.second)
        fun mcp(rows: String) = Mcp.run(api, Mcp.callFor("fix_songs", kotlinx.serialization.json.Json.parseToJsonElement("""{"action":"ignore","rows":$rows}""") as kotlinx.serialization.json.JsonObject))
        assertTrue(mcp("\"1, 2\"").first)
        assertTrue(mcp("1").first)
        assertEquals(1, left())
        assertTrue(mcp("\"all\"").first)
        assertEquals(0, left())
    }

    @Test fun songsPutTogetherByThemselvesAreListedAndUndone() {
        assertTrue(cli("parts").out.contains("No song"))
        val key = "spotify:sx>deezer"
        val tracks = listOf(com.xlollx.songport.sync.SongPart("d8", "Lantern Street", "Marrowbrook"), com.xlollx.songport.sync.SongPart("d9", "Copper Rain", "Marrowbrook"))
        env.store.recordDecisions(mapOf(key to com.xlollx.songport.sync.ReviewDecision(com.xlollx.songport.sync.DecisionKind.MATCH, "d8", 1, tracks = tracks)))
        env.store.appliedOffers(mapOf(key to com.xlollx.songport.sync.PartsOffer(com.xlollx.songport.sync.SongPart("sx", "Lantern Street / Copper Rain", "Marrowbrook"), tracks, listOf(1, 2), 1)), 1_700_000_000_000)
        val shown = cli("parts")
        assertTrue(shown.out, "1. Marrowbrook - Lantern Street / Copper Rain = Lantern Street + Copper Rain on deezer" in shown.out)
        assertTrue(cli("parts", "undo", "3").code != 0)
        val undone = cli("parts", "undo", "1")
        assertTrue(undone.toString(), undone.code == 0 && "Tracks taken out: 0" in undone.out)
        assertTrue(cli("parts").out.contains("No song")); assertTrue(env.store.data.partsOffers.getValue(key).refused)
        assertTrue("list_song_parts" in Mcp.toolNames && "undo_song_parts" in Mcp.toolNames)
    }

    @Test fun savedMatchesExportAsCsv() {
        env.store.update { it.copy(matchCache = mapOf("spotify:s2>deezer" to "d2"), ignoredTracks = setOf("spotify:s1>deezer")) }
        val shown = cli("export-matches")
        assertEquals(shown.toString(), 0, shown.code)
        assertTrue(shown.out, shown.out.startsWith("kind,source_service,source_id,") && shown.out.contains("s2") && shown.out.contains("ignored"))
        val only = cli("export-matches", "--kind", "ignored", "--to", "deezer")
        assertTrue(only.out, only.out.contains("s1") && !only.out.contains("s2"))
        val file = java.io.File(tmp.root, "matches.csv")
        assertTrue(cli("export-matches", file.path, "--search", "none-such").out.contains("Saved"))
        assertEquals(1, file.readLines().size)
        assertEquals(1, cli("export-matches", "--kind", "frob").code)
        assertTrue("export_saved_matches" in Mcp.toolNames)
    }

    @Test fun profilesForSyncsFromTheCommandLineAndForAssistants() {
        cli("sync-profiles").let { assertTrue(it.toString(), it.out.contains("No profile yet")) }
        val made = cli("sync-profiles", "add", "Night", "runs", "--every", "1440", "--at", "3:30", "--changes", "mirror", "--strictness", "strict", "--studio-only")
        assertEquals(made.toString(), 0, made.code)
        assertTrue(made.out, made.out.contains("Night runs") && made.out.contains("can remove songs") && made.out.contains("at: 03:30"))
        val dry = cli("sync-profiles", "apply", "Night runs", "Road trip", "Other", "--dry-run")
        assertTrue(dry.toString(), dry.out.contains("2 of 2 syncs would change") && dry.out.contains("Would start to remove songs: Road trip, Other"))
        assertEquals(0, env.store.job("j1")!!.policy.strictness)
        val done = cli("sync-profiles", "apply", "Night runs", "Road trip")
        assertTrue(done.toString(), done.out.contains("1 of 1 syncs changed") && done.out.contains("--allow-removals"))
        assertTrue(env.store.job("j1")!!.policy.studioOnly); assertEquals("03:30", env.store.job("j1")!!.at); assertFalse(env.store.job("j1")!!.mirrorRemovals)
        cli("sync-profiles", "apply", "Night runs", "Road trip", "--allow-removals")
        assertTrue(env.store.job("j1")!!.mirrorRemovals); assertFalse(env.store.job("j2")!!.mirrorRemovals)
        val less = cli("sync-profiles", "edit", "Night runs", "--leave", "timing,changes", "--name", "Strict", "--no-studio-only")
        assertTrue(less.toString(), less.out.contains("Strict") && !less.out.contains("can remove") && less.out.contains("studioOnly: false"))
        assertEquals(0, cli("sync-profiles", "add", "Copy", "--from-sync", "Road trip").code)
        assertEquals(com.xlollx.songport.sync.ProfileChanges.MIRROR, env.store.data.settings.syncProfiles.last().changes)
        val fresh = cli("new", "csv", "Road trip", "csv", "--name", "Fresh", "--profile", "copy")
        assertTrue(fresh.toString(), fresh.code == 0 && fresh.out.contains("--allow-removals"))
        assertTrue(env.store.data.jobs.single { it.name == "Fresh" }.let { it.policy.studioOnly && !it.mirrorRemovals })
        assertTrue(cli("sync-profiles", "rm", "Copy").out.contains("Deleted"))
        assertEquals(2, cli("sync-profiles", "apply", "Strict").code)
        // The same, for an assistant.
        val token = Api.newToken(env)
        fun tool(name: String, args: String) = Mcp.handleAny("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$args}}""", "test") { Cli.Client("http://127.0.0.1:${server.address.port}", token) }.toString()
        assertTrue(tool("save_sync_profile", """{"name":"By AI","changes":"mirror","keep_order":false,"same_album":true}""").contains("By AI"))
        assertTrue(tool("list_sync_profiles", "{}").contains("By AI"))
        val said = tool("apply_sync_profile", """{"profile":"By AI","syncs":["Other"]}""")
        assertTrue(said, said.contains("removals")); assertTrue(env.store.job("j2")!!.policy.sameAlbum); assertFalse(env.store.job("j2")!!.mirrorRemovals)
        tool("apply_sync_profile", """{"profile":"By AI","syncs":["Other"],"allow_removals":true}"""); assertTrue(env.store.job("j2")!!.mirrorRemovals)
        tool("delete_sync_profile", """{"profile":"By AI"}"""); assertEquals(1, env.store.data.settings.syncProfiles.size)
    }

    @Test fun savedSchedulesAndSeveralSyncsAtOnce() {
        val made = cli("schedules", "add", "Mornings", "--every", "1440", "--at", "7:30")
        assertEquals(made.toString(), 0, made.code)
        assertTrue(made.out, made.out.contains("Mornings") && made.out.contains("07:30"))
        assertEquals(0, cli("edit", "Road trip", "--use-schedule", "mornings").code)
        val id = env.store.data.settings.savedSchedules.single().id
        assertEquals(id, env.store.job("j1")!!.scheduleId)
        assertEquals("07:30", env.store.job("j1")!!.at)
        // Changed: the sync follows.
        cli("schedules", "edit", "Mornings", "--at", "08:15")
        assertEquals("08:15", env.store.job("j1")!!.at)
        val many = cli("edit-many", "Road trip", "Other", "--every", "360", "--label", "teal")
        assertEquals(many.toString(), 0, many.code)
        assertTrue(many.out.contains("2 syncs changed"))
        assertEquals(listOf(360, 360), listOf("j1", "j2").map { env.store.job(it)!!.everyMinutes })
        assertEquals(null, env.store.job("j1")!!.scheduleId)
        assertEquals("teal", env.store.job("j2")!!.label)
        assertTrue(cli("schedules", "rm", "Mornings").out.contains("Deleted"))
        assertTrue(cli("schedules").out.contains("No saved schedule"))
        assertEquals(2, cli("edit-many", "Road trip").code)
        // #80: stars for several syncs at once; only a playlist file towards a server that takes them is changed.
        val navi = com.xlollx.songport.providers.SubsonicProvider()
        com.xlollx.songport.providers.Providers.testDoubles = listOf(LocalFilesProvider, navi)
        try {
            env.store.upsertJob(SyncJob("j3", "Stars", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(navi.id, "p", "Stars")))
            assertEquals(0, cli("edit-many", "Road trip", "Stars", "--ratings", "all").code)
            assertTrue(env.store.job("j3")!!.let { it.copyRatings && it.copyComputedRatings })
            assertFalse(env.store.job("j1")!!.copyRatings)
            assertEquals(0, cli("edit-many", "Stars", "--ratings", "own").code)
            assertTrue(env.store.job("j3")!!.let { it.copyRatings && !it.copyComputedRatings })
            assertEquals(0, cli("edit-many", "Stars", "--ratings", "off").code)
            assertFalse(env.store.job("j3")!!.copyRatings)
            assertTrue(cli("edit-many", "Stars", "--ratings", "some").code != 0)
            // Order, "renews itself" and the matching rules, each on its own; only the syncs that offer one change.
            env.store.upsertJob(env.store.job("j3")!!.copy(mirrorRemovals = true))
            cli("edit-many", "Road trip", "Stars", "--keep-order", "--follows", "--strictness", "strict", "--explicit", "clean", "--same-album", "--studio-only", "--artist-names-differ").let { assertEquals(it.toString(), 0, it.code) }
            env.store.job("j3")!!.let { assertTrue(it.keepOrder && it.followsChanges); assertEquals(com.xlollx.songport.model.MatchPolicy(1, -1, true, true, true), it.policy) }
            assertFalse(env.store.job("j1")!!.keepOrder)
            assertEquals(com.xlollx.songport.model.MatchPolicy(1, -1, true, true, true), env.store.job("j1")!!.policy)
            assertEquals(0, cli("edit-many", "Stars", "--no-keep-order", "--strictness", "loose").code)
            env.store.job("j3")!!.let { assertFalse(it.keepOrder); assertTrue(it.followsChanges); assertEquals(-1, it.policy.strictness); assertTrue(it.policy.studioOnly) }
            assertTrue(cli("edit-many", "Stars", "--keep-order", "--no-keep-order").code != 0)
            assertTrue(cli("edit-many", "Stars", "--strictness", "fierce").code != 0)
        } finally { com.xlollx.songport.providers.Providers.testDoubles = emptyList() }
    }

    @Test fun myRecordsRemoveOnlyDoesItWithYesAndOnlyTheCopyNamed() {
        // A 1.18 feature: behind the release switch.
        Features.v2 = true
        try { myRecordsRemoveBody() } finally { Features.v2 = Features.START }
    }

    private fun myRecordsRemoveBody() {
        com.xlollx.songport.sync.Records.saveToken(env, "TOKEN")
        Discogs.keep(env, Discogs.Collection("tester", listOf(
            Discogs.Item(1810187, "Kid A", "Radiohead", 2000, instance = 11, folder = 1),
            Discogs.Item(28461, "Mezzanine", "Massive Attack", 1998, instance = 12, folder = 1),
            Discogs.Item(28461, "Mezzanine", "Massive Attack", 1998, instance = 13, folder = 1),
        ), at = System.currentTimeMillis()))
        // Without --yes: what it would do, and nothing done.
        val dry = cli("my-records", "remove", "collection", "1810187")
        assertEquals(dry.toString(), 2, dry.code)
        assertTrue(dry.toString(), dry.out.contains("Would remove 1") && dry.out.contains("Kid A") && dry.out.contains("Nothing was removed"))
        // A record held twice: the copy must be named.
        val twice = cli("my-records", "remove", "collection", "28461", "--yes")
        assertEquals(twice.toString(), 2, twice.code)
        assertTrue(twice.toString(), twice.err.contains("28461:12") && twice.err.contains("28461:13"))
        // Not in the list: failure, nothing sent.
        assertEquals(1, cli("my-records", "remove", "collection", "5", "--yes").code)
        assertEquals(2, cli("my-records", "remove", "shelf", "5").code)
        assertTrue(cli("my-records").out.contains("28461:13"))
    }
}
