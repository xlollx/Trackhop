package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.json
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * A new sync at a time of day starts at that time by itself, however it came to be, without a first
 * run by hand (found by the night test on 23/12/2026: it never did). The minute loop is asked at made-up moments.
 */
class FirstTimedRunTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newHttpClient()
    private val min = 60_000L
    private val day = 24 * 60 * min

    /** The time of day the syncs here are given: ten to eleven minutes from now, on a whole minute. */
    private val due = Instant.now().plus(11, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES).toEpochMilli()
    private val at = clock(due)
    private fun clock(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalTime().toString().take(5)

    @Before fun start() {
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        Features.v2 = true
        installServerConnectors()
        open(tmp.newFolder("data"))
        File(data, "csv").mkdirs()
        for (n in listOf("In", "Out", "Third")) File(data, "csv/$n.csv").writeText("title,artist\n" + if (n == "In") "Song,Band\n" else "")
    }

    /** Trackhop on [dir], as a start of the process finds it. */
    private fun open(dir: File) {
        data = dir
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        LocalKey.write(data, server.address.port)
        token = Api.newToken(env)
    }

    private fun close() { server.stop(0); runner.stop(); env.store.close(); LocalKey.reset() }

    @After fun stop() {
        close()
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        Features.v2 = Features.START
    }

    private fun sync(id: String, every: Int = 1440, at: String? = this.at, days: List<Int> = emptyList()) =
        Timing.apply(SyncJob(id, "Sync $id", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Out", "Out")), every, at, days)

    /** What one turn of the minute loop starts at [now]: syncs, and multi syncs by their id. */
    private fun tick(now: Long): List<String> = runBlocking {
        val began = ArrayList<String>()
        runner.tick(now, beginGroup = { began += it.id }, begin = { began += it.id })
        began
    }

    private fun ran(id: String, at: Long) = env.store.addReport(SyncReport("r-$id-$at", id, id, at, 0))

    /** [id] is quiet until its time and starts then, once. */
    private fun startsAtItsTime(id: String, time: Long = due) {
        assertTrue("before its time", id !in tick(time - min))
        assertTrue("at its time", id in tick(time + min / 2))
    }

    private fun call(method: String, path: String, body: String? = null): String {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertTrue(res.body(), res.statusCode() in 200..201)
        return res.body()
    }

    private fun idOf(body: String) = (Json.parseToJsonElement(body).jsonObject["id"] as kotlinx.serialization.json.JsonPrimitive).content
    private val ends = """"source":{"service":"csv","playlist":"In"},"target":{"service":"csv","playlist":"Out"}"""

    // ------------------------------------------------------------ one sync

    @Test fun aNewSyncAtATimeOfDayStartsByItself() {
        env.store.upsertJob(sync("a"))
        startsAtItsTime("a")
        ran("a", due + min / 2)
        assertTrue("once", (1..5).none { "a" in tick(due + it * min) })
        assertTrue("and every day after", "a" in tick(due + day + min))
    }

    /** One that a restore brought without its plugin waits for that: its first time is noted, and does not start it. */
    @Test fun aSyncThatWaitsForItsPluginIsNotStartedByItsFirstTime() {
        env.store.upsertJob(sync("a").copy(source = PlaylistRef("org.example.gone", "In", "In")))
        env.store.update { it.copy(pluginWaits = setOf("a")) }
        assertTrue((0..3).none { "a" in tick(due + it * day + min) })
        assertTrue(env.store.job("a")!!.timedFrom > 0)
        // The plugin is here: at its time, as before.
        env.store.upsertJob(env.store.job("a")!!.copy(source = PlaylistRef("csv", "In", "In")))
        startsAtItsTime("a")
        assertEquals(emptySet<String>(), env.store.data.pluginWaits)
    }

    @Test fun aNewSyncOnDaysOfTheWeekStartsByItself() {
        val on = Instant.ofEpochMilli(due + 2 * day).atZone(ZoneId.systemDefault())
        env.store.upsertJob(sync("a", 10080, days = listOf(on.dayOfWeek.value)))
        val then = on.toLocalDate().atTime(java.time.LocalTime.parse(at)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue(tick(then - day + min).isEmpty())
        startsAtItsTime("a", then)
    }

    @Test fun aTimePassedWhileTrackhopWasOffIsRunAtTheStart() {
        env.store.upsertJob(sync("a"))
        assertTrue(tick(due - 5 * min).isEmpty())
        val dir = data
        close(); open(dir)
        assertEquals(listOf("a"), tick(due + 3 * 60 * min))
    }

    // ------------------------------------------------------------ syncs from before this version

    @Test fun oldSyncsThatNeverRanWaitForTheirNextTimeAndDoNotStartAtTheUpdate() {
        val dir = data
        close()
        // As 2.4.6 wrote them, weeks ago: nothing says since when their time counts.
        val old = StoreData(jobs = listOf(sync("late", at = clock(due - 60 * min)), sync("soon"), sync("hours", every = 180, at = null).copy(lastRunEpoch = due)))
        File(dir, "store.json").writeText(json.encodeToString(StoreData.serializer(), old).replace(Regex(""","timedFrom":\d+"""), ""))
        open(dir)
        assertTrue("none at the update", tick(due - 5 * min).isEmpty())
        assertEquals(listOf("soon"), tick(due + min))
        ran("soon", due + min)
        assertTrue(tick(due + 23 * 60 * min - min).none { it == "late" })
        assertTrue("late" in tick(due + 23 * 60 * min + min))
    }

    // ------------------------------------------------------------ its time changed, turned off and on

    @Test fun aNewTimeOfASyncThatNeverRanCountsFromTheChange() {
        env.store.upsertJob(sync("a", at = clock(due - 60 * min)))
        call("PATCH", "syncs/a", """{"at":"$at"}""")
        startsAtItsTime("a")
        // Changed after its time had come and before it ran: the new time is the one that counts.
        call("PATCH", "syncs/a", """{"at":"${clock(due - 120 * min)}"}""")
        assertTrue(tick(due + min).isEmpty())
        // A change of anything else leaves it due.
        call("PATCH", "syncs/a", """{"at":"$at"}""")
        call("PATCH", "syncs/a", """{"name":"Other name"}""")
        assertEquals(listOf("a"), tick(due + min))
    }

    @Test fun offItWaitsAndOnAgainItStartsAtItsNextTime() {
        env.store.upsertJob(sync("a").copy(enabled = false))
        assertTrue(tick(due + min).isEmpty())
        env.store.changeJob("a") { it.copy(enabled = true) }
        startsAtItsTime("a")
    }

    // ------------------------------------------------------------ every way to make one

    @Test fun madeByTheApiTheCommandLineAndThePage() {
        val byApi = idOf(call("POST", "syncs", """{$ends,"schedule":"daily","at":"$at"}"""))
        val err = ByteArrayOutputStream()
        val code = Cli.run(listOf("new", "csv", "In", "csv", "--name", "Copy", "--schedule", "daily", "--at", at), emptyMap(), PrintStream(ByteArrayOutputStream()), PrintStream(err, true)) { data }
        assertEquals(err.toString(), 0, code)
        val byCli = env.store.data.jobs.first { it.name == "Copy" }.id
        val form = "src=csv&dst=csv&srcPlaylist=In&dstPlaylist=Third&name=Form&schedule=DAILY&every=1440&at=${at.replace(":", "%3A")}"
        val page = client.send(
            HttpRequest.newBuilder(URI("$base/syncs")).header("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString("x:sekret".toByteArray()))
                .header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        val byPage = env.store.data.jobs.firstOrNull { it.name == "Form" }?.id ?: error("${page.statusCode()} ${page.headers().map()} ${page.body().take(300)}")
        assertTrue("before", tick(due - min).isEmpty())
        assertEquals(setOf(byApi, byCli, byPage), tick(due + min).toSet())
    }

    @Test fun aSyncHandedOverByThePhoneRunsHereAtItsTime() {
        val job = sync("phone").copy(lastRunEpoch = due - 5 * day)
        val id = idOf(call("POST", "syncs", HandOver.body(job, HandOver.Plan.Ready("csv", "csv")).toString()))
        startsAtItsTime(id)
    }

    @Test fun aMultiSyncMadeHereOrHandedOverRunsAtItsTime() {
        val g = NwayEdit.create(env, NwayEdit.Draft("Mix", NwayEdit.Item("csv", "In", "In"), listOf(
            NwayEdit.Item("csv", "Out", "Out", mode = NwayEdit.Mode.EXACT), NwayEdit.Item("csv", "Third", "Third", mode = NwayEdit.Mode.TWO_WAY))),
            { Timing.apply(it, 1440, at, emptyList()) })
        assertTrue(tick(due - min).isEmpty())
        assertEquals("as one, none of its syncs alone", listOf(g.id), tick(due + min))
        val members = Nway.members(env.store.data.jobs, g.id)
        val body = HandOver.groupBody(g, members, HandOver.Plan.Group(mapOf("csv" to "csv"))).toString()
        close(); open(tmp.newFolder("server"))
        File(data, "csv").mkdirs(); for (n in listOf("In", "Out", "Third")) File(data, "csv/$n.csv").writeText("title,artist\n")
        call("POST", "multi", body)
        assertTrue(tick(due - min).isEmpty())
        assertEquals(listOf(g.id), tick(due + min))
        // Every sync of it has run: quiet until tomorrow.
        Nway.jobsOf(env.store.data, g.id).forEach { ran(it.id, due + min) }
        assertTrue(tick(due + 2 * min).isEmpty())
    }

    @Test fun syncsOfASavedScheduleStartWithItAndFollowItsChange() {
        env.store.update { d -> Schedules.save(d, SavedSchedule("m", "Morning", 1440, clock(due - 60 * min))) }
        env.store.upsertJob(sync("a").copy(scheduleId = "m")); env.store.upsertJob(sync("b").copy(scheduleId = "m"))
        assertTrue(tick(due + min).isEmpty())
        env.store.update { d -> Schedules.save(d, SavedSchedule("m", "Morning", 1440, at)) }
        assertTrue(tick(due - min).isEmpty())
        assertEquals(listOf("a", "b"), tick(due + min).sorted())
    }

    @Test fun aConfigurationFileFromWeeksAgoStartsNothingAtTheImport() {
        env.store.upsertJob(sync("a", at = clock(due - 60 * min)))
        val text = ConfigBackup.export(env, "test", history = true)
        // The file is old: whatever moment it carries has long passed.
        val weeksAgo = text.replace(Regex(""""timedFrom": \d+"""), "\"timedFrom\": ${due - 30 * day}")
        env.store.deleteJob("a")
        ConfigBackup.import(env, ConfigBackup.read(weeksAgo))
        assertTrue(tick(due).isEmpty())
        assertEquals(listOf("a"), tick(due + 23 * 60 * min + min))
    }
}
