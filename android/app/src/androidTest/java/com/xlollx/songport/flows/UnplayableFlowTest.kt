package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.Demo
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools > Unplayable tracks: Spotify's "Old Favourites" has two entries it no longer plays; the
 * check finds them, proposes the playable version, applies it in place and can undo it. A service
 * that does not report unplayable tracks says so.
 */
@RunWith(AndroidJUnit4::class)
class UnplayableFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm")

    private val deadTitles = listOf(Demo.SONGS[14].title, Demo.SONGS[16].title)

    @Test
    fun findReplaceInPlaceAndUndo() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_title, "Spotify"))
        waitText(s(R.string.unplayable_all_playlists))
        click(s(R.string.unplayable_scan))

        val count = plural(R.plurals.unplayable_tracks_count, 2, 2)
        waitText(plural(R.plurals.unplayable_found_in, 1, count, 1), ms = 20_000)
        waitText("Old Favourites")
        deadTitles.forEach { waitText(it, substring = true) }
        // Both have a sure playable version, accepted already: two changes to apply.
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)

        click(plural(R.plurals.unplayable_apply, 2, 2))
        waitText(s(R.string.unplayable_confirm_title))
        // The same two counts as the result: two replaced, none removed.
        waitText(plural(R.plurals.unplayable_confirm_replace, 2, 2) + " " + s(R.string.unplayable_confirm_log))
        // The dialog's own button (the last of the two with that label).
        val buttons = compose.onAllNodes(hasClickAction() and hasText(plural(R.plurals.unplayable_apply, 2, 2)))
        buttons[buttons.fetchSemanticsNodes().size - 1].performClick()
        waitText(s(R.string.unplayable_done, 2, 0), ms = 20_000)

        val fixed = FakeWorld.playlist("spotify", "Old Favourites")!!.tracks
        assertTrue("no unplayable entry left", fixed.none { it.available == false })
        // The replacements sit where the dead entries were.
        assertEquals((13 until 18).map { Demo.SONGS[it].title }, fixed.map { it.title })

        click(s(R.string.unplayable_undo))
        waitText(plural(R.plurals.unplayable_undone, 2, 2), ms = 20_000)
        val back = FakeWorld.playlist("spotify", "Old Favourites")!!.tracks
        assertEquals(2, back.count { it.available == false })
        // Where they were, not at the end.
        assertEquals((13 until 18).map { Demo.SONGS[it].title }, back.map { it.title })
    }

    @Test
    fun aServiceThatCannotTellSaysSo() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        // Pick YouTube Music in the service row of Tools.
        compose.onAllNodes(hasClickAction() and hasText("YouTube Music"))[0].apply { performScrollTo(); performClick() }
        // Tools says it on the row itself, which is dimmed and does not open.
        waitText(s(R.string.tools_unavailable_on, "YouTube Music"))
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.tools_unplayable_title))).onFirst().assertIsNotEnabled()
    }

    @Test
    fun theNotificationOpensTheToolOnTheFirstServiceThatCanTell() {
        launch(mainIntent().putExtra(MainActivity.EXTRA_TOOL, MainActivity.TOOL_UNPLAYABLE))
        waitText(s(R.string.unplayable_title, "Spotify"))
    }

    /** The service stops after the first replacement: it is said, the second waits on the page, and applied again nothing is there twice. */
    @Test
    fun aLimitPartWayLeavesTheRestToApplyAgain() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_all_playlists))
        click(s(R.string.unplayable_scan))
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        FakeWorld.addsLeft = 1
        fun apply(n: Int) {
            click(plural(R.plurals.unplayable_apply, n, n))
            waitText(s(R.string.unplayable_confirm_title))
            val buttons = compose.onAllNodes(hasClickAction() and hasText(plural(R.plurals.unplayable_apply, n, n)))
            buttons[buttons.fetchSemanticsNodes().size - 1].performClick()
        }
        apply(2)
        waitText(s(R.string.unplayable_done, 1, 0) + ". " + s(R.string.unplayable_to_do, 1, "Spotify: too many requests"), ms = 20_000, substring = true)
        val titles = (13 until 18).map { Demo.SONGS[it].title }
        FakeWorld.playlist("spotify", "Old Favourites")!!.tracks.let { now ->
            assertEquals(titles, now.map { it.title })
            assertEquals(1, now.count { it.available == false })
        }
        FakeWorld.addsLeft = Int.MAX_VALUE
        waitText(plural(R.plurals.unplayable_apply, 1, 1), ms = 20_000)
        apply(1)
        waitFor("no unplayable entry left", 20_000) { FakeWorld.playlist("spotify", "Old Favourites")!!.tracks.none { it.available == false } }
        waitFor("each in its place, once") { FakeWorld.playlist("spotify", "Old Favourites")!!.tracks.map { it.title } == titles }
    }

    private val titles = (13 until 18).map { Demo.SONGS[it].title }
    private val old get() = FakeWorld.playlist("spotify", "Old Favourites")!!.tracks
    private fun dead() = old.count { it.available == false }

    /** Tools > Unplayable tracks, on "Old Favourites" alone, looked through. */
    private fun lookAt(playlist: String = "Old Favourites") {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_all_playlists))
        click(s(R.string.unplayable_all_playlists))
        waitText(playlist)
        click(playlist)
        waitText(s(R.string.unplayable_scan))
        click(s(R.string.unplayable_scan))
    }

    private fun apply(n: Int) {
        waitText(plural(R.plurals.unplayable_apply, n, n), ms = 20_000)
        click(plural(R.plurals.unplayable_apply, n, n))
        waitText(s(R.string.unplayable_confirm_title))
        val buttons = compose.onAllNodes(hasClickAction() and hasText(plural(R.plurals.unplayable_apply, n, n)))
        buttons[buttons.fetchSemanticsNodes().size - 1].performClick()
    }

    /** While an undo runs the page says so and offers nothing that would cross with it; left, the undo goes on to its end. */
    @Test
    fun anUndoIsSaidHoldsTheRestAndOutlivesThePage() {
        lookAt()
        apply(2)
        waitText(s(R.string.unplayable_done, 2, 0), ms = 20_000)
        waitText(s(R.string.unplayable_undo_last, 2))
        val gate = CompletableDeferred<Unit>()
        FakeWorld.hold = gate
        click(s(R.string.unplayable_undo_last, 2))
        waitText(s(R.string.unplayable_undoing), substring = true)
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.unplayable_scan))).onFirst().assertIsNotEnabled()
        assertTrue("nothing to apply, nor to undo twice", !exists(s(R.string.unplayable_undo_last, 2)) && !exists(plural(R.plurals.unplayable_apply, 2, 2)))
        waitGone(s(R.string.unplayable_undo))
        snapshot("unplayable-1-undoing")
        back()
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        // Opened again, the page still says it.
        waitText(s(R.string.unplayable_undoing), substring = true)
        assertEquals(0, dead())
        FakeWorld.hold = null
        gate.complete(Unit)
        waitFor("the old entries back", 20_000) { dead() == 2 && old.map { it.title } == titles }
        waitText(plural(R.plurals.unplayable_undone, 2, 2), ms = 20_000)
        waitGone(s(R.string.unplayable_undoing), substring = true)
        compose.onAllNodes(hasClickAction() and hasText(s(R.string.unplayable_scan))).onFirst().assertIsEnabled()
    }

    /** A step that takes long is said in words. */
    @Test
    fun theReadAfterTheChangesIsSaid() {
        lookAt()
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        val gate = CompletableDeferred<Unit>()
        FakeWorld.hold = gate
        apply(2)
        waitText(s(R.string.unplayable_step_read), ms = 20_000)
        snapshot("unplayable-2-reading")
        FakeWorld.hold = null
        gate.complete(Unit)
        waitText(s(R.string.unplayable_done, 2, 0), ms = 20_000)
    }

    /** "Keep it, don't ask again": gone from the list, counted, and asked about again only on request. */
    @Test
    fun whatIsFineLikeThisIsLeftOutUntilAskedAgain() {
        lookAt()
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        click(deadTitles[0], substring = true)
        waitText(s(R.string.unplayable_keep))
        snapshot("unplayable-3-choices")
        click(s(R.string.unplayable_keep))
        waitText(s(R.string.unplayable_fine, 1))
        waitText(plural(R.plurals.unplayable_apply, 1, 1))
        click(s(R.string.unplayable_scan))
        waitText(plural(R.plurals.unplayable_apply, 1, 1), ms = 20_000)
        waitText(s(R.string.unplayable_fine, 1))
        snapshot("unplayable-4-fine")
        click(s(R.string.unplayable_fine_again))
        waitText(plural(R.plurals.unplayable_apply, 2, 2), ms = 20_000)
        waitGone(s(R.string.unplayable_fine, 1))
        assertEquals("nothing touched", 2, dead())
    }

    /** Of all the playlists at once: undone with one press too, from the page opened again; and what was said does not follow to other pages. */
    @Test
    fun allMyPlaylistsHaveOneUndo() {
        val chill = FakeWorld.playlist("spotify", "Chill Evening")!!.tracks
        val chillTitles = chill.map { it.title }
        chill[1] = chill[1].let { it.copy(id = it.id + "x", available = false) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_all_playlists))
        click(s(R.string.unplayable_scan))
        apply(3)
        waitText(s(R.string.unplayable_done, 3, 0), ms = 20_000)
        // Said with its own undo, also of several playlists.
        waitText(s(R.string.unplayable_undo))
        waitText(s(R.string.unplayable_undo_last, 3))
        snapshot("unplayable-6-undo-all")
        back()
        waitText(s(R.string.tools_unplayable_title))
        click(s(R.string.tools_unplayable_title))
        waitText(s(R.string.unplayable_undo_last, 3))
        compose.mainClock.advanceTimeBy(500)
        assertTrue("what was said stayed on the page it was said on", !exists(s(R.string.unplayable_done, 3, 0)))
        click(s(R.string.unplayable_undo_last, 3))
        waitText(plural(R.plurals.unplayable_undone, 3, 3), ms = 20_000)
        assertEquals(2, dead())
        assertEquals(1, chill.count { it.available == false })
        assertEquals(titles to chillTitles, old.map { it.title } to chill.map { it.title })
        waitGone(s(R.string.unplayable_undo_last, 3))
    }

    /** The line goes with a tap on anything else, which does what it does. */
    @Test
    fun whatWasSaidGoesWithATapOnThePage() {
        lookAt()
        apply(2)
        waitText(s(R.string.unplayable_done, 2, 0), ms = 20_000)
        waitText(s(R.string.unplayable_undo_last, 2))
        compose.onNodeWithText(s(R.string.tools_unplayable_desc)).performTouchInput { click() }
        waitGone(s(R.string.unplayable_done, 2, 0), ms = 3_000)
        waitText(s(R.string.unplayable_undo_last, 2))
    }

    /** What went in does not play either: said on the entry, still in the list, and not put in once more. */
    @Test
    fun aNewVersionThatDoesNotPlayIsSaidAndNotChosenAgain() {
        lookAt()
        FakeWorld.deadOnceIn = true
        apply(2)
        waitText(s(R.string.unplayable_still, "Spotify", 2), ms = 20_000, substring = true)
        waitText(s(R.string.unplayable_put_in, "Spotify"))
        snapshot("unplayable-5-put-in")
        waitFor("nothing chosen for the person") { !exists(plural(R.plurals.unplayable_apply, 2, 2)) && !exists(plural(R.plurals.unplayable_apply, 1, 1)) }
        assertEquals(titles, old.map { it.title })
    }
}
