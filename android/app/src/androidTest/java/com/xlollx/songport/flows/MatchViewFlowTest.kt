package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.Named
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.ui.MATCH_VIEW_LIST_TAG
import com.xlollx.songport.ui.MATCH_VIEW_ROW_TAG
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * See matches (2.3): from a sync's menu, its songs one by one with the song matched to each and how
 * (to review with its score, chosen by hand, not found), the filters, the page kept when Android makes
 * the activity anew, and Forget from a row's menu.
 */
@RunWith(AndroidJUnit4::class)
class MatchViewFlowTest : FlowTest() {
    // Holds or drags a finger by the Compose rule's clock.
    override val drawnAsInTheApp = false

    private val loose = FakeWorld.song("spotify", 0)
    private val chosenBy = FakeWorld.song("spotify", 1)
    private val absent = FakeWorld.song("spotify", 6)

    private fun key(t: com.xlollx.songport.model.Track) = FileStore.cacheKey("spotify", t.id, "deezer")

    private fun seed() {
        val road = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), lastReportId = "r-road")
        val toReview = FakeWorld.song("deezer", 15)
        val byHand = FakeWorld.song("deezer", 16)
        // The state is written from the main thread: the effects of a Compose test run unconfined, and a write from here can be lost.
        instr.runOnMainSync {
            com.xlollx.songport.ui.SavedMatchesKept.readAt = 0
            com.xlollx.songport.ui.SavedMatchesKept.names = emptyMap()
            com.xlollx.songport.ui.SavedMatchesKept.members = emptyMap()
            store.update { d ->
                d.copy(
                    jobs = listOf(road),
                    reports = listOf(SyncReport(
                        id = "r-road", jobId = "road", jobName = "Road Trip", startedEpoch = System.currentTimeMillis(), durationMs = 1000, sourceCount = 8,
                        unmatched = listOf(absent.toString()), unmatchedTracks = listOf(absent), absent = listOf(absent.id),
                        reviewTracks = listOf(MatchReview(loose, toReview, 0.62)),
                    )),
                    matchCache = mapOf(key(loose) to toReview.id, key(chosenBy) to byHand.id),
                    reviewDecisions = mapOf(key(chosenBy) to ReviewDecision(DecisionKind.MATCH, byHand.id, 5, Named.of(chosenBy), Named.of(byHand))),
                )
            }
        }
        store.flush()
    }

    private fun rowShown(t: com.xlollx.songport.model.Track) = compose.onAllNodes(hasTestTag(MATCH_VIEW_ROW_TAG + t.id)).fetchSemanticsNodes().isNotEmpty()

    /** The sync's menu: held down on its tile, or from its card's "More". */
    private fun openMatches() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip", substring = true)
        // Held on the name itself: the middle of a card can be its state's line, which opens the review at a tap.
        compose.onAllNodes(hasText("Road Trip", substring = true), useUnmergedTree = true).onFirst().performTouchInput { longClick() }
        if (runCatching { waitText(s(R.string.match_view_menu), ms = 4_000) }.isFailure) {
            clickDesc(s(R.string.more_actions))
            waitText(s(R.string.match_view_menu))
        }
        click(s(R.string.match_view_menu))
        waitText(s(R.string.match_view_title))
    }

    @Test
    fun aSyncsSongsOneByOneWithTheirMatchesFiltersAndForget() {
        seed()
        openMatches()
        // The songs, the match of each, and how: nothing was asked of any service.
        waitText(loose.title, substring = true)
        waitText(chosenBy.title, substring = true)
        waitText(absent.title, substring = true)
        waitText(s(R.string.nf_review) + " ", substring = true)
        waitText(s(R.string.match_view_how_manual))
        waitText(s(R.string.saved_matches_none_found), substring = true)
        snapshot("match-view")

        // Not found only; kept when Android makes the activity anew.
        click(s(R.string.saved_matches_not_found) + "  1")
        waitGone(chosenBy.title, substring = true)
        snapshot("match-view-not-found")
        remade()
        waitText(s(R.string.match_view_title))
        waitText(absent.title, substring = true)
        assertFalse(rowShown(chosenBy))
        click(s(R.string.saved_matches_all) + "  3")
        waitText(chosenBy.title, substring = true)

        // Forget on the row chosen by hand: the choice goes from the caches, the row from the page.
        clickDesc(s(R.string.more_actions), index = 2)
        click(s(R.string.match_view_forget))
        waitFor("the match forgotten") { store.data.matchCache[key(chosenBy)] == null && store.data.reviewDecisions[key(chosenBy)] == null }
        waitGone(chosenBy.title, substring = true)
        assertTrue(store.data.matchCache[key(loose)] != null)
    }

    /** A multi sync's card has the same entry: its songs on one of its playlists at a time, chosen at the top and kept when Android makes the activity anew. */
    @Test
    fun aMultiSyncsSongsOnOneOfItsPlaylistsAtATime() {
        val group = Nway.create(app.env, "Road Trip", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
            PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
            PlaylistRef("jellyfin", "j-road", "Road Trip") to false,
        ))
        val songs = listOf(loose, chosenBy, absent).map { SharedGroups.asGroupTrack(app.env, group.id, it) }
        SharedGroups.add(app.env, group, songs)
        val found = FakeWorld.song("deezer", 0)
        val members = Nway.members(app.env, group).associate { it.playlist.provider to it.down.id }
        instr.runOnMainSync {
            com.xlollx.songport.ui.SavedMatchesKept.names = mapOf("deezer:" + found.id to found)
            com.xlollx.songport.ui.SavedMatchesKept.members = emptyMap()
            store.update { d -> d.copy(matchCache = mapOf(FileStore.cacheKey("shared", songs[0].id, "deezer") to found.id), ignoredTracks = setOf(FileStore.cacheKey("shared", songs[2].id, "jellyfin"))) }
        }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip", substring = true)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.match_view_menu))
        snapshot("match-view-multi-menu")
        click(s(R.string.match_view_menu))
        waitText(s(R.string.match_view_title))
        waitText(loose.title, substring = true)
        waitText(chosenBy.title, substring = true)
        waitText(s(R.string.match_view_not_searched), substring = true)
        snapshot("match-view-multi")
        tap(compose.onNode(hasTestTag(MATCH_VIEW_LIST_TAG + members.getValue("jellyfin"))), "Jellyfin")
        waitText(s(R.string.saved_matches_ignored_line), substring = true)
        remade()
        waitText(s(R.string.saved_matches_ignored_line), substring = true)
        assertTrue(rowShown(songs[0]))
        // The one the others copy from is not looked at.
        assertTrue(compose.onAllNodes(hasTestTag(MATCH_VIEW_LIST_TAG + members.getValue("spotify"))).fetchSemanticsNodes().isEmpty())
    }
}
