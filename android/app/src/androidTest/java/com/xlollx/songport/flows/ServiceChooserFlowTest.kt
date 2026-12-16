package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Which service?" (2.2, two steps since 2.x): the accounts connected on a "Recent" strip, a card per kind
 * of service (an empty one has none), search on other names from the first step, a search of its own in
 * each kind, what is typed and the step kept when the activity is remade, and the same chooser opened
 * from the sync editor.
 */
@RunWith(AndroidJUnit4::class)
class ServiceChooserFlowTest : EditorConnectFlowTest() {
    override val connectedAtStart = listOf("spotify")

    private val searchField get() = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))

    private fun openChooser() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.connected_as, "alex"))
        click(s(R.string.connector_add))
        waitText(s(R.string.connector_pick_title))
    }

    @Test
    fun recentAccountsComeFirstThenTheKinds() {
        store.updateSettings { it.copy(connectorColors = mapOf("spotify" to "teal")) }
        openChooser()
        waitText(s(R.string.chooser_recent))
        // Opened from Accounts: what the choice is for.
        assertTrue(exists(s(R.string.chooser_for_add)))
        // Spotify, YouTube Music (two routes, one row), Deezer, Jellyfin, Radio, Shazam (2.2: connectors of their own), File.
        assertTrue("seven services in the search's hint", exists(plural(R.plurals.chooser_search, 7, 7)))
        // The cards: the kinds with something in them (Radio & charts: the radio and Shazam), and every service A to Z; Games waits for its first member.
        listOf(R.string.services_group_streaming, R.string.services_group_servers, R.string.chooser_cat_radio, R.string.chooser_cat_files, R.string.chooser_all_az)
            .forEach { waitListed(s(it)) }
        assertFalse(exists(s(R.string.chooser_cat_games)))
        assertFalse(exists(s(R.string.chooser_cat_podcasts)))
        // A card shows that kind alone, whole.
        clickInDialog(s(R.string.services_group_servers))
        waitText("Jellyfin")
        assertFalse(exists("Deezer"))
        // Back is the first step again; Streaming: Spotify, connected, first, the others under their own title.
        back()
        waitText(s(R.string.chooser_recent))
        clickInDialog(s(R.string.services_group_streaming))
        waitText(s(R.string.connected))
        waitText(s(R.string.chooser_not_connected))
        waitListed("Deezer")
        assertFalse(exists("Jellyfin"))
        back()
        // All, A to Z: everything.
        clickInDialog(s(R.string.chooser_all_az))
        waitListed("Deezer")
        waitListed("Jellyfin")
        // Back from the first step closes the chooser.
        back()
        waitText(s(R.string.chooser_recent))
        androidx.test.espresso.Espresso.pressBack()
        waitGone(s(R.string.connector_pick_title))
    }

    @Test
    fun theSearchFindsOtherNamesAndSaysWhereEachBelongs() {
        openChooser()
        // Jellyfin is also known by its music player's name.
        searchField.performTextInput("finamp")
        waitText("Jellyfin")
        assertFalse(exists("Deezer"))
        // A result says its kind; the cards and the accounts step aside while typing.
        assertTrue(exists(s(R.string.services_group_servers)))
        assertFalse(exists(s(R.string.chooser_recent)))
        searchField.performTextReplacement("zzzz")
        waitText(s(R.string.chooser_no_results, "zzzz"))
        clickDesc(s(R.string.chooser_clear_search))
        waitText(s(R.string.chooser_recent))
        // Inside a kind, the search stays in it.
        clickInDialog(s(R.string.services_group_streaming))
        waitText("Spotify")
        searchField.performTextInput("finamp")
        waitText(s(R.string.chooser_no_results, "finamp"))
        searchField.performTextReplacement("dee")
        waitText("Deezer")
    }

    @Test
    fun whatIsTypedAndTheStepSurviveTheActivityBeingRemade() {
        openChooser()
        clickInDialog(s(R.string.services_group_servers))
        waitText("Jellyfin")
        remade()
        waitText("Jellyfin")
        assertFalse("still on the step", exists("Deezer"))

        back()
        waitText(s(R.string.connector_pick_title))
        searchField.performTextInput("dee")
        waitText("Deezer")
        remade()
        waitText(s(R.string.connector_pick_title))
        waitText("Deezer")
        assertFalse("the search is still typed", exists("Jellyfin"))
        // And the pick goes on: the first account of a service needs no name, straight to its sign-in.
        openServiceRow("Deezer")
        waitText(s(R.string.connect_title, "Deezer"))
        assertFalse("no name asked for a first account", exists(s(R.string.connector_name_label)))
        waitFor("Deezer added") { "deezer" in store.data.settings.connectors }
    }

    @Test
    fun theSyncEditorOpensTheSameChooser() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openTargetPicker()
        // The way to another service: the same "Which service?", with the accounts at hand on top.
        clickTile(s(R.string.connect))
        waitText(s(R.string.connector_pick_title))
        waitText(s(R.string.chooser_recent))
        // Opened for the target: what the choice is for.
        assertTrue(exists(s(R.string.chooser_for_target)))
        pickService(s(R.string.services_group_servers), "Jellyfin")
        // Accounts takes it from there: its name, then the connector.
        waitText(s(R.string.connector_name_label))
        click(s(R.string.ok))
        waitFor("Jellyfin added") { "jellyfin" in store.data.settings.connectors }
        assertEquals(listOf("spotify", "jellyfin"), store.data.settings.connectors)
    }

    @Test
    fun aConnectedServiceInTheEditorsListIsUsedNotAddedAgain() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        openTargetPicker()
        clickTile(s(R.string.connect))
        waitText(s(R.string.connector_pick_title))
        // Spotify, signed in, under Connected: its one account is taken as the target and the chooser closes.
        clickInDialog(s(R.string.services_group_streaming))
        waitText(s(R.string.connected))
        assertTrue("adding another is the row's own action", exists(s(R.string.account_add)) || compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(s(R.string.account_add))).fetchSemanticsNodes().isNotEmpty())
        openServiceRow("Spotify")
        waitGone(s(R.string.connector_pick_title))
        assertFalse("no name asked: nothing added", exists(s(R.string.connector_name_label)))
        assertEquals(listOf("spotify"), store.data.settings.connectors)
    }

    @Test
    fun theSyncEditorIsBackOnceTheServiceIsConnectedAndTakesItAsTheTarget() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        typeName("Evening mix")
        openTargetPicker()
        clickTile(s(R.string.connect))
        waitText(s(R.string.connector_pick_title))
        pickService(s(R.string.services_group_streaming), "Deezer")
        // Accounts takes it from there: its name, the connector, then its card signs in.
        waitText(s(R.string.connector_name_label))
        click(s(R.string.ok))
        waitFor("Deezer added") { "deezer" in store.data.settings.connectors }
        click(s(R.string.connect))
        click(s(R.string.connect_continue_browser))
        waitFor("Deezer signed in") { "deezer" in FakeWorld.connected }

        // The editor is back, what was typed in it kept, and its target's picker open on the new service as the user left it.
        waitText(s(R.string.editor_title_new))
        waitText("Evening mix")
        waitFor("Deezer selected among the targets") {
            compose.onAllNodes(hasClickAction() and hasText("Deezer") and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
