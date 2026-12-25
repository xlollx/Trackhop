package com.xlollx.songport.flows

import android.view.View
import android.widget.TimePicker
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.test.espresso.Espresso
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.ui.GROUP_SCHEDULE_ROW_TAG
import com.xlollx.songport.ui.GROUP_SCHEDULE_SAVE_TAG
import com.xlollx.songport.ui.NWAY_EQUAL_OK_TAG
import com.xlollx.songport.ui.NWAY_EXACT_OK_TAG
import com.xlollx.songport.ui.PREVIEW_EXACT_TAG
import com.xlollx.songport.ui.groupMoreTag
import com.xlollx.songport.ui.groupNeedTag
import com.xlollx.songport.ui.groupRowTag
import com.xlollx.songport.ui.nwayModeTag
import com.xlollx.songport.ui.SCHEDULE_ROW_TAG
import com.xlollx.songport.ui.SCHEDULE_TAB_HAND
import com.xlollx.songport.ui.SCHEDULE_TAB_SAVED
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** "Trip mix": Spotify's Road Trip its source, Deezer's Workout a target that keeps its additions; every 6 hours, as made before 2.1.2. */
private fun tripMix(env: com.xlollx.songport.platform.Env): SharedGroup = Nway.create(env, "Trip mix", listOf(
    PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true,
    PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
))

/**
 * The multi sync page's "Automatic schedule" (2.1.2): the sync editors' own chooser, a saved schedule
 * or a timing by hand with its day and time, and Detach. 2.1.1 offered five plain choices and wiped
 * the day, the time and the link of every sync of the group. What is chosen reaches every sync of the
 * group, the row says it as a card does, and the chooser is still there when Android makes the
 * activity anew.
 */
@RunWith(AndroidJUnit4::class)
class GroupScheduleFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    private lateinit var group: SharedGroup
    private fun jobs() = Nway.jobsOf(store.data, group.id)

    /** A day as the chooser's chips name it, and as the cards do ("Sat", "Saturday"). */
    private fun short(day: DayOfWeek) = day.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    private fun full(day: DayOfWeek) = day.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
        .let { n -> if (n.isNotEmpty() && n.first().isDigit()) day.getDisplayName(TextStyle.FULL, Locale.getDefault()) else n }

    private fun openPage() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        click("Trip mix")
        waitText(s(R.string.nway_delete))
    }

    private fun openChooser() {
        tap(compose.onNode(hasTestTag(GROUP_SCHEDULE_ROW_TAG)), "Automatic schedule")
        waitText(s(R.string.nway_schedule_note))
    }

    private fun save() {
        tap(compose.onNode(hasTestTag(GROUP_SCHEDULE_SAVE_TAG)), "Save")
        waitGone(s(R.string.nway_schedule_note))
    }

    /** The time of day in the system's own picker (a View dialog): [h]:[m], then its OK. */
    private fun pickTime(h: Int, m: Int) {
        Espresso.onView(ViewMatchers.isAssignableFrom(TimePicker::class.java)).inRoot(RootMatchers.isDialog()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = ViewMatchers.isAssignableFrom(TimePicker::class.java)
            override fun getDescription() = "set the time to $h:$m"
            override fun perform(uiController: UiController, view: View) {
                (view as TimePicker).hour = h
                view.minute = m
            }
        })
        Espresso.onView(ViewMatchers.withId(android.R.id.button1)).inRoot(RootMatchers.isDialog()).perform(ViewActions.click())
    }

    @Test
    fun aWeeklyTimeChosenOnThePageReachesEverySyncAndTheRowSaysIt() {
        group = tripMix(app.env)
        assertEquals("both halves of Road Trip and Workout's one", 3, jobs().size)
        openPage()
        // As a card says it, not as one of the five old choices.
        waitText(s(R.string.timing_every_hours, 6))

        // By hand: Weekly, on Saturday, at 07:30.
        openChooser()
        compose.onNode(hasTestTag(SCHEDULE_TAB_HAND)).assertExists()
        click(s(R.string.schedule_weekly))
        click(short(DayOfWeek.SATURDAY))
        click(s(R.string.timing_at_label, "09:00"))
        pickTime(7, 30)
        val saturday = s(R.string.timing_weekly_on, full(DayOfWeek.SATURDAY), "07:30")
        waitText(saturday)
        snapshot("group-schedule-1-by-hand")

        // Made anew: the chooser with what was chosen, nothing saved yet.
        remade()
        waitText(s(R.string.nway_schedule_note))
        waitText(saturday)
        // Every 6 hours as a group made before 2.1.2 holds it: the plain choice, no interval of its own.
        assertTrue("nothing saved by choosing", jobs().all { Timing.interval(it) == 360 && it.days.isEmpty() && it.at == null && it.scheduleId == null })
        save()

        // Every sync of the group: weekly, Saturday, 07:30, set by hand.
        waitFor("every sync of the group on Saturday at 07:30") { jobs().all { it.days == listOf(6) && it.at == "07:30" && it.everyMinutes == 10080 } }
        assertTrue(jobs().all { it.scheduleId == null && it.enabled })
        // The row says the whole timing.
        waitText(saturday)
        snapshot("group-schedule-2-row")
    }

    @Test
    fun aSavedScheduleIsLinkedToEverySyncAndDetachKeepsItsTiming() {
        group = tripMix(app.env)
        store.update { d -> com.xlollx.songport.sync.Schedules.save(d, SavedSchedule("m", "Morning refresh", 1440, "06:45")) }
        store.flush()
        openPage()

        // Saved schedules: one picked links the whole group.
        openChooser()
        tap(compose.onNode(hasTestTag(SCHEDULE_TAB_SAVED)), "Saved schedules")
        // The saved schedules are one closed field ("None"); it opens to the list.
        tap(compose.onNode(hasTestTag(com.xlollx.songport.ui.SCHEDULE_FIELD_TAG)), "the schedules field")
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag(SCHEDULE_ROW_TAG) and hasText("Morning refresh")).fetchSemanticsNodes().isNotEmpty() }
        scrollTo(compose.onNode(hasTestTag(SCHEDULE_ROW_TAG) and hasText("Morning refresh")))
        snapshot("schedules-dropdown")
        tap(scrollTo(compose.onNode(hasTestTag(SCHEDULE_ROW_TAG) and hasText("Morning refresh"))), "Morning refresh")
        save()
        waitFor("every sync linked") { jobs().all { it.scheduleId == "m" && it.at == "06:45" && it.everyMinutes == 1440 } }
        val daily = s(R.string.timing_at, s(R.string.schedule_daily), "06:45")
        // The row: the schedule's name, then its timing.
        waitText("Morning refresh · $daily")

        // Opened again: linked, with Detach; detached and saved, the same timing as the group's own.
        openChooser()
        waitNode("the linked schedule", hasTestTag("schedule_linked"))
        tap(compose.onNode(hasTestTag("schedule_detach")), "Detach")
        save()
        waitFor("every sync detached") { jobs().all { it.scheduleId == null } }
        assertTrue(jobs().all { it.at == "06:45" && it.everyMinutes == 1440 && it.days.isEmpty() })
        waitText(daily)
    }
}

/**
 * The multi sync page as the editor says it (2.5.0): its playlists by what happens to them, each with
 * the one question; an exact copy and an equal one are asked first (the question kept when Android
 * makes the activity anew); "Add a playlist" opens the editor's page for it; a match to
 * check is said on the card and on the row, as on a classic sync's card.
 */
@RunWith(AndroidJUnit4::class)
class GroupPageFlowTest : FlowTest() {
    /** Saved on a worker's thread, and changed by the tests with the page open. */
    override val drawnAsInTheApp = true

    private fun deezer() = Providers.byId("deezer")!!.label(app.env)

    @Test
    fun eachPlaylistHasItsQuestionAndWhatMovesSongsIsAskedFirst() {
        val group = tripMix(app.env)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        click("Trip mix")
        waitText(s(R.string.nway_delete))
        // Each playlist under what happens to it, and the one question for the one that receives.
        waitText(s(R.string.nway_starts_here), substring = true)
        waitText(s(R.string.nway_receive))
        snapshot("group-page-from-one")
        fun ask() { tap(compose.onNode(hasTestTag(groupMoreTag("deezer"))), "Deezer's menu"); waitText(s(R.string.nway_question)) }
        ask()
        remade()
        waitText(s(R.string.nway_question))
        tap(compose.onNode(hasTestTag(nwayModeTag(NwayEdit.Mode.EXACT))), "It goes back like the others")

        // Asked first, and still asked when the activity is made anew; nothing changed meanwhile.
        waitText(s(R.string.nway_warn_removes))
        waitText(deezer() + " · Workout")
        remade()
        waitText(s(R.string.nway_warn_removes))
        snapshot("group-page-exact-ask")
        assertTrue(Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.keepMine)
        tap(compose.onNode(hasTestTag(NWAY_EXACT_OK_TAG)), "Exact copy")
        waitFor("Workout an exact copy") { Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.let { !it.main && !it.keepMine } }
        waitText(s(R.string.nway_way_exact) + " · " + s(R.string.last_run_never))

        // Made exact by a script, its own songs wait for a yes: the page says it, and the same answer asks for it.
        fun waits() = Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.down.unconfirmedExact
        assertFalse("told and agreed here", waits())
        // On the main thread: a change made on the test's own is now and then missed by the page under the Compose rule (FlowTest.launchAsInTheApp).
        instr.runOnMainSync { app.env.store.update { d -> d.copy(jobs = d.jobs.map { j -> if (j.id == Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.down.id) j.copy(unconfirmedExact = true) else j }) } }
        // Should it not show, said apart: lost by the store, or by the page.
        runCatching { waitText(s(R.string.nway_way_exact) + " · " + s(R.string.nway_to_confirm)) }.onFailure { assertTrue("the store lost it", waits()); throw it }
        waitText(s(R.string.nway_to_confirm_note))
        ask()
        tap(compose.onNode(hasTestTag(nwayModeTag(NwayEdit.Mode.EXACT))), "It goes back like the others, again")
        waitText(s(R.string.nway_warn_removes))
        tap(compose.onNode(hasTestTag(NWAY_EXACT_OK_TAG)), "Exact copy, agreed")
        waitFor("nothing waits any more") { !waits() }
        waitGone(s(R.string.nway_to_confirm_note))

        // Equal to the other: what that brings is asked too, and the page then has one group.
        ask()
        tap(compose.onNode(hasTestTag(nwayModeTag(NwayEdit.Mode.TWO_WAY))), "It reaches all the others")
        waitText(s(R.string.nway_warn_merges))
        remade()
        waitText(s(R.string.nway_warn_merges))
        tap(compose.onNode(hasTestTag(NWAY_EQUAL_OK_TAG)), "OK")
        waitFor("Workout equal") { Nway.members(app.env, group).all { it.main } }
        waitText(s(R.string.nway_update_each_other), substring = true)
        snapshot("group-page-equal")

        // "Add a playlist": the editor, on that choice.
        click(s(R.string.nway_add))
        waitText(s(R.string.nway_can_equal))
        clickInDialog(s(R.string.cancel))
        waitText(s(R.string.nway_editor_edit))
    }

    /** An exact copy nobody was asked about: the card says it, a run removes nothing of its own, and the yes is given in the preview that lists the songs. */
    @Test
    fun anExactCopyToConfirmIsOnTheCardAndLetGoInThePreview() {
        val group = tripMix(app.env)
        fun deezerSide() = Nway.members(app.env, group).first { it.playlist.provider == "deezer" }
        fun atRest() = waitFor("nothing running", 60_000) { com.xlollx.songport.sync.SyncState.running.value.isEmpty() && com.xlollx.songport.sync.SyncState.batches.value.isEmpty() }
        runBlocking { NwayEdit.change(app.env, group) { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.EXACT, asked = false) }) } }
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        val pill = s(R.string.nway_to_confirm) + " · " + deezer()
        waitText(pill)
        snapshot("to-confirm-card")
        // Never run: no songs to list yet, so the card leads to the page, whose row asks.
        click(pill)
        waitText(s(R.string.nway_to_confirm_note))
        snapshot("to-confirm-page")
        tap(compose.onNode(hasTestTag(groupRowTag(null, "deezer", false))), "Deezer's row")
        waitText(s(R.string.nway_warn_removes))
        clickInDialog(s(R.string.cancel))
        assertTrue(deezerSide().down.unconfirmedExact)

        // A run adds and holds Workout's own three songs back; the page gives the reason.
        click(s(R.string.shared_sync_now))
        waitFor("the run", 60_000) { deezerSide().down.lastReportId != null }
        atRest()
        assertEquals(3, store.data.reports.first { it.id == deezerSide().down.lastReportId }.heldBack)
        waitText(s(R.string.note_multi_exact_unconfirmed, 3, Providers.byId("deezer")!!.displayName), substring = true)
        snapshot("to-confirm-page-after-run")
        tap(compose.onNode(hasTestTag(groupNeedTag("held", "deezer"))), "what waits on Deezer, after a run")
        waitText(s(R.string.preview_remove_confirm, 3), ms = 30_000)
        snapshot("to-confirm-preview")
        click(s(R.string.preview_remove_confirm, 3))
        click(s(R.string.run_now))
        waitFor("the songs let go", 60_000) { !deezerSide().down.unconfirmedExact }
        atRest()
        assertTrue(FakeWorld.playlist("deezer", "Workout")!!.tracks.none { t -> FakeWorld.songs("deezer", 15 until 18).any { it.id == t.id } })

        // Not asked again, but nothing is only there any more: the preview says there is nothing to confirm.
        for (to in listOf(NwayEdit.Mode.KEEP, NwayEdit.Mode.EXACT)) runBlocking { NwayEdit.change(app.env, group) { d -> d.copy(targets = d.targets.map { it.copy(mode = to, asked = null) }) } }
        assertTrue(deezerSide().down.unconfirmedExact)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(pill)
        waitText(s(R.string.nway_confirm_nothing), ms = 30_000)
        snapshot("to-confirm-nothing")
        assertTrue("the next run does it", compose.onAllNodes(hasTestTag(PREVIEW_EXACT_TAG)).fetchSemanticsNodes().isEmpty())
    }

    /** An exact copy whose playlist counts more songs than it lists, and lists none of its own: no run can tell, so the preview says so and takes the yes. */
    @Test
    fun anExactCopyThatCountsMoreThanItListsIsConfirmedInThePreview() {
        val group = tripMix(app.env)
        fun deezerSide() = Nway.members(app.env, group).first { it.playlist.provider == "deezer" }
        val workout = FakeWorld.playlist("deezer", "Workout")!!.tracks
        synchronized(FakeWorld) { workout.clear(); workout += FakeWorld.song("deezer", 20); FakeWorld.hidden += workout.single().id }
        runBlocking { NwayEdit.change(app.env, group) { d -> d.copy(targets = d.targets.map { it.copy(mode = NwayEdit.Mode.EXACT, asked = false) }) } }
        repeat(3) { runBlocking { Nway.run(app.env, com.xlollx.songport.sync.SyncEngine(app.env), group) }.forEach { assertTrue("${it.error}", it.ok) } }
        assertTrue("no run confirms it", deezerSide().down.unconfirmedExact)
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.nway_to_confirm) + " · " + deezer())
        val n = synchronized(FakeWorld) { workout.size }
        waitText(s(R.string.nway_confirm_counts_more, Providers.byId("deezer")!!.displayName, n, n - 1), ms = 30_000)
        assertFalse(exists(s(R.string.nway_confirm_nothing)))
        snapshot("to-confirm-counts-more")
        tap(compose.onNode(hasTestTag(PREVIEW_EXACT_TAG)), "Exact copy, in the preview")
        waitText(s(R.string.nway_warn_removes))
        remade()
        waitText(s(R.string.nway_warn_removes), ms = 30_000)
        snapshot("to-confirm-counts-more-ask")
        assertTrue(deezerSide().down.unconfirmedExact)
        tap(compose.onNode(hasTestTag(NWAY_EXACT_OK_TAG)), "Exact copy, agreed in the preview")
        waitFor("nothing waits any more") { !deezerSide().down.unconfirmedExact }
        waitGone(s(R.string.nway_confirm_counts_more, Providers.byId("deezer")!!.displayName, n, n - 1))
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        assertFalse("no longer to confirm", exists(s(R.string.nway_to_confirm), substring = true))
    }

    /** Songs that a playlist stopped listing may be hidden by its service or taken out: the card and the page lead to them until that is settled, not only until the next run. */
    @Test
    fun songsInDoubtKeepTheirWayToThePreview() {
        val group = tripMix(app.env)
        fun up() = Nway.members(app.env, group).first { it.playlist.provider == "spotify" }.up!!
        fun run() { runBlocking { Nway.run(app.env, com.xlollx.songport.sync.SyncEngine(app.env), group) }.forEach { assertTrue("${it.error}", it.ok) } }
        run()
        // One made private, one taken out: which is which cannot be told.
        val road = FakeWorld.playlist("spotify", "Road Trip")!!.tracks
        val (private, out) = road[1].id to road[2].id
        synchronized(FakeWorld) { FakeWorld.hidden += private; road.removeAll { it.id == out } }
        repeat(2) { run() }
        assertEquals("nothing is held on its count any more", 0, store.report(up().lastReportId!!)!!.heldBack)
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        val pill = s(R.string.nway_to_confirm) + " · " + Providers.byId("spotify")!!.label(app.env)
        waitText(pill)
        snapshot("in-doubt-card")
        click(pill)
        waitText(s(R.string.preview_remove_confirm, 2), ms = 30_000)
        snapshot("in-doubt-preview")
        clickDesc(s(R.string.nav_back))
        click("Trip mix")
        val why = s(R.string.note_multi_hidden, 2, Providers.byId("spotify")!!.displayName, 6, 7)
        waitText(why)
        waitText(s(R.string.nway_to_confirm))
        snapshot("in-doubt-page")
        // Settled: how the playlist is, and nobody is asked for ever.
        val open = store.data.pairStates
        store.update { d -> d.copy(pairStates = d.pairStates.mapValues { (_, p) -> p.copy(hidden = p.hidden.copy(songs = p.hidden.songs.mapValues { it.value.copy(why = com.xlollx.songport.sync.HiddenSongs.Why.SETTLED) })) }) }
        waitGone(why)
        assertFalse(exists(s(R.string.nway_to_confirm)))
        store.update { it.copy(pairStates = open) }
        waitText(why)
        tap(compose.onNode(hasTestTag(groupNeedTag("held", "spotify"))), "what waits on Spotify")
        click(s(R.string.preview_remove_confirm, 2))
        click(s(R.string.run_now))
        waitFor("the songs let go", 60_000) { store.pairState(up())!!.links.let { l -> l.none { (x, y) -> x == private || y == private || x == out || y == out } } && com.xlollx.songport.sync.SyncState.running.value.isEmpty() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip mix")
        assertFalse("nothing waits any more", exists(s(R.string.nway_to_confirm), substring = true))
    }

    @Test
    fun aMatchToCheckIsSaidOnTheCardAndOnTheRow() {
        val group = tripMix(app.env)
        val down = Nway.members(app.env, group).first { it.playlist.provider == "deezer" }.down
        val now = System.currentTimeMillis()
        // Every sync of the group ran well; Deezer's left one match to double-check, and nothing not found.
        store.update { d ->
            val reports = Nway.jobsOf(d, group.id).map { j ->
                SyncReport(id = "r-${j.id}", jobId = j.id, jobName = j.name, startedEpoch = now, durationMs = 1_000, sourceCount = 8, targetCount = 8,
                    reviewTracks = if (j.id == down.id) listOf(MatchReview(Track(id = "s1", title = "Song"), Track(id = "d1", title = "Song (Live)"), 0.7)) else emptyList())
            }
            d.copy(reports = d.reports + reports, jobs = d.jobs.map { j -> if (Nway.jobsOf(d, group.id).any { it.id == j.id }) j.copy(lastReportId = "r-${j.id}", lastRunEpoch = now) else j })
        }
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        // The header, the card and the page say the same thing.
        waitText(plural(R.plurals.status_to_fix, 1, 1), substring = true)
        val toCheck = plural(R.plurals.widget_to_check, 1, 1)
        waitText("$toCheck · ${deezer()}")
        click("Trip mix")
        waitText(s(R.string.nway_delete))
        // And the songs Workout holds after its last run (it read 8, changed none).
        waitText(s(R.string.nway_way_keep) + " · " + toCheck + " · " + plural(R.plurals.setlists_songs, 8, 8))
    }
}
