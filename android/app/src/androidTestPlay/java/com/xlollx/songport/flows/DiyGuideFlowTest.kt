package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Google Play build's twin of the guide's tests (src/androidTestFull): the guide is not in the app at all. */
@RunWith(AndroidJUnit4::class)
class DiyGuideFlowTest : FlowTest() {
    @Test fun theGuideIsNotInThisBuild() {
        for (name in listOf("ui.DiyGuideActivity", "ui.DiyGuideModel", "ui.DiySendActivity", "diy.DiyTransport", "diy.DiyBrowser", "diy.AppDiy"))
            assertTrue(name, runCatching { Class.forName("com.xlollx.songport.$name") }.exceptionOrNull() is ClassNotFoundException)
    }
}
