package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.SyncState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A sync asked for right after its last run gave its result, while that run is still closing (the channels, the webhook, the
 * log): it was answered as if it had started, and never ran. Now it runs as soon as the last one is over, once.
 */
class RunAgainTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private val job = SyncJob("again", "Radar", PlaylistRef("csv", "Radar", "Radar"), PlaylistRef("csv", null, "Copy"))

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("csv"), connectorsInit = true) }
        runBlocking { LocalFilesProvider.importTracks(env, "Radar", listOf(Track("1", "Tall Grass", listOf("Paper Owls")))) }
        env.store.upsertJob(job)
        runner = Runner(env)
    }

    @After fun stop() { runner.stop(); SyncState.finish(job.id) }

    private fun runs() = env.store.data.reports.count { it.jobId == job.id && !it.partial }
    private fun settled() {
        val end = System.currentTimeMillis() + 60_000
        while (runner.isRunning(job.id) && System.currentTimeMillis() < end) Thread.sleep(10)
        assertFalse("still running", runner.isRunning(job.id))
    }
    private fun closing(times: Int = 1, ask: () -> Unit) {
        var left = times
        runner.closing = { if (left-- > 0) ask() }
    }

    @Test fun aRunAskedForWhileTheLastOneClosesStartsAfterIt() {
        val answers = ArrayList<Boolean>()
        closing { assertEquals("its result is there", 1, runs()); repeat(3) { answers += runner.start(env.store.job(job.id)!!) } }
        assertTrue(runner.start(job))
        settled()
        assertEquals("once, however many times it is asked", listOf(true, false, false), answers)
        assertEquals(env.store.data.reports.toString(), 2, runs())
        assertTrue("free to run again", runner.start(env.store.job(job.id)!!))
        settled()
        assertEquals(3, runs())
    }

    @Test fun itsScheduleAsksForNoSecondRunThen() {
        closing { assertFalse(runner.start(env.store.job(job.id)!!, scheduled = true)) }
        runner.start(job)
        settled()
        assertEquals(1, runs())
    }

    @Test fun stoppedAfterItWasAskedForItDoesNotStart() {
        closing { runner.start(env.store.job(job.id)!!); SyncState.stop(job.id) }
        runner.start(job)
        settled()
        assertEquals(1, runs())
    }

    @Test fun aSyncDeletedMeanwhileDoesNotRun() {
        closing { runner.start(env.store.job(job.id)!!); env.store.update { it.copy(jobs = emptyList()) } }
        runner.start(job)
        settled()
        assertEquals(1, runs())
    }
}
