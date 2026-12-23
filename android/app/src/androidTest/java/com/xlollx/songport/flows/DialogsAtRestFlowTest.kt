package com.xlollx.songport.flows

import android.view.View
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.ServiceCatalog
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.GroupScheduleDialog
import com.xlollx.songport.ui.LibraryImport
import com.xlollx.songport.ui.LibraryImportHost
import com.xlollx.songport.ui.NotifyChannelsScreen
import com.xlollx.songport.ui.ScheduleEditorDialog
import com.xlollx.songport.ui.SchedulesDialog
import com.xlollx.songport.ui.ServiceChooserDialog
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page shown as a dialog comes to rest: on Android 13 and older "Which service?" was laid out again at every
 * frame for as long as it was open, its window being measured at two widths. The layouts of each such window
 * are counted while nothing happens.
 */
@RunWith(AndroidJUnit4::class)
open class DialogsAtRestFlowTest : FlowTest() {
    // The app's own frames, not the test's: a page that never rests would hold the test's clock.
    override val drawnAsInTheApp = true

    @After fun clear() = LibraryImport.clear()

    private val shown = mutableStateOf<(@Composable () -> Unit)?>(null)

    private fun windows(): List<View> { var all = emptyList<View>(); instr.runOnMainSync { all = WindowInspector.getGlobalWindowViews().toList() }; return all }

    /** How many times the dialog's window is laid out in [ms], a while after it opened. */
    private fun layoutsOf(name: String, ms: Long = 2_000, dialog: @Composable () -> Unit): Int {
        val before = windows()
        instr.runOnMainSync { shown.value = dialog }
        var window: View? = null
        waitFor("$name open") { window = windows().firstOrNull { it !in before && it.width > 0 }; window != null }
        // A page that never rests holds this for good: the test then ends by itself, saying where (FlowTest).
        compose.waitForIdle()
        Thread.sleep(2_500)
        var n = 0
        val count = ViewTreeObserver.OnGlobalLayoutListener { n++ }
        var passes = 0
        val pass = ViewTreeObserver.OnPreDrawListener { passes++; true }
        instr.runOnMainSync { window!!.viewTreeObserver.run { addOnGlobalLayoutListener(count); addOnPreDrawListener(pass) } }
        Thread.sleep(ms)
        instr.runOnMainSync { window!!.viewTreeObserver.run { removeOnGlobalLayoutListener(count); removeOnPreDrawListener(pass) } }
        val size = "${window!!.width}x${window!!.height}"
        snapshot("at-rest-$name")
        instr.runOnMainSync { shown.value = null }
        waitFor("$name closed") { window !in windows() }
        android.util.Log.i("tkh.rest", "$name: $n layouts, $passes frames in $ms ms, window $size")
        return n
    }

    @Test fun everyFullPageDialogComesToRest() {
        val timing = SyncJob("s", "Chill", PlaylistRef("spotify", "a", "Chill"), PlaylistRef("deezer", "b", "Chill"))
        store.updateSettings { it.copy(savedSchedules = (1..30).map { n -> SavedSchedule(id = "n$n", name = "Night $n", everyMinutes = 1440, at = "03:00") }) }
        val a = launch()
        a.runOnUiThread { a.setContent { AppTheme { shown.value?.invoke() } } }
        Thread.sleep(1_000)
        val pages = linkedMapOf(
            "schedules" to layoutsOf("schedules") { SchedulesDialog(onClose = {}) },
            "schedule-editor" to layoutsOf("schedule-editor") { ScheduleEditorDialog(store.data.settings.savedSchedules.first(), onClose = {}) },
            "group-schedule" to layoutsOf("group-schedule") { GroupScheduleDialog(timing, onDismiss = {}) { _, _ -> false } },
            "notify-channels" to layoutsOf("notify-channels") { NotifyChannelsScreen(onClose = {}) },
            "library-import" to layoutsOf("library-import") {
                LibraryImport.state.value = LibraryImport.State.Picking(1L, "iTunes Library.xml", ItunesLibrary.read(LIBRARY))
                LibraryImportHost(SnackbarHostState()) { _, _ -> }
            },
        )
        // The chooser's dots under "Recent" are what came and went: at which width depends on how many accounts there are.
        val accounts = listOf("spotify", "deezer", "csv", "jellyfin").mapNotNull { Providers.byId(it) }
        val choosers = (1..accounts.size).map { n ->
            "service-chooser-$n" to layoutsOf("service-chooser-$n") {
                ServiceChooserDialog(ServiceCatalog.Role.ADD, store.data.settings.connectors, accounts.take(n), onDismiss = {}, onPick = {})
            }
        }
        val counted = pages + choosers
        val restless = counted.filterValues { it > 5 }
        assertTrue("Laid out again and again while nothing happens: $restless (all: $counted)", restless.isEmpty())
    }

    /** "Which service?" as it is opened from Accounts, with its strip of accounts: it was the one that never rested. */
    @Test fun whichServiceComesToRest() {
        val a = launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.accounts_intro))
        click(s(R.string.connector_add))
        waitChooser()
        waitText(s(R.string.chooser_recent))
        compose.waitForIdle()
        var n = 0
        val window = windows().last { it !== a.window.decorView && it.width > 0 }
        val pass = ViewTreeObserver.OnGlobalLayoutListener { n++ }
        instr.runOnMainSync { window.viewTreeObserver.addOnGlobalLayoutListener(pass) }
        Thread.sleep(2_000)
        instr.runOnMainSync { window.viewTreeObserver.removeOnGlobalLayoutListener(pass) }
        android.util.Log.i("tkh.rest", "which-service: $n layouts in 2000 ms, window ${window.width}x${window.height}")
        assertTrue("laid out $n times while nothing happens", n <= 5)
    }

    private companion object {
        val LIBRARY = """<?xml version="1.0"?><plist version="1.0"><dict><key>Tracks</key><dict><key>1</key><dict><key>Track ID</key><integer>1</integer><key>Name</key><string>Song</string><key>Artist</key><string>Band</string></dict></dict><key>Playlists</key><array>""" +
            (1..30).joinToString("") { "<dict><key>Name</key><string>Mix $it</string><key>Playlist Items</key><array><dict><key>Track ID</key><integer>1</integer></dict></array></dict>" } +
            """</array></dict></plist>"""
    }
}

/** The same on the Compose rule's own clock, on which the chooser was seen going round. */
@RunWith(AndroidJUnit4::class)
class DialogsAtRestOnTheRulesClockFlowTest : DialogsAtRestFlowTest() {
    override val drawnAsInTheApp = false
}
