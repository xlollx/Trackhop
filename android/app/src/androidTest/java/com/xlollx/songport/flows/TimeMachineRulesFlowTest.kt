package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.RuleInput
import com.xlollx.songport.sync.RuleList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Tools › Playlist time machine and Tools › Playlists by rules: opened, used, kept when Android makes
 * the activity anew. Each screen is kept as a picture, light and dark (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class TimeMachineRulesFlowTest : FlowTest() {
    // The lists are read off the main thread.
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val day = 86_400_000L

    @After fun dropHistory() { PlaylistHistory.clear(env) }

    /** The question is on screen (its words may be on the page behind it too): its [button]. */
    private fun answer(button: String, picture: String? = null) {
        waitFor("the question's \"$button\"") { compose.onAllNodes(hasClickAction() and hasText(button) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        picture?.let { snapshot(it) }
        clickInDialog(button)
    }

    private fun openTool(title: Int, theme: String = "LIGHT") {
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(title))
    }

    /** Road Trip as it was nine and three days ago: two songs that have left since, two that came. */
    private fun aPast() {
        PlaylistHistory.clear(env)
        val now = System.currentTimeMillis()
        val spotify = Providers.byId("spotify")!!
        fun seen(daysAgo: Int, id: String, name: String, songs: IntRange) = PlaylistHistory.record(env, spotify, id, name, FakeWorld.songs("spotify", songs), now - daysAgo * day)
        seen(9, FakeWorld.SPOTIFY_ROAD, "Road Trip", 0 until 6)
        seen(3, FakeWorld.SPOTIFY_ROAD, "Road Trip", 0 until 10)
        seen(1, FakeWorld.SPOTIFY_ROAD, "Road Trip", 0 until 8)
        seen(5, FakeWorld.SPOTIFY_CHILL, "Chill Evening", 8 until 13)
    }

    private fun timeMachine(theme: String) {
        aPast()
        openTool(R.string.time_machine_title, theme)
        waitText("Road Trip")
        snapshot("time-machine-1-list-${theme.lowercase()}")
        click("Road Trip")
        val ten = s(R.string.time_machine_songs, 10)
        waitText(ten, substring = true)
        snapshot("time-machine-2-versions-${theme.lowercase()}")
        click(ten, substring = true)
        waitText(s(R.string.time_machine_missing) + " (2)", ms = 30_000)
        snapshot("time-machine-3-version-${theme.lowercase()}")
    }

    @Test
    fun theSongsThatLeftArePutBack() {
        timeMachine("LIGHT")
        remade()
        waitText(s(R.string.time_machine_missing) + " (2)", ms = 30_000)
        click(s(R.string.time_machine_missing) + " (2)")
        // Asked first, with what it does.
        answer(s(R.string.dest_restore_action), "time-machine-4-question-light")
        waitFor("the two songs back", 30_000) { FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size == 10 }
        assertEquals(FakeWorld.songs("spotify", 0 until 10).map { it.id }, FakeWorld.playlist("spotify", "Road Trip")!!.tracks.map { it.id })
        waitText(s(R.string.time_machine_same), ms = 30_000)
        // Back leaves the version, then the playlist, then the tool.
        back(); waitText(s(R.string.time_machine_forget))
        click(s(R.string.time_machine_forget))
        answer(s(R.string.delete))
        waitText(s(R.string.time_machine_keep))
        waitFor("Road Trip's versions gone") { PlaylistHistory.all(env).none { it.name == "Road Trip" } }
        back(); waitText(s(R.string.tools_transfer_title))
    }

    @Test fun theTimeMachineInTheDark() = timeMachine("DARK")

    /** Two rule lists made before; the songs carry years, but for one. */
    private fun rules(theme: String) {
        val road = FakeWorld.playlist("spotify", "Road Trip")!!.tracks
        for (i in road.indices) road[i] = road[i].copy(year = if (i == 3) 0 else 1984 + i)
        openTool(R.string.rules_label, theme)
        waitText(s(R.string.rules_none))
        RulesProvider.save(env, RuleList("eighties", "All the eighties", listOf(RuleInput("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), RuleInput("deezer", FakeWorld.DEEZER_WORKOUT, "Workout")), minus = listOf(RuleInput("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening")), yearFrom = 1980, yearTo = 1989))
        waitText("All the eighties")
        snapshot("rules-1-list-${theme.lowercase()}")
        click("All the eighties")
        waitText(s(R.string.rules_from))
        snapshot("rules-2-form-${theme.lowercase()}")
        click(s(R.string.preview))
        // 1984 to 1989 but the one without a year; it and Workout's three are named, not hidden.
        waitText(s(R.string.time_machine_songs, 5), ms = 30_000)
        waitText(s(R.string.rules_open, 4))
        // The songs under it on screen too.
        scrollTo(compose.onNodeWithText(s(R.string.rules_open, 4)))
        compose.waitForIdle()
        snapshot("rules-3-preview-${theme.lowercase()}")
    }

    @Test
    fun aPlaylistByRulesBecomesTheSourceOfASync() {
        rules("LIGHT")
        remade()
        waitText(s(R.string.rules_from))
        click(s(R.string.rules_sync))
        // The form gone, the editor of a new sync open on the rules as its source.
        waitGone(s(R.string.rules_sync))
        waitText(s(R.string.editor_source))
        waitText("All the eighties", substring = true)
        waitText(s(R.string.rules_label), substring = true)
        // The picture is the screen's, not Compose's: the editor is still coming in when its words are there.
        Thread.sleep(1500)
        snapshot("rules-4-sync-light")
    }

    /** What was typed is not dropped by a Back: it asks. */
    @Test
    fun leavingTheFormWithSomethingTypedAsks() {
        openTool(R.string.rules_label)
        waitText(s(R.string.rules_new))
        click(s(R.string.rules_new))
        waitText(s(R.string.editor_name))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.editor_name))).performTextReplacement("Mine")
        back()
        waitText(s(R.string.discard_changes_title))
        answer(s(R.string.discard_changes_keep))
        waitText("Mine")
        back()
        waitText(s(R.string.discard_changes_title))
        answer(s(R.string.discard_changes_discard))
        waitText(s(R.string.rules_none))
        assertTrue(RulesProvider.lists(env).isEmpty())
    }

    @Test fun theRulesInTheDark() = rules("DARK")

    @Test
    fun aNewOneIsWrittenAndSaved() {
        openTool(R.string.rules_label)
        waitText(s(R.string.rules_new))
        click(s(R.string.rules_new))
        waitText(s(R.string.editor_name))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.editor_name))).performTextReplacement("Mine")
        click(s(R.string.rules_add_list), substring = false)
        waitText("Chill Evening", ms = 30_000)
        click("Chill Evening")
        waitGone(s(R.string.cancel))
        remade()
        waitText("Chill Evening")
        click(s(R.string.save))
        waitFor("the rules saved") { RulesProvider.lists(env).any { it.name == "Mine" && it.from == listOf(RuleInput("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening")) } }
    }

    /** Saved as a file, deleted, opened again with one list that is not here: chosen, then kept by Save. */
    @Test
    fun theRulesGoToAnotherPhoneAsAFile() {
        val file = File(app.cacheDir, "eighties.rules.json").also { it.delete(); it.createNewFile() }
        Intents.init()
        try {
            for (asked in listOf(Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT))
                intending(hasAction(asked)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))) }
            openTool(R.string.rules_label)
            waitText(s(R.string.rules_none))
            RulesProvider.save(env, RuleList("eighties", "All the eighties", listOf(RuleInput("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), RuleInput("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening")), yearFrom = 1980, yearTo = 1989))
            waitText("All the eighties")
            click("All the eighties")
            waitText(s(R.string.rules_file_save))
            click(s(R.string.rules_file_save))
            waitFor("the file written") { file.length() > 0 }
            waitText(s(R.string.csv_exported))
            back()
            waitText(s(R.string.rules_new))
            RulesProvider.delete(env, "eighties")
            waitText(s(R.string.rules_none))

            file.writeText(file.readText().replace("\"" + FakeWorld.SPOTIFY_ROAD + "\"", "\"not-here\""))
            click(s(R.string.rules_file_open))
            waitText(s(R.string.rules_file_opened), ms = 30_000)
            waitText(s(R.string.rules_error_choose))
            assertTrue("opening keeps nothing", RulesProvider.lists(env).isEmpty())
            snapshot("rules-5-from-a-file-light")
            remade()
            waitText(s(R.string.rules_to_choose), substring = true)
            click("Road Trip")
            waitFor("the lists to choose from", 30_000) { compose.onAllNodes(hasText("Road Trip") and hasClickAction() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty() }
            clickInDialog("Road Trip")
            waitGone(s(R.string.rules_error_choose))
            click(s(R.string.save))
            waitFor("the rules kept") { RulesProvider.lists(env).singleOrNull()?.let { l -> l.name == "All the eighties" && l.yearTo == 1989 && l.from.map { it.playlistId } == listOf(FakeWorld.SPOTIFY_ROAD, FakeWorld.SPOTIFY_CHILL) } == true }

            // Another file: said why, and nothing opens.
            file.writeText("a shopping list")
            waitText(s(R.string.rules_file_open))
            click(s(R.string.rules_file_open))
            waitText(s(R.string.rules_file_not), ms = 30_000)
        } finally { Intents.release(); file.delete() }
    }
}
