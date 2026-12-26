package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.ui.AI_SKIP_SWITCH_TAG
import com.xlollx.songport.ui.BLOCKLIST_FIELD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Blocklist: the dialog adds an artist and a song, survives the activity being made anew
 * (the text being typed too), and takes an entry off. The sync editor's "Only this version" shows
 * under a clean or explicit choice and survives being remade. A song of the preview reaches the
 * blacklist by a long press or a tap, both named for a screen reader.
 */
@RunWith(AndroidJUnit4::class)
class BlocklistFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    private fun field() = compose.onNode(hasTestTag(BLOCKLIST_FIELD_TAG))

    private fun lines() = store.data.settings.blocklist.map { it.toString() }

    @Test
    fun theBlocklistDialogAddsKeepsAndRemoves() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.blocklist_summary_empty))
        click(s(R.string.blocklist_title))
        waitText(s(R.string.blocklist_empty))
        snapshot("blacklist-empty")

        scrollTo(field()).performTextInput("Nickelback")
        clickDesc(s(R.string.blocklist_add))
        waitFor("the artist saved") { lines() == listOf("Nickelback") }
        waitText(s(R.string.blocklist_all_songs))

        // Half typed when Android makes the activity anew: the dialog and the text are still there.
        scrollTo(field()).performTextInput("Adele - Hello")
        remade()
        waitText(s(R.string.blocklist_title))
        waitText("Adele - Hello")
        clickDesc(s(R.string.blocklist_add))
        waitFor("the song saved") { lines() == listOf("Nickelback", "Adele - Hello") }
        waitText("Adele \u2014 Hello")
        snapshot("blacklist-filled")

        clickDesc(s(R.string.blocklist_remove, "Nickelback"))
        waitFor("the artist taken off") { lines() == listOf("Adele - Hello") }
        clickInDialog(s(R.string.ok))
        waitText(s(R.string.blocklist_summary, 1))
    }

    @Test
    fun theAiSwitchIsOffAndTurnsOn() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.blocklist_summary_empty))
        click(s(R.string.blocklist_title))
        waitText(s(R.string.ai_skip_title))
        assertFalse(store.data.settings.skipAiArtists)
        compose.onNode(hasTestTag(AI_SKIP_SWITCH_TAG)).performClick()
        waitFor("the switch saved") { store.data.settings.skipAiArtists }
        snapshot("ai-filter-switch")
    }

    @Test
    fun aTrackOfThePreviewGoesToTheBlacklistWithUndo() {
        val job = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip"))
        instr.runOnMainSync { store.upsertJob(job) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.preview))
        waitText(s(R.string.preview_add, 6), ms = 30_000)
        val first = FakeWorld.song("spotify", 0)
        compose.onAllNodes(hasText(first.title)).onFirst().performScrollTo().performTouchInput { longClick() }
        click(s(R.string.blacklist_track))
        val entry = Blocklist.entryFor(first, artistOnly = false)!!.toString()
        waitFor("the song saved") { lines() == listOf(entry) }
        // Shown as left out at once, and counted out of what is added.
        waitText(s(R.string.blacklist_skipped))
        waitText(s(R.string.preview_add, 5))
        snapshot("blacklist-from-preview")
        // Undo puts it back.
        click(s(R.string.unplayable_undo))
        waitFor("the song taken off") { lines().isEmpty() }
        waitText(s(R.string.preview_add, 6))
        // The artist: every song of theirs. A plain tap opens the same menu, and the row says so to a screen reader.
        compose.onAllNodes(hasText(first.title)).onFirst().performScrollTo()
            .assert(SemanticsMatcher("named for the blacklist menu") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == s(R.string.blacklist_menu) &&
                    it.config.getOrNull(SemanticsActions.OnLongClick)?.label == s(R.string.blacklist_menu)
            })
            .performClick()
        click(s(R.string.blacklist_artist))
        waitFor("the artist saved") { lines() == listOf(first.artists.first()) }
    }

    @Test
    fun onlyThisVersionShowsUnderACleanChoiceAndIsSaved() {
        val job = SyncJob("kids", "For the kids", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"),
            policy = MatchPolicy(explicit = -1))
        // App state is written from the main thread.
        instr.runOnMainSync {
            store.upsertJob(job)
            store.updateSettings { it.copy(blocklist = listOf(Blocklist.Entry("Nickelback"))) }
        }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("For the kids")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        // The matching part is open: the sync has choices of its own.
        val only = compose.onNode(hasTestTag("policy_explicit_only"), useUnmergedTree = true)
        scrollTo(only)
        waitText(s(R.string.policy_explicit_only))
        click(s(R.string.policy_explicit_only))
        remade()
        waitText(s(R.string.editor_title_edit))
        scrollTo(compose.onNode(hasTestTag("policy_explicit_only"), useUnmergedTree = true))
        waitText(s(R.string.policy_explicit_only))
        click(s(R.string.save))
        waitFor("saved") { store.job("kids")?.policy == MatchPolicy(explicit = -1, explicitOnly = true) }
        assertTrue(store.job("kids")!!.policy.versionOnly)
        assertEquals(1, store.data.settings.blocklist.size)
    }
}
