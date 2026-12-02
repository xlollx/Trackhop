package com.xlollx.songport.flows

import android.app.UiAutomation
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.net.HostLog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Show connections is a screen of its own: the hosts with their requests, a search, an order,
 * Clear, Back to Settings; the activity made anew leaves it (and the search typed) as it was.
 */
@RunWith(AndroidJUnit4::class)
class ConnectionsScreenFlowTest : FlowTest() {
    @Before fun seedHosts() {
        // On the main thread: the store's effects run unconfined, a write from here could be lost.
        instr.runOnMainSync {
            HostLog.clear()
            repeat(3) { HostLog.record("api.example-music.com") }
            HostLog.record("images.example-cdn.net")
            repeat(7) { HostLog.record("www.example-lyrics.org") }
            store.updateSettings { it.copy(developerOptions = true) }
        }
    }

    private fun open() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_theme))
        scrollTo(compose.onNode(hasText(s(R.string.security_connections))))
        click(s(R.string.security_connections))
        waitText("api.example-music.com")
    }

    @Test
    fun theRowOpensAScreenOfItsOwnWithTheHostsASearchAndBack() {
        open()
        // Not in line any more: Settings' own rows are gone from view, the note and the hosts are shown.
        assertFalse("Settings is behind", exists(s(R.string.settings_theme)))
        assertTrue(exists("images.example-cdn.net") && exists("www.example-lyrics.org"))
        snapshot("connections-screen")

        click(s(R.string.connections_sort_requests))
        compose.waitForIdle()
        snapshot("connections-screen-by-requests")

        compose.onNode(hasSetTextAction()).performTextInput("lyrics")
        compose.waitForIdle()
        waitGone("api.example-music.com")
        assertTrue(exists("www.example-lyrics.org"))
        snapshot("connections-screen-search")

        // Back with the keyboard up closes the keyboard first: closed here, so Back leaves the screen.
        runCatching { Espresso.closeSoftKeyboard() }
        Espresso.pressBack()
        compose.waitForIdle()
        // Back on Settings, where the list was left (scrolled down to the row).
        // (The screen's own title has the row's words: its going away is what shows Back worked.)
        waitGone(s(R.string.connections_sort_requests))
        waitText(s(R.string.security_connections_desc))
    }

    @Test
    fun clearEmptiesTheList() {
        open()
        click(s(R.string.security_connections_clear))
        waitText(s(R.string.security_connections_none))
        assertTrue(HostLog.entries().isEmpty())
    }

    @Test
    fun theScreenAndTheSearchSurviveTheActivityMadeAnewAndTheScreenTurning() {
        open()
        compose.onNode(hasSetTextAction()).performTextInput("music")
        compose.waitForIdle()
        waitGone("www.example-lyrics.org")
        remade()
        waitText("api.example-music.com")
        assertTrue("the search is kept", exists("music"))
        assertFalse("still filtered", exists("www.example-lyrics.org"))

        rotate(UiAutomation.ROTATION_FREEZE_90)
        waitText("api.example-music.com")
        snapshot("connections-screen-landscape")
        rotate(UiAutomation.ROTATION_FREEZE_0)
        waitText("api.example-music.com")
    }
}
