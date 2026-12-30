package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.ui.FileUpdates
import com.xlollx.songport.ui.LibraryImport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** "Update from file" (#267): looked at first, written on a tap, undone on the next; a name that is taken is asked about. */
@RunWith(AndroidJUnit4::class)
class FileUpdateFlowTest : FlowTest() {
    // The file is read on another thread, then the sheet comes up.
    override val drawnAsInTheApp = true

    /** The file the stubbed picker answers with. */
    @Volatile private var picked: File? = null

    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf(LocalFilesProvider.id) + it.connectors) }

    private val names = listOf("Slow Ferry", "Tall Grass", "Paper Lanterns", "North Window", "Copper Bells", "Second Snow", "Harbour Road", "Quiet Engine")
    private val bands = listOf("Harbour Lights Club", "Paper Owls", "The Long Shore")
    private fun song(i: Int) = Track(id = "", title = names[i % names.size] + if (i < names.size) "" else " ${i / names.size + 1}", artists = listOf(bands[i % bands.size]))
    private fun file(name: String, songs: Iterable<Int>) = File(app.cacheDir, name).also { picked = it }
        .writeText("#EXTM3U\n" + songs.joinToString("") { i -> song(i).let { "#EXTINF:200,${it.artists[0]} - ${it.title}\nMusic/$i.mp3\n" } })
    private fun songs(id: String) = runBlocking { LocalFilesProvider.tracks(app.env, id) }.map { it.title }
    private fun titles(songs: Iterable<Int>) = songs.map { song(it).title }

    @Before fun prepare() {
        Intents.init()
        intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(picked))) }
        LocalFilesProvider.importTracks(app.env, "Road trip", (0..4).map(::song))
    }

    @After fun release() { Intents.release(); FileUpdates.clear(); LibraryImport.clear(); picked?.delete() }

    private fun openFiles() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.files_manage))
        click(s(R.string.files_manage))
        waitText("Road trip")
    }
    private fun updateFromMenu() {
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(s(R.string.csv_export))).onFirst().performClick()
        waitText(s(R.string.fileup_from))
        click(s(R.string.fileup_from))
    }

    @Test
    fun theChangesAreShownThenWrittenThenUndone() {
        file("export.m3u8", listOf(4, 0, 1, 2, 5, 6))
        openFiles()
        updateFromMenu()
        waitText(s(R.string.fileup_title, "Road trip"))
        waitText(s(R.string.fileup_counts, 2, 1, 4))
        assertTrue(exists("${bands[2]} – Second Snow"))
        assertEquals("looking changes nothing", titles(0..4), songs("Road trip"))
        compose.waitForIdle(); Thread.sleep(700); snapshot("file-update")
        // Still asked, with nothing written, when the phone is turned.
        remade()
        waitText(s(R.string.fileup_counts, 2, 1, 4))
        click(s(R.string.bell_update_update))
        waitText(s(R.string.fileup_done, "Road trip", 2, 1))
        assertEquals(titles(listOf(4, 0, 1, 2, 5, 6)), songs("Road trip"))
        click(s(R.string.bulk_undo))
        waitText(s(R.string.fileup_undone, "Road trip"))
        assertEquals(titles(0..4), songs("Road trip"))
    }

    @Test
    fun anotherPlaylistNeedsATickAndABadFileChangesNothing() {
        file("other.m3u8", 10..16)
        openFiles()
        updateFromMenu()
        waitText(s(R.string.fileup_another, "Road trip"))
        compose.onNode(hasText(s(R.string.bell_update_update))).assertIsNotEnabled()
        compose.waitForIdle(); Thread.sleep(700); snapshot("file-update-another")
        click(s(R.string.fileup_another_ok))
        compose.onNode(hasText(s(R.string.bell_update_update))).assertIsEnabled()
        click(s(R.string.cancel))
        compose.waitForIdle()
        file("empty.m3u8", emptyList())
        updateFromMenu()
        waitText(s(R.string.fileup_empty, "empty.m3u8", "Road trip"))
        assertEquals(titles(0..4), songs("Road trip"))
    }

    @Test
    fun anImportOfATakenNameAsksWhichOne() {
        file("Road trip.m3u8", 0..6)
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.csv_import))
        click(s(R.string.csv_import))
        waitText(s(R.string.fileup_exists, "Road trip"))
        waitText(s(R.string.fileup_counts, 2, 0, 5))
        compose.waitForIdle(); Thread.sleep(700); snapshot("file-update-name-taken")
        click(s(R.string.fileup_new))
        waitText(s(R.string.csv_imported, 7))
        assertEquals(titles(0..6), songs("Road trip (2)"))
        assertEquals(titles(0..4), songs("Road trip"))
        // A list pasted under that name asks the same.
        click(s(R.string.paste_list))
        waitText(s(R.string.paste_list_hint))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_name))).performTextReplacement("Road trip")
        compose.onNode(hasSetTextAction() and hasText(s(R.string.paste_list_text))).performTextReplacement((0..5).joinToString("\n") { i -> song(i).let { "${it.artists[0]} - ${it.title}" } })
        click(s(R.string.import_action))
        waitText(s(R.string.fileup_exists, "Road trip"))
        click(s(R.string.fileup_existing))
        waitText(s(R.string.fileup_done, "Road trip", 1, 0))
        assertEquals(titles(0..5), songs("Road trip"))
        assertEquals(setOf("Road trip", "Road trip (2)"), LocalFilesProvider.entries(app.env).map { it.id }.toSet())
    }

    @Test
    fun ofALibraryTheOnesHereAreUpdatedWhereTicked() {
        val xml = """<?xml version="1.0"?><plist version="1.0"><dict><key>Tracks</key><dict>""" +
            (0..6).joinToString("") { i -> song(i).let { "<key>${i + 1}</key><dict><key>Track ID</key><integer>${i + 1}</integer><key>Name</key><string>${it.title}</string><key>Artist</key><string>${it.artists[0]}</string></dict>" } } +
            """</dict><key>Playlists</key><array>""" + listOf("Road trip" to 0..5, "Rain" to 5..6).joinToString("") { (n, l) ->
                "<dict><key>Name</key><string>$n</string><key>Playlist Items</key><array>" + l.joinToString("") { "<dict><key>Track ID</key><integer>${it + 1}</integer></dict>" } + "</array></dict>"
            } + "</array></dict></plist>"
        LibraryImport.state.value = LibraryImport.State.Picking(267L, "Library.xml", ItunesLibrary.read(xml))
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.fileup_same_names, "Road trip"))
        click(s(R.string.fileup_same_names, "Road trip"))
        compose.waitForIdle(); Thread.sleep(700); snapshot("file-update-library")
        click(plural(R.plurals.library_import, 2, 2))
        waitText(s(R.string.fileup_counts, 1, 0, 5))
        waitText(plural(R.plurals.library_added, 1, 1, "Rain"))
        click(s(R.string.bell_update_update))
        waitText(s(R.string.fileup_done, "Road trip", 1, 0))
        assertEquals(titles(0..5), songs("Road trip"))
        assertEquals(titles(5..6), songs("Rain"))
    }
}
