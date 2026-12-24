package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.DailyLimit
import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** A sync stopped by the quota of the day goes on by itself after it renews, one run a day, until the copy is done. */
class DailyResumeTest {
    private lateinit var env: ContractEnv
    private val src = object : MemoryService("msrc") {
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { srcReads++; return super.tracks(ctx, playlistId) }
    }
    private var srcReads = 0
    private val dst = YouTubeLike()

    /** The time of the tests: 15:00 in Rome, 06:00 in California. */
    private var now = at("2026-12-22T14:00:00Z")
    private fun at(s: String) = Instant.parse(s).toEpochMilli()
    private val MIN = 60_000L

    /** A hundred searches a day, midnight to midnight in California, for every sync that uses it. */
    private inner class YouTubeLike : MemoryService("youtube") {
        val searches = HashMap<Long, Int>()
        var addsLeft = Int.MAX_VALUE
        var reads = 0
        fun out(): Nothing = QuotaMeter.renewal(now).let { throw ProviderException("yt_used_up", DailyLimit("09:00", it), 403) }
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            val day = QuotaMeter.renewal(now)
            if ((searches[day] ?: 0) >= 100) out()
            searches.merge(day, 1, Int::plus)
            return super.search(ctx, track)
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            if (addsLeft < tracks.size) out()
            addsLeft -= tracks.size
            super.addTracks(ctx, playlistId, tracks)
        }
        /** Others used the units of the day too: nothing is read. */
        var unitsOut = false
        var infos = 0
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; if (unitsOut) out(); return super.tracks(ctx, playlistId) }
        override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist { infos++; if (unitsOut) out(); return super.playlistInfo(ctx, playlistId) }
        /** Everybody else on the same key used the searches of the day that is on. */
        fun othersTookTheSearches() { searches[QuotaMeter.renewal(now)] = 100 }
        fun searchesToday() = searches[QuotaMeter.renewal(now)] ?: 0
    }

    @Before fun setUp() { env = ContractEnv(); Providers.testDoubles = listOf(src, dst) }
    @After fun tearDown() { Providers.testDoubles = emptyList(); BuildDefaults.shared = false }

    /** Real words, so that no song is taken for another. */
    private val words = listOf("amber", "birch", "cobalt", "dune", "ember", "fjord", "glacier", "harbor", "indigo", "juniper", "kestrel", "lagoon", "meadow", "nectar", "opal", "prairie", "quartz")
    private fun title(i: Int) = "${words[i % 17]} ${words[(i / 17) % 17]} ${words[(i * 7 + 3) % 17]} $i"

    private fun sync(id: String, songs: Int, change: (SyncJob) -> SyncJob = { it }): SyncJob {
        val list = (1..songs).map { Track(id = "$id-$it", title = "$id ${title(it)}", artists = listOf("Band $it"), durationMs = 200_000L + it * 1_000) }
        src.lists["p$id"] = list.toMutableList()
        src.versions["p$id"] = "v1"
        dst.catalogue += list.map { it.copy(id = "y${it.id}") }
        dst.lists["t$id"] = ArrayList()
        return change(SyncJob(id = id, name = id, source = PlaylistRef("msrc", "p$id", id), target = PlaylistRef("youtube", "t$id", id))).also { env.store.upsertJob(it) }
    }

    private fun run(id: String, unattended: Boolean = false): SyncReport =
        runBlocking { SyncEngine(env, clock = { now }).run(env.store.job(id)!!, unattended = unattended) }.also { runs += id to now }

    /** Every run of a test: which sync, and when. */
    private val runs = ArrayList<Pair<String, Long>>()

    /** The minute loop of a scheduler, until [until]: only what goes on by itself, one at a time. */
    private fun passUntil(until: Long) {
        while (now < until) {
            now += 5 * MIN
            for (j in DailyResume.due(env.store.data, now)) if (DailyResume.turn(env.store.data, j.id, now, emptySet()) == DailyResume.Turn.Run) run(j.id, unattended = true)
        }
    }

    private fun plan(id: String) = DailyResume.active(env.store.data, id)

    @Test fun aLongPlaylistCompletesInThreeDaysWithoutATouch() {
        sync("a", 250)
        val first = run("a")
        assertTrue(first.ok)
        assertEquals(100, dst.lists["ta"]!!.size)
        assertEquals("youtube" to at("2026-12-23T08:00:00Z"), first.dailyStop!!.let { it.service to it.renews })
        assertEquals("the song to ask for first", "a-101", first.dailyStop!!.next!!.id)
        passUntil(at("2026-12-23T08:05:00Z"))
        assertEquals("nothing before the renewal", 1, runs.size)
        passUntil(at("2026-12-27T00:00:00Z"))
        assertEquals("one run a day, a few minutes after the renewal", listOf("2026-12-22T14:00:00Z", "2026-12-23T08:10:00Z", "2026-12-24T08:10:00Z").map { at(it) }, runs.map { it.second })
        val got = dst.lists["ta"]!!.map { it.id }
        assertEquals(250, got.size)
        assertEquals("no song twice", 250, got.toSet().size)
        assertNull("the copy is done: nothing more by itself", plan("a"))
        assertEquals("a sync by hand only is by hand only again", Schedule.MANUAL, env.store.job("a")!!.schedule)
        assertNull(DailyResume.nextRun(env.store.data, env.store.job("a")!!, now))
    }

    @Test fun aRunByHandInBetweenMakesNoSecondOne() {
        sync("a", 150)
        run("a")
        now += 60 * MIN
        run("a")
        assertEquals("still tomorrow", at("2026-12-23T08:10:00Z"), plan("a")!!.at)
        // By hand after the renewal, before its time: the copy is done and nothing is left to go on with.
        now = at("2026-12-23T08:03:00Z")
        run("a")
        assertNull(plan("a"))
        passUntil(at("2026-12-25T00:00:00Z"))
        assertEquals(3, runs.size)
        assertEquals(150, dst.lists["ta"]!!.toSet().size)
    }

    @Test fun theClocksChangingMoveNothing() {
        // California went to summer time on 14 March 2027, Europe goes on the 28th.
        for ((stopped, goesOn) in listOf(
            "2027-03-13T15:00:00Z" to "2027-03-14T08:10:00Z",
            "2027-03-14T15:00:00Z" to "2027-03-15T07:10:00Z",
            "2027-03-27T15:00:00Z" to "2027-03-28T07:10:00Z",
            "2026-10-31T15:00:00Z" to "2026-11-01T07:10:00Z",
            "2026-11-01T15:00:00Z" to "2026-11-02T08:10:00Z",
        )) assertEquals(stopped, at(goesOn), QuotaMeter.renewal(at(stopped)) + DailyResume.DELAY_MS)
        assertEquals("the hour said to the user is the same moment", "09:00", QuotaMeter.renewsAt(Instant.parse("2027-03-27T15:00:00Z"), ZoneId.of("Europe/Rome")))
    }

    @Test fun twoSyncsOnTheSameLimitGoOneAfterTheOther() {
        sync("a", 180); sync("b", 60)
        run("a")
        now += 10 * MIN
        val b = run("b")
        assertEquals("nothing left for the second one today", 0, b.added)
        assertEquals(at("2026-12-23T08:10:00Z"), plan("a")!!.at)
        assertEquals(at("2026-12-23T08:25:00Z"), plan("b")!!.at)
        passUntil(at("2026-12-26T00:00:00Z"))
        // 80 for the first, 20 for the second, which ends a day later.
        assertEquals(listOf("a", "b", "a", "b", "b"), runs.map { it.first })
        assertEquals(180, dst.lists["ta"]!!.size)
        assertEquals(60, dst.lists["tb"]!!.size)
    }

    @Test fun theFirstThatTakesItAllSendsTheOthersToTheNextDay() {
        sync("a", 250); sync("b", 60)
        run("a"); now += 10 * MIN; run("b")
        now = plan("a")!!.at
        run("a", unattended = true)
        assertEquals("the second does not start only to be refused", at("2026-12-24T08:25:00Z"), plan("b")!!.at)
    }

    @Test fun neverAtOnceWithAnotherRunOnTheSameQuota() {
        sync("a", 180); sync("b", 60)
        run("a")
        now = plan("a")!!.at
        val d = env.store.data
        assertEquals(DailyResume.Turn.Run, DailyResume.turn(d, "a", now, emptySet()))
        assertEquals("b runs now, by hand or by its schedule", DailyResume.Turn.Wait(now + DailyResume.RETRY_MS), DailyResume.turn(d, "a", now, setOf("b")))
        assertEquals(DailyResume.Turn.Wait(now), DailyResume.turn(d, "a", now - 1, emptySet()))
    }

    @Test fun aRestartInTheMiddleLosesNothing() {
        sync("a", 150)
        run("a")
        env.store.flush()
        val again = FileStore(env.store.dir)
        assertEquals(plan("a"), DailyResume.active(again.data, "a"))
        assertEquals(listOf("a"), DailyResume.due(again.data, at("2026-12-23T08:10:00Z")).map { it.id })
        // Killed during the continuation (no report): it is still due at the next start, and adds no song twice.
        now = plan("a")!!.at
        env.store.putMatches((101..120).associate { FileStore.cacheKey("msrc", "a-$it", "youtube") to "ya-$it" })
        dst.lists["ta"]!! += dst.catalogue.filter { it.id in setOf("ya-101", "ya-102") }
        assertEquals(listOf("a"), DailyResume.due(env.store.data, now).map { it.id })
        run("a", unattended = true)
        assertEquals(150, dst.lists["ta"]!!.size)
        assertEquals(150, dst.lists["ta"]!!.map { it.id }.toSet().size)
    }

    @Test fun pausedDeletedHandedOverOrChangedItDoesNotGoOn() {
        sync("a", 150)
        run("a")
        val d = env.store.data
        assertNotNull(DailyResume.active(d, "a"))
        fun with(change: (SyncJob) -> SyncJob) = d.copy(jobs = d.jobs.map(change))
        assertNull("paused", DailyResume.active(with { it.copy(enabled = false) }, "a"))
        assertNull(DailyResume.state(with { it.copy(enabled = false) }, d.jobs.first().copy(enabled = false)))
        assertNull("on the server", DailyResume.active(d.copy(handedOver = mapOf("a" to HandedOver("s", 0, true))), "a"))
        assertNull("another destination: another copy", DailyResume.active(with { it.copy(target = PlaylistRef("youtube", "other", "o")) }, "a"))
        assertEquals("a new name is the same copy", plan("a"), DailyResume.active(with { it.copy(name = "New", wifiOnly = true) }, "a"))
        assertTrue("back from the server: nothing starts by itself", HandOver.takenBack(d.copy(handedOver = mapOf("a" to HandedOver("s", 0, true))), "a").dailyResume.isEmpty())
        env.store.deleteJob("a")
        assertTrue(env.store.data.dailyResume.isEmpty())
    }

    @Test fun thePersonCanStopItAndTurnItOnAgain() {
        val job = sync("a", 250)
        run("a")
        fun state() = DailyResume.state(env.store.data, env.store.job("a")!!)
        assertEquals(DailyResume.State(true, at("2026-12-23T08:10:00Z"), "youtube"), state())
        env.store.update { DailyResume.set(it, "a", false) }
        assertNull(plan("a"))
        assertFalse(state()!!.on)
        // By hand it still runs, and stopping again it stays as the person chose.
        now = at("2026-12-23T10:00:00Z")
        run("a")
        assertNull(plan("a"))
        env.store.update { DailyResume.set(it, "a", true) }
        assertEquals(at("2026-12-24T08:10:00Z"), plan("a")!!.at)
        passUntil(at("2026-12-26T00:00:00Z"))
        assertEquals(250, dst.lists["ta"]!!.size)
        assertNull(state())
        assertEquals("nothing to turn on for a sync that is done", env.store.data, DailyResume.set(env.store.data, job.id, true))
    }

    @Test fun aRunStoppedByThePersonDoesNotComeBack() {
        sync("a", 150)
        run("a")
        now = plan("a")!!.at
        val r = runBlocking { SyncEngine(env, clock = { now }).run(env.store.job("a")!!, unattended = true) { throw SyncStoppedException("stopped") } }
        assertFalse(r.ok)
        assertNull(plan("a"))
        assertEquals("the card offers to go on", false, DailyResume.state(env.store.data, env.store.job("a")!!)?.on)
    }

    @Test fun noRemovalFromASearchCutShort() {
        sync("a", 150) { it.copy(mirrorRemovals = true) }
        dst.lists["ta"]!! += Track(id = "extra", title = "Not in the source", artists = listOf("Other"), durationMs = 100_000)
        val r = run("a")
        assertEquals(0, r.removed)
        assertTrue(dst.lists["ta"]!!.any { it.id == "extra" })
        passUntil(at("2026-12-24T00:00:00Z"))
        assertFalse("once every song was looked for, the mirror does its part", dst.lists["ta"]!!.any { it.id == "extra" })
        assertEquals(150, dst.lists["ta"]!!.size)
    }

    @Test fun theLimitOnAddingGoesOnToo() {
        sync("a", 80)
        dst.addsLeft = 50
        val r = run("a")
        assertEquals(50, r.added)
        assertEquals(30, r.notAdded.size)
        assertEquals("youtube", r.dailyStop?.service)
        dst.addsLeft = Int.MAX_VALUE
        passUntil(at("2026-12-24T00:00:00Z"))
        assertEquals(80, dst.lists["ta"]!!.map { it.id }.toSet().size)
        assertNull(plan("a"))
    }

    @Test fun aScheduledRunNeverSkipsAnUnchangedSourceWithSongsLeft() {
        sync("a", 150) { it.copy(schedule = Schedule.HOURLY) }
        run("a", unattended = true)
        now = plan("a")!!.at
        val r = run("a", unattended = true)
        assertFalse(r.skipped)
        assertEquals(150, dst.lists["ta"]!!.size)
        // Done: now it is skipped as ever.
        now += 60 * MIN
        assertTrue(run("a", unattended = true).skipped)
    }

    @Test fun otherFailuresAreTriedADayApartAndNotForEver() {
        val job = sync("a", 150)
        run("a")
        fun fail(net: String? = null, at: Long): DailyResume.Plan? {
            env.store.addReport(SyncReport("r$at$net", job.id, job.name, at, 1_000, error = "500", netError = net))
            return plan("a")
        }
        val due = plan("a")!!.at
        assertEquals("a failure by hand before its time changes nothing", due, fail(at = due - 60 * MIN)!!.at)
        assertEquals("no network: shortly", due + 1_000 + DailyResume.RETRY_MS, fail("TIMEOUT", due)!!.at)
        assertEquals(at("2026-12-24T08:10:00Z"), fail(at = due + 16 * MIN)!!.at)
        assertEquals(at("2026-12-25T08:10:00Z"), fail(at = plan("a")!!.at)!!.at)
        assertNull("three days in a row: for the person to look at", fail(at = plan("a")!!.at))
    }

    @Test fun aSyncStoppedBeforeTheUpdateWaitsForThePerson() {
        // What 2.4.5 left: the search stopped early, nothing more said.
        val job = sync("a", 150)
        val end = now - 5 * 24 * 60 * MIN
        val note = "Cercati 100 brani su 150, poi il limite giornaliero di YouTube si è esaurito (lo decide Google, non Trackhop)."
        env.store.addReport(SyncReport("old", "a", "a", end, 0, sourceCount = 150, added = 100, searchInterrupted = true, notes = listOf(note)))
        assertTrue("nothing starts by itself days after", DailyResume.due(env.store.data, now).isEmpty())
        assertEquals(DailyResume.State(false, 0, "youtube"), DailyResume.state(env.store.data, env.store.job("a")!!))
        env.store.update { DailyResume.set(it, "a", true) }
        assertEquals("the quota renewed long ago: now", listOf("a"), DailyResume.due(env.store.data, now).map { it.id })
        // Not towards another service, where the same line means a pause of minutes.
        val other = job.copy(id = "b", lastReportId = "old")
        assertNotNull(DailyResume.state(env.store.data, other))
        assertNull(DailyResume.state(env.store.data, other.copy(target = PlaylistRef("tidal", "x", "x"))))
        assertNull("nor another way to the same service, which has no quota", DailyResume.state(env.store.data, other.copy(target = PlaylistRef("ytm", "x", "x"))))
    }

    /** Its search towards YouTube stopped for another reason (too many requests, a session): never said to be the day's limit. */
    @Test fun anOldSearchCutShortByAnythingElseIsNoDailyLimit() {
        val job = sync("a", 150)
        for (note in listOf(emptyList(), listOf("100 of 150 tracks searched, then the service asked for a longer pause (YouTube: too many requests). This is a limit of the service, not a Trackhop error."))) {
            env.store.addReport(SyncReport("old${note.size}", "a", "a", now - 60 * MIN, 0, sourceCount = 150, added = 100, searchInterrupted = true, notes = note))
            assertNull(DailyResume.state(env.store.data, env.store.job("a")!!))
            assertEquals("nor turned on as one", env.store.data, DailyResume.set(env.store.data, job.id, true))
        }
    }

    /** The two notes an older version left, in each of its languages: only the one of the day's limit names Google, who sets it. */
    @Test fun theOldNoteOfTheLimitIsToldFromTheOtherInEveryLanguage() {
        val files = java.io.File("../app/src/main/res").listFiles()!!.map { java.io.File(it, "strings.xml") }.filter { it.exists() }
        val both = files.map { it.readText() }.filter { "note_search_daily" in it }
        assertTrue("${both.size}", both.size >= 12)
        for (xml in both) {
            fun text(name: String) = Regex("name=\"$name\">([^<]*)<").find(xml)!!.groupValues[1]
            assertTrue(DailyResume.saysDailyLimit(text("note_search_daily")))
            assertFalse(DailyResume.saysDailyLimit(text("note_search_interrupted")))
        }
    }

    @Test fun aStoreFromBeforeIsRead() {
        val old = com.xlollx.songport.net.json.decodeFromString(StoreData.serializer(),
            """{"jobs":[{"id":"a","name":"a","source":{"provider":"msrc"},"target":{"provider":"youtube"}}],"reports":[{"id":"r","jobId":"a","jobName":"a","startedEpoch":1,"durationMs":1,"searchInterrupted":true}]}""")
        assertTrue(old.dailyResume.isEmpty())
        assertNull(old.reports.single().dailyStop)
        assertTrue(old.reports.single().unfinished)
    }

    @Test fun aOneOffTransferIsKeptWhileItGoesOn() {
        sync("a", 150) { it.copy(oneOff = true, createdEpoch = now - 8 * 24 * 60 * MIN) }
        assertEquals(listOf("a"), OneOffs.over(env.store.data, now))
        run("a")
        assertTrue(OneOffs.over(env.store.data, now).isEmpty())
    }

    // ------------------------------------------------------------------ the key built into the app, shared by everybody who has none of their own

    private val HOUR = 60 * MIN

    @Test fun onTheSharedKeyEverySyncHasItsOwnMomentAfterTheRenewal() {
        BuildDefaults.shared = true
        val renews = at("2026-12-23T08:00:00Z")
        val waits = (1..2_000).map { i ->
            val id = java.util.UUID.nameUUIDFromBytes("install $i".toByteArray()).toString()
            val d = StoreData(jobs = listOf(SyncJob(id, id, PlaylistRef("msrc", "p", "p"), PlaylistRef("youtube", "t", "t"))))
            val report = SyncReport("r", id, id, now, 0, sourceCount = 250, added = 100, searchInterrupted = true, dailyStop = DailyStop("youtube", renews))
            val at = DailyResume.after(d, report)[id]!!.at
            assertEquals("the same every time", at, DailyResume.after(d, report)[id]!!.at)
            at - renews
        }
        assertTrue("never before the ten minutes", waits.min() >= 10 * MIN)
        assertTrue("nor later than an hour and a half after them", waits.max() <= 100 * MIN)
        val perTen = waits.groupingBy { (it - 10 * MIN) / (10 * MIN) }.eachCount()
        assertTrue("spread evenly: $perTen", (0L..8L).all { (perTen[it] ?: 0) in 150..300 })
    }

    @Test fun withAKeyOfTheirOwnItStaysTenMinutes() {
        sync("a", 150)
        run("a")
        assertEquals("a server's key is its owner's", at("2026-12-23T08:10:00Z"), plan("a")!!.at)
        BuildDefaults.shared = true
        env.store.updateSettings { it.copy(clientIds = mapOf("youtube" to "mine.apps.googleusercontent.com")) }
        now += MIN
        run("a")
        assertEquals(at("2026-12-23T08:10:00Z"), plan("a")!!.at)
        env.store.updateSettings { it.copy(clientIds = mapOf("youtube" to " ")) }
        now += MIN
        run("a")
        assertTrue("an empty field is no key", plan("a")!!.at > at("2026-12-23T08:10:00Z"))
    }

    @Test fun onTheSharedKeyTheTimeSaidIsTheTimeItRuns() {
        BuildDefaults.shared = true
        sync("a", 180); sync("b", 60)
        run("a"); now += 10 * MIN; run("b")
        val a = plan("a")!!.at
        assertEquals("one after the other as ever", a + DailyResume.GAP_MS, plan("b")!!.at)
        assertEquals(a, DailyResume.state(env.store.data, env.store.job("a")!!)!!.at)
        assertEquals(a, DailyResume.nextRun(env.store.data, env.store.job("a")!!, now))
        env.store.update { DailyResume.set(DailyResume.set(it, "a", false), "a", true) }
        assertEquals("turned off and on again", a, plan("a")!!.at)
        passUntil(at("2026-12-23T12:00:00Z"))
        assertTrue(runs[2].second in a until a + 5 * MIN)
    }

    @Test fun refusedAtOnceItWaitsForTheNextDayWithoutReadingTheLists() {
        BuildDefaults.shared = true
        sync("a", 250)
        run("a")
        val before = env.store.job("a")!!.lastReportId
        env.store.update { d -> d.copy(dailyResume = d.dailyResume.mapValues { it.value.copy(failures = 2) }) }
        val first = plan("a")!!.at
        for (day in 1..5) {
            now = plan("a")!!.at
            dst.othersTookTheSearches(); dst.reads = 0; srcReads = 0
            val r = run("a", unattended = true)
            assertTrue("no failure", r.ok)
            assertEquals("nothing read on YouTube", 0, dst.reads)
            assertEquals("nor on the source", 0, srcReads)
            assertEquals("the same moment of the next day", first + day * 24 * HOUR, plan("a")!!.at)
            assertEquals("not a failure", 2, plan("a")!!.failures)
            assertEquals("the card keeps the lists of the run that read them", before, FileStore.listedReport(env.store.data, env.store.job("a")!!)!!.id)
        }
        assertEquals("one line in the history, not one a day", 2, env.store.data.reports.size)
        // Its turn at last: the hundred searches all go to new songs, the one asked first among them.
        now = plan("a")!!.at
        val r = run("a", unattended = true)
        assertEquals(100, r.added)
        assertEquals(100, dst.searchesToday())
        assertEquals(200, dst.lists["ta"]!!.map { it.id }.toSet().size)
        assertEquals(0, plan("a")!!.failures)
    }

    @Test fun withNoSearchLeftToDoTheListIsAskedForInOneCall() {
        sync("a", 80)
        dst.addsLeft = 50
        run("a")
        now = plan("a")!!.at
        dst.unitsOut = true; dst.reads = 0; srcReads = 0; dst.infos = 0
        val r = run("a", unattended = true)
        assertTrue(r.ok)
        assertEquals(1, dst.infos)
        assertEquals(0, dst.reads + srcReads)
        assertEquals(at("2026-12-24T08:10:00Z"), plan("a")!!.at)
        assertEquals(0, plan("a")!!.failures)
        dst.unitsOut = false; dst.addsLeft = Int.MAX_VALUE
        now = plan("a")!!.at
        run("a", unattended = true)
        assertEquals(80, dst.lists["ta"]!!.map { it.id }.toSet().size)
        assertNull(plan("a"))
    }

    @Test fun aListRefusedForTheLimitIsNoFailureEither() {
        sync("a", 150)
        // By hand, with the units of the day gone: the run cannot go on, and says until when.
        dst.unitsOut = true
        val r = run("a")
        assertFalse(r.ok)
        assertEquals(DailyStop("youtube", at("2026-12-23T08:00:00Z")), r.dailyStop)
        assertEquals(0, plan("a")!!.failures)
        assertEquals(at("2026-12-23T08:10:00Z"), plan("a")!!.at)
    }

    @Test fun aSongAskedFirstThatIsNotThereIsNotFoundAsEver() {
        sync("a", 101)
        run("a")
        dst.catalogue.removeAll { it.id == "ya-101" }
        now = plan("a")!!.at
        val r = run("a", unattended = true)
        assertEquals(listOf("a-101"), r.unmatchedTracks.map { it.id })
        assertNull("every song was looked for", plan("a"))
    }
}
