package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A song whose name is too long for its row can be read whole (#265): in the row a tap opens, at a tap where
 * a tap has nothing else to do, at a long press where it ticks or opens something. And the song to match is
 * opened on its own service, as the ones proposed for it are on theirs (#266).
 */
@RunWith(AndroidJUnit4::class)
class SongTextFlowTest : FlowTest() {
    // Holds a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    private val lostTitle = "The Long Way Home Past the Old Harbour Lights and the Empty Fairground (Extended Evening Version)"
    private val looseTitle = "Letters Never Sent from the Small Hotel at the End of the Northern Line (Live at Marrow Hall)"
    private val lost = Track(FakeWorld.trackId("spotify", 81), lostTitle, listOf("The Unreasonably Long Band Name Orchestra", "Mira Holt"), "Evenings by the Water, Volume Two")
    private val loose = Track(FakeWorld.trackId("spotify", 82), looseTitle, listOf("Lena Mars and the Paper Lanterns"), "Hotel Letters")
    private val chosen = Track(FakeWorld.trackId("deezer", 83), "$looseTitle [Remaster]", listOf("Lena Mars and the Paper Lanterns"), "Hotel Letters")

    /** Pages of other apps asked for: counted, not opened. */
    private lateinit var browser: Instrumentation.ActivityMonitor

    @Before fun nothingKept() {
        com.xlollx.songport.ui.SavedMatchesKept.readAt = 0
        com.xlollx.songport.ui.SavedMatchesKept.names = emptyMap()
        com.xlollx.songport.ui.SavedMatchesKept.members = emptyMap()
        com.xlollx.songport.ui.ReviewFocus.request.value = null
        browser = instr.addMonitor(
            IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("https") },
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true,
        )
    }

    @After fun phoneBack() {
        instr.removeMonitor(browser)
        shell("settings put system font_scale 1.0")
    }

    private fun seed() {
        val road = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), lastReportId = "r-road")
        store.update { d ->
            d.copy(
                jobs = listOf(road),
                reports = listOf(SyncReport(
                    id = "r-road", jobId = "road", jobName = "Road Trip", startedEpoch = System.currentTimeMillis(), durationMs = 1000, sourceCount = 8,
                    unmatched = listOf(lost.toString()), unmatchedTracks = listOf(lost), reviewTracks = listOf(MatchReview(loose, chosen, 0.62)),
                )),
                matchCache = mapOf(FileStore.cacheKey("spotify", loose.id, "deezer") to chosen.id),
            )
        }
        store.flush()
    }

    /** The texts that hold [text], each as it is drawn. */
    private fun drawn(text: String): List<TextLayoutResult> =
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { n ->
            ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.firstOrNull()
        }
    private fun waitWhole(text: String) = waitFor("\"$text\" whole") { drawn(text).let { l -> l.isNotEmpty() && l.all { !it.hasVisualOverflow } } }
    private fun waitCut(text: String) = waitFor("\"$text\" cut") { drawn(text).any { it.hasVisualOverflow } }

    private fun hold(text: String) {
        compose.onAllNodes(hasClickAction() and hasText(text, substring = true)).onFirst().performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun assertOpens(label: String) {
        // The merged tree: the click is the button's or the row's, the words are inside it.
        waitFor(label) { compose.onAllNodes(hasClickAction() and (hasContentDescription(label) or hasText(label))).fetchSemanticsNodes().isNotEmpty() }
        val before = browser.hits
        click(label)
        waitFor("$label asks for a page") { browser.hits > before }
    }

    private fun openReview() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.review_summary, 1, 1))
        waitText(s(R.string.review_section_uncertain, 1))
    }

    @Test fun anOpenRowOfTheReviewIsWholeAndOpensItsSong() {
        seed()
        openReview()
        waitCut(lostTitle)
        snapshot("songtext-review-1-closed")
        click(lostTitle, substring = true)
        compose.waitForIdle()
        snapshot("songtext-review-2-lost")
        waitWhole(lostTitle)
        waitWhole("Evenings by the Water, Volume Two")
        assertOpens(s(R.string.search_open_in, "Spotify"))
        click(looseTitle, substring = true)
        compose.waitForIdle()
        snapshot("songtext-review-3-loose")
        waitWhole(looseTitle)
        assertOpens(s(R.string.search_open_in, "Spotify"))
        assertOpens(s(R.string.search_open_in, "Deezer"))
    }

    @Test fun theLargestTextIsWholeToo() {
        seed()
        shell("settings put system font_scale 2.0")
        openReview()
        click(lostTitle, substring = true)
        compose.waitForIdle()
        snapshot("songtext-review-4-large")
        waitWhole(lostTitle)
        assertOpens(s(R.string.search_open_in, "Spotify"))
    }

    @Test fun toFixShowsItWholeAtATap() {
        seed()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.saved_matches_title))
        waitText(s(R.string.to_fix_once), substring = true)
        waitCut(looseTitle)
        click(looseTitle, substring = true)
        compose.waitForIdle()
        snapshot("songtext-tofix-1")
        waitWhole(looseTitle)
        // Again: a line each, as before.
        click(looseTitle, substring = true)
        waitCut(looseTitle)
        clickDesc(s(R.string.more_actions))
        compose.waitForIdle()
        snapshot("songtext-tofix-2-menu")
        assertOpens(s(R.string.search_open_in, "Spotify"))
    }

    @Test fun aSavedMatchOpensBothItsSongs() {
        seed()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.saved_matches_title))
        waitText(s(R.string.to_fix_once), substring = true)
        click(s(R.string.to_fix_tab_saved))
        waitText(looseTitle, substring = true)
        click(looseTitle, substring = true)
        waitText(s(R.string.saved_matches_listen, "Deezer"))
        snapshot("songtext-saved")
        assertOpens(s(R.string.saved_matches_listen, "Spotify"))
    }

    @Test fun aSongOfAPlaylistIsWholeAtALongPress() {
        FakeWorld.useLikes()
        FakeWorld.playlists.getValue("spotify").first { it.id == MusicProvider.LIKED_ID }.tracks.add(0, lost)
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip")
        click(s(R.string.liked_songs))
        waitCut(lostTitle)
        hold(lostTitle)
        snapshot("songtext-playlist")
        waitWhole(lostTitle)
        assertTrue("a long press ticks nothing", !exists(s(R.string.library_remove_n, 1)))
        // A tap still ticks it.
        click(lostTitle, substring = true)
        waitText(s(R.string.library_remove_n, 1))
        assertEquals(1, compose.onAllNodes(hasClickAction() and hasText(lostTitle, substring = true)).fetchSemanticsNodes().size)
    }
}
