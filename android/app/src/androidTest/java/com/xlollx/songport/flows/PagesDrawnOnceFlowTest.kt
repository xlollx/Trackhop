package com.xlollx.songport.flows

import android.view.Choreographer
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.ui.BackAwareScreen
import com.xlollx.songport.ui.EDITOR_CLASSIC_TAG
import com.xlollx.songport.ui.NWAY_ADD_TAG
import com.xlollx.songport.ui.ScreenBackHandler
import com.xlollx.songport.ui.groupNeedTag
import com.xlollx.songport.sync.Timing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every change of full page people make often, looked at frame by frame: the page that comes is made and
 * shown once, and the one that goes fades out as itself. Until 2.5.0 the page fading out was drawn with the new
 * page's content, so that page was made twice in one frame and seen twice. And where Back leads from each.
 */
@RunWith(AndroidJUnit4::class)
class PagesDrawnOnceFlowTest : FramesFlowTest() {
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm", "csv")

    private val lost by lazy { FakeWorld.songs("spotify", 2 until 4) }
    private val seen = ArrayList<Seen>()
    private fun move(name: String, act: () -> Unit, to: (SemanticsNode) -> Boolean, from: (SemanticsNode) -> Boolean = { false }) { seen += Seen(name, act, to, from); compose.waitForIdle() }

    /** Where two pages overlap, the one that goes is there as itself for some frames: the fade people know. */
    private fun check(vararg fades: String) {
        val wrong = seen.mapNotNull { it.wrong } + fades.filter { f -> seen.first { it.name == f }.both == 0 }.map { "$it: the page that goes was not itself while it faded" }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** A multi sync and a classic one, each with two songs not found at its last run, and thirty more syncs. */
    private fun seed() {
        Nway.create(app.env, "Trip mix", listOf(
            PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip") to true, PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout") to false,
        ))
        val down = Nway.members(app.env, Nway.groups(app.env).single()).first { it.playlist.provider == "deezer" }.down
        val old = SyncJob("old", "Old songs", PlaylistRef("spotify", FakeWorld.SPOTIFY_CHILL, "Chill Evening"), PlaylistRef("deezer", "d-old", "Old songs"))
        val more = List(30) { SyncJob("m$it", "Sync $it", PlaylistRef("spotify", "s$it", "List $it"), PlaylistRef("deezer", "d$it", "List $it")) }
        fun report(id: String, j: SyncJob) = SyncReport(id, j.id, j.name, System.currentTimeMillis() - 60_000, 900, sourceCount = 8, targetCount = 6, unmatched = lost.map { "$it" }, unmatchedTracks = lost)
        instr.runOnMainSync {
            store.update { d ->
                d.copy(
                    // With a timing as the editor saves it: opened and left as it is, nothing is changed.
                    jobs = (listOf(old) + d.jobs.map { Timing.apply(it, 60, "09:00", emptyList()) } + more).map { if (it.id == "old") it.copy(lastReportId = "r-old") else if (it.id == down.id) it.copy(lastReportId = "r-down") else it },
                    reports = listOf(report("r-old", old), report("r-down", down)),
                )
            }
        }
        store.flush()
    }

    private val groupPage get() = saying(s(R.string.nway_delete))
    private val review: (SemanticsNode) -> Boolean get() {
        val title = s(R.string.review_title, "\u0001").substringBefore('\u0001')
        return { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith(title) && it.text.length > title.length } == true }
    }

    @Test
    fun aMultiSyncsPageItsEditAndItsReview() {
        seed()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitListed("Trip mix")
        tap(compose.onAllNodes(androidx.compose.ui.test.hasText("Trip mix"), useUnmergedTree = true)[0], "Trip mix")
        waitText(s(R.string.nway_delete))
        Thread.sleep(500)
        move("multi sync's page > Edit", tapOn(saying(s(R.string.edit))), tagged(NWAY_ADD_TAG), groupPage)
        waitText(s(R.string.nway_editor_edit))
        move("Edit > multi sync's page (Back)", pressBack, groupPage, tagged(NWAY_ADD_TAG))
        waitText(s(R.string.nway_delete))
        move("multi sync's page > Review", tapOn(tagged(groupNeedTag("review", "deezer"))), review, groupPage)
        // Another review over this one, as a notice asks for it: a page of the same kind is another page.
        val title = s(R.string.review_title, "Old songs")
        val here = review
        move("Review > another review", { com.xlollx.songport.ui.ReviewFocus.request.value = "r-old" }, saying(title), { here(it) && !saying(title)(it) })
        move("Review > multi sync's page (Back)", pressBack, groupPage, review)
        waitText(s(R.string.nway_delete))
        move("multi sync's page > the list (Back)", pressBack, saying("Trip mix"))
        check("multi sync's page > Edit", "Edit > multi sync's page (Back)", "multi sync's page > Review", "Review > another review", "Review > multi sync's page (Back)")
    }

    /** Opens the menu of "Old songs", the first card. */
    private fun menu() { waitListed("Old songs"); clickDesc(s(R.string.more_actions)); waitText(s(R.string.match_view_menu)); Thread.sleep(500) }

    @Test
    fun aClassicSyncsPagesFromTheList() {
        seed()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        menu()
        move("the list > a sync's Edit", tapOn(saying(s(R.string.edit))), saying(s(R.string.editor_title_edit)))
        move("a sync's Edit > the list (Back)", pressBack, saying("Old songs"))
        menu()
        move("the list > View matches", tapOn(saying(s(R.string.match_view_menu))), saying(s(R.string.match_view_title)))
        move("View matches > the list (Back)", pressBack, saying("Old songs"))
        menu()
        move("the list > Preview", tapOn(saying(s(R.string.preview))), saying(s(R.string.preview_title, "Old songs")))
        move("Preview > the list (Back)", pressBack, saying("Old songs"))
        check()
    }

    @Test
    fun aNewSyncSavedOpensItsPreview() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        click(s(R.string.new_sync))
        waitText(s(R.string.editor_title_new))
        openSourcePicker()
        clickTile(Providers.byId("spotify")!!.label(app.env))
        waitText("Road Trip")
        click("Road Trip")
        waitFor("the source picker closed") { compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isEmpty() }
        chooseTarget(Providers.byId("deezer")!!.label(app.env), "Workout")
        Thread.sleep(500)
        move("New sync > its preview (Save)", tapOn(saying(s(R.string.save))), saying(s(R.string.preview_title, "Road Trip")), tagged(EDITOR_CLASSIC_TAG))
        move("Preview > the list (Back)", pressBack, saying("Road Trip"))
        check("New sync > its preview (Save)")
    }

    @Test
    fun settingsServicesAndTools() {
        seed()
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.settings_log))
        Thread.sleep(500)
        // A full page's own arrow: the tabs have none.
        val arrow = s(R.string.nav_back)
        val log: (SemanticsNode) -> Boolean = { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(arrow) == true }
        // The tabs' own bar, once on the screen.
        val tab = s(R.string.tab_tools)
        val bar: (SemanticsNode) -> Boolean = saying(tab)
        move("Settings > Log", tapOn(saying(s(R.string.settings_log))), log)
        waitListed(s(R.string.review_open))
        Thread.sleep(500)
        move("Log > Review", tapOn(saying(s(R.string.review_open))), review, saying(s(R.string.tab_log)))
        move("Review > Log (Back)", pressBack, saying(s(R.string.tab_log)), review)
        move("Log > Settings (Back)", pressBack, saying(s(R.string.settings_log)))
        waitListed(s(R.string.backup_title))
        Thread.sleep(500)
        move("Settings > Backup", tapOn(saying(s(R.string.backup_title))), saying(s(R.string.backup_now)))
        move("Backup > Settings (Back)", pressBack, bar)
        waitListed(s(R.string.howto_title))
        Thread.sleep(500)
        move("Settings > How to", tapOn(saying(s(R.string.howto_title))), log)
        move("How to > Settings (Back)", pressBack, bar)

        LocalFilesProvider.importTracks(app.env, "Tape", FakeWorld.songs("spotify", 0 until 3))
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitListed(s(R.string.files_manage))
        Thread.sleep(500)
        move("Services > File's playlists", tapOn(saying(s(R.string.files_manage))), log)
        move("File's playlists > Services (Back)", pressBack, saying(s(R.string.files_manage)))

        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitListed(s(R.string.tools_transfer_title))
        Thread.sleep(500)
        move("Tools > Transfer", tapOn(saying(s(R.string.tools_transfer_title))), saying(s(R.string.transfer_title)))
        move("Transfer > Tools (Back)", pressBack, saying(s(R.string.tools_manage_title)))
        check("Log > Review", "Review > Log (Back)")
    }

    /**
     * The frame itself (BackAwareScreen), with pages of two words: whatever page is added to the app, the one that goes
     * stays itself and is not made again, the one that comes is made once, and Back pressed in the middle of the fade
     * is the coming page's, also when that is a page that was just going.
     */
    @Test
    fun theFrameDrawsEachPageAsItselfAndBackIsTheOneThatStays() {
        val a = launch(tabIntent(MainActivity.TAB_SYNCS))
        val at = mutableStateOf("a")
        val made = ArrayList<String>()
        val backs = ArrayList<String>()
        instr.runOnMainSync {
            a.setContent {
                // As MainActivity gives them: a page holds what it shows.
                val now = at.value
                val page: @Composable () -> Unit = androidx.compose.runtime.key(now) { when (now) {
                    "a" -> ({ remember { made += "a" }; ScreenBackHandler { backs += "a" }; Text("page a") })
                    else -> ({ remember { made += now }; ScreenBackHandler { backs += now }; Text("page $now") })
                } }
                BackAwareScreen(now, page)
            }
        }
        waitText("page a")
        Thread.sleep(500)
        made.clear()
        move("a page > another", { at.value = "b" }, saying("page b"), saying("page a"))
        check("a page > another")
        assertEquals(listOf("b"), made)
        // Two frames into a fade.
        fun soon(then: () -> Unit) {
            var done = false
            instr.runOnMainSync { Choreographer.getInstance().postFrameCallback { Choreographer.getInstance().postFrameCallback { then(); done = true } } }
            waitFor("two frames") { done }
        }
        val back = pressBack
        instr.runOnMainSync { at.value = "c" }
        soon(back)
        waitFor("Back in the middle of the fade") { backs.isNotEmpty() }
        assertEquals("the page that comes hears it", listOf("c"), backs)
        Thread.sleep(500)
        backs.clear()
        instr.runOnMainSync { at.value = "a" }
        soon { at.value = "c" }
        soon(back)
        waitFor("Back, the page that was going is back") { backs.isNotEmpty() }
        assertEquals("c", backs.single())
    }
}
