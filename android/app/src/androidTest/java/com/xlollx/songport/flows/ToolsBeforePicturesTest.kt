package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import org.junit.Test
import org.junit.runner.RunWith

/** Pictures of the Tools tab as it was: a branch of its own, never merged. */
@RunWith(AndroidJUnit4::class)
class ToolsBeforePicturesTest : FlowTest() {
    override val drawnAsInTheApp = true

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }

    @Test
    fun pictures() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        picture("before-tools-1")
        for ((i, t) in listOf(R.string.tools_make_title, R.string.saved_matches_title, R.string.tools_unplayable_title, R.string.notices_title).withIndex()) {
            scrollTo(compose.onAllNodes(hasText(s(t)), useUnmergedTree = true).onFirst())
            picture("before-tools-${i + 2}")
        }
        click(s(R.string.files_title))
        waitText(s(R.string.csv_import))
        picture("before-files")
    }

    @Test
    fun theSearchOfANewSync() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openTargetPicker()
        clickTile(s(R.string.connect))
        waitChooser()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("NewPipe")
        picture("before-new-sync")
    }
}
