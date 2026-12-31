package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Tools tab in two parts: under the name of the service chosen at the top the tools that work on it, then those of
 * every service by what they are for. NewPipe, which no sync can write in, is not among them: its page opens from the
 * File playlists and from the search of a new sync's service. The store builds name nothing of it.
 */
@RunWith(AndroidJUnit4::class)
class ToolsPartsFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    @android.annotation.SuppressLint("DiscouragedApi")
    private fun np(name: String): String = s(app.resources.getIdentifier(name, "string", app.packageName))

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    private fun top(m: SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
    /** The rows of the list, from the top, of [titles]; one that is not there is left out. */
    private fun inOrder(titles: List<String>) = titles.filter { exists(it) }.sortedBy { top(hasText(it)) }

    private fun tools() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
    }

    @After fun textBack() { shell("settings put system font_scale 1.0"); shell("cmd uimode night no") }

    @Test
    fun theChosenServicesToolsComeFirstUnderItsName() {
        tools()
        val all = s(R.string.saved_matches_all_services)
        val onIt = listOf(R.string.tools_manage_title, R.string.tools_scan_title, R.string.tools_export_title, R.string.tools_make_title, R.string.tools_dedupe_title, R.string.twins_title, R.string.tools_unplayable_title, R.string.ai_songs_title).map { s(it) }
        // The two parts are headings for TalkBack, the service's named as its account is.
        assertEquals(1, compose.onAllNodes(heading and hasText("Spotify"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodes(heading and hasText(all), useUnmergedTree = true).fetchSemanticsNodes().size)
        val name = top(heading and hasText("Spotify")); val rest = top(heading and hasText(all))
        assertEquals("in this order", onIt.filter { it != s(R.string.twins_title) || exists(it) }, inOrder(onIt))
        inOrder(onIt).forEach { assertTrue("$it is under Spotify", top(hasText(it)) in name..rest) }
        val groups = listOf(R.string.tools_section_music, R.string.tools_section_move, R.string.tools_section_share, R.string.tools_section_safety).map { s(it) }
        assertEquals("every group there, in this order", groups, inOrder(groups))
        (groups + listOf(R.string.finder_label, R.string.tools_transfer_title, R.string.files_title, R.string.ai_title, R.string.backup_title).map { s(it) })
            .forEach { assertTrue("$it is among all the services'", top(hasText(it)) > rest) }
        // Another service chosen: its name, and what it cannot do said on the row.
        clickTile("Deezer")
        waitNode("Deezer over its tools", heading and hasText("Deezer"))
        assertFalse(exists("NewPipe", substring = true))
    }

    @Test
    fun withNoServiceOneCardSaysSoAndNamesTheTools() {
        FakeWorld.connected.clear()
        com.xlollx.songport.ui.Connections.invalidate()
        tools()
        waitText(s(R.string.empty_tools_title))
        waitText(s(R.string.tools_dedupe_title), substring = true)
        assertTrue("the tools by name", exists(s(R.string.tools_manage_title) + " · " + s(R.string.tools_scan_title), substring = true))
        assertTrue("no greyed row of each", compose.onAllNodes(hasClickAction() and hasText(s(R.string.tools_dedupe_title))).fetchSemanticsNodes().isEmpty())
        // Transfer picks its two services itself: it stays where it is, and says what it waits for.
        assertEquals(1, compose.onAllNodes(hasText(s(R.string.tools_none)), useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.tools_transfer_title))).onFirst().assertIsNotEnabled()
        picture("tools-none")
    }

    /** Only for who syncs to a server of their own, whichever service is chosen above. */
    @Test
    fun missingOnMyServerIsForWhoSyncsToOne() {
        FakeWorld.connected += "jellyfin"
        com.xlollx.songport.ui.Connections.invalidate()
        instr.runOnMainSync { store.updateSettings { it.copy(connectors = listOf("spotify", "jellyfin")) } }
        tools()
        clickTile("Jellyfin")
        waitText(s(R.string.tools_lyrics_title))
        assertFalse("no sync goes to it", exists(s(R.string.tools_wanted_title)))
        instr.runOnMainSync { store.update { d -> d.copy(jobs = listOf(SyncJob("j", "To Jelly", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("jellyfin", "t", "Road Trip")))) } }
        waitText(s(R.string.tools_wanted_title))
        clickTile("Spotify")
        waitNode("Spotify over its tools", heading and hasText("Spotify"))
        assertTrue(top(hasText(s(R.string.tools_wanted_title))) > top(heading and hasText(s(R.string.saved_matches_all_services))))
    }

    @Test
    fun newPipeOpensFromTheFilePlaylistsAndBackLeadsThere() {
        assumeFalse(BuildConfig.STORE_BUILD)
        tools()
        click(s(R.string.files_title))
        waitNode("Other apps", heading and hasText(np("newpipe_other_apps")))
        assertEquals("said once on this page", 1, compose.onAllNodes(hasText(np("newpipe_backups")), useUnmergedTree = true).fetchSemanticsNodes().size)
        picture("files-other-apps")
        click(np("newpipe_title"))
        waitText(np("newpipe_intro"))
        back()
        waitText(np("newpipe_other_apps"))
        back()
        waitText(s(R.string.tools_transfer_title))
    }

    private fun chooserFromANewSync() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        scrollTo(compose.onNode(hasText(s(R.string.editor_name)) and hasSetTextAction())).performTextReplacement("Evening mix")
        openTargetPicker()
        clickTile(s(R.string.connect))
        waitChooser()
    }
    private fun search(text: String) {
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(text)
        compose.waitForIdle()
    }

    @Test
    fun aNewSyncsSearchSaysThatNewPipeIsNotOneAndLeadsToItsPage() {
        assumeFalse(BuildConfig.STORE_BUILD)
        chooserFromANewSync()
        search("ne")
        assertFalse("two letters are not a search for it", exists("NewPipe"))
        search("New pipe")
        waitText(np("newpipe_not_sync"))
        assertFalse("it was found", exists(s(R.string.chooser_no_results, "New pipe")))
        picture("new-sync-newpipe")
        openServiceRow("NewPipe")
        waitText(np("newpipe_intro"))
        picture("new-sync-newpipe-page")
        // Back is the search as it was left, then the sync as it was typed.
        back()
        waitText(np("newpipe_not_sync"))
        clickDesc(s(R.string.ai_done_close))
        waitGone(s(R.string.connector_pick_title))
        waitText("Evening mix")
        assertEquals("nothing added", listOf("spotify", "deezer"), store.data.settings.connectors)
        // The search of one kind of service finds it too.
        openTargetPicker(); clickTile(s(R.string.connect)); waitChooser()
        clickInDialog(s(R.string.chooser_all_az))
        waitNode("the list", hasScrollToNodeAction() and hasAnyAncestor(isDialog()))
        search("newpipe")
        waitText(np("newpipe_not_sync"))
        // Grayjay the same, on its own page: no backup is asked for.
        search("grayjay")
        waitText("Grayjay")
        openServiceRow("Grayjay")
        waitText(np("grayjay_intro"))
        assertFalse("no backup to choose", exists(np("newpipe_choose")))
        picture("new-sync-grayjay-page")
    }

    /** The pictures for people to look at, on a phone's own look, light, dark and with the largest text. */
    @Test
    fun picturesOfTheTwoParts() {
        for (look in listOf("light", "dark", "large")) {
            if (look == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (look == "dark") "DARK" else "LIGHT") }
            tools()
            picture("tools-$look-1")
            for ((i, t) in listOf(R.string.tools_unplayable_title, R.string.saved_matches_all_services, R.string.files_title, R.string.notices_title).withIndex()) {
                scrollTo(compose.onAllNodes(hasText(s(t)), useUnmergedTree = true).onFirst())
                picture("tools-$look-${i + 2}")
            }
            click(s(R.string.files_title))
            waitText(s(R.string.csv_import))
            if (!BuildConfig.STORE_BUILD) scrollTo(compose.onAllNodes(hasText(np("newpipe_title")), useUnmergedTree = true).onFirst())
            picture("files-$look")
            back()
            waitText(s(R.string.tools_transfer_title))
        }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
