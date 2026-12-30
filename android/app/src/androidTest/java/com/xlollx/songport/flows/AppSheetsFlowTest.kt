package com.xlollx.songport.flows

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.RadioStation
import com.xlollx.songport.providers.BeatSaberProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.ConnectDialog
import com.xlollx.songport.ui.RadioAddDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The sheets that took the place of plain dialogs (2.6.0: the notice before connecting, "Add a radio"): their
 * buttons in sight and their words whole with the largest text on a 360 dp phone and on its side, the keyboard over
 * neither the field nor its button, and nothing typed lost by a swipe.
 */
@RunWith(AndroidJUnit4::class)
class AppSheetsFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    @After fun phoneBack() { shell("wm density reset"); shell("settings put system font_scale 1.0") }

    private fun largeText() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}")
        shell("settings put system font_scale 2.0")
    }

    private fun show(on: MainActivity = launch(), screen: @Composable () -> Unit) {
        on.runOnUiThread { on.setContent { AppTheme { screen() } } }
        compose.waitForIdle()
    }

    private fun button(id: Int): SemanticsNodeInteraction = compose.onNode(hasClickAction() and hasText(s(id)))
    private fun field(id: Int): SemanticsNodeInteraction = compose.onNode(hasSetTextAction() and hasText(s(id)))
    /** Scrolled to where it scrolls: a sheet's buttons do only with the keyboard up in a low window. */
    private fun SemanticsNodeInteraction.reached(): SemanticsNodeInteraction = scrollTo(this)
    private fun whole(n: SemanticsNode) = n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1
    private fun assertWhole(what: String, n: SemanticsNodeInteraction) {
        n.assertIsDisplayed()
        assertTrue("$what is cut", whole(n.fetchSemanticsNode()))
    }

    @Test fun theNoticeWithTheLargestTextKeepsItsButtonsInSight() {
        largeText()
        var went = false
        show { ConnectDialog(TidalProvider(), onDismiss = {}, onContinue = { went = true }) }
        waitText(s(R.string.connect_title, "TIDAL"))
        // "Continue in the browser" does not fit in half a row there: over Cancel, both whole, before any scrolling.
        assertWhole("Continue", button(R.string.connect_continue_browser))
        assertWhole("Cancel", button(R.string.cancel))
        assertTrue(button(R.string.connect_continue_browser).fetchSemanticsNode().boundsInRoot.bottom <= button(R.string.cancel).fetchSemanticsNode().boundsInRoot.top)
        compose.onNode(hasText(s(R.string.connect_revoke, "TIDAL"))).performScrollTo().assertIsDisplayed()
        assertWhole("Continue after scrolling", button(R.string.connect_continue_browser))
        button(R.string.connect_continue_browser).performClick()
        waitFor("Continue goes on") { went }
    }

    @Test fun theNoticeOnItsSideReachesItsButtons() {
        val a = launch()
        rotate(UiAutomation.ROTATION_FREEZE_90)
        var closed = false
        show(a) { ConnectDialog(BeatSaberProvider(), onDismiss = { closed = true }, onContinue = {}) }
        waitText(s(R.string.connect_player))
        for (t in listOf(R.string.connect_where_server, R.string.connect_token)) assertFalse(exists(s(t)))
        assertWhole("Continue", button(R.string.connect_continue).reached())
        assertWhole("Cancel", button(R.string.cancel).reached())
        // Room for both: one beside the other.
        assertEquals(button(R.string.connect_continue).fetchSemanticsNode().boundsInRoot.top, button(R.string.cancel).fetchSemanticsNode().boundsInRoot.top, 1f)
        button(R.string.cancel).performClick()
        waitFor("Cancel closes") { closed }
    }

    /** Where the keyboard starts on the screen, in pixels, once it is up. */
    private fun keyboardTop(): Int {
        val ui = instr.uiAutomation
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun top() = ui.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { w -> Rect().also(w::getBoundsInScreen) }?.takeIf { it.height() > 100 }?.top
        waitFor("the keyboard") { top() != null }
        Thread.sleep(800)
        compose.waitForIdle()
        return top()!!
    }

    private fun assertAbove(keyboard: Int, what: String, n: SemanticsNodeInteraction) {
        n.assertIsDisplayed()
        val node = n.fetchSemanticsNode()
        assertTrue("$what is cut", whole(node))
        assertTrue("$what ends at ${node.positionOnScreen.y + node.size.height}, the keyboard starts at $keyboard", node.positionOnScreen.y + node.size.height <= keyboard + 1)
    }

    private fun theKeyboardCoversNothing(name: String) {
        show { RadioAddDialog(onDismiss = {}) { _, _, _ -> } }
        waitText(s(R.string.radio_add_title))
        for ((label, use) in listOf(R.string.radio_search_label to R.string.radio_search, R.string.radio_station_name to R.string.radio_use_stream)) {
            field(label).performScrollTo().performClick()
            val keyboard = keyboardTop()
            snapshot("sheets-$name-${app.resources.getResourceEntryName(label)}")
            assertAbove(keyboard, s(label), field(label))
            assertAbove(keyboard, s(use), button(use))
        }
    }

    @Test fun theKeyboardCoversNeitherTheFieldNorItsButton() = theKeyboardCoversNothing("keyboard")
    @Test fun norWithTheLargestText() { largeText(); theKeyboardCoversNothing("keyboard-large") }

    @Test fun aStationFromItsStreamOnThePhonesSide() {
        var added: RadioStation? = null
        var named = ""
        var colour: String? = "none yet"
        val a = launch()
        rotate(UiAutomation.ROTATION_FREEZE_90)
        show(a) { RadioAddDialog(onDismiss = {}) { station, name, color -> added = station; named = name; colour = color } }
        waitText(s(R.string.radio_add_title))
        field(R.string.radio_stream_address).performScrollTo().performTextInput("https://stream.example/live.mp3")
        button(R.string.radio_use_stream).reached().performClick()
        waitText(s(R.string.radio_stream_invalid))
        field(R.string.radio_station_name).performScrollTo().performTextInput("Radio Example")
        button(R.string.radio_use_stream).reached().performClick()
        // The second step: its name and colour, and the way back to the first.
        waitText(s(R.string.connector_name_label))
        snapshot("sheets-radio-name-side")
        assertWhole("Back", button(R.string.nav_back).reached())
        button(R.string.radio_add).reached().performClick()
        waitFor("the station added") { added != null }
        assertEquals("https://stream.example/live.mp3", added!!.stream)
        assertEquals("Radio Example", named)
        assertNull(colour)
    }

    @Test fun whatWasTypedIsAskedAboutBeforeItIsLost() {
        var closed = 0
        show { RadioAddDialog(onDismiss = { closed++ }) { _, _, _ -> } }
        waitText(s(R.string.radio_add_title))
        field(R.string.radio_stream_address).performScrollTo().performTextInput("https://stream.example/live.mp3")
        Espresso.closeSoftKeyboard()
        compose.waitForIdle()
        Thread.sleep(700)
        compose.onNode(hasText(s(R.string.radio_add_title))).assertExists()
        Espresso.pressBack()
        waitText(s(R.string.discard_changes_title))
        click(s(R.string.discard_changes_keep))
        waitGone(s(R.string.discard_changes_title))
        // The sheet is back with what was typed; Cancel closes it at once.
        waitText("https://stream.example/live.mp3")
        assertEquals(0, closed)
        button(R.string.cancel).performClick()
        waitFor("Cancel closes at once") { closed == 1 }
    }

    /** With a screen reader the time is written: Material's clock took a number activated by one for another. */
    @Test fun aTimeCanBeWritten() {
        var picked = -1
        show { com.xlollx.songport.ui.RadioTimeDialog(9 * 60, onDismiss = {}, typed = true) { picked = it } }
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("07")
        fields[1].performTextReplacement("30")
        button(R.string.ok).performClick()
        waitFor("07:30") { picked == 7 * 60 + 30 }
    }
}
