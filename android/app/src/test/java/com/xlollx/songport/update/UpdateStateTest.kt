package com.xlollx.songport.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which release is newer than the running one: part by part as numbers, never as text. */
class UpdateStateTest {
    @Test fun versionsCompareAsNumbers() {
        assertTrue(UpdateState.newer("1.5.4", "1.5.3"))
        assertTrue(UpdateState.newer("v1.5.10", "1.5.9"))
        assertTrue(UpdateState.newer("1.6", "1.5.9"))
        assertTrue(UpdateState.newer("2.0.0", "1.99.99"))
        assertFalse(UpdateState.newer("1.5.3", "1.5.3"))
        assertFalse(UpdateState.newer("1.5.2", "1.5.3"))
        assertFalse(UpdateState.newer("1.5", "1.5.0"))
    }

    /** 2.2: F-Droid (and any store or updater) brings its own build, long after GitHub's: no check, so no notice in the bell. */
    @Test fun noCheckWhenAStoreOrUpdaterInstalledTrackhop() {
        assertTrue(UpdateState.checksHere(null))
        for (by in listOf("F-Droid", "Droid-ify", "Neo Store", "Obtainium", "IzzyOnDroid", "Google Play")) assertFalse(by, UpdateState.checksHere(by))
    }

    /** "Check now" (Settings › About): GitHub's silence is never "you have the latest version". */
    @Test fun checkNowSaysLatestOnlyWhenTheSourceAnswered() {
        val newer = UpdateState.Available("9.9.9", "https://example.org/Trackhop.apk")
        assertEquals(UpdateState.CheckResult.UPDATE, UpdateState.resultOf(answered = true, available = newer))
        assertEquals("a version known from before still counts when this try got no answer", UpdateState.CheckResult.UPDATE, UpdateState.resultOf(answered = false, available = newer))
        assertEquals(UpdateState.CheckResult.LATEST, UpdateState.resultOf(answered = true, available = null))
        assertEquals("no network, a rate limit: nothing is known", UpdateState.CheckResult.FAILED, UpdateState.resultOf(answered = false, available = null))
    }

    /** While Trackhop's own update is being installed no sync starts (SyncWorker waits), and only for a while. */
    @Test fun syncsWaitOnlyWhileTheUpdateInstalls() {
        UpdateState.installingUntil = System.currentTimeMillis() + 60_000
        assertTrue(UpdateState.installing)
        UpdateState.installingUntil = System.currentTimeMillis() - 1
        assertFalse(UpdateState.installing)
        UpdateState.installingUntil = 0
    }
}
