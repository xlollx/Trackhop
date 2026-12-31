package com.xlollx.songport.flows

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.ui.ThemeMode
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.ProfileChanges
import com.xlollx.songport.sync.SyncProfile
import com.xlollx.songport.ui.PROFILE_REMOVALS_TAG
import com.xlollx.songport.ui.PROFILE_ROW_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Profiles for syncs (#68): made in Settings, given to the selected syncs, chosen for a new one; the removals with a tick of their own. */
@RunWith(AndroidJUnit4::class)
class ProfilesFlowTest : FlowTest() {
    override val drawnAsInTheApp = false

    private val nightly = SyncProfile("n", "Nightly, exact copy", 1440, "03:30", changes = ProfileChanges.MIRROR, strictness = 1, studioOnly = true)
    private val gentle = SyncProfile("g", "Gentle", 10080, "09:00", listOf(6), changes = ProfileChanges.ADD, strictness = 0)

    private fun seed(vararg profiles: SyncProfile, look: ThemeMode = ThemeMode.LIGHT) {
        val names = listOf("Road Trip", "Chill Evening", "Workout Mix")
        val jobs = names.mapIndexed { i, n ->
            SyncJob("job-$i", n, if (i == 0) PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, n) else PlaylistRef("spotify", "pl$i", n), PlaylistRef("deezer", "d$i", n), mirrorRemovals = i == 1)
        }
        store.update { it.copy(jobs = jobs, settings = it.settings.copy(syncProfiles = profiles.toList(), themeMode = look.name)) }
        store.flush()
    }

    private fun job(i: Int) = store.data.jobs.first { it.id == "job-$i" }
    private fun tag(t: String) = compose.onNode(hasTestTag(t))
    private fun press(t: String) = tap(scrollTo(tag(t)), t)
    private fun row(name: String) = compose.onNode(hasTestTag(PROFILE_ROW_TAG) and hasText(name))

    /** The tag is on the row and the words are inside it: one node only once merged, where [waitNode] does not look. */
    private fun waitRow(name: String) = waitFor("the profile $name") { compose.onAllNodes(hasTestTag(PROFILE_ROW_TAG) and hasText(name)).fetchSemanticsNodes().isNotEmpty() }

    private fun openLibrary() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitText(s(R.string.settings_theme))
        scrollTo(compose.onAllNodes(hasClickAction() and hasText(s(R.string.prof_title))).onFirst())
        click(s(R.string.prof_title))
        waitText(s(R.string.prof_intro))
    }

    private fun openSheet() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.files_select))
        click("Chill Evening")
        waitText(plural(R.plurals.files_selected, 2, 2))
        tap(tag("bulk_more"), "the bar's menu")
        waitNode("Apply a profile", hasTestTag("bulk_more_profile"))
        tap(tag("bulk_more_profile"), "Apply a profile")
        waitRow(nightly.name)
    }

    @Test
    fun madeInSettingsAndKeptAcrossARotation() {
        seed()
        openLibrary()
        waitText(s(R.string.prof_empty))
        press("profile_new")
        waitText(s(R.string.prof_editor_intro))
        tag("profile_save").assertIsNotEnabled()
        tag("profile_name").performTextInput("Evening")
        press("profile_timing_0")
        press("profile_changes_1")
        press("profile_fold_matching")
        press("profile_strictness_2")
        waitText(s(R.string.prof_n_set, 1))
        // The activity made anew: what was typed and chosen is still there.
        remade()
        waitText("Evening")
        scrollTo(tag("profile_changes_1")).assertIsSelected()
        scrollTo(tag("profile_strictness_2")).assertIsSelected()
        scrollTo(tag("profile_order_leave")).assertIsSelected()
        tag("profile_save").assertIsEnabled()
        tap(tag("profile_save"), "Save")
        waitFor("the profile saved") { store.data.settings.syncProfiles.size == 1 }
        val p = store.data.settings.syncProfiles.single()
        assertEquals(SyncProfile(p.id, "Evening", 1440, "09:00", changes = ProfileChanges.MIRROR, strictness = 1), p)
        waitRow("Evening")
        row("Evening").assert(hasText(s(R.string.prof_can_remove)))
        assertFalse("a profile saved changed a sync", store.data.jobs.any { it.policy.strictness != 0 })
        // Deleted from its editor, after a question.
        tap(row("Evening"), "Evening")
        waitText(s(R.string.prof_edit))
        clickDesc(s(R.string.prof_delete))
        waitText(s(R.string.prof_delete_keep))
        clickInDialog(s(R.string.prof_delete))
        waitFor("the profile gone") { store.data.settings.syncProfiles.isEmpty() }
    }

    @Test
    fun givenToTheSelectedSyncsTheRemovalsOnlyWithTheirTick() {
        seed(nightly, gentle)
        openSheet()
        tag("bulk_apply").assertIsNotEnabled()
        tap(row(nightly.name), nightly.name)
        // Only the sync that does not remove yet is named; its tick is off, and the choice outlives the activity.
        val said = plural(R.plurals.prof_start_removing, 1, 1, "Road Trip")
        waitText(said)
        remade()
        waitText(said)
        row(nightly.name).assertIsSelected()
        scrollTo(tag(PROFILE_REMOVALS_TAG)).assertIsOff()
        tap(scrollTo(tag("bulk_apply")), "Apply")
        waitFor("the options given") { job(0).policy.strictness == 1 && job(1).policy.studioOnly && job(0).at == "03:30" }
        assertFalse("it removes without a yes", job(0).mirrorRemovals)
        assertEquals(0, job(2).policy.strictness)
        waitText(plural(R.plurals.bulk_done, 2, 2))
        // Again, with the tick.
        tap(tag("bulk_more"), "the bar's menu")
        tap(tag("bulk_more_profile"), "Apply a profile")
        waitRow(nightly.name)
        tap(row(nightly.name), nightly.name)
        waitText(said)
        scrollTo(tag("bulk_apply")).assertIsNotEnabled()
        tap(scrollTo(tag(PROFILE_REMOVALS_TAG)), "Yes, let them remove songs")
        tag(PROFILE_REMOVALS_TAG).assertIsOn()
        tap(scrollTo(tag("bulk_apply")), "Apply")
        waitFor("the removals given") { job(0).mirrorRemovals }
    }

    @Test
    fun aNewSyncStartsFromAProfile() {
        seed(nightly, gentle)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        newSync()
        waitText(s(R.string.prof_start_from))
        press("profile_use_n")
        waitText(s(R.string.prof_new_removes))
        remade()
        waitText(s(R.string.prof_new_removes))
        scrollTo(tag("profile_use_n")).assertIsSelected()
        scrollTo(tag(PROFILE_REMOVALS_TAG)).assertIsOff()
        snapshot("profiles-new-sync")
        openSourcePicker()
        clickTile("Spotify")
        waitText("Road Trip")
        click("Road Trip")
        chooseTarget("Deezer")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.save))).onFirst(), "Save")
        waitFor("the sync made") { store.data.jobs.size == 4 }
        val made = store.data.jobs.first { it.id !in setOf("job-0", "job-1", "job-2") }
        assertEquals(1, made.policy.strictness); assertTrue(made.policy.studioOnly); assertEquals("03:30", made.at)
        assertFalse("it removes without a yes", made.mirrorRemovals)
    }

    /** Pictures of the new screens, for the eye. */
    private fun shots(look: String, mode: ThemeMode) {
        seed(nightly, gentle, look = mode)
        openLibrary()
        compose.waitForIdle(); Thread.sleep(500); snapshot("profiles-$look-library")
        tap(row(nightly.name), nightly.name)
        waitText(s(R.string.prof_edit))
        Thread.sleep(500); snapshot("profiles-$look-editor")
        scrollTo(tag("profile_order_leave")); Thread.sleep(500); snapshot("profiles-$look-editor-2")
        press("profile_fold_matching"); press("profile_fold_target"); scrollTo(tag("profile_ratings_leave")); Thread.sleep(500); snapshot("profiles-$look-editor-3")
        openSheet()
        tap(row(nightly.name), nightly.name)
        waitText(plural(R.plurals.prof_start_removing, 1, 1, "Road Trip"))
        Thread.sleep(700); snapshot("profiles-$look-sheet")
        scrollTo(tag("bulk_apply")); Thread.sleep(500); snapshot("profiles-$look-sheet-2")
    }

    @Test fun light() = shots("light", ThemeMode.LIGHT)
    @Test fun dark() = shots("dark", ThemeMode.DARK)
}
