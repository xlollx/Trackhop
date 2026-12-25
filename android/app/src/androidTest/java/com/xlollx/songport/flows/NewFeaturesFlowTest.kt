package com.xlollx.songport.flows

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.Demo
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The 1.1 additions, lightly: a sync's colour, the tappable figures of its last run, find and
 * filter with many syncs, the "Sync all" pill, "Trackhop in numbers", and a song shared from Shazam.
 */
@RunWith(AndroidJUnit4::class)
class NewFeaturesFlowTest : FlowTest() {

    /** [n] syncs from Spotify to Deezer, each with one completed run that added two songs. */
    private fun seedJobs(n: Int, colors: Map<Int, String> = emptyMap()) {
        val now = System.currentTimeMillis()
        val names = listOf("Road Trip", "Chill Evening", "Workout Mix", "Party Night", "Morning Run", "Focus", "Late Drive")
        val jobs = (0 until n).map { i ->
            SyncJob("job-$i", names[i], PlaylistRef("spotify", "pl$i", names[i]), PlaylistRef("deezer", "d$i", names[i]),
                lastRunEpoch = now - (i + 1) * 60_000L, lastReportId = "r$i", color = colors[i])
        }
        val reports = (0 until n).map { i ->
            SyncReport(id = "r$i", jobId = "job-$i", jobName = names[i], startedEpoch = now - (i + 1) * 60_000L, durationMs = 9_000,
                sourceCount = 8, targetCount = 8, added = 2, addedTracks = listOf(FakeWorld.song("deezer", i), FakeWorld.song("deezer", i + 1)))
        }
        store.update { it.copy(jobs = jobs, reports = reports) }
    }

    @Test
    fun colourChosenFromTheMenuIsKeptAndShown() {
        seedJobs(1)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.job_style))
        waitNode("the colour swatches", hasContentDescription(s(R.string.job_color_default)))
        click(s(R.string.color_teal))
        click(s(R.string.save))
        waitFor("teal stored") { store.data.jobs.single().color == "teal" }
        // Opened again, the picker has Teal ticked.
        clickDesc(s(R.string.more_actions))
        click(s(R.string.job_style))
        compose.onAllNodes(hasContentDescription(s(R.string.color_teal)) and hasClickAction()).onFirst().assertIsSelected()
        click(s(R.string.cancel))
    }

    /** States of a sync's scheduled work, as WorkManager holds them. */
    private fun work(jobId: String): List<WorkInfo.State> =
        kotlinx.coroutines.runBlocking { WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(Scheduler.name(jobId)).first() }.map { it.state }

    @Test
    fun menuEnablesAndDisablesASyncAndItsTwoWayTwin() {
        seedJobs(5)
        // Road Trip runs daily, two-way with Chill Evening's card as its "↔" half; both start disabled,
        // so nothing is scheduled yet.
        store.update { d ->
            d.copy(jobs = d.jobs.map {
                when (it.id) {
                    "job-0" -> it.copy(schedule = Schedule.DAILY, linkedJobId = "job-1", enabled = false)
                    "job-1" -> it.copy(schedule = Schedule.DAILY, linkedJobId = "job-0", twin = true, enabled = false)
                    else -> it
                }
            })
        }
        store.data.jobs.forEach { Scheduler.apply(app, it) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")

        // The Disabled filter (its chip says how many: "Disabled · 2") shows exactly those two.
        click(s(R.string.filter_disabled) + " · 2")
        waitText(plural(R.plurals.filter_shown, 5, 2, 5))
        assertTrue(exists("Road Trip"))
        assertTrue(exists("Chill Evening"))
        assertFalse(exists("Workout Mix"))
        // Off again: every sync listed (the cards further down are not composed until scrolled to).
        click(s(R.string.filter_disabled) + " · 2")
        waitGone(plural(R.plurals.filter_shown, 5, 2, 5))

        // On from the first card's menu: both halves on and scheduled, a snackbar says so.
        clickDesc(s(R.string.more_actions))
        click(s(R.string.sync_menu_enable))
        waitText(s(R.string.sync_enabled_snack))
        waitFor("both halves enabled") { store.data.jobs.all { it.enabled } }
        for (id in listOf("job-0", "job-1")) waitFor("$id scheduled") { work(id).any { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.RUNNING } }
        // A periodic sync runs once at once: let those first runs end, the menu is off while a card runs.
        // The work waits for a network (Scheduler's CONNECTED constraint): on the offline emulator it never
        // starts, so there is no first run to wait for.
        if (app.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork != null) {
            waitFor("the first scheduled runs", 30_000) { store.data.jobs.filter { it.id == "job-0" || it.id == "job-1" }.none { it.lastReportId == "r" + it.id.removePrefix("job-") } }
        }
        waitFor("nothing running", 60_000) { com.xlollx.songport.sync.SyncState.running.value.isEmpty() && listOf("job-0", "job-1").none { WorkInfo.State.RUNNING in work(it) } }

        // Off again from the same menu, which now says Disable: both halves off, their work cancelled.
        clickDesc(s(R.string.more_actions))
        click(s(R.string.sync_menu_disable))
        waitText(s(R.string.sync_disabled_snack))
        waitFor("both halves disabled") { store.data.jobs.filter { it.id == "job-0" || it.id == "job-1" }.none { it.enabled } }
        assertTrue(store.data.jobs.filter { it.id != "job-0" && it.id != "job-1" }.all { it.enabled })
        for (id in listOf("job-0", "job-1")) waitFor("$id work cancelled") { work(id).none { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.RUNNING } }
        click(s(R.string.filter_disabled) + " · 2")
        waitText(plural(R.plurals.filter_shown, 5, 2, 5))
        assertTrue(exists("Road Trip"))
        assertFalse(exists("Workout Mix"))
    }

    @Test
    fun addedFigureOpensTheListOfTracks() {
        seedJobs(1)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("+2")
        click("+2")
        waitText(s(R.string.stat_list_added))
        waitText(Demo.SONGS[0].title, substring = true)
        waitText(Demo.SONGS[1].title, substring = true)
    }

    @Test
    fun finderFiltersManySyncsByWordAndColour() {
        seedJobs(6, colors = mapOf(1 to "teal", 4 to "teal"))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        // With two syncs or more, the pinned "Sync all" pill.
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(s(R.string.sync_all))).fetchSemanticsNodes().isNotEmpty())
        snapshot("sync-all-pill")
        // By word: the search is a field in the header, under the large title, saying how many syncs it looks through.
        val hint = plural(R.plurals.syncs_find_n, 6, 6)
        openSyncSearch()
        val fields = { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size }
        assertEquals("the search field in the bar", 1, fields())
        val field = { compose.onAllNodes(hasSetTextAction() and hasContentDescription(s(R.string.syncs_find_hint))).onFirst() }
        assertTrue("the field says how many syncs it searches", compose.onAllNodes(hasSetTextAction() and hasText(hint)).fetchSemanticsNodes().size == 1)
        val title = compose.onAllNodes(hasText(s(R.string.tab_syncs)), useUnmergedTree = true).fetchSemanticsNodes().minBy { it.boundsInRoot.top }.boundsInRoot
        val box = field().fetchSemanticsNode().boundsInRoot
        assertTrue("the field under the large title", box.top >= title.bottom - 1)
        // The pill and the chips are still there, in their rows under the status line.
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(s(R.string.sync_all))).fetchSemanticsNodes().isNotEmpty())
        field().performTextReplacement("Road")
        waitText(plural(R.plurals.filter_shown, 6, 1, 6))
        assertTrue(exists("Road Trip"))
        assertFalse(exists("Chill Evening"))
        snapshot("home-search-open")
        // Turned on its side and back: the field still there, with what was typed and what it found.
        rotate(android.app.UiAutomation.ROTATION_FREEZE_90)
        waitFor("the search field on its side, with its words") { compose.onAllNodes(hasSetTextAction() and hasText("Road")).fetchSemanticsNodes().size == 1 }
        waitText(plural(R.plurals.filter_shown, 6, 1, 6))
        assertFalse(exists("Chill Evening"))
        snapshot("home-search-open-landscape")
        rotate(android.app.UiAutomation.ROTATION_FREEZE_0)
        waitFor("the search field upright again, with its words") { compose.onAllNodes(hasSetTextAction() and hasText("Road")).fetchSemanticsNodes().size == 1 }
        // The field's own "Clear search": the words go, every sync is back, the field stays.
        clickDesc(s(R.string.syncs_find_clear))
        waitText("Chill Evening")
        waitGone(plural(R.plurals.filter_shown, 6, 1, 6))
        waitFor("the field empty again") { compose.onAllNodes(hasSetTextAction() and hasText(hint)).fetchSemanticsNodes().size == 1 }
        // Typed again and cleared with the list's "Clear": every sync back, nothing left in the field.
        field().performTextReplacement("Road")
        waitText(plural(R.plurals.filter_shown, 6, 1, 6))
        click(s(R.string.filter_clear))
        waitText("Chill Evening")
        waitFor("the field empty after Clear") { compose.onAllNodes(hasSetTextAction() and hasText(hint)).fetchSemanticsNodes().size == 1 }
        // By colour: only the teal ones.
        click(s(R.string.filter_color, s(R.string.color_teal)))
        waitText(plural(R.plurals.filter_shown, 6, 2, 6))
        assertTrue(exists("Chill Evening"))
        assertTrue(exists("Morning Run"))
        assertFalse(exists("Workout Mix"))
    }

    @Test
    fun statsScreenOpensFromTools() {
        seedJobs(2)
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.stats_title))
        click(s(R.string.stats_title))
        waitText(s(R.string.stats_tracks_moved))
        assertTrue(exists(s(R.string.stats_syncs_done)))
        back()
        waitText(s(R.string.tools_manage_title))
    }

    @Test
    fun shazamShareOpensTheSheetWithTheSong() {
        launch(shareIntent("I used Shazam to discover Get Lucky by Daft Punk. https://www.shazam.com/track/66932935/get-lucky"))
        waitText(s(R.string.share_sheet_title), ms = 20_000)
        waitText("Get Lucky", substring = true)
        waitText("Daft Punk", substring = true)
        // No sync of the Shazam playlist yet: the sheet suggests one.
        waitText(s(R.string.shazam_share_hint_button))
        assertEquals(0, store.data.jobs.size)
    }

    @Test
    fun savedAlbumsAreTidiedFromManagePlaylists() {
        FakeWorld.savedAlbums = true
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist(MusicProvider.ALBUMS_ID, "", mutableListOf(
            Track(id = "album1", title = "First Light", artists = listOf("The Fake Band")),
            Track(id = "album2", title = "Second Wind", artists = listOf("The Fake Band")),
        ))
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        // The saved albums open on a tap, above the playlists.
        waitText("Road Trip")
        click(s(R.string.saved_albums))
        waitText("Second Wind")
        click("First Light")
        click(s(R.string.library_remove_n, 1))
        waitText(s(R.string.library_remove_confirm, 1, s(R.string.saved_albums), "Spotify"))
        click(s(R.string.remove))
        waitText(s(R.string.tracks_removed, 1))
        assertEquals(listOf("album2"), FakeWorld.playlists.getValue("spotify").first { it.id == MusicProvider.ALBUMS_ID }.tracks.map { it.id })
    }

    @Test
    fun likedSongsAreTidiedFromManagePlaylists() {
        FakeWorld.useLikes()
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        // Liked songs open on a tap, above the playlists, as the other library lists do.
        waitText("Road Trip")
        click(s(R.string.liked_songs))
        val liked = FakeWorld.playlists.getValue("spotify").first { it.id == MusicProvider.LIKED_ID }
        val first = liked.tracks.first()
        waitText(first.title)
        click(first.title)
        click(s(R.string.library_remove_n, 1))
        waitText(s(R.string.library_remove_confirm, 1, s(R.string.liked_songs), "Spotify"))
        click(s(R.string.remove))
        waitText(s(R.string.tracks_removed, 1))
        assertTrue(liked.tracks.none { it.id == first.id })
    }

    /** Tools › Manage playlists, on [service]. */
    private fun openPlaylistsOf(service: FakeProvider) {
        // The only service connected: its playlists come straight away, with no service to pick.
        FakeWorld.connected.clear(); FakeWorld.connected += service.id
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
    }

    @Test
    fun aPlaylistOpensOnATapAndTheLikesAreOnTop() {
        FakeWorld.likesList = "hearts"
        FakeWorld.playlists.getValue("deezer") += FakeWorld.FakePlaylist("hearts", "My hearts", FakeWorld.songs("deezer", 0 until 3))
        openPlaylistsOf(FakeWorld.deezer)
        waitText("Workout")
        val top = compose.onNodeWithText("My hearts").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the likes are above the other playlists", top < compose.onNodeWithText("Workout").fetchSemanticsNode().boundsInRoot.top)
        click("Workout")
        waitText(Demo.SONGS[15].title)
        waitText(s(R.string.tracks_shown, 3, 3))
        // A tap on a song ticks it, and leaving takes nothing out.
        click(Demo.SONGS[15].title)
        waitText(app.resources.getQuantityString(R.plurals.tracks_remove_n, 1, 1))
        back()
        waitText("My hearts")
        assertEquals(3, FakeWorld.playlist("deezer", "Workout")!!.tracks.size)
    }

    @Test
    fun theLikesOfAServiceAndAPlaylistNamedSoAreToldApart() {
        FakeWorld.likesList = "hearts"
        FakeWorld.playlists.getValue("deezer") += FakeWorld.FakePlaylist("hearts", "My hearts", FakeWorld.songs("deezer", 0 until 3))
        FakeWorld.playlists.getValue("deezer") += FakeWorld.FakePlaylist("plain", s(R.string.liked_songs), FakeWorld.songs("deezer", 8 until 10))
        openPlaylistsOf(FakeWorld.deezer)
        waitText(s(R.string.likes_list_note, "Deezer"))
        waitText(s(R.string.likes_lookalike_note, "Deezer"))
        // The ordinary one: no heart, and the question speaks of the playlist.
        click(s(R.string.liked_songs))
        waitText(Demo.SONGS[8].title)
        waitText(s(R.string.likes_lookalike_note, "Deezer"))
        click(Demo.SONGS[8].title)
        click(app.resources.getQuantityString(R.plurals.tracks_remove_n, 1, 1))
        waitText(s(R.string.tracks_remove_confirm, 1, s(R.string.liked_songs), "Deezer"))
        click(s(R.string.cancel))
        back()
        // The likes: the heart, found by the search, and the question says the like goes.
        click("My hearts")
        waitText("\u2665 My hearts")
        waitText(s(R.string.likes_list_note, "Deezer"))
        val first = Demo.SONGS[0].title
        waitText(first)
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(first)
        waitGone(Demo.SONGS[1].title)
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        click(app.resources.getQuantityString(R.plurals.tracks_remove_n, 1, 1))
        waitText(s(R.string.likes_remove_confirm, 1, "Deezer", "My hearts"))
        assertEquals("nothing goes before the yes", 3, FakeWorld.playlist("deezer", "My hearts")!!.tracks.size)
        click(s(R.string.remove))
        waitText(s(R.string.tracks_removed, 1))
        assertEquals(listOf(Demo.SONGS[1].title, Demo.SONGS[2].title), FakeWorld.playlist("deezer", "My hearts")!!.tracks.map { it.title })
        assertEquals(2, FakeWorld.playlist("deezer", s(R.string.liked_songs))!!.tracks.size)
    }

    /** The hourly look for new songs exists only while a shared playlist needs it. */
    @Test
    fun theHourlyLookForNewSongsFollowsTheSharedPlaylists() {
        fun states() = kotlinx.coroutines.runBlocking {
            androidx.work.WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(com.xlollx.songport.sync.GroupNewsWorker.WORK).first()
        }.map { it.state }.filter { !it.isFinished }
        com.xlollx.songport.sync.GroupNewsWorker.apply(app)
        waitFor("no group, no look") { states().isEmpty() }
        val group = com.xlollx.songport.shared.SharedGroup("0123456789abcdef", "Road trip", "ana", "ben", "https://ntfy.example.org", "ntfy", "Ben", "Deezer",
            jobId = "g-down", twinId = "g-up", joinedAt = 1, transport = com.xlollx.songport.shared.Invite.NTFY)
        val job = com.xlollx.songport.model.SyncJob("g-down", "Road trip", com.xlollx.songport.model.PlaylistRef("shared", group.id, "Road trip"),
            com.xlollx.songport.model.PlaylistRef("deezer", "x", "Road trip"), schedule = com.xlollx.songport.model.Schedule.EVERY_6H)
        store.update { it.copy(groups = listOf(group), jobs = listOf(job)) }
        com.xlollx.songport.sync.GroupNewsWorker.apply(app)
        waitFor("the look is planned") { states().size == 1 }
        store.update { it.copy(groups = emptyList(), jobs = emptyList()) }
        com.xlollx.songport.sync.GroupNewsWorker.apply(app)
        waitFor("no group left, no look") { states().isEmpty() }
    }

    @Test
    fun aPlaylistOpensToLookAtWhereNothingCanBeTakenOut() {
        FakeWorld.keepsTracks = true
        openPlaylistsOf(FakeWorld.deezer)
        waitText("Workout")
        click("Workout")
        waitText(Demo.SONGS[15].title)
        assertFalse(exists(s(R.string.tracks_select_shown)))
        // No tick boxes; the switch for the songs that disappear is there all the same.
        assertTrue(compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).fetchSemanticsNodes().isEmpty())
    }
}
