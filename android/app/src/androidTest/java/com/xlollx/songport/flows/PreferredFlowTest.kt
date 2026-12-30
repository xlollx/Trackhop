package com.xlollx.songport.flows

import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Album edition, song or video, and the description that follows: in the editor of a sync, and in Settings for all of them. */
@RunWith(AndroidJUnit4::class)
class PreferredFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "youtube")

    @Test
    fun theEditorKeepsWhatIsChosen() {
        FakeWorld.describes = true
        FakeWorld.playlists.getValue("youtube") += FakeWorld.FakePlaylist("PLmine", "Evening", mutableListOf())
        instr.runOnMainSync { store.upsertJob(SyncJob("road", "On the road", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("youtube", "PLmine", "Evening"))) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("On the road")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        assertEquals(MatchPolicy() to false, store.job("road")!!.let { it.policy to it.followDescription })
        waitText(s(R.string.editor_follow_description))
        scrollTo(compose.onNode(hasText(s(R.string.editor_follow_description))))
        click(s(R.string.editor_follow_description))
        compose.waitForIdle(); Thread.sleep(700); snapshot("sync-editor-description")
        // The matching rules are folded until touched.
        scrollTo(compose.onNode(hasText(s(R.string.policy_title))))
        click(s(R.string.policy_title))
        waitText(s(R.string.edition_original))
        for (text in listOf(R.string.edition_original, R.string.media_song)) {
            scrollTo(compose.onNode(hasText(s(text))))
            click(s(text))
        }
        remade()
        waitText(s(R.string.editor_title_edit))
        scrollTo(compose.onNode(hasText(s(R.string.media_song))))
        compose.waitForIdle(); Thread.sleep(700); snapshot("sync-editor-preferred")
        click(s(R.string.save))
        waitFor("saved") { store.job("road")?.let { it.policy.edition == MatchPolicy.ORIGINAL && it.policy.media == MatchPolicy.SONG && it.followDescription } == true }
    }

    @Test
    fun settingsHoldTheChoiceForAll() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.policy_edition))
        assertFalse(store.data.settings.edition != MatchPolicy.ANY)
        scrollTo(compose.onNode(hasText(s(R.string.settings_signature))))
        compose.waitForIdle(); Thread.sleep(700); snapshot("settings-preferred")
        click(s(R.string.policy_edition))
        waitText(s(R.string.edition_deluxe))
        compose.waitForIdle(); Thread.sleep(700); snapshot("settings-edition")
        click(s(R.string.edition_deluxe))
        waitFor("saved") { store.data.settings.edition == MatchPolicy.DELUXE }
    }
}
