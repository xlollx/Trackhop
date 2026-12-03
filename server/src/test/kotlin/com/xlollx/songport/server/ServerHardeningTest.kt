package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.time.ZonedDateTime

/** The Docker and Desktop review of 03/12/2026: the smaller fixes of the server. */
class ServerHardeningTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theSchedulesSayTheServersClock() {
        val rome = ZonedDateTime.of(2026, 12, 3, 7, 30, 0, 0, ZoneId.of("Europe/Rome"))
        assertEquals("The server's time: 07:30 (Europe/Rome)", serverClock(rome))
        assertTrue(serverClock(rome.withZoneSameInstant(ZoneId.of("UTC"))).contains("Set TZ"))
    }

    @Test fun aSignInWaitIsSaidInPlainWords() {
        assertEquals("a second", MultiUser.waitText(400))
        assertEquals("8 seconds", MultiUser.waitText(7_200))
        assertEquals("a minute", MultiUser.waitText(60_000))
        assertEquals("15 minutes", MultiUser.waitText(15 * 60_000L))
    }

    @Test fun aDataFolderTrackhopCannotWriteIsSaidSo() {
        val env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        assertNull(env.notWritable())
        org.junit.Assume.assumeTrue(env.dataDir.setWritable(false) && !env.dataDir.canWrite())
        try {
            assertTrue(env.notWritable().orEmpty(), env.notWritable().orEmpty().contains("cannot be written by the user"))
        } finally {
            env.dataDir.setWritable(true)
        }
    }

    @Test fun thePagesHaveMoreThanEightThreadsAndIdleOnesEnd() {
        val pool = pagesExecutor(32) as java.util.concurrent.ThreadPoolExecutor
        assertEquals(32, pool.maximumPoolSize)
        assertTrue(pool.allowsCoreThreadTimeOut())
        pool.shutdown()
    }
}
