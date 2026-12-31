package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.Named
import com.xlollx.songport.sync.PartsOffer
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.SongPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A song not found that is two tracks on the other service: both ticked in the search, in their order, and added as one song. */
@RunWith(AndroidJUnit4::class)
class SongPartsFlowTest : FlowTest() {
    private val parts = listOf(Track("dz-1", "Lantern Street", listOf("Marrowbrook"), "Thin Weather", 190_000), Track("dz-2", "Copper Rain", listOf("Marrowbrook"), "Thin Weather", 210_000))

    /** Recognised by the search: one card over the rows, "Add both" adds the two. */
    @Test
    fun aProposalIsTakenWithOneTap() {
        val lost = Track("sp-whole", "Lantern Street / Copper Rain", listOf("Marrowbrook"), "Thin Weather", 402_000)
        FakeWorld.extra["deezer"] = parts
        val job = SyncJob(id = "parts", name = "Road Trip", source = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), target = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))
        store.upsertJob(job)
        store.addReport(SyncReport(id = "parts-r", jobId = "parts", jobName = "Road Trip", startedEpoch = System.currentTimeMillis(), durationMs = 1000, sourceCount = 8, unmatched = listOf(lost.toString()), unmatchedTracks = listOf(lost),
            reviewTracks = listOf(MatchReview(FakeWorld.song("spotify", 0), FakeWorld.song("deezer", 15), 0.62))))
        store.offerParts(mapOf(FileStore.cacheKey("spotify", lost.id, FileStore.matchTarget("deezer", FakeWorld.DEEZER_WORKOUT)) to PartsOffer(SongPart.of(lost), parts.map(SongPart::of), listOf(3, 4), 1)))
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.review_summary, 1, 1))
        waitText(s(R.string.parts_offer_split, "Deezer", "2"))
        snapshot("parts-3-proposal")
        click(s(R.string.parts_offer_add_both))
        compose.waitUntil(20_000) { store.report("parts-r")!!.unmatchedTracks.isEmpty() }
        assertEquals(listOf("dz-1", "dz-2"), FakeWorld.playlist("deezer", "Workout")!!.tracks.map { it.id }.takeLast(2))
        assertTrue(store.data.partsOffers.isEmpty())
        waitGone(s(R.string.parts_offer_add_both))
    }

    @Test
    fun twoTickedAreOneSong() {
        val lost = Track("sp-whole", "Lantern Street / Copper Rain", listOf("Marrowbrook"), "Thin Weather", 402_000)
        FakeWorld.extra["deezer"] = parts
        store.upsertJob(SyncJob(id = "parts", name = "Road Trip", source = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), target = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout")))
        store.addReport(SyncReport(id = "parts-r", jobId = "parts", jobName = "Road Trip", startedEpoch = System.currentTimeMillis(), durationMs = 1000, sourceCount = 8, unmatched = listOf(lost.toString()), unmatchedTracks = listOf(lost),
            reviewTracks = listOf(MatchReview(FakeWorld.song("spotify", 0), FakeWorld.song("deezer", 15), 0.62))))
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.review_summary, 1, 1))
        waitText(s(R.string.review_section_unmatched, 1))
        compose.onAllNodes(hasClickAction() and hasText(lost.title, substring = true)).onFirst().performClick()
        // Each part is found by its own title: what is ticked stays while the other is looked for.
        for (title in listOf("Lantern Street", "Copper Rain")) {
            compose.onNode(hasSetTextAction() and hasText("Marrowbrook", substring = true)).performScrollTo().performTextReplacement("Marrowbrook - $title")
            click(s(R.string.unmatched_search))
            val box = isToggleable() and hasContentDescription(s(R.string.review_parts_tick, title))
            compose.waitUntil(20_000) { compose.onAllNodes(box).fetchSemanticsNodes().isNotEmpty() }
            if (title == "Lantern Street") { waitText(s(R.string.review_parts_hint)); snapshot("parts-1-search") }
            compose.onNode(box).performScrollTo().performClick()
            if (title == "Lantern Street") { waitText(s(R.string.review_parts_head)); waitText(s(R.string.review_parts_next)); waitText(s(R.string.parts_offer_sum, "3:10", "6:42")); snapshot("parts-1b-one-ticked") }
        }
        waitText(s(R.string.review_parts_use, "2"))
        snapshot("parts-2-ticked")
        click(s(R.string.review_parts_use, "2"))
        compose.waitUntil(20_000) { store.report("parts-r")!!.unmatchedTracks.isEmpty() }
        val tracks = store.data.reviewDecisions.values.single().tracks
        assertEquals(listOf("dz-1", "dz-2"), tracks.map { it.id })
        val there = FakeWorld.playlist("deezer", "Workout")!!.tracks.map { it.id }
        assertTrue("both added, in the order they were ticked", there.takeLast(2) == tracks.map { it.id })
    }

    /** One that a sync put together by itself: listed in Saved matches, and Undo takes its tracks off the playlist again. */
    @Test
    fun oneDoneByItselfIsUndone() {
        val song = Track("sp-whole", "Lantern Street / Copper Rain", listOf("Marrowbrook"), "Thin Weather", 402_000)
        FakeWorld.extra["deezer"] = parts
        store.upsertJob(SyncJob(id = "parts", name = "Road Trip", source = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), target = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout")))
        FakeWorld.playlist("deezer", "Workout")!!.tracks += parts
        val key = FileStore.cacheKey("spotify", song.id, FileStore.matchTarget("deezer", FakeWorld.DEEZER_WORKOUT))
        store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, "dz-1", 1, Named.of(song), Named.of(parts[0]), parts.map(SongPart::of))))
        store.putMatches(mapOf(key to "dz-1"))
        store.appliedOffers(mapOf(key to PartsOffer(SongPart.of(song), parts.map(SongPart::of), listOf(3, 4), 1)), System.currentTimeMillis())
        store.addedForOffers(FakeWorld.DEEZER_WORKOUT, mapOf(key to parts.map { it.id }))
        store.flush()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        compose.onAllNodes(hasText(s(R.string.saved_matches_title))).onFirst().performScrollTo()
        click(s(R.string.saved_matches_title))
        click(s(R.string.to_fix_tab_saved))
        waitText(s(R.string.parts_own_title), substring = true)
        snapshot("parts-4-by-itself")
        click(s(R.string.unplayable_undo))
        compose.waitUntil(20_000) { FakeWorld.playlist("deezer", "Workout")!!.tracks.none { it.id == "dz-1" || it.id == "dz-2" } }
        waitGone(s(R.string.parts_own_title), substring = true)
        assertTrue(store.data.reviewDecisions.isEmpty()); assertTrue(store.data.partsOffers.getValue(key).refused)
    }

    @Test
    fun alwaysAskMeIsInSettings() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        val row = hasText(s(R.string.settings_ask_parts), substring = true)
        compose.onAllNodes(row).onFirst().performScrollTo()
        snapshot("parts-5-setting")
        // Past the bar at the foot, which hid the switch on a small screen.
        click(s(R.string.settings_ask_parts), substring = true)
        compose.waitUntil(20_000) { store.data.settings.askParts }
    }
}
