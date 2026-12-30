package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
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
import java.io.PrintStream

/** The command line's newer commands (CliCommands.kt) and their MCP tools, against a real server as on Desktop. */
class CliCommandsTest {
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
        File(data, "csv/Road trip.csv").writeText("title,artist\nSong One,Band A\nSong Two,Band B\nSong One,Band A\n")
        env.store.upsertJob(SyncJob("j1", "Road trip", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "Road trip copy")))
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
        // println ends lines with \r\n on Windows: compared as \n.
        return Ran(code, out.toString("UTF-8").replace("\r\n", "\n"), err.toString("UTF-8").replace("\r\n", "\n"))
    }

    // #80 and #103: the stars options, and the last run's not found searched again.
    @Test fun starRatingsAndSearchingTheNotFoundAgain() {
        assertEquals(0, cli("edit", "Road trip", "--copy-computed-ratings").code)
        assertTrue(env.store.job("j1")!!.copyRatings && env.store.job("j1")!!.copyComputedRatings)
        assertEquals(0, cli("edit", "Road trip", "--no-copy-ratings").code)
        assertFalse(env.store.job("j1")!!.copyRatings || env.store.job("j1")!!.copyComputedRatings)
        assertEquals(2, cli("edit", "Road trip", "--copy-ratings", "--no-copy-ratings").code)
        env.store.putMisses(listOf(com.xlollx.songport.data.FileStore.cacheKey(LocalFilesProvider.id, "x", LocalFilesProvider.id)))
        env.store.addReport(com.xlollx.songport.model.SyncReport("r", "j1", "Road trip", 1, 0, unmatchedTracks = listOf(com.xlollx.songport.model.Track("x", "X"))))
        assertEquals(0, cli("run", "Road trip", "--retry-not-found").code)
        assertFalse(env.store.cachedMiss(LocalFilesProvider.id, "x", LocalFilesProvider.id))
        assertEquals(2, cli("run", "--all", "--retry-not-found").code)
    }

    @Test fun tagsLabelsAndFavouritesFromTheCommandLine() {
        val edited = cli("edit", "Road trip", "--tag", "genre=metal", "--tag=kids", "--favorite", "--label", "teal")
        assertEquals(edited.toString(), 0, edited.code)
        assertTrue(edited.out, edited.out.contains("genre=metal") && edited.out.contains("kids") && edited.out.contains("starred"))
        var job = env.store.job("j1")!!
        assertEquals(mapOf("genre" to "metal", "kids" to ""), job.tags)
        assertTrue(job.favorite)
        assertEquals("teal", job.label); assertEquals("teal", job.color)
        val made = cli("new", "csv", "Road trip", "csv", "--name", "Copy", "--tag", "genre:pop", "--tag", "mood=\"late night\"")
        assertEquals(made.toString(), 0, made.code)
        assertEquals(mapOf("genre" to "pop", "mood" to "late night"), env.store.data.jobs.first { it.name == "Copy" }.tags)

        // list (the same as syncs) with a tag, a key alone, a label, the star.
        val metal = cli("list", "--tag", "genre=metal")
        assertTrue(metal.out, metal.out.contains("Road trip") && !metal.out.contains("Copy  ["))
        val both = cli("syncs", "--tag", "genre")
        assertTrue(both.out, both.out.contains("Road trip  [") && both.out.contains("Copy  ["))
        assertTrue(cli("list", "--tag", "genre", "--tag", "kids").out.let { it.contains("Road trip  [") && !it.contains("Copy  [") })
        assertTrue(cli("list", "--favorite").out.let { it.contains("Road trip  [") && !it.contains("Copy  [") })
        assertTrue(cli("list", "--label", "teal").out.let { it.contains("Road trip  [") && !it.contains("Copy  [") })
        assertEquals("No sync matches.\n", cli("list", "--tag", "genre=jazz").out)
        assertEquals(2, cli("list", "--tag", "=metal").code)
        assertEquals(2, cli("list", "--tag").code)

        // A tag changed and one taken off; the star off; the label off (with its colour).
        cli("edit", "Road trip", "--untag", "KIDS", "--tag", "Genre=doom", "--unfavorite", "--label", "none")
        job = env.store.job("j1")!!
        assertEquals(mapOf("Genre" to "doom"), job.tags)
        assertFalse(job.favorite)
        assertEquals(null, job.label); assertEquals(null, job.color)

        // A group run: only the syncs with the tag.
        val run = cli("run", "--tag", "genre=doom", "--wait")
        assertEquals(run.toString(), 0, run.code)
        assertTrue(run.out, run.out.contains("Road trip: +") && !run.out.contains("Copy"))
        assertEquals(null, env.store.data.jobs.first { it.name == "Copy" }.lastReportId)
        assertTrue(cli("run", "--tag", "nothing").out.contains("nothing (no sync turned on matches)"))
        assertEquals(2, cli("run", "Road trip", "--tag", "genre").code)
        assertEquals(2, cli("run", "--all", "--favorite").code)
        assertEquals(2, cli("run").code)
    }

    @Test fun theMatchingRulesFromTheCommandLine() {
        val edited = cli("edit", "Road trip", "--strictness", "strict", "--artist-names-differ", "--studio-only")
        assertEquals(edited.toString(), 0, edited.code)
        assertEquals(com.xlollx.songport.model.MatchPolicy(strictness = 1, studioOnly = true, artistsMayDiffer = true), env.store.job("j1")!!.policy)
        val shown = cli("show", "Road trip")
        assertTrue(shown.out, shown.out.contains("matching: strict, studio versions only, artist names can differ"))
        cli("edit", "Road trip", "--no-artist-names-differ", "--explicit", "clean")
        assertEquals(com.xlollx.songport.model.MatchPolicy(strictness = 1, explicit = -1, studioOnly = true), env.store.job("j1")!!.policy)
        assertEquals(2, cli("edit", "Road trip", "--same-album", "--no-same-album").code)
        assertTrue(cli("edit", "Road trip", "--strictness", "very").code != 0)
        cli("edit", "Road trip", "--edition", "deluxe", "--media", "song")
        assertTrue(cli("show", "Road trip").out, cli("show", "Road trip").out.contains("deluxe or remaster, song on YouTube"))
        assertTrue(cli("edit", "Road trip", "--edition", "vinyl").code != 0)
        cli("edit", "Road trip", "--edition", "settings", "--media", "settings")
        // The defaults say nothing.
        cli("edit", "Road trip", "--strictness", "normal", "--explicit", "either", "--no-studio-only")
        assertFalse(cli("show", "Road trip").out.contains("matching:"))
    }

    /** Deleting takes the whole name or the id: a piece of a name says what to type and deletes nothing. */
    @Test fun aPieceOfANameNeverDeletesASync() {
        for (piece in listOf("road", "trip", "Road tri")) {
            val no = cli("delete", piece)
            assertEquals(no.toString(), 2, no.code)
            assertTrue(no.err, no.err.contains("trackhop delete \"Road trip\"") && no.err.contains("j1"))
            assertTrue(env.store.job("j1") != null)
        }
        val (url, key) = LocalKey.read(data)!!
        val byAi = Mcp.run(Cli.Client(url, key), Mcp.callFor("delete_sync", Json.parseToJsonElement("""{"sync":"Road"}""").jsonObject))
        assertTrue(byAi.toString(), !byAi.first && byAi.second.contains("Road trip") && env.store.job("j1") != null)
        // Two that could be meant: refused as before, with both.
        env.store.upsertJob(env.store.job("j1")!!.copy(id = "j2", name = "Road works"))
        val both = cli("delete", "road")
        assertTrue(both.toString(), both.code == 1 && both.err.contains("j1") && both.err.contains("j2"))
        // What scripts write: the whole name (its case does not matter, nor quotes), the id; --yes says it is meant.
        assertEquals(0, cli("delete", "road", "TRIP").code)
        assertEquals(null, env.store.job("j1"))
        assertEquals(0, cli("rm", "j2").code)
        assertEquals(null, env.store.job("j2"))
        env.store.upsertJob(SyncJob("j3", "Rock of the 90s", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "x")))
        assertEquals(0, cli("delete", "rock", "--yes").code)
        assertEquals(null, env.store.job("j3"))
    }

    /** What the API can change of a sync, the command line and an assistant can too, and an option is never dropped in silence. */
    @Test fun theSameChangesFromTheCommandLineAndAnAssistant() {
        val (url, key) = LocalKey.read(data)!!
        fun ai(tool: String, args: String) = Mcp.run(Cli.Client(url, key), Mcp.callFor(tool, Json.parseToJsonElement(args).jsonObject)).also { assertTrue(it.toString(), it.first) }
        fun job() = env.store.job("j1")!!
        val renews = job().copy(mirrorRemovals = true, followsChanges = true)
        env.store.upsertJob(renews)
        assertEquals(0, cli("edit", "Road trip", "--no-follows").code)
        assertFalse("--no-follows was dropped", job().followsChanges)
        assertEquals(0, cli("edit", "Road trip", "--follows").code)
        assertTrue(job().followsChanges)
        ai("edit_sync", """{"sync":"Road trip","follows":false}""")
        assertFalse("follows: false was dropped", job().followsChanges)
        ai("edit_sync", """{"sync":"Road trip","follows":true}""")
        assertTrue(job().followsChanges)
        // Both together were taken as --follows.
        assertEquals(0, cli("edit", "Road trip", "--follows", "--no-follows").code)
        assertTrue(job().followsChanges)

        // The rest of a sync's options: the same result from both.
        env.store.upsertJob(renews)
        cli("edit", "Road trip", "--strictness", "strict", "--explicit", "clean", "--explicit-only", "--same-album", "--studio-only", "--artist-names-differ",
            "--edition", "original", "--media", "video", "--keep-order", "--no-copy-cover", "--copy-ratings", "--copy-computed-ratings", "--blocklist", "never", "--ai-filter", "always").let { assertEquals(it.toString(), 0, it.code) }
        val typed = job()
        assertTrue(typed != renews)
        env.store.upsertJob(renews)
        ai("edit_sync", """{"sync":"Road trip","strictness":"strict","explicit":"clean","explicit_only":true,"same_album":true,"studio_only":true,"artist_names_differ":true,
            "edition":"original","media":"video","keep_order":true,"copy_cover":false,"copy_ratings":true,"copy_computed_ratings":true,"blocklist":"never","ai_filter":"always"}""")
        assertEquals(typed, job())
        ai("edit_sync", """{"sync":"Road trip","strictness":"normal","explicit":"either","explicit_only":false,"same_album":false,"studio_only":false,"artist_names_differ":false,
            "edition":"settings","media":"settings","keep_order":false,"copy_cover":true,"copy_ratings":false,"copy_computed_ratings":false,"blocklist":"follow","ai_filter":"follow"}""")
        assertEquals(renews, job())
        assertEquals(0, cli("schedules", "add", "Nightly", "--every", "1440", "--at", "03:00").code)
        ai("edit_sync", """{"sync":"Road trip","use_schedule":"Nightly"}""")
        val nightly = job()
        assertTrue(nightly != renews)
        assertEquals(0, cli("edit", "Road trip", "--use-schedule", "none").code)
        assertEquals(0, cli("edit", "Road trip", "--use-schedule", "Nightly").code)
        assertEquals(nightly, job())

        // An option this command does not have: done as before, and said apart from the answer.
        val said = cli("edit", "Road trip", "--name", "Road trip", "--most-played", "5", "--wait")
        assertEquals(said.toString(), 0, said.code)
        assertTrue(said.err, said.err.contains("--most-played, --wait"))
        assertEquals("", cli("edit", "Road trip", "--name", "Road trip", "--json", "--wait").err)
        assertEquals("", cli("edit", "Road trip", "--name", "Road trip", "--color", "blue").err)
    }

    @Test fun aSyncIsMadeChangedMovedPreviewedAndDeleted() {
        val made = cli("new", "csv", "Road trip", "csv", "--name", "Copy", "--schedule", "daily", "--at", "08:00", "--changes", "mirror", "--color", "blue")
        assertEquals(made.toString(), 0, made.code)
        assertTrue(made.out, made.out.contains("Made \"Copy\"") && made.out.contains("daily at 08:00"))
        val copy = env.store.data.jobs.first { it.name == "Copy" }
        assertTrue(copy.mirrorRemovals)
        assertEquals("blue", copy.color)
        val edited = cli("edit", "Copy", "--every=180", "--changes", "archive", "--color", "none")
        assertTrue(edited.toString(), edited.out.contains("every 3 h") && edited.out.contains("archive"))
        assertEquals(null, env.store.job(copy.id)!!.color)
        assertEquals(2, cli("edit", "Copy").code)
        assertEquals(2, cli("new", "csv", "Road trip", "csv", "--days", "someday").code)
        assertTrue(cli("move", "Copy", "top").out.contains("now 1 of 2"))
        assertEquals(copy.id, env.store.data.jobs.first().id)
        val preview = cli("preview", "Road trip")
        assertTrue(preview.toString(), preview.out.contains("Would add ") && preview.out.contains("+ Band A - Song One"))
        assertEquals(1, cli("stop", "Copy").code)
        assertTrue(cli("delete", "Copy").out.contains("Deleted Copy"))
        assertEquals(null, env.store.job(copy.id))
    }

    @Test fun aTwoWayPairFromTheCommandLine() {
        File(data, "csv/Other.csv").writeText("title,artist\nSong Nine,Band Z\n")
        val made = cli("new", "csv", "Road trip", "csv", "Other", "--name", "Both", "--two-way", "--two-way-removals")
        assertEquals(made.toString(), 0, made.code)
        assertTrue(made.out, made.out.contains("two-way with removals"))
        val both = env.store.data.jobs.first { it.name == "Both" }
        val twin = env.store.job(both.linkedJobId!!)!!
        assertTrue(twin.twin && twin.twoWayRemovals && both.twoWayRemovals)
        assertEquals("Other", twin.source.playlistId)
        assertTrue(cli("show", "Both").out.contains("two-way with removals"))
        val calmer = cli("edit", "Both", "--no-two-way-removals")
        assertTrue(calmer.toString(), calmer.out.contains("two-way") && !calmer.out.contains("with removals"))
        assertFalse(env.store.job(twin.id)!!.twoWayRemovals)
        // One way again: the reverse sync goes.
        val single = cli("edit", "Both", "--one-way")
        assertEquals(single.toString(), 0, single.code)
        assertFalse(single.out, single.out.contains("two-way"))
        assertEquals(null, env.store.job(twin.id))
        // Made on a sync that already exists; refused towards a playlist still to be made.
        assertEquals(0, cli("edit", "Both", "--two-way").code)
        assertTrue(env.store.job(both.id)!!.linkedJobId != null)
        val refused = cli("edit", "Road trip", "--two-way")
        assertEquals(1, refused.code); assertTrue(refused.err, refused.err.contains("existing destination"))
        assertEquals(2, cli("edit", "Both", "--two-way", "--one-way").code)
        // The assistant's tools take the same.
        val api = Cli.connect(null, null) { data }
        val off = Mcp.run(api, Mcp.callFor("edit_sync", Json.parseToJsonElement("""{"sync":"Both","two_way":false}""").jsonObject))
        assertTrue(off.second, off.first && off.second.contains("\"twoWay\": false"))
        val on = Mcp.run(api, Mcp.callFor("edit_sync", Json.parseToJsonElement("""{"sync":"Both","two_way":true,"two_way_removals":true}""").jsonObject))
        assertTrue(on.second, on.first && on.second.contains("\"twoWayRemovals\": true"))
    }

    @Test fun aSyncStoppedByTheDaysLimitIsToldToGoOnOrNot() {
        val job = env.store.data.jobs.first()
        val none = cli("continue", job.id, "off")
        assertEquals(1, none.code); assertTrue(none.err, none.err.contains("nothing to continue"))
        val now = System.currentTimeMillis()
        env.store.addReport(com.xlollx.songport.model.SyncReport("r-limit", job.id, job.name, now - 1000, 10, sourceCount = 250, added = 100, searchInterrupted = true,
            dailyStop = com.xlollx.songport.model.DailyStop("youtube", now + 3_600_000)))
        assertTrue(cli("show", job.id).out.contains("continues by itself"))
        val off = cli("continue", job.id, "off")
        assertEquals(off.err, 0, off.code); assertTrue(off.out, off.out.contains("does not continue by itself"))
        assertTrue(env.store.data.dailyResume[job.id]!!.off)
        assertEquals(2, cli("continue", job.id, "maybe").code)
        val api = Cli.connect(null, null) { data }
        val on = Mcp.run(api, Mcp.callFor("set_sync_continues", Json.parseToJsonElement("""{"sync":"${job.id}","on":true}""").jsonObject))
        assertTrue(on.second, on.first && !env.store.data.dailyResume[job.id]!!.off)
    }

    @Test fun aPairIsToggledAndDeletedAsOneFromTheCommandLine() {
        File(data, "csv/Other.csv").writeText("title,artist\nSong Nine,Band Z\n")
        assertEquals(0, cli("new", "csv", "Road trip", "csv", "Other", "--name", "Both", "--two-way").code)
        val both = env.store.data.jobs.first { it.name == "Both" }
        val twin = both.linkedJobId!!
        assertEquals(0, cli("disable", "Both").code)
        assertFalse(env.store.job(both.id)!!.enabled || env.store.job(twin)!!.enabled)
        // The assistant's tool, from the other half.
        val api = Cli.connect(null, null) { data }
        assertTrue(Mcp.run(api, Mcp.callFor("set_sync_enabled", Json.parseToJsonElement("""{"sync":"$twin","enabled":true}""").jsonObject)).first)
        assertTrue(env.store.job(both.id)!!.enabled && env.store.job(twin)!!.enabled)
        assertEquals(0, cli("delete", twin).code)
        assertEquals(listOf("j1"), env.store.data.jobs.map { it.id })
    }

    @Test fun heldRemovalsAreConfirmedFromTheCommandLine() {
        File(data, "csv/Mirror.csv").writeText("title,artist\nSong One,Band A\n" + (1..12).joinToString("") { "Gone $it,Old Band $it\n" })
        env.store.upsertJob(SyncJob("m", "Mirrored", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, "Mirror", "Mirror"), mirrorRemovals = true))
        val held = cli("run", "Mirrored", "--wait")
        // 2.2: a run that held its removals back is partly done (4), not done (0).
        assertEquals(held.toString(), Cli.PARTIAL, held.code)
        assertTrue(held.out, held.out.contains("12 removals held back") && held.out.contains("--confirm-removals"))
        cli("preview", "Mirrored").let { assertTrue(it.toString(), it.out.contains("--confirm-removals")) }
        // Only for syncs named, never a whole group.
        assertEquals(2, cli("run", "--all", "--confirm-removals").code)
        assertEquals(2, cli("run", "--favorite", "--confirm-removals").code)
        val done = cli("run", "Mirrored", "--wait", "--confirm-removals")
        assertEquals(done.toString(), 0, done.code)
        assertTrue(done.out, done.out.contains("-12") && !done.out.contains("held back"))
        assertFalse(File(data, "csv/Mirror.csv").readText().contains("Gone"))
        // The assistant's tool passes the same switch.
        val asked = Mcp.callFor("run_sync", Json.parseToJsonElement("""{"sync":"Mirrored","confirm_removals":true}""").jsonObject)
        assertTrue(asked.opts.has("confirm-removals"))
        assertFalse(Mcp.callFor("run_sync", Json.parseToJsonElement("""{"sync":"Mirrored"}""").jsonObject).opts.has("confirm-removals"))
    }

    @Test fun theSongsWithoutMusicBrainzTagsFromTheCommandLine() {
        // No such server connected: said, as a failure.
        val none = cli("mbtags")
        assertEquals(1, none.code); assertTrue(none.err, none.err.contains("MusicBrainz"))
        val navidrome = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val songs = if (ex.requestURI.path.endsWith("search3")) ""","searchResult3":{"song":[
                    {"id":"a","title":"Tagged","artist":"Band","musicBrainzId":"5fb524f1-8cc8-4c04-a921-e34c0a911ea7"},
                    {"id":"b","title":"Bare","artist":"Band","album":"Demo"}]}""" else ""
                val body = """{"subsonic-response":{"status":"ok","version":"1.16.1"$songs}}""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        try {
            env.tokens.set("subsonic", com.xlollx.songport.data.Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${navidrome.address.port}")))
            env.store.updateSettings { it.copy(connectors = it.connectors + "subsonic") }
            val listed = cli("mbtags")
            assertEquals(listed.toString(), 0, listed.code)
            assertTrue(listed.out, listed.out.contains("1 of 2 songs") && listed.out.contains("Band - Bare  [Demo]") && listed.out.contains("picard"))
            assertTrue(cli("mbtags", "subsonic", "--json").out.contains("\"untagged\": 1"))
            val tool = Mcp.run(Cli.connect(null, null) { data }, Mcp.callFor("find_untagged_songs", JsonObject(emptyMap())))
            assertTrue(tool.second, tool.first && tool.second.contains("\"title\": \"Bare\""))
        } finally {
            navidrome.stop(0)
        }
    }

    @Test fun theTracksMissingOnTheServerFromTheCommandLine() {
        assertEquals("Nothing missing on your server.", cli("wanted").out.trim())
        val t = { id: String, title: String, artist: String, album: String -> com.xlollx.songport.model.Track(id, title, listOf(artist), album = album) }
        env.store.update { d ->
            d.copy(
                jobs = listOf(com.xlollx.songport.model.SyncJob("w", "To Jellyfin", com.xlollx.songport.model.PlaylistRef("spotify", "p", "P"), com.xlollx.songport.model.PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(com.xlollx.songport.model.SyncReport("rw", "w", "To Jellyfin", 1_780_000_000_000, 10, sourceCount = 3,
                    unmatchedTracks = listOf(t("1", "Paranoid", "Black Sabbath", "Paranoid"), t("2", "Iron Man", "Black Sabbath", "Paranoid")))) + d.reports,
            )
        }
        val listed = cli("wanted")
        assertEquals(listed.toString(), 0, listed.code)
        assertTrue(listed.out, listed.out.contains("2 tracks missing") && listed.out.contains("Black Sabbath - Iron Man  [Paranoid]  <- To Jellyfin"))
        assertTrue(cli("wanted", "--albums").out.contains("Black Sabbath - Paranoid\n  Black Sabbath - Iron Man  <- To Jellyfin"))
        assertEquals("Black Sabbath - Iron Man\nBlack Sabbath - Paranoid\n", cli("wanted", "--format", "text").out)
        assertTrue(cli("wanted", "--json", "--sync", "To Jellyfin").out.contains("\"count\": 2"))
        assertEquals("0", Regex(""""count": (\d+)""").find(cli("wanted", "--json", "--since", "2026-06-01").out)!!.groupValues[1])
        val tool = Mcp.run(Cli.connect(null, null) { data }, Mcp.callFor("list_missing_on_server", Json.parseToJsonElement("""{"format":"csv"}""").jsonObject))
        assertTrue(tool.second, tool.first && tool.second.startsWith("title,artist,album"))
    }

    @Test fun theTracksNotFoundEverywhereFromTheCommandLine() {
        val t = { id: String, title: String, artist: String -> com.xlollx.songport.model.Track(id, title, listOf(artist)) }
        env.store.update { d ->
            d.copy(
                jobs = listOf(com.xlollx.songport.model.SyncJob("w", "To TIDAL", com.xlollx.songport.model.PlaylistRef("spotify", "p", "P"), com.xlollx.songport.model.PlaylistRef("tidal", "t", "T"))),
                reports = listOf(com.xlollx.songport.model.SyncReport("rw", "w", "To TIDAL", 1_780_000_000_000, 10, sourceCount = 3,
                    unmatchedTracks = listOf(t("1", "Paranoid", "Black Sabbath"), t("2", "Iron Man", "Black Sabbath")))) + d.reports,
            )
        }
        // A streaming target is not the user's server: the servers' list stays empty.
        assertEquals("Nothing missing on your server.", cli("wanted").out.trim())
        val listed = cli("wanted", "--everywhere", "--missing-on", "tidal")
        assertTrue(listed.out, listed.out.contains("2 tracks missing on tidal") && listed.out.contains("Black Sabbath - Iron Man"))
        assertEquals("Black Sabbath - Iron Man\nBlack Sabbath - Paranoid\n", cli("wanted", "--everywhere", "--format", "text").out)
        val saved = cli("wanted", "--everywhere", "--missing-on", "tidal", "--save-as", "Not found on TIDAL")
        assertEquals(saved.toString(), 0, saved.code)
        assertTrue(saved.out, saved.out.contains("Saved 2 tracks in the File playlist \"Not found on TIDAL\""))
        assertTrue(java.io.File(data, "csv/Not found on TIDAL.csv").readText().contains("Iron Man"))
        val tool = Mcp.run(Cli.connect(null, null) { data }, Mcp.callFor("list_missing_on_server", Json.parseToJsonElement("""{"everywhere":true,"on":"tidal","format":"text"}""").jsonObject))
        assertTrue(tool.second, tool.first && tool.second.contains("Black Sabbath - Paranoid"))
    }

    /** The songs only Spotify playlists have are never sent to Lidarr: the command line says how many were left out. */
    @Test fun theSongsOnlyInSpotifyPlaylistsAreLeftOutOfTheLidarrSend() {
        val t = { id: String, title: String, artist: String -> com.xlollx.songport.model.Track(id, title, listOf(artist)) }
        env.store.update { d ->
            d.copy(
                jobs = listOf(com.xlollx.songport.model.SyncJob("s", "Spotify to Navidrome", com.xlollx.songport.model.PlaylistRef("spotify_bridge@2", "p", "P"), com.xlollx.songport.model.PlaylistRef("subsonic", "t", "T"))),
                reports = listOf(com.xlollx.songport.model.SyncReport("rs", "s", "Spotify to Navidrome", 1_780_000_000_000, 10, sourceCount = 2,
                    unmatchedTracks = listOf(t("1", "War Pigs", "Black Sabbath"), t("2", "N.I.B.", "Black Sabbath")))) + d.reports,
            )
        }
        val dry = cli("wanted", "lidarr-send", "--dry-run")
        assertEquals(dry.toString(), 0, dry.code)
        assertTrue(dry.out, dry.out.contains("Nothing to send"))
        assertTrue(dry.out, dry.out.contains("Note: 2 songs only found in Spotify playlists were left out."))
        assertFalse(dry.out, dry.out.contains("War Pigs"))
        val json = cli("wanted", "lidarr-send", "--dry-run", "--json")
        assertTrue(json.out, Regex(""""leftOut": 2""").containsMatchIn(json.out))
        assertTrue(json.out, Regex(""""songs": 0""").containsMatchIn(json.out))
    }

    /** Send to Lidarr from the command line and the MCP tool: a preview needs no Lidarr, a send needs it, and the key is never shown. */
    @Test fun theMissingSongsAreSentToLidarrFromTheCommandLineAndMcp() {
        val t = { id: String, title: String, artist: String, album: String -> com.xlollx.songport.model.Track(id, title, listOf(artist), album = album) }
        env.store.update { d ->
            d.copy(
                jobs = listOf(com.xlollx.songport.model.SyncJob("w", "To Jellyfin", com.xlollx.songport.model.PlaylistRef("deezer", "p", "P"), com.xlollx.songport.model.PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(com.xlollx.songport.model.SyncReport("rw", "w", "To Jellyfin", 1_780_000_000_000, 10, sourceCount = 3,
                    unmatchedTracks = listOf(t("1", "Paranoid", "Black Sabbath", "Paranoid"), t("2", "Iron Man", "Black Sabbath", "Paranoid")))) + d.reports,
            )
        }
        // What MusicBrainz would say is remembered first: nothing here asks it.
        kotlinx.coroutines.runBlocking {
            LidarrSend.plan(env, com.xlollx.songport.sync.Wanted.list(env, env.store.data, com.xlollx.songport.sync.Wanted.Filter()), lookup = { w ->
                listOf(LidarrSend.Recording("rec-${w.id}", w.title, listOf("5182c1d9-c7d2-4dad-afa0-ccfeada921a8"), listOf("Black Sabbath"), 0,
                    listOf(LidarrSend.ReleaseGroup("22222222-aaaa-aaaa-aaaa-222222222222", "Paranoid", "Album", "1970-09-18", "5182c1d9-c7d2-4dad-afa0-ccfeada921a8")), exact = true))
            })
        }
        // It is listed with the command, and the new switch is known.
        assertTrue(cli("help", "wanted").out.contains("wanted lidarr-send [--dry-run] [--research] [--sync S]"))
        assertTrue("the help says it is a preview", cli("help", "wanted").out.contains("lidarr-send (a preview: it is new, please check the result in Lidarr"))
        assertTrue("--research" in Cli.OPTIONS)
        // A preview needs no Lidarr and changes nothing.
        val dry = cli("wanted", "lidarr-send", "--dry-run")
        assertEquals(dry.toString(), 0, dry.code)
        assertTrue(dry.out, dry.out.contains("Preview, nothing was sent: 2 songs."))
        assertTrue(dry.out, dry.out.contains("Black Sabbath - Paranoid  would send: Paranoid (Album, 1970)"))
        assertTrue(dry.out, dry.out.contains("2 would send."))
        assertEquals(0, env.keyValues("lidarr_sent_albums").size)
        val json = cli("wanted", "lidarr-send", "--dry-run", "--json", "--sync", "To Jellyfin")
        assertEquals(json.toString(), 0, json.code)
        assertTrue(json.out, json.out.contains("\"dryRun\": true") && json.out.contains("\"planned\": 2"))
        val nope = cli("wanted", "lidarr-send", "--dry-run", "--sync", "No such sync")
        assertEquals(nope.toString(), 1, nope.code)
        assertTrue(nope.err, nope.err.contains("no sync called"))
        // Sending needs Lidarr: refused, with the way to set it up, and a status for scripts.
        val refused = cli("wanted", "lidarr-send")
        assertEquals(refused.toString(), 1, refused.code)
        assertTrue(refused.toString(), refused.err.contains("not set up") && refused.err.contains("lidarrUrl"))
        // The settings take the address and the key; the key is never printed, by "settings" either.
        val url = cli("settings", "set", "lidarrUrl", "http://127.0.0.1:1")
        assertEquals(url.toString(), 0, url.code)
        assertTrue(url.out, url.out.contains("lidarrUrl: http://127.0.0.1:1") && url.out.contains("lidarrApiKeySet: false"))
        val key = cli("settings", "set", "lidarrApiKey", "cli-secret-key-5521")
        assertEquals(key.toString(), 0, key.code)
        assertTrue(key.out, key.out.contains("lidarrApiKeySet: true"))
        for (r in listOf(key, cli("settings"), cli("settings", "--json"))) assertFalse(r.toString(), (r.out + r.err).contains("cli-secret-key-5521"))
        assertTrue(cli("settings", "set", "lidarrAutoSend", "true").out.contains("lidarrAutoSend: true"))
        assertEquals(2, cli("settings", "set", "lidarrUrl").code)
        // A Lidarr that does not answer: said for each song, nothing remembered, status 1, no key in the words.
        val down = cli("wanted", "lidarr-send")
        assertEquals(down.toString(), 1, down.code)
        assertTrue(down.out, down.out.contains("Sent to Lidarr: 2 songs.") && down.out.contains("failed") && down.out.contains("Problem: lidarr:"))
        assertFalse(down.toString(), (down.out + down.err).contains("cli-secret-key-5521"))
        assertEquals(2, Regex(""""failed": (\d+)""").find(cli("wanted", "lidarr-send", "--json").out)!!.groupValues[1].toInt())
        // The MCP tool: the same, as JSON; a preview first. The assistant never sets the key.
        val api = Cli.connect(null, null) { data }
        val tool = Mcp.run(api, Mcp.callFor("send_missing_to_lidarr", Json.parseToJsonElement("""{"dryRun":true}""").jsonObject))
        assertTrue(tool.second, tool.first && tool.second.contains("\"dryRun\": true") && tool.second.contains("Paranoid"))
        val sent = Mcp.run(api, Mcp.callFor("send_missing_to_lidarr", Json.parseToJsonElement("""{"research":true}""").jsonObject))
        assertFalse("the tool says it failed when Lidarr is not reached", sent.first)
        assertTrue(sent.second, sent.second.contains("\"failed\""))
        val refusedKey = runCatching { Mcp.callFor("change_setting", Json.parseToJsonElement("""{"key":"lidarrApiKey","value":"x"}""").jsonObject) }
        assertTrue(refusedKey.exceptionOrNull() is Cli.Failure)
        assertTrue(refusedKey.exceptionOrNull()!!.message!!, refusedKey.exceptionOrNull()!!.message!!.contains("not set through an assistant"))
        val change = Mcp.run(api, Mcp.callFor("change_setting", Json.parseToJsonElement("""{"key":"lidarrAutoSend","value":"false"}""").jsonObject))
        assertTrue(change.second, change.first && change.second.contains("lidarrAutoSend"))
        val settings = Mcp.run(api, Mcp.callFor("get_settings", Json.parseToJsonElement("{}").jsonObject))
        assertTrue(settings.second, settings.first && settings.second.contains("lidarrApiKeySet") && !settings.second.contains("cli-secret-key-5521"))
    }

    @Test fun runsReportsAndTheReview() {
        assertEquals(0, cli("run", "j1", "--wait").code)
        val runs = cli("runs", "Road trip")
        assertTrue(runs.toString(), runs.out.contains("Road trip  +2 -0"))
        val id = Regex("""\(([^)]+)\)\s*$""").find(runs.out.trim().lines().first())!!.groupValues[1]
        assertTrue(cli("report", id).out.contains("+ Band A - Song One"))
        // A run with things to review: the newest is chosen, rows named by number.
        val a = Track(id = "a", title = "Alpha", artists = listOf("One"))
        val c = Track(id = "c", title = "Gamma", artists = listOf("Three"))
        env.store.addReport(
            SyncReport(
                id = "rv", jobId = "j1", jobName = "Road trip", startedEpoch = System.currentTimeMillis(), durationMs = 1,
                unmatched = listOf(a.toString()), unmatchedTracks = listOf(a), reviewTracks = listOf(MatchReview(c, c.copy(id = "c2"), 0.7)),
            ),
        )
        val shown = cli("review", "Road trip")
        assertTrue(shown.toString(), shown.out.contains("Not found:\n  1. One - Alpha") && shown.out.contains("To check:\n  1. Three - Gamma"))
        val json = Json.parseToJsonElement(cli("--json", "review", "Road trip").out).jsonObject
        assertEquals("a", json["notFound"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        // A number goes with the list it was read from, and what was done names the song.
        assertTrue(cli("review", "Road trip", "ignore", "1", "--list", code(shown.out)).out.contains("Ignored 1: not searched for again on this service.\n  One - Alpha"))
        assertTrue(cli("review", "Road trip", "keep", "all").out.contains("Kept 1.\n  Three - Gamma"))
        assertTrue(cli("review", "Road trip").out.contains("Nothing to review"))
        assertEquals(2, cli("review", "Road trip", "keep", "7", "--run", "rv").code)
    }

    /** The code under a numbered list. */
    private fun code(shown: String) = Regex("--list ([0-9a-f]{8})").find(shown)!!.groupValues[1]

    private fun reviewOf(id: String, started: Long, vararg titles: String) = SyncReport(
        id = id, jobId = "j1", jobName = "Road trip", startedEpoch = started, durationMs = 1,
        reviewTracks = titles.map { t -> Track(id = "s$t", title = t, artists = listOf("Band")).let { MatchReview(it, it.copy(id = "t$t"), 0.7) } },
    )

    @Test fun aRowNumberNeverReachesAnotherSongOnceTheListChanged() {
        env.store.addReport(reviewOf("r4", 1_780_000_000_000, "A", "B", "C", "D"))
        fun left(run: String) = env.store.data.reports.first { it.id == run }.reviewTracks.map { it.source.title }
        val first = code(cli("review", "Road trip").out)
        assertEquals(0, cli("review", "Road trip", "keep", "2", "--list", first).code)
        assertEquals(listOf("A", "C", "D"), left("r4"))
        // Row 3 of that list was C, and would now be D: nothing is done.
        val again = cli("review", "Road trip", "keep", "3", "--list", first)
        assertEquals(again.toString(), 2, again.code)
        assertTrue(again.err, again.err.contains("the list has changed"))
        assertEquals(listOf("A", "C", "D"), left("r4"))
        // A scheduled run between the list and the action.
        val second = code(cli("review", "Road trip").out)
        env.store.addReport(reviewOf("r5", 1_780_000_100_000, "X", "Y", "Z"))
        assertEquals(2, cli("review", "Road trip", "keep", "1", "--list", second).code)
        assertEquals(2, cli("review", "Road trip", "keep", "all", "--list", second).code)
        assertEquals(listOf("X", "Y", "Z"), left("r5"))
    }

    /** As in 2.4.5, for the scripts that have it: a row of the list as it is now, for the command line and an assistant. */
    @Test fun aRowNumberAloneIsARowOfTheListAsItIsNow() {
        env.store.addReport(reviewOf("r4", 1_780_000_000_000, "A", "B", "C", "D", "E", "F"))
        fun left() = env.store.data.reports.first { it.id == "r4" }.reviewTracks.map { it.source.title }
        assertEquals(0, cli("review", "Road trip", "keep", "1").code)
        assertEquals(0, cli("review", "Road trip", "keep", "1", "3").code)
        assertEquals(listOf("C", "E", "F"), left())
        assertEquals(0, cli("--json", "review", "Road trip", "keep", "2").code)
        assertEquals(listOf("C", "F"), left())
        val none = cli("review", "Road trip", "keep", "3")
        assertEquals(none.toString(), 2, none.code)
        assertTrue(none.err, none.err.contains("no row 3 in that list"))
        val api = Cli.Client("http://127.0.0.1:${server.address.port}", LocalKey.read(data)!!.second)
        fun mcp(track: String) = Mcp.run(api, Mcp.callFor("review_tracks", Json.parseToJsonElement("""{"sync":"Road trip","action":"keep","tracks":["$track"]}""").jsonObject))
        assertTrue(mcp("2").first)
        assertEquals(listOf("C"), left())
        assertTrue(mcp("sC").first)
        assertEquals(emptyList<String>(), left())
    }

    @Test fun aRowNumberAloneIsToldOfTheListsCodeOnTheErrorStreamOnly() {
        env.store.addReport(reviewOf("r4", 1_780_000_000_000, "A", "B", "C", "D", "E"))
        val bare = cli("review", "Road trip", "keep", "1")
        assertEquals(bare.toString(), 0, bare.code)
        assertTrue(bare.err, bare.err.contains("--list <code>") && bare.err.trim().lines().size == 1)
        assertEquals("Kept 1.\n  Band - A\n", bare.out)
        val json = cli("--json", "review", "Road trip", "keep", "1")
        assertEquals("", json.err)
        assertEquals("B", Json.parseToJsonElement(json.out).jsonObject["tracks"]!!.jsonArray.single().jsonObject["title"]!!.jsonPrimitive.content)
        // With the code, by its id, or all of them: nothing to say.
        assertEquals("", cli("review", "Road trip", "keep", "1", "--list", code(cli("review", "Road trip").out)).err)
        assertEquals("", cli("review", "Road trip", "keep", "sD").err)
        assertEquals("", cli("review", "Road trip", "keep", "all").err)
    }

    @Test fun aTrackIdThatIsANumberIsNotTakenForARow() {
        // Ids as Deezer's or Apple Music's: row 1 has the id "2", row 2 the id "9".
        val two = Track(id = "2", title = "Alpha", artists = listOf("One"))
        val nine = Track(id = "9", title = "Beta", artists = listOf("Two"))
        env.store.addReport(
            SyncReport(
                id = "rn", jobId = "j1", jobName = "Road trip", startedEpoch = System.currentTimeMillis(), durationMs = 1,
                unmatched = listOf(two.toString(), nine.toString()), unmatchedTracks = listOf(two, nine),
            ),
        )
        assertTrue(cli("review", "Road trip", "ignore", "2").toString().contains("Ignored 1"))
        assertEquals(setOf("2"), env.store.job("j1")!!.ignoredSourceIds.toSet())
        assertEquals(2, cli("review", "Road trip", "ignore", "12345").code)
        // With the list's code a number is a row: the first one left.
        assertTrue(cli("review", "Road trip", "ignore", "1", "--list", code(cli("review", "Road trip").out)).toString().contains("Ignored 1"))
        assertEquals(setOf("2", "9"), env.store.job("j1")!!.ignoredSourceIds.toSet())
    }

    @Test fun servicesFilesPatternsAndTheSetUp() {
        assertTrue(cli("search", "csv", "Band A - Song One").out.contains("Song One"))
        val dupes = cli("duplicates", "csv", "Road trip")
        assertTrue(dupes.toString(), dupes.out.contains("Band A - Song One  x2"))
        assertEquals(0, cli("duplicates", "csv", "Road trip", "--remove", "--wait").code)
        assertTrue(cli("duplicates", "csv", "Road trip").out.contains("No duplicates"))
        val out = File(tmp.root, "road.m3u")
        assertTrue(cli("export", "csv", "Road trip", out.path).out.contains("Saved"))
        assertTrue(out.readText().startsWith("#EXTM3U"))
        assertTrue(cli("files", "get", "Road trip").out.startsWith("title,artist"))
        val zip = File(tmp.root, "all.zip")
        assertEquals(0, cli("files", "zip", zip.path, "--format", "txt").code)
        assertTrue(zip.length() > 0)
        // Patterns: set, tried, cleared.
        assertTrue(cli("patterns", "set", "{artist}/{album}/{track} {title}").out.contains("{artist}/{album}/{track} {title}"))
        assertEquals("CUSTOM", env.store.data.settings.fileNameLayout)
        assertTrue(cli("patterns", "try", "Music/Band/Album/01 Song.flac").out.contains("Artist: Band"))
        assertEquals(1, cli("patterns", "try", "nothing here", "--pattern", "{title} ({artist})").code)
        assertEquals(1, cli("patterns", "set", "{artist} - [{title}").code)
        cli("patterns", "clear")
        assertEquals("AUTO", env.store.data.settings.fileNameLayout)
        // The set-up, out and back in (a dry run first).
        val setUp = File(tmp.root, "setup.trackhop")
        assertEquals(0, cli("config", setUp.path).code)
        env.store.deleteJob("j1")
        assertTrue(cli("config", "import", setUp.path, "--dry-run").out.contains("Nothing changed"))
        assertEquals(null, env.store.job("j1"))
        assertTrue(cli("config", "import", setUp.path).out.contains("Imported 1 syncs"))
        assertEquals("Road trip", env.store.job("j1")!!.name)
        assertTrue(cli("files", "rm", "Road trip").out.contains("Deleted Road trip.csv"))
        assertFalse(File(data, "csv/Road trip.csv").exists())
    }

    @Test fun notificationsWebhookSettingsAndTheRest() {
        assertTrue(cli("notify", "kinds").out.contains("--set topic="))
        val added = cli("notify", "add", "ntfy", "--name", "Phone", "--set", "topic=trackhop-test", "--events", "failed,changes")
        assertEquals(added.toString(), 0, added.code)
        assertTrue(cli("notify", "off", "Phone").out.contains("[off]"))
        assertTrue(cli("notify", "edit", "Phone", "--name", "Tablet").out.contains("Tablet"))
        assertTrue(cli("notify", "rm", "Tablet").out.contains("Removed Tablet"))
        assertEquals(2, cli("notify", "add", "ntfy", "--set", "topic").code)
        val hook = cli("webhook", "set", "https://example.org/hook", "--secret", "s3cret", "--events", "sync.failed")
        assertTrue(hook.toString(), hook.out.contains("(signed)") && hook.out.contains("sync.failed") && !hook.out.contains("s3cret"))
        assertTrue(cli("webhook", "off").out.contains("No webhook"))
        assertTrue(cli("settings", "set", "theme", "dark").out.contains("theme: dark"))
        assertEquals(1, cli("settings", "set", "theme", "neon").code)
        assertEquals(0, cli("stats").code)
        assertEquals(0, cli("tasks").code)
        assertEquals(0, cli("log", "--lines", "3").code)
    }

    @Test fun helpForEachCommandAndShellCompletions() {
        val all = cli("help").out
        for (c in Cli.COMMANDS.filter { it.name !in setOf("disable", "pause", "resume", "task") }) assertTrue("help lacks ${c.name}", all.contains(c.usage.first()))
        assertTrue(cli("help", "review").out.contains("trackhop review <sync> pick <n> <track>"))
        assertTrue(cli("new", "--help").out.contains("--changes add|mirror|archive"))
        assertEquals(2, cli("help", "frobnicate").code)
        assertTrue(cli("completion", "bash").out.contains("complete -F _trackhop trackhop"))
        assertTrue(cli("completion", "zsh").out.startsWith("#compdef trackhop"))
        assertTrue(cli("completion", "fish").out.contains("-a review"))
        assertEquals(2, cli("completion", "tcsh").code)
        assertEquals(2, cli("run", "--frobnicate").code)
        // Words after -- are words, even with dashes.
        assertEquals(1, cli("show", "--", "--not-a-sync").code)
    }

    @Test fun everyCommandHasItsMcpTool() {
        // The tools that change things say so; the destructive ones say that too.
        val list = Mcp.handle(Json.parseToJsonElement("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""), "test") { error("no call") }!!
        val tools = list["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject }
        fun hint(name: String, k: String) = tools.first { it["name"]!!.jsonPrimitive.content == name }["annotations"]!!.jsonObject[k]?.jsonPrimitive?.content
        for (t in listOf("delete_sync", "review_tracks", "remove_duplicates", "delete_files")) assertEquals(t, "true", hint(t, "destructiveHint"))
        for (t in listOf("preview_sync", "list_runs", "get_review", "search_tracks", "convert_tracks", "find_duplicates", "find_untagged_songs", "list_missing_on_server", "export_playlist", "get_stats")) assertEquals(t, "true", hint(t, "readOnlyHint"))
        // Sending to Lidarr changes the user's Lidarr (it adds and monitors, never deletes): not read-only, not destructive.
        assertEquals("false", hint("send_missing_to_lidarr", "readOnlyHint"))
        assertEquals("false", hint("send_missing_to_lidarr", "destructiveHint"))
        // It is new: the tool's title and description say "preview", and tell the assistant to ask the user to check the result.
        val sendTool = tools.first { it["name"]!!.jsonPrimitive.content == "send_missing_to_lidarr" }
        assertTrue(sendTool["title"]!!.jsonPrimitive.content.endsWith("(preview)"))
        assertTrue(sendTool["description"]!!.jsonPrimitive.content.startsWith("Preview, new: tell the user to check the result in Lidarr"))
        // And they run the commands.
        val api = Cli.connect(null, null) { data }
        fun call(tool: String, args: String): Pair<Boolean, String> = Mcp.run(api, Mcp.callFor(tool, Json.parseToJsonElement(args).jsonObject))
        val made = call("create_sync", """{"source_service":"csv","source_playlist":"Road trip","target_service":"csv","name":"By AI","schedule":"weekly","days":"sat","at":"09:00"}""")
        assertTrue(made.second, made.first && made.second.contains("\"timing\": \"every Sat at 09:00\""))
        val preview = call("preview_sync", """{"sync":"By AI"}""")
        assertTrue(preview.second, preview.first && preview.second.contains("toAdd"))
        assertTrue(call("edit_sync", """{"sync":"By AI","every":60}""").second.contains("hourly"))
        assertTrue(call("search_tracks", """{"service":"csv","query":"Band B - Song Two","limit":5}""").first)
        assertTrue(call("try_file_patterns", """{"sample":"Band - Song","patterns":["{artist} - {title}"]}""").second.contains("\"matched\": true"))
        assertTrue(call("delete_sync", """{"sync":"By AI"}""").first)
        // A pick without the track to use is refused before anything is called.
        val review = runCatching { Mcp.callFor("review_tracks", Json.parseToJsonElement("""{"sync":"Road trip","action":"pick","tracks":["x"]}""").jsonObject) }
        assertTrue(review.exceptionOrNull()?.message.orEmpty().contains("choice"))
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
}
