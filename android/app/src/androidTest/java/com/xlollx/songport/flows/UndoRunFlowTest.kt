package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.AfterPutBack
import com.xlollx.songport.sync.LateRuns
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.RunCopies
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.ui.LATE_CARD_TAG
import com.xlollx.songport.ui.UNDO_LEFT_TAG
import com.xlollx.songport.ui.UNDO_RUN_GO_TAG
import com.xlollx.songport.ui.UNDO_RUN_PAUSE_TAG
import com.xlollx.songport.ui.UNDO_RUN_TAG
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Put it back as it was before this sync" on a run's row in the Log, and the line of the Syncs page for syncs Android
 * started late. Pictures of both, light and dark, and at twice the text (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class UndoRunFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val before = ArrayList<String>()
    private fun late() = app.getSharedPreferences("late_runs", android.content.Context.MODE_PRIVATE)

    @After fun clean() {
        shell("settings put system font_scale 1.0"); shell("wm density reset")
        PlaylistHistory.clear(env); RunCopies.clear(env); late().edit().clear().commit()
    }

    private fun theme(mode: String) = store.update { it.copy(settings = it.settings.copy(themeMode = mode)) }

    /** Road Trip mirrored into Workout, which had other songs: a run that added and removed. */
    private fun ran() {
        val workout = FakeWorld.playlist("deezer", "Workout")!!
        before += workout.tracks.map { it.id }
        store.upsertJob(SyncJob(
            id = "undo", name = "Road Trip to Workout", source = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), target = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"),
            mirrorRemovals = true, everyMinutes = 1440, unconfirmedExact = false,
        ))
        val r = runBlocking { SyncEngine(app).run(store.job("undo")!!) }
        assertEquals(null, r.error)
        assertTrue("${r.added} added, ${r.removed} removed", r.added > 0 && r.removed > 0)
    }

    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun press(tag: String) { waitFor(tag, 30_000) { shown(tag) }; tap(compose.onAllNodes(hasTestTag(tag)).onFirst(), tag) }

    private fun page(name: String) {
        launch(tabIntent(MainActivity.TAB_LOG))
        waitFor("the run's button", 30_000) { shown(UNDO_RUN_TAG) }
        compose.waitForIdle(); snapshot("undo-1-log-$name")
        press(UNDO_RUN_TAG)
        waitFor("the way back", 30_000) { shown(UNDO_RUN_GO_TAG) }
        compose.waitForIdle(); snapshot("undo-2-page-$name")
        press(UNDO_RUN_GO_TAG)
        waitFor("the question") { shown(UNDO_RUN_PAUSE_TAG) }
        compose.waitForIdle(); snapshot("undo-3-question-$name")
    }

    @Test fun theRunIsUndoneAndItsSyncPaused() {
        ran()
        page("light")
        // Made anew by Android, the page and its question are still there.
        remade()
        waitFor("the question after the activity is made anew", 30_000) { shown(UNDO_RUN_PAUSE_TAG) }
        assertFalse("nothing written yet", FakeWorld.playlist("deezer", "Workout")!!.tracks.map { it.id }.toSet() == before.toSet())
        clickInDialog(s(R.string.dest_restore_action))
        waitFor("the songs as before", 30_000) { FakeWorld.playlist("deezer", "Workout")!!.tracks.map { it.id }.toSet() == before.toSet() }
        waitFor("its sync paused") { store.job("undo")?.enabled == false }
        waitText(s(R.string.time_machine_same), ms = 30_000)
        snapshot("undo-4-done-light")
    }

    /** The Syncs page, opened again as after the app was closed: which syncs are off since then, until the person answers. */
    private fun left(name: String) {
        store.update { it.copy(undoPauses = listOf(AfterPutBack.Paused(setOf("undo"), "Workout", 1L)), jobs = it.jobs.map { j -> if (j.id == "undo") j.copy(enabled = false) else j }) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitFor("the syncs left paused", 30_000) { shown(UNDO_LEFT_TAG) }
        compose.waitForIdle(); snapshot("undo-5-paused-$name")
    }

    @Test fun theSyncsLeftPausedAreAskedAbout() {
        ran(); left("light")
        remade()
        waitFor("still there") { shown(UNDO_LEFT_TAG) }
        click(s(R.string.undo_left_on))
        waitFor("on again") { store.job("undo")?.enabled == true }
        waitFor("no line") { !shown(UNDO_LEFT_TAG) }
        left("light")
        click(s(R.string.undo_left_off))
        waitFor("no line") { !shown(UNDO_LEFT_TAG) }
        assertFalse(store.job("undo")!!.enabled)
    }

    /** A copy that lacks two songs: no button that takes songs out. */
    private fun holes(name: String) {
        RunCopies.dir(env).listFiles { f -> f.name.endsWith(".json") }!!.forEach { f -> f.writeText(f.readText().replace("\"count\":", "\"unread\":2,\"count\":")) }
        launch(tabIntent(MainActivity.TAB_LOG))
        press(UNDO_RUN_TAG)
        waitText(s(R.string.time_machine_missing), substring = true, ms = 30_000)
        assertFalse(shown(UNDO_RUN_GO_TAG))
        assertTrue("nothing is said to be taken out", compose.onAllNodes(hasText(s(R.string.undo_removed, 6))).fetchSemanticsNodes().isEmpty())
        compose.waitForIdle(); snapshot("undo-6-holes-$name")
    }

    @Test fun aCopyWithHolesTakesNothingOut() { ran(); RunCopies.bytes(env); holes("light") }
    @Test fun bothInTheDark() { ran(); RunCopies.bytes(env); theme("DARK"); left("dark"); holes("dark") }
    @Test fun bothAtTwiceTheText() { ran(); RunCopies.bytes(env); big(); left("de-200"); holes("de-200") }

    @Test fun leftOnTheSyncStaysOn() {
        ran()
        theme("DARK")
        page("dark")
        press(UNDO_RUN_PAUSE_TAG)
        clickInDialog(s(R.string.dest_restore_action))
        waitFor("the songs as before", 30_000) { FakeWorld.playlist("deezer", "Workout")!!.tracks.map { it.id }.toSet() == before.toSet() }
        assertTrue(store.job("undo")!!.enabled)
    }

    /** A 360 dp phone with twice the text, in the language with the longest words. */
    private fun big() {
        val px = shell("wm size").lines().last { it.contains(':') }.substringAfter(':').trim().substringBefore('x').toInt()
        shell("wm density ${px * 160 / 360}"); shell("settings put system font_scale 2.0")
        Thread.sleep(1500)
        setLocale("de")
    }

    @Test fun atTwiceTheText() { ran(); big(); page("de-200"); assertTrue(shown(UNDO_RUN_PAUSE_TAG)) }

    private fun lateShown(name: String) {
        internet(true)
        store.upsertJob(SyncJob(id = "late", name = "Morning mix", source = PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), target = PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), everyMinutes = 1440, lastRunEpoch = System.currentTimeMillis()))
        val began = System.currentTimeMillis() - 3_600_000L
        late().edit().putString("seen", Json.encodeToString(LateRuns.Late("late", began - 20 * 3_600_000L, began))).commit()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitFor("the late line", 30_000) { shown(LATE_CARD_TAG) }
        waitText("Morning mix", substring = true)
        compose.waitForIdle(); snapshot("late-$name")
    }

    @Test fun aLateSyncIsSaidUntilNotNow() {
        lateShown("light")
        waitText(s(R.string.settings_battery_button))
        remade()
        waitFor("the late line again") { shown(LATE_CARD_TAG) }
        click(s(R.string.sched_not_now))
        waitFor("no late line") { !shown(LATE_CARD_TAG) }
        remade()
        waitText("Morning mix", substring = true)
        assertFalse(shown(LATE_CARD_TAG))
    }

    @Test fun theLateLineInTheDark() { theme("DARK"); lateShown("dark") }
    @Test fun theLateLineAtTwiceTheText() { big(); lateShown("de-200") }
}
