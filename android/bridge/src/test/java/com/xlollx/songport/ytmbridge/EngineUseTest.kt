package com.xlollx.songport.ytmbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** YouTube Music's hidden page stayed open for as long as the app's process lived; now it closes between calls. */
class EngineUseTest {
    @Test fun thePageClosesOnlyWithNoCallUnderWay() {
        val use = EngineUse()
        var closed = 0
        use.enter(); use.enter()
        assertFalse(use.leave())
        assertFalse(use.ifIdle { closed++ })
        assertTrue(use.leave())
        assertTrue(use.ifIdle { closed++ })
        assertEquals(1, closed)
        // A call that began after: the page it is about to make is not closed under it.
        use.enter()
        assertFalse(use.ifIdle { closed++ })
        assertEquals(1, closed)
    }

    /** In the background a page is closed early, but not between two calls of the same work. */
    @Test fun aPauseBetweenTwoCallsIsNotTheEnd() {
        var clock = 100_000L
        val use = EngineUse { clock }
        assertTrue(use.quiet())
        use.enter()
        assertFalse(use.quiet())
        use.leave()
        clock += 1_000
        assertFalse(use.quiet())
        clock += EngineUse.QUIET_MS
        assertTrue(use.quiet())
    }

    /** No WebView on the JVM: that YtmWeb does close its page, and counts every call, is read in its source. */
    @Test fun youTubeMusicsPageIsClosedAfterAWhile() {
        val source = File("src/main/java/com/xlollx/songport/ytmbridge/YtmWeb.kt").readText()
        assertTrue("main.postDelayed(idle, IDLE_MS)" in source)
        assertTrue(source.indexOf("use.enter()") in 0 until source.indexOf("ensureStarted(ctx.applicationContext)"))
    }
}
