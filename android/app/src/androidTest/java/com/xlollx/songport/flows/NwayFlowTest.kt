package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A multi sync's page (made and edited in MultiSyncEditorFlowTest, its card in MultiSyncFlowTest).
 * Every dialog and sheet on the way is still there, as it was, when Android makes the activity anew
 * (owner's rule, 14/11).
 */
@RunWith(AndroidJUnit4::class)
class NwayFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    override val preview2: Boolean = true

    @Test
    fun theGroupsPageKeepsItsDialogsAndDeletesTheGroup() {
        val made = Nway.create(app.env, "Road Trip", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
            PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        // Its card, tapped: the group's page.
        waitText("Road Trip")
        click("Road Trip")
        waitText(s(R.string.nway_delete))
        snapshot("nway-page")

        // Removing a playlist asks first; the question survives the activity made anew. From Workout's own sheet.
        clickDesc(s(R.string.more_actions) + " · " + com.xlollx.songport.providers.Providers.byId("deezer")!!.label(app.env))
        tap(compose.onNode(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.NWAY_REMOVE_TAG)), "Remove")
        waitText(s(R.string.nway_remove_member_note))
        remade()
        waitText(s(R.string.nway_remove_member_note))
        click(s(R.string.cancel))
        assertEquals(2, Nway.members(app.env, made).size)

        // So does the schedule's chooser (the sync editors' own: GroupScheduleFlowTest goes through it).
        tap(compose.onNode(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.GROUP_SCHEDULE_ROW_TAG)), "Automatic schedule")
        waitText(s(R.string.nway_schedule_note))
        remade()
        waitText(s(R.string.nway_schedule_note))
        click(s(R.string.schedule_daily))
        tap(compose.onNode(androidx.compose.ui.test.hasTestTag(com.xlollx.songport.ui.GROUP_SCHEDULE_SAVE_TAG)), "Save")
        waitFor("the schedule on every sync of the group") { Nway.jobsOf(store.data, made.id).all { it.everyMinutes == 1440 && it.at == "09:00" } }
        waitGone(s(R.string.nway_schedule_note))

        // And deleting the group: asked, kept across the activity made anew, then done. The playlists stay.
        click(s(R.string.nway_delete))
        waitText(s(R.string.nway_delete_confirm))
        remade()
        waitText(s(R.string.nway_delete_confirm))
        click(s(R.string.delete))
        waitFor("the group gone") { Nway.groups(app.env).isEmpty() && store.data.jobs.isEmpty() }
        waitText(s(R.string.empty_syncs_title))
        assertEquals(8, FakeWorld.playlists.getValue("spotify").first { it.id == FakeWorld.SPOTIFY_ROAD }.tracks.size)
    }
}
