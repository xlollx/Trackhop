package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.diy.DiySwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** The ways into the do-it-yourself connector: in the GitHub and F-Droid builds while its switch is on; in a store build not even the words. */
@RunWith(AndroidJUnit4::class)
class DiyEntriesFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    private fun switch(on: Boolean?) = DiySwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)
    @After fun off() = switch(null)

    /** The text as the build has it; null where the build does not have it at all. */
    @android.annotation.SuppressLint("DiscouragedApi")
    private fun own(name: String): String? = app.resources.getIdentifier(name, "string", R::class.java.`package`!!.name).takeIf { it != 0 }?.let(app::getString)

    private fun rowInChooser(): Boolean {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        clickDesc(s(R.string.connector_add))
        waitChooser()
        val row = own("diy_cant_find") ?: return false
        return runCatching { waitListed(row, ms = 4_000) }.isSuccess
    }

    private fun rowInSettings(): Boolean {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.security_lock))
        return own("diy_missing_title")?.let { exists(it) } == true
    }

    @Test fun thereWhereTheBuildHasItAndNowhereElse() {
        assertEquals("a store build's texts do not name it", BuildConfig.STORE_BUILD, own("diy_cant_find") == null)
        switch(true)
        assertEquals(!BuildConfig.STORE_BUILD, rowInChooser())
        snapshot("diy-entry-chooser")
        assertEquals(!BuildConfig.STORE_BUILD, rowInSettings())
    }

    @Test fun nothingWhileItsSwitchIsOff() {
        assertFalse(rowInChooser())
        assertFalse(rowInSettings())
    }
}
