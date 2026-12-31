package com.xlollx.songport.flows

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.ui.NEW_SYNC_CLASSIC_TAG
import com.xlollx.songport.ui.NEW_SYNC_MULTI_TAG
import com.xlollx.songport.ui.EDITOR_CLASSIC_TAG
import com.xlollx.songport.ui.EDITOR_MULTI_TAG
import com.xlollx.songport.ui.NWAY_ADD_TAG
import com.xlollx.songport.ui.NWAY_CHANGE_TAG
import com.xlollx.songport.ui.NWAY_COPY_ONE_TAG
import com.xlollx.songport.ui.NWAY_EXACT_OK_TAG
import com.xlollx.songport.ui.NWAY_KEEP_EQUAL_TAG
import com.xlollx.songport.ui.NWAY_REMOVE_TAG
import com.xlollx.songport.ui.NWAY_START_TAG
import com.xlollx.songport.ui.NWAY_WARNING_TAG
import com.xlollx.songport.ui.nwayModeTag
import com.xlollx.songport.ui.nwayInSyncTag
import com.xlollx.songport.ui.nwayRowTag
import com.xlollx.songport.ui.nwayServiceTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The multi sync's editor of 2.5.0, the picture approved on 23/12: a choice of two at its top, "Copy
 * from one" and "Keep them equal"; the playlists in groups by what happens to them, each with one
 * question in its sheet; Preview at the bottom says what saving does, and saving is all of it or
 * nothing. Every sheet and page on the way is still there, as it was, when Android makes the activity
 * anew. The classic sync keeps its source and its target.
 */
@RunWith(AndroidJUnit4::class)
class MultiSyncEditorFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")

    private fun label(id: String) = Providers.byId(id)!!.label(app.env)
    private fun tagged(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun tapTag(tag: String) { waitFor(tag) { tagged(tag) }; tap(compose.onAllNodes(hasTestTag(tag)).onFirst(), tag) }
    private fun way(id: String, way: Int) = label(id) + " · " + s(way)
    /** The row at [index] of the editor's list is [id]'s, among those that say what they do or how many songs they have. */
    private fun answer(index: Int, mode: NwayEdit.Mode) {
        tapTag(nwayRowTag(index))
        waitText(s(R.string.nway_question))
        tapTag(nwayModeTag(mode))
        Espresso.pressBack()
        waitGone(s(R.string.nway_question))
    }
    private fun group() = Nway.groups(app.env).single()
    private fun draft() = NwayEdit.draftOf(group(), Nway.members(app.env, group()))
    private fun atRest() = waitFor("nothing running") { com.xlollx.songport.sync.SyncState.running.value.isEmpty() && com.xlollx.songport.sync.SyncState.batches.value.isEmpty() }

    @Test
    fun newSyncAsksWhichKindAndEachRowOpensItsEditor() {
        // Someone with a sync already: the first one is not asked about (the test below).
        val had = SyncJob("had", "Already here", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(had)) }; store.flush() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Already here")
        click(s(R.string.new_sync))
        waitFor("the sheet") { tagged(NEW_SYNC_CLASSIC_TAG) && tagged(NEW_SYNC_MULTI_TAG) }
        waitText(s(R.string.new_sync_classic_desc))
        waitText(s(R.string.new_sync_multi_desc))
        snapshot("equal-0-new-sync")
        // The sheet is still there when Android makes the activity anew.
        remade()
        waitFor("the sheet, made anew") { tagged(NEW_SYNC_CLASSIC_TAG) && tagged(NEW_SYNC_MULTI_TAG) }

        // Classic sync: the editor as ever, a source and a target, with the choice that leads to the other kind.
        tapTag(NEW_SYNC_CLASSIC_TAG)
        waitText(s(R.string.editor_title_new))
        waitText(s(R.string.editor_source))
        tapTag(EDITOR_MULTI_TAG)
        waitText(s(R.string.nway_editor_new))
        // And back, from the same place.
        tapTag(EDITOR_CLASSIC_TAG)
        waitText(s(R.string.editor_title_new))
        back()

        // Multi sync, from the sheet: "Copy from one" to begin with.
        waitText("Already here")
        click(s(R.string.new_sync))
        tapTag(NEW_SYNC_MULTI_TAG)
        waitText(s(R.string.nway_editor_new))
        waitText(s(R.string.nway_copy_one_desc))
        waitText(s(R.string.nway_starts_here))
        waitText(s(R.string.nway_receive))
        waitText(s(R.string.nway_need_start))
        assertFalse("nothing is made by looking", Nway.groups(app.env).isNotEmpty())
    }

    @Test
    fun theFirstSyncIsNotAskedWhichKind() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        click(s(R.string.new_sync))
        // Services to write to, and still the classic editor at once, where a multi sync is one tap away.
        waitText(s(R.string.editor_title_new))
        assertFalse("no sheet", tagged(NEW_SYNC_CLASSIC_TAG))
        waitText(s(R.string.new_sync_multi))
        snapshot("new-sync-first")
    }

    @Test
    fun copyFromOneIsMadeThroughTheEditor() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newMultiSync()

        // "Starts here": its page, made anew with the service chosen.
        tapTag(NWAY_START_TAG)
        tapTag(nwayServiceTag("spotify"))
        waitText("Road Trip")
        remade()
        click("Road Trip")
        waitText(s(R.string.nway_need_receiver))

        // "Receive": two more, each keeping the user's additions until told otherwise.
        tapTag(NWAY_ADD_TAG)
        nwayPick("deezer", "Workout")
        waitText(way("deezer", R.string.nway_way_keep))
        waitGone(s(R.string.nway_need_receiver))
        tapTag(NWAY_ADD_TAG)
        // A new playlist says the whole name it will get.
        tapTag(nwayServiceTag("ytm"))
        waitText(s(R.string.nway_new_playlist_named, "Road Trip"))
        tapTag(com.xlollx.songport.ui.NWAY_NEW_PLAYLIST_TAG)
        waitText(way("ytm", R.string.nway_way_keep))

        // The one question, with its three answers; still there, with the answer, when Android makes the activity anew.
        tapTag(nwayRowTag(1))
        waitText(s(R.string.nway_question))
        for (t in listOf(R.string.nway_answer_all, R.string.nway_answer_here, R.string.nway_answer_back, R.string.nway_change_playlist, R.string.nway_remove_target)) waitText(s(t))
        snapshot("equal-4-question")
        tapTag(nwayModeTag(NwayEdit.Mode.EXACT))
        remade()
        waitText(s(R.string.nway_question))
        Espresso.pressBack()
        waitText(way("deezer", R.string.nway_way_exact))
        snapshot("equal-1-copy-from-one")

        // Preview, not Save: what the first sync does; made anew, still there. Nothing is made until "Create and sync".
        click(s(R.string.preview))
        waitText(s(R.string.nway_first_title))
        remade()
        waitText(s(R.string.nway_first_title))
        snapshot("equal-6-first-sync")
        assertTrue("nothing made yet", Nway.groups(app.env).isEmpty() && store.data.jobs.isEmpty())
        click(s(R.string.nway_create_sync))
        // Workout exists and becomes an exact copy: named, with what goes; still asked when the activity is made anew.
        waitText(s(R.string.nway_warn_removes))
        waitText(label("deezer") + " · Workout")
        remade()
        waitText(s(R.string.nway_warn_removes))
        snapshot("equal-6-exact-asked")
        clickInDialog(s(R.string.cancel))
        assertTrue("no yes, nothing made", Nway.groups(app.env).isEmpty() && store.data.jobs.isEmpty())
        click(s(R.string.nway_create_sync))
        tapTag(NWAY_EXACT_OK_TAG)

        waitFor("the group made, whole") { Nway.groups(app.env).singleOrNull()?.let { g -> Nway.members(app.env, g).size == 3 } == true }
        // Named after the playlist it starts from.
        assertEquals("Road Trip", group().name)
        assertEquals("spotify", draft().source!!.provider)
        assertEquals(listOf("deezer" to NwayEdit.Mode.EXACT, "ytm" to NwayEdit.Mode.KEEP), draft().targets.map { it.provider to it.mode })
        assertFalse("asked and agreed: nothing waits", Nway.members(app.env, group()).any { it.down.unconfirmedExact })
        // Hourly, as the editor offered; every sync of the group alike.
        assertEquals(setOf(60), Nway.jobsOf(store.data, group().id).map { com.xlollx.songport.sync.Timing.interval(it) }.toSet())
        // Back on Syncs: one card for it.
        waitFor("its card") { compose.onAllNodes(hasTestTag(com.xlollx.songport.ui.JOB_CARD_TAG)).fetchSemanticsNodes().size == 1 }
        waitText(plural(R.plurals.nway_line_from, 2, 2, label("spotify")))
        atRest()
        snapshot("equal-7-card-from-one")
    }

    @Test
    fun keptEqualWithOneThatOnlyReceives() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newMultiSync()
        tapTag(NWAY_KEEP_EQUAL_TAG)
        waitText(s(R.string.nway_keep_equal_desc))
        waitText(s(R.string.nway_update_each_other))
        waitText(s(R.string.nway_need_equals))

        // "Add a playlist": the services in their groups, who cannot be there with the reason. Made anew, still there.
        tapTag(NWAY_ADD_TAG)
        waitText(s(R.string.nway_can_equal))
        waitText(s(R.string.nway_cant_here))
        waitText(s(R.string.nway_why_read_only))
        snapshot("equal-5-add")
        remade()
        waitText(s(R.string.nway_can_equal))
        nwayPick("spotify", "Road Trip")
        waitText(s(R.string.nway_need_equals))
        tapTag(NWAY_ADD_TAG)
        nwayPick("deezer", "Workout")
        waitGone(s(R.string.nway_need_equals))
        tapTag(NWAY_ADD_TAG)
        nwayPick("ytm", null)
        // All equal: one flat list, and what happens the first time. The choice survives the activity made anew.
        waitText(s(R.string.nway_first_note, s(R.string.nway_first_time)))
        assertFalse("nobody only receives", exists(s(R.string.nway_only_receive)))
        remade()
        waitText(s(R.string.nway_update_each_other))
        snapshot("equal-2-keep-equal")

        // YouTube Music's changes stay there: it goes to the second group.
        answer(2, NwayEdit.Mode.KEEP)
        waitText(s(R.string.nway_only_receive))
        waitText(way("ytm", R.string.nway_way_keep))
        snapshot("equal-3-mixed")

        click(s(R.string.preview))
        waitText(s(R.string.nway_first_title))
        snapshot("equal-6-first-sync-mixed")
        click(s(R.string.nway_create_sync))
        waitFor("the group made, whole") { Nway.groups(app.env).singleOrNull()?.let { g -> Nway.members(app.env, g).size == 3 } == true }
        assertEquals(setOf("spotify" to true, "deezer" to true, "ytm" to false), Nway.members(app.env, group()).map { it.playlist.provider to it.main }.toSet())
        waitText(plural(R.plurals.nway_line_some_equal, 2, 2) + ", " + plural(R.plurals.nway_line_some_receive, 1, 1))
        atRest()
        snapshot("equal-7-card-mixed")
    }

    @Test
    fun theChoiceAtTheTopGoesThereAndBackAndChangesNothing() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newMultiSync()
        tapTag(NWAY_START_TAG); nwayPick("spotify", "Road Trip")
        tapTag(NWAY_ADD_TAG); nwayPick("deezer", "Workout")
        answer(1, NwayEdit.Mode.EXACT)
        waitText(way("deezer", R.string.nway_way_exact))
        tapTag(NWAY_KEEP_EQUAL_TAG)
        waitText(s(R.string.nway_update_each_other))
        waitGone(way("deezer", R.string.nway_way_exact))
        remade()
        tapTag(NWAY_COPY_ONE_TAG)
        waitText(way("deezer", R.string.nway_way_exact))

        // The start changes places with one that is in the sync already: what "Make it the source" did.
        tapTag(NWAY_START_TAG)
        waitText(s(R.string.nway_in_sync))
        waitText(s(R.string.nway_start_swap, label("spotify")))
        snapshot("equal-8-start")
        tapTag(nwayInSyncTag(1))
        waitText(way("spotify", R.string.nway_way_keep))
    }

    private fun seeded() = Nway.create(app.env, "Trip mix", listOf(
        PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
        PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
    ))

    /** An exact copy in a saved sync: saved only after the yes to its question, whatever was asked and answered before. */
    @Test
    fun anExactCopyIsSavedOnlyAfterItsQuestion() {
        val group = seeded()
        fun deezer() = Nway.members(app.env, group).first { it.playlist.provider == "deezer" }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        edit()
        answer(1, NwayEdit.Mode.EXACT)
        waitText(way("deezer", R.string.nway_way_exact))
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        click(s(R.string.save))
        waitFor("the question") { tagged(NWAY_EXACT_OK_TAG) }
        clickInDialog(s(R.string.cancel))
        assertTrue("not saved without a yes", deezer().keepMine)
        click(s(R.string.save))
        tapTag(NWAY_EXACT_OK_TAG)
        waitFor("back on Syncs") { !exists(s(R.string.nway_editor_edit)) }
        assertTrue(!deezer().keepMine && !deezer().down.unconfirmedExact)

        // Exact by a script, with nobody asked: another change saved in the editor is no yes to it.
        store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == deezer().down.id) it.copy(unconfirmedExact = true) else it }) }
        edit()
        compose.onNode(hasText("Trip mix") and hasSetTextAction()).performTextReplacement("Trip mix 2")
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        click(s(R.string.save))
        waitText("Trip mix 2")
        waitFor("back on Syncs") { !exists(s(R.string.nway_editor_edit)) }
        assertTrue("still waits", deezer().down.unconfirmedExact)
    }

    private fun edit() {
        waitText("Trip mix")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.nway_editor_edit))
    }

    @Test
    fun anExistingGroupIsEditedAndOnlyWhatChangedIsSaved() {
        val group = seeded()
        val before = store.data.jobs
        launch(tabIntent(MainActivity.TAB_SYNCS))

        // Made before 2.5.0: Spotify, the main one, is where it starts; Deezer receives and keeps its additions.
        edit()
        waitText(s(R.string.nway_starts_here))
        waitText(way("deezer", R.string.nway_way_keep))
        assertFalse("the switch to the other kind: for a new one only", tagged(EDITOR_CLASSIC_TAG) || tagged(EDITOR_MULTI_TAG))
        assertFalse("nothing to warn about", tagged(NWAY_WARNING_TAG))

        // Saved as it is: nothing changes, and the sheet says so.
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        waitText(s(R.string.nway_change_none))
        click(s(R.string.save))
        waitFor("back on Syncs") { !exists(s(R.string.nway_editor_edit)) }
        assertEquals("not a sync was touched", before, store.data.jobs)

        // The other choice: what it brings is said at once, before Preview; the preview names the change, and is still there made anew.
        edit()
        tapTag(NWAY_KEEP_EQUAL_TAG)
        waitText(s(R.string.nway_warn_merges))
        snapshot("equal-9-choice-changed")
        click(s(R.string.preview))
        waitText(s(R.string.nway_changes_title))
        waitText(s(R.string.nway_way_keep) + "  →  " + s(R.string.nway_way_equal))
        remade()
        waitText(s(R.string.nway_changes_title))
        snapshot("equal-10-changes")
        assertEquals("nothing saved by looking", before, store.data.jobs)
        click(s(R.string.save))
        waitFor("Deezer equal") { Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.main }
        // Spotify's syncs as they were.
        assertEquals(before.filter { it.target.provider == "spotify" || it.source.provider == "spotify" }, store.data.jobs.filter { it.target.provider == "spotify" || it.source.provider == "spotify" })
        waitFor("back on Syncs") { !exists(s(R.string.nway_editor_edit)) }
        waitText(plural(R.plurals.nway_line_equal, 2, 2))
        snapshot("equal-7-card-equal")

        // Opened again it is what it is; back to "Copy from one", the end of the way back is said, and nothing is removed.
        edit()
        waitText(s(R.string.nway_update_each_other))
        tapTag(NWAY_COPY_ONE_TAG)
        waitText(s(R.string.nway_warn_stops))
        // Starting from Deezer: the two change places.
        tapTag(NWAY_START_TAG)
        tapTag(nwayInSyncTag(1))
        waitText(way("spotify", R.string.nway_way_keep))
        click(s(R.string.preview))
        waitText(s(R.string.nway_change_start))
        click(s(R.string.save))
        waitFor("it starts from Deezer") { Nway.members(app.env, group).filter { it.main }.map { it.playlist.provider } == listOf("deezer") }
    }

    @Test
    fun thePageOpensTheEditorAndLeavingWithChangesAsks() {
        seeded()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        click("Trip mix")
        waitText(s(R.string.nway_delete))
        // Another playlist in the place of one, from its sheet on the page: the editor, on that choice.
        clickDesc(s(R.string.more_actions) + " · " + label("deezer"))
        tapTag(NWAY_CHANGE_TAG)
        waitText(s(R.string.nway_editor_edit))
        waitText(s(R.string.nway_can_receive))
        clickInDialog(s(R.string.cancel))
        waitText(way("deezer", R.string.nway_way_keep))

        // Out of the sync, nobody receives: said, and leaving asks first; the question survives the activity made anew.
        tapTag(nwayRowTag(1))
        tapTag(NWAY_REMOVE_TAG)
        waitText(s(R.string.nway_need_receiver))
        click(s(R.string.cancel))
        waitText(s(R.string.discard_changes_title))
        remade()
        waitText(s(R.string.discard_changes_title))
    }

    /** Only what can be kept equal is (roleOf): the others are where they can be, with the reason, and what is only read can still give its songs. */
    @Test
    fun whoCannotBeEqualIsSaidWithTheReason() {
        FakeWorld.keepsTracks = true
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist("sp-friend", "A friend's list", FakeWorld.songs("spotify", 2 until 6), owned = false)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newMultiSync()
        tapTag(NWAY_KEEP_EQUAL_TAG)
        tapTag(NWAY_ADD_TAG)
        // Deezer takes no songs out here: it only receives. Someone else's playlist is not written to at all.
        waitText(s(R.string.nway_only_receive))
        waitText(s(R.string.role_why_cannot_remove, label("deezer")))
        tapTag(nwayServiceTag("spotify"))
        waitText(s(R.string.role_why_not_yours, label("spotify")))
        snapshot("equal-5-friends-list")
        clickDesc(s(R.string.nav_back))
        nwayPick("deezer", "Workout")
        waitText(way("deezer", R.string.nway_way_keep))
        tapTag(nwayRowTag(0))
        waitText(s(R.string.role_why_cannot_remove, label("deezer")))
        snapshot("equal-4-question-reason")
        Espresso.pressBack()
        waitGone(s(R.string.nway_question))

        // "Copy from one" starts from the friend's; kept equal, it can't be, and that is said instead of a Preview.
        tapTag(NWAY_COPY_ONE_TAG)
        tapTag(NWAY_START_TAG)
        nwayPick("spotify", "A friend's list")
        waitGone(s(R.string.nway_need_start))
        tapTag(NWAY_KEEP_EQUAL_TAG)
        tapTag(NWAY_ADD_TAG)
        nwayPick("ytm", "Metal Mix")
        waitText(label("spotify") + ": " + s(R.string.role_why_not_yours, label("spotify")))
        assertTrue(Nway.groups(app.env).isEmpty())
    }

    @Test
    fun aServiceSignedOutSinceIsSaidInItsRow() {
        seeded()
        Providers.byId("deezer")!!.disconnect(app.env)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        edit()
        waitText(label("deezer") + " · " + s(R.string.not_connected) + " · " + s(R.string.nway_way_keep))
    }
}
