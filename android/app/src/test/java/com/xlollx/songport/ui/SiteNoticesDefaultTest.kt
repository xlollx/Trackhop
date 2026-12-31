package com.xlollx.songport.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notices from us, until the person chooses: on only where Trackhop looks for its updates by itself, or a store does. */
class SiteNoticesDefaultTest {
    @Test fun onlyWhereTheUpdateCheckIs() {
        assertTrue(AppSiteNotices.byDefault(updateCheck = true, updatedBy = null))
        assertFalse("turned off", AppSiteNotices.byDefault(updateCheck = false, updatedBy = null))
        assertFalse("F-Droid counts it as tracking", AppSiteNotices.byDefault(updateCheck = true, updatedBy = "F-Droid"))
    }
}
