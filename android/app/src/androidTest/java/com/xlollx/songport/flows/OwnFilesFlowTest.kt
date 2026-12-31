package com.xlollx.songport.flows

import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** The editor of a sync from Spotify offers "Your own files too": off for a sync that was there, saved when turned on. */
@RunWith(AndroidJUnit4::class)
class OwnFilesFlowTest : FlowTest() {
    @Test
    fun theSwitchIsOffAndIsSaved() {
        instr.runOnMainSync { store.upsertJob(SyncJob("road", "On the road", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("On the road")
        assertFalse(store.job("road")!!.ownFiles)
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        waitText(s(R.string.editor_own_files))
        scrollTo(compose.onNode(hasText(s(R.string.editor_own_files))))
        click(s(R.string.editor_own_files))
        remade()
        waitText(s(R.string.editor_title_edit))
        scrollTo(compose.onNode(hasText(s(R.string.editor_own_files))))
        compose.waitForIdle(); Thread.sleep(700); snapshot("sync-editor-own-files")
        click(s(R.string.save))
        waitFor("saved") { store.job("road")?.ownFiles == true }
    }
}
