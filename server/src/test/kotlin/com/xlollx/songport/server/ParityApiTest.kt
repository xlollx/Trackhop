package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The app's features brought to Desktop and Docker in 2.2, through the API, against a real server with File playlists. */
class ParityApiTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newHttpClient()

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        Features.v2 = true
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nSong,Band\nOther Song,Other Band\nSong,Band\n")
        File(data, "csv/Out.csv").writeText("title,artist\n")
    }

    @After fun stop() { server.stop(0); Features.v2 = Features.START }

    private class Answer(val code: Int, val text: String) {
        val obj: JsonObject get() = Json.parseToJsonElement(text).jsonObject
        val arr: JsonArray get() = Json.parseToJsonElement(text).jsonArray
    }

    private fun call(method: String, path: String, body: String? = null): Answer {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token")
                .header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return Answer(res.statusCode(), res.body())
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private fun JsonObject.o(k: String) = this[k]!!.jsonObject

    private fun newSync(extra: String = ""): JsonObject =
        call("POST", "syncs", """{"source":{"service":"csv","playlist":"In"},"target":{"service":"csv","playlist":"Out"}$extra}""").also { assertEquals(it.text, 201, it.code) }.obj

    @Test fun matchingChoicesAndTheSourceOrderAreSetAndShown() {
        val made = newSync(""","policy":{"strictness":"strict","studioOnly":true},"keepOrder":true""")
        assertEquals("strict", made.o("policy").s("strictness"))
        assertEquals("either", made.o("policy").s("explicit"))
        assertEquals("true", made.o("policy").s("studioOnly"))
        assertEquals("true", made.s("keepOrder"))
        val id = made.s("id")!!
        assertEquals(1, env.store.job(id)!!.policy.strictness)
        // Only what is named changes.
        val edited = call("PATCH", "syncs/$id", """{"policy":{"explicit":"clean","strictness":-1},"keepOrder":false}""").obj
        assertEquals("lenient", edited.o("policy").s("strictness"))
        assertEquals("clean", edited.o("policy").s("explicit"))
        assertEquals("true", edited.o("policy").s("studioOnly"))
        assertEquals("false", edited.s("keepOrder"))
        assertEquals(400, call("PATCH", "syncs/$id", """{"policy":{"strictness":"very"}}""").code)
        assertEquals(400, call("PATCH", "syncs/$id", """{"policy":"strict"}""").code)
        assertTrue(env.store.job(id)!!.policy.explicit == -1)
    }

    @Test fun theFilterChoicesAreSetShownAndFollowSettingsByDefault() {
        val plain = newSync()
        assertEquals("follow", plain.s("blocklist"))
        assertEquals("follow", plain.s("aiFilter"))
        val made = newSync(""","blocklist":"never","aiFilter":"always"""")
        assertEquals("never", made.s("blocklist"))
        assertEquals("always", made.s("aiFilter"))
        val id = made.s("id")!!
        assertEquals(com.xlollx.songport.model.FilterMode.OFF, env.store.job(id)!!.blocklistMode)
        assertEquals(com.xlollx.songport.model.FilterMode.ON, env.store.job(id)!!.aiFilterMode)
        // Only what is named changes.
        val edited = call("PATCH", "syncs/$id", """{"blocklist":"follow"}""").obj
        assertEquals("follow", edited.s("blocklist"))
        assertEquals("always", edited.s("aiFilter"))
        assertEquals(400, call("PATCH", "syncs/$id", """{"aiFilter":"sometimes"}""").code)
        assertEquals(com.xlollx.songport.model.FilterMode.ON, env.store.job(id)!!.aiFilterMode)
    }

    @Test fun theServicesListFindsAndFilters() {
        env.store.updateSettings { it.copy(connectors = listOf("csv", "jellyfin", "deezer_bridge")) }
        val all = call("GET", "services").arr.map { it.jsonObject.s("id") }
        assertEquals(listOf("csv", "jellyfin", "deezer_bridge"), all)
        assertEquals(listOf("deezer_bridge"), call("GET", "services?kind=web").arr.map { it.jsonObject.s("id") })
        assertEquals(listOf("csv", "jellyfin"), call("GET", "services?kind=official").arr.map { it.jsonObject.s("id") })
        assertEquals(listOf("jellyfin"), call("GET", "services?q=JELLY").arr.map { it.jsonObject.s("id") })
        assertEquals(400, call("GET", "services?kind=nope").code)
    }

    @Test fun theWeeklyUnplayableCheckIsTurnedOnRunAndDue() {
        assertEquals("false", call("GET", "tools/unplayable/weekly").obj.s("enabled"))
        assertTrue(!UnplayableWeekly.isDue(env, System.currentTimeMillis()))
        assertEquals("true", call("PATCH", "tools/unplayable/weekly", """{"enabled":true}""").obj.s("enabled"))
        assertTrue(env.store.data.settings.unplayableCheck)
        assertTrue(UnplayableWeekly.isDue(env, System.currentTimeMillis()))
        val task = call("POST", "tools/unplayable/weekly/run").also { assertEquals(it.text, 202, it.code) }.obj.s("task")!!
        val deadline = System.currentTimeMillis() + 20_000
        while (call("GET", "tasks/$task").obj.s("done") != "true" && System.currentTimeMillis() < deadline) Thread.sleep(100)
        val last = call("GET", "tools/unplayable/weekly").obj.o("last")
        assertEquals("No connected service can tell unplayable tracks apart.", last.s("summary"))
        // Looked now: due again in a week.
        assertTrue(!UnplayableWeekly.isDue(env, System.currentTimeMillis()))
        assertTrue(UnplayableWeekly.isDue(env, System.currentTimeMillis() + UnplayableWeekly.EVERY_MS))
        assertEquals(400, call("PATCH", "tools/unplayable/weekly", "{}").code)
    }

    @Test fun toFixListsOnceAndFixesEverywhere() {
        val missing = com.xlollx.songport.model.Track("x1", "Lost Song", listOf("Nobody"))
        val loose = com.xlollx.songport.model.Track("x2", "Song", listOf("Band"))
        val chosen = com.xlollx.songport.model.Track("Band - Song (Live)", "Song (Live)", listOf("Band"))
        env.store.upsertJob(com.xlollx.songport.model.SyncJob("j1", "Mine", com.xlollx.songport.model.PlaylistRef("csv", "In", "In"), com.xlollx.songport.model.PlaylistRef("csv", "Out", "Out")))
        env.store.addReport(com.xlollx.songport.model.SyncReport("r1", "j1", "Mine", 1_780_000_000_000, 10, unmatched = listOf(missing.toString()), unmatchedTracks = listOf(missing),
            reviewTracks = listOf(com.xlollx.songport.model.MatchReview(loose, chosen, 0.74))))
        val list = call("GET", "tofix").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals("2", list.s("count"))
        val rows = list["groups"]!!.jsonArray[0].jsonObject["items"]!!.jsonArray.map { it.jsonObject }
        val lost = rows.first { it.o("track").s("title") == "Lost Song" }.s("key")!!
        val check = rows.first { it.o("track").s("title") == "Song" }
        assertEquals("to_check", check.s("kind"))
        assertEquals("74", check.s("score"))
        assertEquals("1", call("GET", "tofix?by=service").obj["groups"]!!.jsonArray.size.toString())
        // Later, then back.
        assertEquals("1", call("POST", "tofix", """{"action":"later","keys":["$lost"]}""").obj.s("left"))
        assertEquals(1, call("GET", "tofix").obj["later"]!!.jsonArray.size)
        assertEquals("2", call("POST", "tofix", """{"action":"back","keys":"all"}""").obj.s("left"))
        // Ignored: not searched for again by this sync.
        assertEquals("1", call("POST", "tofix", """{"action":"ignore","keys":["$lost"]}""").obj.s("left"))
        assertTrue("x1" in env.store.job("j1")!!.ignoredSourceIds)
        // The suggestion kept: nothing left.
        assertEquals("0", call("POST", "tofix", """{"action":"use","keys":"all"}""").obj.s("left"))
        assertEquals(400, call("POST", "tofix", """{"action":"use","keys":["nope"]}""").code)
        assertEquals(400, call("POST", "tofix", """{"action":"frob","keys":"all"}""").code)
        assertEquals(400, call("GET", "tofix?by=year").code)
        assertEquals(400, call("GET", "tofix?why=bored").code)
    }

    @Test fun savedSchedulesAndBulkEditThroughTheApi() {
        val id = newSync().s("id")!!
        val made = call("POST", "schedules", """{"name":"Mornings","every":1440,"at":"7:30"}""").also { assertEquals(it.text, 201, it.code) }.obj
        assertEquals("daily at 07:30", made.s("timing"))
        val linked = call("PATCH", "syncs/$id", """{"savedSchedule":"Mornings"}""").obj
        assertEquals(made.s("id"), linked.s("savedSchedule"))
        assertEquals(1, call("GET", "schedules").arr.single().jsonObject["syncs"]!!.jsonArray.size)
        assertEquals("08:00", call("PATCH", "schedules/${made.s("id")}", """{"at":"08:00"}""").obj.s("at"))
        assertEquals("08:00", env.store.job(id)!!.at)
        assertEquals(400, call("POST", "schedules", """{"every":0}""").code)
        assertEquals(400, call("PATCH", "syncs/$id", """{"savedSchedule":"Nope"}""").code)
        val bulk = call("POST", "syncs/bulk", """{"syncs":["$id"],"every":360,"changes":"mirror"}""").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals("1", bulk.s("changed"))
        assertTrue(env.store.job(id)!!.mirrorRemovals)
        assertEquals(360, env.store.job(id)!!.everyMinutes)
        assertEquals(404, call("POST", "syncs/bulk", """{"syncs":["nope"]}""").code)
        assertEquals("1", call("DELETE", "schedules/Mornings").let { call("GET", "schedules").arr.size + 1 }.toString())
    }

    @Test fun profilesForSyncsThroughTheApi() {
        val id = newSync().s("id")!!
        assertEquals(400, call("POST", "profiles", """{"name":"Empty"}""").code)
        // A word that is no option is refused, not saved as "leave as is"; so is anything of a playlist or an account.
        for (wrong in listOf("mirror\":true", "source\":{}", "changes\":\"all\"", "every\":7", "keepOrder\":\"maybe\"")) assertEquals(wrong, 400, call("POST", "profiles", "{\"name\":\"X\",\"$wrong}").code)
        val made = call("POST", "profiles", """{"name":"Nightly","every":1440,"at":"3:30","changes":"mirror","strictness":"strict","blocklist":"always"}""").also { assertEquals(it.text, 201, it.code) }.obj
        assertEquals("03:30", made.s("at")); assertEquals("true", made.s("canRemove")); assertFalse("keepOrder" in made)
        assertEquals(400, call("POST", "profiles", """{"name":"nightly","copyCover":true}""").code)
        // Looked at first: nothing is saved.
        val dry = call("POST", "profiles/Nightly/apply", """{"syncs":["$id"],"dryRun":true}""").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals("false", dry.s("applied")); assertEquals(id, dry["startRemoving"]!!.jsonArray.single().jsonObject.s("id")); assertEquals(0, env.store.job(id)!!.policy.strictness)
        // Without the yes the removals are left out and said.
        val done = call("POST", "profiles/${made.s("id")}/apply", """{"syncs":["$id"]}""").obj
        assertTrue(done.s("note")!!.contains("removals")); assertEquals(1, env.store.job(id)!!.policy.strictness); assertFalse(env.store.job(id)!!.mirrorRemovals)
        call("POST", "profiles/Nightly/apply", """{"syncs":["$id"],"removals":true}""")
        assertTrue(env.store.job(id)!!.mirrorRemovals)
        assertEquals(404, call("POST", "profiles/Nightly/apply", """{"syncs":["$id","nope"]}""").code)
        // null takes an option out.
        val less = call("PATCH", "profiles/Nightly", """{"every":null,"changes":null,"sameAlbum":true}""").obj
        assertFalse("every" in less || "changes" in less); assertEquals("strict", less.s("strictness")); assertEquals("true", less.s("sameAlbum"))
        val copied = call("POST", "profiles", """{"name":"As that sync","sync":"$id","strictness":"loose"}""").obj
        assertEquals("mirror", copied.s("changes")); assertEquals("loose", copied.s("strictness")); assertFalse("source" in copied || "target" in copied)
        assertEquals(2, call("GET", "profiles").arr.size)
        assertEquals(200, call("DELETE", "profiles/Nightly").code); assertEquals(404, call("GET", "profiles/Nightly").code)
    }

    @Test fun aNewSyncFromAProfileThroughTheApi() {
        call("POST", "profiles", """{"name":"Mirrored","changes":"mirror","strictness":"strict","studioOnly":true}""")
        val held = newSync(""","profile":"mirrored","policy":{"strictness":"lenient"}""")
        // What the call says itself wins; the removals wait for their yes.
        assertEquals("lenient", held.o("policy").s("strictness")); assertEquals("true", held.o("policy").s("studioOnly"))
        assertFalse(env.store.job(held.s("id")!!)!!.mirrorRemovals); assertTrue(held.s("profileNote")!!.contains("profileRemovals"))
        val yes = newSync(""","profile":"Mirrored","profileRemovals":true""")
        assertTrue(env.store.job(yes.s("id")!!)!!.mirrorRemovals); assertNull(yes["profileNote"])
        assertEquals(400, call("POST", "syncs", """{"source":{"service":"csv","playlist":"In"},"target":{"service":"csv","playlist":"Out"},"profile":"None"}""").code)
    }

    @Test fun everyPerSyncOptionThroughTheBulkApi() {
        val m = com.xlollx.songport.model.PlaylistRef("csv", "Lib", "Lib")
        env.store.upsertJob(com.xlollx.songport.model.SyncJob("r", "r", m, com.xlollx.songport.model.PlaylistRef("subsonic", "p", "p"), mirrorRemovals = true))
        env.store.upsertJob(com.xlollx.songport.model.SyncJob("n", "n", m, com.xlollx.songport.model.PlaylistRef("csv", "Out", "Out")))
        val r = call("POST", "syncs/bulk", """{"syncs":["r","n"],"keepOrder":true,"renews":true,"strictness":"strict","explicit":"clean","sameAlbum":true,"studioOnly":true,"artistsDiffer":true}""")
        assertEquals(r.text, 200, r.code)
        // Where the option applies: the order needs a target that moves tracks, "renews" a sync that mirrors.
        assertTrue(env.store.job("r")!!.keepOrder && env.store.job("r")!!.followsChanges)
        assertFalse(env.store.job("n")!!.keepOrder || env.store.job("n")!!.followsChanges)
        val rules = com.xlollx.songport.model.MatchPolicy(strictness = 1, explicit = -1, sameAlbum = true, studioOnly = true, artistsMayDiffer = true)
        assertEquals(rules, env.store.job("r")!!.policy); assertEquals(rules, env.store.job("n")!!.policy)
        // A field left out stays; false and the other names turn things back.
        call("POST", "syncs/bulk", """{"syncs":["r","n"],"keepOrder":false,"renews":false,"strictness":"loose","explicit":"either","studioOnly":false}""").also { assertEquals(it.text, 200, it.code) }
        assertFalse(env.store.job("r")!!.keepOrder || env.store.job("r")!!.followsChanges)
        assertEquals(rules.copy(strictness = -1, explicit = 0, studioOnly = false), env.store.job("n")!!.policy)
        assertEquals(400, call("POST", "syncs/bulk", """{"syncs":["r"],"strictness":"fierce"}""").code)
        assertEquals(400, call("POST", "syncs/bulk", """{"syncs":["r"],"explicit":"maybe"}""").code)
    }

    @Test fun aSyncSaysWhetherItsSourceIsStillAsAtItsLastRun() {
        var version = "v1"
        val csv = com.xlollx.songport.providers.Providers.byId("csv")!!
        com.xlollx.songport.providers.Providers.testDoubles = listOf(object : com.xlollx.songport.providers.MusicProvider by csv {
            override val id = "versioned"
            override suspend fun playlistVersion(ctx: com.xlollx.songport.platform.Env, playlistId: String): String? = version
        })
        try {
            env.store.upsertJob(com.xlollx.songport.model.SyncJob("f1", "Fresh", com.xlollx.songport.model.PlaylistRef("versioned", "In", "In"), com.xlollx.songport.model.PlaylistRef("csv", "Out", "Out"),
                lastRunEpoch = 1, sourceVersion = "v1"))
            assertEquals("current", call("GET", "syncs/f1?fresh=check").obj.s("fresh"))
            version = "v2"
            assertEquals("changed", call("GET", "syncs/f1?fresh=check").obj.s("fresh"))
            assertEquals("changed", call("GET", "syncs/f1").obj.s("fresh"))
            // Never run: not checked.
            env.store.upsertJob(com.xlollx.songport.model.SyncJob("f2", "New", com.xlollx.songport.model.PlaylistRef("versioned", "In", "In"), com.xlollx.songport.model.PlaylistRef("csv", "Out", "Out")))
            assertEquals(null, call("GET", "syncs/f2?fresh=check").obj["fresh"]?.takeIf { it !is kotlinx.serialization.json.JsonNull })
        } finally {
            com.xlollx.songport.providers.Providers.testDoubles = emptyList()
        }
    }

    @Test fun recentTransfersAreListedAndRemoved() {
        assertEquals(0, call("GET", "transfers").arr.size)
        val job = com.xlollx.songport.sync.Setlists.job("t1", "Muse at Forum", "In", com.xlollx.songport.model.PlaylistRef("csv", null, ""))
        env.store.upsertJob(job)
        env.store.addReport(com.xlollx.songport.model.SyncReport("rt", "t1", "Muse at Forum", System.currentTimeMillis(), 10, sourceCount = 3, added = 2,
            unmatched = listOf("Nobody - Lost"), unmatchedTracks = listOf(com.xlollx.songport.model.Track("x", "Lost", listOf("Nobody")))))
        val list = call("GET", "transfers").arr
        assertEquals(1, list.size)
        val t = list[0].jsonObject
        assertEquals("2", t.o("result").s("added"))
        assertEquals("1", t.o("result").s("toReview"))
        // Not a sync.
        assertTrue(call("GET", "syncs").arr.none { it.jsonObject.s("id") == "t1" })
        assertEquals(400, call("POST", "transfers", """{"file":"Nope","to":"csv"}""").code)
        assertEquals(400, call("POST", "transfers", """{"file":"In","to":"csv"}""").code)
        assertEquals(200, call("DELETE", "transfers/t1").code)
        assertEquals(0, call("GET", "transfers").arr.size)
        assertEquals(404, call("GET", "transfers/t1").code)
    }

    @Test fun aTransferCountsTheSongsTheServiceRefusedApartFromThoseAlreadyThere() {
        env.store.upsertJob(com.xlollx.songport.sync.Setlists.job("t2", "Muse at Wembley", "In", com.xlollx.songport.model.PlaylistRef("csv", null, "")))
        val lost = com.xlollx.songport.model.Track("x", "Lost", listOf("Nobody"))
        val kept = com.xlollx.songport.model.Track("y", "Kept", listOf("Somebody"))
        // Five songs: two added, one not found, one found and refused when added, one already there.
        env.store.addReport(com.xlollx.songport.model.SyncReport("rt2", "t2", "Muse at Wembley", System.currentTimeMillis(), 10, sourceCount = 5, added = 2,
            unmatched = listOf(lost.toString()), unmatchedTracks = listOf(lost, kept), rejected = mapOf("y" to "Item not found in library")))
        val r = call("GET", "transfers/t2").also { assertEquals(it.text, 200, it.code) }.obj.o("result")
        assertEquals("1", r.s("alreadyThere"))
        assertEquals("1", r.s("notFound"))
        assertEquals("1", r.s("rejected"))
        assertEquals("2", r.s("toReview"))
    }

    @Test fun extendingWithAiNeedsTheAiAndAPlaylist() {
        assertTrue(call("POST", "tools/ai/extend", """{"service":"csv","playlist":"In"}""").let { it.code == 400 && it.text.contains("Set up your AI") })
        com.xlollx.songport.ai.AiClient.save(env, com.xlollx.songport.ai.AiClient.Config(com.xlollx.songport.ai.AiClient.Vendor.OPENROUTER, "k", "m", ""))
        assertEquals(400, call("POST", "tools/ai/extend", """{"service":"csv","playlist":"Nope"}""").code)
        assertEquals(400, call("POST", "tools/ai/extend", """{"service":"csv","playlist":"In","into":"sideways"}""").code)
    }

    private fun waitTask(task: String) {
        val deadline = System.currentTimeMillis() + 20_000
        while (call("GET", "tasks/$task").obj.s("done") != "true" && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertEquals("null", call("GET", "tasks/$task").obj["error"].toString())
    }

    @Test fun newPlaylistsFromOne() {
        File(data, "csv/B.csv").writeText("title,artist\nZed,Alpha\nSong,Band\n")
        waitTask(call("POST", "services/csv/playlists/In/new", """{"op":"copy"}""").also { assertEquals(it.text, 202, it.code) }.obj.s("task")!!)
        assertTrue(File(data, "csv/In (copy).csv").readText().contains("Other Song"))
        waitTask(call("POST", "services/csv/playlists/B/new", """{"op":"sort","by":"artist","name":"Sorted"}""").obj.s("task")!!)
        val sorted = File(data, "csv/Sorted.csv").readLines().drop(1)
        assertTrue(sorted.toString(), sorted[0].contains("Alpha"))
        waitTask(call("POST", "services/csv/playlists/B/new", """{"op":"split","size":1,"name":"Part"}""").obj.s("task")!!)
        assertTrue(File(data, "csv/Part (part 2).csv").isFile)
        waitTask(call("POST", "services/csv/playlists/In/new", """{"op":"merge","with":["B"],"name":"Both"}""").obj.s("task")!!)
        // Song by Band is in both and twice in In: once.
        assertEquals(3, File(data, "csv/Both.csv").readLines().drop(1).size)
        assertEquals(400, call("POST", "services/csv/playlists/In/new", """{"op":"merge"}""").code)
        assertEquals(400, call("POST", "services/csv/playlists/In/new", """{"op":"fold"}""").code)
        assertEquals(404, call("POST", "services/csv/playlists/Nope/new", """{"op":"copy"}""").code)
    }

    @Test fun splitByArtistAlbumOrSongGroupTwoLevelSortAndPreview() {
        File(data, "csv/Mix.csv").writeText("title,artist,album\nA1,Queen,Jazz\nB1,Abba,Gold\nA2,Queen,Opera\nC1,Toto,IV\nB2,Abba,Arrival\nA3,Queen,Jazz\n")
        // Preview: nothing made, before and after answered at once.
        val pv = call("POST", "services/csv/playlists/Mix/new", """{"op":"split","parts":[{"name":"Q","artists":["queen"]},{"name":"Gold","albums":["Gold"],"songs":["C1"]}],"rest":"part","name":"Mix","preview":true}""")
        assertEquals(pv.text, 200, pv.code)
        val after = pv.obj["after"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Q", "Gold", "Mix (rest)"), after.map { it.s("name") })
        assertEquals(listOf(3, 2, 1), after.map { it["tracks"]!!.jsonArray.size })
        assertEquals(6, pv.obj["before"]!!.jsonArray[0].jsonObject["tracks"]!!.jsonArray.size)
        assertTrue(!File(data, "csv/Q.csv").exists())
        waitTask(call("POST", "services/csv/playlists/Mix/new", """{"op":"split","parts":[{"name":"Q","artists":["Queen"]},{"name":"Picked","positions":[2]}]}""").also { assertEquals(it.text, 202, it.code) }.obj.s("task")!!)
        assertEquals(3, File(data, "csv/Q.csv").readLines().drop(1).size)
        assertTrue(File(data, "csv/Picked.csv").readText().contains("B1"))
        assertTrue(!File(data, "csv/Mix (rest).csv").exists())
        waitTask(call("POST", "services/csv/playlists/Mix/new", """{"op":"group","by":"artist","name":"Grouped"}""").obj.s("task")!!)
        assertEquals(listOf("A1", "A2", "A3", "B1", "B2", "C1"), File(data, "csv/Grouped.csv").readLines().drop(1).map { l -> Regex("\\b[ABC][123]\\b").find(l)!!.value })
        waitTask(call("POST", "services/csv/playlists/Mix/new", """{"op":"sort","by":"artist","then":"album","name":"Two"}""").obj.s("task")!!)
        assertEquals(listOf("B2", "B1", "A1", "A3", "A2", "C1"), File(data, "csv/Two.csv").readLines().drop(1).map { l -> Regex("\\b[ABC][123]\\b").find(l)!!.value })
        // One part alone, six parts, a reverse second level, a group by title: refused.
        assertEquals(400, call("POST", "services/csv/playlists/Mix/new", """{"op":"split","parts":[{"artists":["Queen"]}]}""").code)
        assertEquals(400, call("POST", "services/csv/playlists/Mix/new", """{"op":"split","rest":"part","parts":[{"artists":["a"]},{"artists":["b"]},{"artists":["c"]},{"artists":["d"]},{"artists":["e"]}]}""").code)
        assertEquals(400, call("POST", "services/csv/playlists/Mix/new", """{"op":"sort","by":"artist","then":"reverse"}""").code)
        assertEquals(400, call("POST", "services/csv/playlists/Mix/new", """{"op":"group","by":"title"}""").code)
        assertEquals(400, call("POST", "services/csv/playlists/Mix/new", """{"op":"split"}""").code)
    }

    @Test fun aLibraryScanFindsSongsInSeveralPlaylists() {
        File(data, "csv/B.csv").writeText("title,artist\nZed,Alpha\nSong,Band\n")
        val r = call("GET", "services/csv/scan").also { assertEquals(it.text, 200, it.code) }.obj
        val repeats = r["repeats"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Song"), repeats.map { it.o("track").s("title") })
        assertEquals(2, repeats[0]["playlists"]!!.jsonArray.size)
        assertEquals(404, call("GET", "services/nope/scan").code)
    }

    @Test fun aPlaylistPastedAsText() {
        val r = call("POST", "files/text", """{"name":"Radio","text":"1. Moderat - A New Error\n2. Bonobo - Kerala\n"}""").also { assertEquals(it.text, 201, it.code) }.obj
        assertEquals("Radio.csv", r.s("name"))
        assertEquals("2", r.s("tracks"))
        assertTrue(File(data, "csv/Radio.csv").readText().contains("Kerala"))
        assertEquals(400, call("POST", "files/text", """{"text":"   "}""").code)
    }

    @Test fun theSongsATextNames() {
        val text = "What do you play?\\nVelmora - A Slow Ferry. Always.\\nTolvane - Meridda\\ntolvane - meridda\\nThis one - so good"
        val seen = call("POST", "tools/songs", """{"text":"$text"}""").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals(listOf("A Slow Ferry", "Meridda", "so good"), seen["songs"]!!.jsonArray.map { it.jsonObject.s("title") })
        assertEquals(listOf("true", "true", "false"), seen["songs"]!!.jsonArray.map { it.jsonObject.s("sure") })
        assertEquals("2", seen["songs"]!!.jsonArray[1].jsonObject.s("times"))
        assertFalse("looking saves nothing", File(data, "csv/Never skipped.csv").exists())
        val r = call("POST", "files/songs", """{"text":"$text","name":"Never skipped"}""").also { assertEquals(it.text, 201, it.code) }.obj
        assertEquals("Never skipped.csv", r.s("name")); assertEquals("only the sure ones", "2", r.s("tracks"))
        assertFalse(File(data, "csv/Never skipped.csv").readText().contains("so good"))
        assertEquals("3", call("POST", "files/songs", """{"text":"$text","all":true}""").obj.s("tracks"))
        assertTrue(call("POST", "tools/songs", """{"text":"https://www.reddit.com/r/Music/comments/abc/x/"}""").let { it.code == 400 && it.text.contains("send its text") })
        assertEquals(400, call("POST", "tools/songs", """{"text":"$text","ai":true}""").code)
        assertEquals(400, call("POST", "files/songs", """{"text":"no song here"}""").code)
    }

    @Test fun aSongLinkNeedsALinkAndAService() {
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        assertEquals(400, call("POST", "tracks/link", """{"service":"csv"}""").code)
        assertEquals(404, call("POST", "tracks/link", """{"link":"https://open.spotify.com/track/abc","service":"nope"}""").code)
        assertEquals(400, call("POST", "tracks/link", """{"link":"hello","service":"csv"}""").code)
    }

    @Test fun aConnectionTestAndYouTubesQuota() {
        val t = call("POST", "services/csv/test").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals(3, t["steps"]!!.jsonArray.size)
        assertEquals("true", t["steps"]!!.jsonArray[1].jsonObject.s("ok"))
        assertEquals(404, call("POST", "services/nope/test").code)
        env.store.update { it.copy(quota = mapOf("youtube" to com.xlollx.songport.data.QuotaDay(com.xlollx.songport.sync.QuotaMeter.dayKey(), 340))) }
        val yt = call("GET", "services/youtube").obj
        assertEquals("340", yt.o("quota").s("units"))
        assertEquals(null, call("GET", "services/csv").obj["quota"])
    }

    @Test fun aRoastNeedsTheAi() {
        assertTrue(call("POST", "tools/roast", """{"service":"csv","playlist":"In"}""").let { it.code == 400 && it.text.contains("Set up your AI") })
        assertEquals(400, call("POST", "tools/roast", """{"service":"csv","playlist":"In","level":"nuclear"}""").code)
    }

    @Test fun vanishedSongsFromAMirrorSyncsRuns() {
        assertEquals(0, call("GET", "vanished").arr.size)
        env.store.upsertJob(com.xlollx.songport.model.SyncJob("m1", "Mirror", com.xlollx.songport.model.PlaylistRef("csv", "In", "In"), com.xlollx.songport.model.PlaylistRef("csv", "Out", "Out"), mirrorRemovals = true))
        env.store.addReport(com.xlollx.songport.model.SyncReport("rm", "m1", "Mirror", 1_780_000_000_000, 10, sourceCount = 40, removed = 1, removedTracks = listOf(com.xlollx.songport.model.Track("g", "Gone Song", listOf("Ghost")))))
        val v = call("GET", "vanished").arr
        assertEquals(1, v.size)
        assertEquals("Gone Song", v[0].jsonObject.o("track").s("title"))
        assertEquals("m1", v[0].jsonObject.s("sync"))
    }

    @Test fun aPlaylistAsAUniversalLink() {
        val r = call("GET", "services/csv/playlists/In/link").also { assertEquals(it.text, 200, it.code) }.obj
        val l = r["links"]!!.jsonArray[0].jsonObject
        assertTrue(l.s("url")!!.startsWith("https://trackhop.org/open#"))
        assertEquals("3", l.s("total"))
        assertTrue(ShareLink.qrSvg("https://trackhop.org/open#short")!!.startsWith("<svg"))
        assertEquals(null, ShareLink.qrSvg("x".repeat(5000)))
        assertEquals(404, call("GET", "services/csv/playlists/Nope/link").code)
    }

    @Test fun twoSubscriptionsNeedTwoServices() {
        assertEquals(400, call("POST", "tools/overlap", """{"a":"csv","b":"csv"}""").code)
        val r = com.xlollx.songport.sync.LibraryOverlap.compute(listOf(com.xlollx.songport.model.Track("1", "Song", listOf("Band"))), listOf(com.xlollx.songport.model.Track("2", "Song", listOf("Band"))))
        assertTrue(Overlap.verdict(r, "A", "B").startsWith("Almost the same"))
    }

    @Test fun theCompatibilityOfTwoPlaylists() {
        File(data, "csv/B.csv").writeText("title,artist\nZed,Alpha\nSong,Band\n")
        val r = call("POST", "tools/compatibility", """{"a":{"service":"csv","playlist":"In"},"b":{"service":"csv","playlist":"B"}}""").also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals(1, r["common"]!!.jsonArray.size)
        assertTrue(r.s("score")!!.toInt() > 0)
        assertEquals(400, call("POST", "tools/compatibility", """{"a":{"service":"csv","playlist":"In"},"b":{"link":"not a link"}}""").code)
    }

    @Test fun markingAsListenedNeedsAListeningService() {
        assertTrue(call("POST", "listens", """{"service":"csv","playlist":"In"}""").let { it.code == 400 && it.text.contains("Pick Last.fm") })
        assertEquals(400, call("POST", "listens", "{}").code)
        assertEquals(1_795_000_000_000, Listened.time("1795000000000"))
        assertEquals(400, call("POST", "listens", """{"service":"csv","playlist":"In","at":"someday"}""").code)
    }

    @Test fun allTimeStatsFromAnExport() {
        assertEquals("null", call("GET", "tools/lifetime").text)
        val export = """[{"ts":"2024-03-01T10:00:00Z","ms_played":200000,"master_metadata_track_name":"Song","master_metadata_album_artist_name":"Band"},""" +
            """{"ts":"2025-03-01T10:00:00Z","ms_played":3800000,"master_metadata_track_name":"Long","master_metadata_album_artist_name":"Other"}]"""
        val s = call("PUT", "tools/lifetime", export).also { assertEquals(it.text, 200, it.code) }.obj
        assertEquals("2", s.s("plays"))
        assertEquals("Other", s["topArtists"]!!.jsonArray[0].jsonObject.s("name"))
        assertEquals("2", call("GET", "tools/lifetime").obj.s("plays"))
        assertEquals(400, call("PUT", "tools/lifetime", "hello").code)
        call("DELETE", "tools/lifetime")
        assertEquals("null", call("GET", "tools/lifetime").text)
    }

    @Test fun venuesFollowedAndTheDiaryNeedsAUser() {
        assertEquals(0, call("GET", "venues").obj["venues"]!!.jsonArray.size)
        assertEquals(200, call("POST", "venues", """{"id":"mb:123","name":"Magnolia","city":"Milan"}""").code)
        assertEquals("Magnolia", call("GET", "venues").obj["venues"]!!.jsonArray[0].jsonObject.s("name"))
        assertEquals(200, call("DELETE", "venues/mb:123").code)
        assertEquals(0, env.store.data.settings.followedVenues.size)
        assertEquals(400, call("POST", "venues", "{}").code)
        assertEquals(400, call("GET", "diary").code)
        // A list of one's own needs neither the user nor a key.
        assertEquals(400, call("POST", "diary", """{"csv":"title,artist\nA,B"}""").code)
        val added = call("POST", "diary", """{"csv":"date,artist,venue,city\n2001-05-06,First Band,Old Hall,Turin\nsoon,Later Band,,"}""").obj
        assertEquals(listOf("1", "0", "1"), listOf("added", "known", "skipped").map { added.s(it) })
        assertEquals("1", call("GET", "diary").obj.s("concerts"))
        assertEquals(200, call("DELETE", "diary").code)
        assertEquals(400, call("GET", "diary").code)
        assertEquals(409, call("GET", "records/mine").code)
    }

    @Test fun aDrawnCoverAndServicesThatTakeNone() {
        val a = CoverDraw.png(CoverDraw.gradient("Road trip", listOf("Band", "Other Band"), 0, 200))
        val b = CoverDraw.png(CoverDraw.gradient("Road trip", listOf("Band", "Other Band"), 1, 200))
        assertTrue(a.size > 100 && a[1] == 'P'.code.toByte())
        assertTrue(!a.contentEquals(b))
        assertTrue(a.contentEquals(CoverDraw.png(CoverDraw.gradient("Road trip", listOf("Band", "Other Band"), 0, 200))))
        env.store.updateSettings { it.copy(connectors = listOf("csv")) }
        val r = call("PUT", "services/csv/playlists/In/cover", """{"variant":2}""")
        assertTrue(r.text, r.code == 400 || r.code == 404)
    }

    @Test fun aCoverRequestCutShortIsRefusedNotTakenForTheFirstCover() {
        val set = ArrayList<String>()
        val covers = object : com.xlollx.songport.providers.MusicProvider by com.xlollx.songport.providers.LocalFilesProvider {
            override val canSetCover = true
            override suspend fun setPlaylistCover(ctx: com.xlollx.songport.platform.Env, playlistId: String, jpeg: ByteArray) { set += playlistId }
        }
        com.xlollx.songport.providers.Providers.testDoubles = listOf(covers)
        try {
            assertEquals(400, call("PUT", "services/csv/playlists/In/cover", "{\"variant\":").code)
            assertEquals(400, call("PUT", "services/csv/playlists/In/cover", "{\"variant\":\"two\"}").code)
            assertEquals(emptyList<String>(), set)
            assertEquals(200, call("PUT", "services/csv/playlists/In/cover", "{\"variant\":2}").code)
            assertEquals(listOf("In"), set)
        } finally { com.xlollx.songport.providers.Providers.testDoubles = emptyList() }
    }

    @Test fun sharedPlaylistsAsAMember() {
        assertEquals(0, call("GET", "shared").arr.size)
        assertEquals(400, call("POST", "shared", """{"link":"https://example.org","service":"csv"}""").code)
        val me = com.xlollx.songport.shared.Identity.create()
        val folder = com.xlollx.songport.shared.Invite("0123456789abcdef", "Friends", me.id, transport = com.xlollx.songport.shared.Invite.FOLDER).link()
        assertTrue(com.xlollx.songport.shared.Invite.parse(folder) != null)
        assertTrue(call("POST", "shared", """{"link":"$folder","service":"csv"}""").text.contains("shared folder"))
        assertEquals(404, call("DELETE", "shared/nope").code)
    }

    @Test fun addingAndRemovingDiscogsRecordsAsksForTheTokenAndForTheConfirmation() {
        assertEquals(409, call("POST", "records/mine", """{"kind":"wantlist","release":1}""").code)
        assertEquals(409, call("GET", "records/search?q=kid+a").code)
        com.xlollx.songport.sync.Records.saveToken(env, "TOKEN")
        assertEquals(400, call("GET", "records/search").code)
        assertEquals(400, call("POST", "records/mine", """{"kind":"shelf","release":1}""").code)
        assertEquals(400, call("POST", "records/mine", """{"kind":"wantlist"}""").code)
        // A removal that is not confirmed, names nothing, names a copy with no instance or too many: nothing is sent to Discogs.
        val unconfirmed = call("POST", "records/mine/remove", """{"kind":"wantlist","items":[{"release":1}]}""")
        assertEquals(400, unconfirmed.code); assertTrue(unconfirmed.text, unconfirmed.text.contains("Nothing was removed"))
        assertEquals(400, call("POST", "records/mine/remove", """{"kind":"wantlist","confirm":true,"items":[]}""").code)
        assertEquals(400, call("POST", "records/mine/remove", """{"kind":"collection","confirm":true,"items":[{"release":1}]}""").code)
        val many = (1..101).joinToString(",") { """{"release":$it,"instance":$it}""" }
        assertEquals(400, call("POST", "records/mine/remove", """{"kind":"collection","confirm":true,"items":[$many]}""").code)
        assertEquals(400, call("POST", "records/mine/bought", "{}").code)
    }
}
