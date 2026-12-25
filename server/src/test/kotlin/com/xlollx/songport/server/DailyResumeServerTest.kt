package com.xlollx.songport.server

import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.SyncState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A sync stopped by YouTube's limit of the day on the server: the minute loop goes on with it after the renewal (core's DailyResume). */
class DailyResumeServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    /** The last run's end, and when the limit renews: eight hours later. */
    private val t0 = System.currentTimeMillis()
    private val renews = t0 + 8 * 3_600_000L
    private val min = 60_000L

    @Before fun start() {
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        runner = Runner(env)
    }

    @After fun stop() {
        runner.stop()
        SyncState.running.value.keys.forEach { SyncState.finish(it) }
    }

    private fun sync(id: String, schedule: Schedule = Schedule.MANUAL) =
        env.store.upsertJob(SyncJob(id, "Sync $id", PlaylistRef("spotify", "p$id", "S"), PlaylistRef("youtube", "q$id", "T"), schedule = schedule))

    private fun ended(id: String, at: Long, stopped: Long? = null, error: String? = null) = env.store.addReport(
        SyncReport("r-$id-$at", id, "Sync $id", at, 0, sourceCount = 250, added = 100, searchInterrupted = stopped != null, dailyStop = stopped?.let { DailyStop("youtube", it) }, error = error),
    )

    /** The syncs one turn of the minute loop starts at [now]; they stay running until [ended] is told. */
    private fun tick(now: Long): List<String> = runBlocking {
        val began = ArrayList<String>()
        runner.tick(now, beginGroup = {}, begin = { began += it.id; SyncState.start(it.id) })
        began
    }

    @Test fun nothingBeforeTheRenewalOneRunAfterItAndNoneOnceDone() {
        sync("a")
        ended("a", t0, stopped = renews)
        assertTrue(tick(t0 + min).isEmpty())
        assertTrue(tick(renews + 9 * min).isEmpty())
        assertEquals(listOf("a"), tick(renews + 10 * min))
        assertTrue("running", tick(renews + 11 * min).isEmpty())
        SyncState.finish("a")
        ended("a", renews + 12 * min)
        assertTrue("a manual sync is manual again", (1..3000).none { tick(renews + (12 + it) * min).isNotEmpty() })
        assertNull(Runner.nextRun(env.store.data, env.store.job("a")!!))
    }

    @Test fun itsScheduleWaitsWithItAndTheLoopRunsItOnce() {
        sync("a", Schedule.HOURLY)
        ended("a", t0, stopped = renews)
        val a = env.store.job("a")!!
        assertFalse(runner.isDue(a, t0 + 3 * 3_600_000L))
        assertEquals(renews + 10 * min, Runner.nextRun(env.store.data, a))
        assertEquals(listOf("a"), tick(renews + 10 * min))
        SyncState.finish("a")
        ended("a", renews + 12 * min)
        assertTrue("hourly again", runner.isDue(env.store.job("a")!!, renews + 75 * min))
    }

    @Test fun twoSyncsOneAfterTheOther() {
        sync("a"); sync("b")
        ended("a", t0, stopped = renews)
        ended("b", t0 + min, stopped = renews)
        assertEquals("both late (the server was off): the first stopped goes first, alone", listOf("a"), tick(renews + 60 * min))
        assertTrue(tick(renews + 61 * min).isEmpty())
        SyncState.finish("a")
        ended("a", renews + 62 * min)
        assertEquals(listOf("b"), tick(renews + 63 * min))
    }

    @Test fun itSurvivesARestartOfTheServer() {
        sync("a")
        ended("a", t0, stopped = renews)
        env.store.flush()
        runner.stop()
        env = ServerEnv(env.store.dir, Strings(emptyMap()), "https://songport.example.org")
        runner = Runner(env)
        assertTrue(tick(t0 + min).isEmpty())
        assertEquals(listOf("a"), tick(renews + 10 * min))
    }

    @Test fun turnedOffOrStoppedByThePersonItWaits() {
        sync("a"); sync("b")
        ended("a", t0, stopped = renews)
        ended("b", t0, stopped = renews)
        env.store.update { DailyResume.set(it, "a", false) }
        env.store.upsertJob(env.store.job("b")!!.copy(enabled = false))
        assertTrue(tick(renews + 60 * min).isEmpty())
        env.store.update { DailyResume.set(it, "a", true) }
        assertEquals(listOf("a"), tick(renews + 61 * min))
    }

    @Test fun theApiSaysIt() {
        sync("a"); sync("b")
        ended("a", t0, stopped = renews)
        ended("b", t0)
        val a = Api.job(env, env.store.job("a")!!, false)["continues"]!!.jsonObject
        assertTrue(a["on"]!!.jsonPrimitive.boolean)
        assertEquals(renews + 10 * min, a["at"]!!.jsonPrimitive.long)
        assertEquals("youtube", a["service"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, Api.job(env, env.store.job("b")!!, false)["continues"])
        env.store.update { DailyResume.set(it, "a", false) }
        val off = Api.job(env, env.store.job("a")!!, false)["continues"]!!.jsonObject
        assertFalse(off["on"]!!.jsonPrimitive.boolean)
        assertEquals(JsonNull, off["at"])
        assertNotNull(env.store.data.dailyResume["a"])
    }
}
