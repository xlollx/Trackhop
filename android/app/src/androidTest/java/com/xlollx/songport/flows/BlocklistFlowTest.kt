package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.ui.BLOCKLIST_FIELD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Blocklist: the dialog adds an artist and a song, survives the activity being made anew
 * (the text being typed too), and takes an entry off. The sync editor's "Only this version" shows
 * under a clean or explicit choice and survives being remade.
 */
@RunWith(AndroidJUnit4::class)
class BlocklistFlowTest : FlowTest() {
    private fun field() = compose.onNode(hasTestTag(BLOCKLIST_FIELD_TAG))

    private fun lines() = store.data.settings.blocklist.map { it.toString() }

    @Test
    fun theBlocklistDialogAddsKeepsAndRemoves() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.blocklist_summary_empty))
        click(s(R.string.blocklist_title))
        waitText(s(R.string.blocklist_empty))

        scrollTo(field()).performTextInput("Nickelback")
        clickInDialog(s(R.string.blocklist_add))
        waitFor("the artist saved") { lines() == listOf("Nickelback") }
        waitText(s(R.string.blocklist_all_songs))

        // Half typed when Android makes the activity anew: the dialog and the text are still there.
        scrollTo(field()).performTextInput("Adele - Hello")
        remade()
        waitText(s(R.string.blocklist_title))
        waitText("Adele - Hello")
        clickInDialog(s(R.string.blocklist_add))
        waitFor("the song saved") { lines() == listOf("Nickelback", "Adele - Hello") }
        waitText("Hello")
        snapshot("blocklist-dialog")

        clickDesc(s(R.string.blocklist_remove, "Nickelback"))
        waitFor("the artist taken off") { lines() == listOf("Adele - Hello") }
        clickInDialog(s(R.string.ok))
        waitText(s(R.string.blocklist_summary, 1))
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
