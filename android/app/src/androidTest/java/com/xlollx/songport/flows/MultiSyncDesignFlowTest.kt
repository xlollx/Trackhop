package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.ui.NEW_SYNC_MULTI_TAG
import com.xlollx.songport.ui.NWAY_ALL_MAIN_TAG
import com.xlollx.songport.ui.NWAY_SOURCE_ROW_TAG
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The multi sync's page keeps the 16dp side margins of the other detail pages, and the editor's "All main" makes every target two-way. */
@RunWith(AndroidJUnit4::class)
class MultiSyncDesignFlowTest : FlowTest() {
    private fun deezer() = Providers.byId("deezer")!!.label(app.env)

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
        waitText(s(R.string.nway_targets))
        val dp = app.resources.displayMetrics.density
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val button = compose.onAllNodes(hasText(s(R.string.shared_sync_now)) and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("left margin ${button.left}", button.left >= 16 * dp - 1f)
        assertTrue("right margin ${root.right - button.right}", root.right - button.right >= 16 * dp - 1f)
        // A section's rows stand inside the same margins.
        val row = compose.onAllNodes(hasText(s(R.string.nway_targets)), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("section heading inside the margin ${row.left}", row.left >= 16 * dp - 1f)
        snapshot("multisync-page")
    }

    @Test
    fun allMainMakesEveryTargetTwoWay() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        click(s(R.string.new_sync))
        waitFor("the sheet") { compose.onAllNodes(hasTestTag(NEW_SYNC_MULTI_TAG)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        tap(compose.onAllNodes(hasTestTag(NEW_SYNC_MULTI_TAG)).onFirst(), "multi")
        waitText(s(R.string.nway_editor_new))
        tap(compose.onAllNodes(hasTestTag(NWAY_SOURCE_ROW_TAG)).onFirst(), "source")
        pick(null, "Road Trip")
        click(s(R.string.ok))
        click(s(R.string.nway_add_target))
        pick("Deezer", "Workout")
        click(s(R.string.ok))
        waitText(deezer() + " · " + s(R.string.shared_mode_keep))
        waitText(s(R.string.nway_all_main_desc))
        compose.onAllNodes(hasTestTag(NWAY_ALL_MAIN_TAG) and isEnabled()).onFirst().let { tap(it, "all main") }
        waitText(deezer() + " · " + s(R.string.editor_bidirectional))
        waitFor("the shortcut done") { compose.onAllNodes(hasTestTag(NWAY_ALL_MAIN_TAG) and isNotEnabled()).fetchSemanticsNodes().isNotEmpty() }
        snapshot("multisync-all-main")
    }

    private fun pick(service: String?, playlist: String) {
        waitText(s(R.string.shared_service))
        if (service != null) { click(s(R.string.shared_service)); click(service) }
        val field = hasText(s(R.string.shared_playlist)) and hasClickAction() and isEnabled()
        waitFor("the playlists loaded") { compose.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        val open = { compose.onAllNodes(hasAnyAncestor(isPopup()) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        repeat(3) {
            if (open()) return@repeat
            tap(compose.onAllNodes(field).onFirst(), s(R.string.shared_playlist))
            runCatching { compose.waitUntil(3_000) { runCatching(open).getOrDefault(false) } }
        }
        waitFor("the list of playlists open") { open() }
        tap(compose.onAllNodes(hasAnyAncestor(isPopup()) and hasClickAction() and hasText(playlist)).onFirst(), playlist)
        waitFor("$playlist in the field") { compose.onAllNodes(hasText(playlist) and hasText(s(R.string.shared_playlist))).fetchSemanticsNodes().isNotEmpty() }
    }
}
