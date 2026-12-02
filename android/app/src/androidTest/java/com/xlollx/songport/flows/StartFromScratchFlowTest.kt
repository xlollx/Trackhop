package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.AppReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Start from scratch: the dialog lists what goes, needs the typed word before it goes on,
 * keeps what was typed when the activity is made anew, and asks once more. The test never confirms
 * that last question: it would delete the test app's own data.
 */
@RunWith(AndroidJUnit4::class)
class StartFromScratchFlowTest : FlowTest() {
    private fun field() = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog())).onFirst()
    private fun next() = compose.onAllNodes(hasClickAction() and hasText(s(R.string.reset_continue)) and hasAnyAncestor(isDialog())).onFirst()

    @Test
    fun theDialogListsWhatGoesAsksForTheWordKeepsItWhenRemadeAndAsksOnceMore() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.reset_title))
        click(s(R.string.reset_title))
        waitText(s(R.string.reset_intro))
        assertTrue(exists(s(R.string.reset_item_syncs), substring = true))
        assertTrue(exists(s(R.string.reset_item_signins), substring = true))
        assertTrue(exists(s(R.string.reset_backup_save)))

        // Not without the word: nothing, or the wrong case, does not go on.
        next().assertIsNotEnabled()
        field().performTextInput("reset")
        compose.waitForIdle()
        next().assertIsNotEnabled()

        // The activity made anew (a language change, a phone left in the background): what was typed is still there.
        remade()
        waitText(s(R.string.reset_intro))
        assertTrue("the typed word survived", exists("reset"))
        next().assertIsNotEnabled()
    }

    @Test
    fun theWordThenALastQuestionThatCanBeRefused() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.reset_title))
        click(s(R.string.reset_title))
        waitText(s(R.string.reset_intro))
        field().performTextInput(AppReset.WORD)
        remade()
        waitText(s(R.string.reset_intro))
        assertTrue("the typed word survived", exists(AppReset.WORD))
        next().assertIsEnabled()
        clickInDialog(s(R.string.reset_continue))
        waitText(s(R.string.reset_final_title))
        // Still there after the activity is made anew.
        remade()
        waitText(s(R.string.reset_final_title))
        clickInDialog(s(android.R.string.cancel))
        waitGone(s(R.string.reset_final_title))
        // Nothing was deleted: the store still holds what the test wrote.
        assertEquals(true, store.data.settings.onboardingDone)
    }
}
