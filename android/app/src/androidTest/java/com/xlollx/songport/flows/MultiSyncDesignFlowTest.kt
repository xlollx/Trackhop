package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The multi sync's page keeps the 16dp side margins of the other detail pages. */
@RunWith(AndroidJUnit4::class)
class MultiSyncDesignFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    @Test
    fun theGroupPageKeepsItsSideMargins() {
        Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
            PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        click("Trip mix")
        waitText(s(R.string.shared_sync_now))
        waitText(s(R.string.nway_receive))
        val dp = app.resources.displayMetrics.density
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val button = compose.onAllNodes(hasText(s(R.string.shared_sync_now)) and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("left margin ${button.left}", button.left >= 16 * dp - 1f)
        assertTrue("right margin ${root.right - button.right}", root.right - button.right >= 16 * dp - 1f)
        // A section's rows stand inside the same margins.
        val row = compose.onAllNodes(hasText(s(R.string.nway_receive)), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("section heading inside the margin ${row.left}", row.left >= 16 * dp - 1f)
        snapshot("multisync-page")
    }
}
