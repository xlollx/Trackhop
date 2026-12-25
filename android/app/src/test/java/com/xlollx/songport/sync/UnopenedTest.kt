package com.xlollx.songport.sync

import androidx.core.content.UnusedAppRestrictionsConstants
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word before Android pauses an app nobody opens ([Unopened]): late enough not to nag, once, and only for who has syncs that run by themselves. */
class UnopenedTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun saidOnceAfterTwoMonthsAndOnlyWithASyncOnASchedule() {
        assertTrue(Unopened.due(now - 60 * day, told = false, scheduled = true, now = now))
        assertTrue(Unopened.due(now - 200 * day, told = false, scheduled = true, now = now))
        assertFalse("opened last month", Unopened.due(now - 59 * day, told = false, scheduled = true, now = now))
        assertFalse("said already", Unopened.due(now - 70 * day, told = true, scheduled = true, now = now))
        assertFalse("nothing runs by itself", Unopened.due(now - 70 * day, told = false, scheduled = false, now = now))
        assertFalse("not known when", Unopened.due(0, told = false, scheduled = true, now = now))
        assertFalse("the phone's clock went back", Unopened.due(now + 5 * day, told = false, scheduled = true, now = now))
    }

    @Test fun onlyWhereAndroidMayPauseIt() {
        for (s in listOf(UnusedAppRestrictionsConstants.API_30_BACKPORT, UnusedAppRestrictionsConstants.API_30, UnusedAppRestrictionsConstants.API_31)) assertTrue(Unopened.pausable(s))
        for (s in listOf(UnusedAppRestrictionsConstants.DISABLED, UnusedAppRestrictionsConstants.FEATURE_NOT_AVAILABLE, UnusedAppRestrictionsConstants.ERROR, null)) assertFalse(Unopened.pausable(s))
    }
}
