package com.xlollx.songport.flows

import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Leaving the app and coming back changes nothing on screen (owner's rule, 14/11): with Home and the
 * app's icon, and when Android makes the activity anew meanwhile.
 */
@RunWith(AndroidJUnit4::class)
class StateKeptFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false


    @Test
    fun aChannelBeingAddedSurvivesTheActivityMadeAnew() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_theme))
        scrollTo(compose.onNode(hasText(s(R.string.notify_channels_title))))
        click(s(R.string.notify_channels_title))
        click(s(R.string.notify_channel_add))
        click("Telegram")
        // The new channel's name field holds its kind's name; the fields come in order: name, token, chat id.
        waitNode("the channel's name field", hasSetTextAction() and hasText("Telegram"))
        compose.onNode(hasSetTextAction() and hasText("Telegram")).performTextReplacement("My phone")
        compose.onAllNodes(hasSetTextAction())[2].performTextReplacement("123456789")
        compose.waitForIdle()
        remade()
        waitNode("the name kept", hasSetTextAction() and hasText("My phone"))
        waitNode("the chat id kept", hasSetTextAction() and hasText("123456789"))
        homeAndBack()
        waitNode("the name kept after Home", hasSetTextAction() and hasText("My phone"))
    }

    /** The swipe up to Home with gesture navigation, as on the owner's phone: it starts beside a dialog. */
    @Test
    fun theAiSetupStaysOpenAfterTheHomeGesture() {
        val gestural = "com.android.internal.systemui.navbar.gestural"
        shell("cmd overlay enable $gestural")
        try {
            Thread.sleep(2_000)
            launch(tabIntent(MainActivity.TAB_SETTINGS))
            waitText(s(R.string.settings_theme))
            scrollTo(compose.onNode(hasText(s(R.string.ai_setup_title))))
            click(s(R.string.ai_setup_title))
            waitText(s(R.string.ai_vendor))
            val m = app.resources.displayMetrics
            val x = m.widthPixels / 2
            shell("input swipe $x ${m.heightPixels - 5} $x ${m.heightPixels / 2} 300")
            val end = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < end && resumed() != null) Thread.sleep(100)
            Thread.sleep(1_000)
            app.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
            val back = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < back && resumed() !is MainActivity) Thread.sleep(100)
            Thread.sleep(1_000)
            compose.waitForIdle()
            snapshot("ai-setup-after-home-gesture")
            waitText(s(R.string.ai_vendor))
            // And when Android makes the activity anew.
            remade()
            waitText(s(R.string.ai_vendor))
        } finally {
            val before = resumed()
            val was = configOf(before)
            shell("cmd overlay disable $gestural")
            // Android makes the activity anew for this too. The rule waits, with no limit, for a frame of the window
            // it found: asked while that window was going, it waited for ever (three times out of some hundreds).
            if (before is MainActivity) runCatching { waitForConfigChange(before, was, ms = 10_000) }
        }
    }

    /** "Coordinate with my server" with two addresses: the away address being typed survives the activity made anew. */
    @Test
    fun theServerDialogKeepsItsAwayAddressWhenTheActivityIsMadeAnew() {
        val env = com.xlollx.songport.platform.AndroidEnv.of(app)
        // Set up already, so the row is on screen whatever the version of the screens.
        com.xlollx.songport.sync.ServerLocks.save(env, com.xlollx.songport.sync.ServerLocks.Config("http://192.168.1.10:8080", "th_" + "t".repeat(16)))
        try {
            launch(tabIntent(MainActivity.TAB_SETTINGS))
            waitText(s(R.string.settings_theme))
            scrollTo(compose.onNode(hasText(s(R.string.server_locks_title))))
            click(s(R.string.server_locks_title))
            waitText(s(R.string.login_url_away))
            compose.onNode(hasSetTextAction() and hasText(s(R.string.login_url_away))).performTextReplacement("https://music.example.org")
            compose.waitForIdle()
            remade()
            waitNode("the away address kept", hasSetTextAction() and hasText("https://music.example.org"))
        } finally {
            com.xlollx.songport.sync.ServerLocks.clear(env)
        }
    }
}
