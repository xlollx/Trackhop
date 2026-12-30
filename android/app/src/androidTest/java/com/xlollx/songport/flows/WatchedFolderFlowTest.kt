package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.FolderWatch
import com.xlollx.songport.sync.WatchedFolderRun
import com.xlollx.songport.ui.FileUpdates
import com.xlollx.songport.ui.LibraryImport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The watched folder (#267) on the File playlists' page: chosen, followed, asked about, stopped. */
@RunWith(AndroidJUnit4::class)
class WatchedFolderFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    override fun baseSettings() = super.baseSettings().let { it.copy(connectors = listOf(LocalFilesProvider.id) + it.connectors) }

    /** The folder's files: what each holds, and its date. */
    private val folder = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private var date = 1_000_000_000_000
    private val names = listOf("Slow Ferry", "Tall Grass", "Paper Lanterns", "North Window", "Copper Bells", "Second Snow", "Harbour Road", "Quiet Engine")
    private fun title(i: Int) = names[i % names.size] + if (i < names.size) "" else " ${i / names.size + 1}"
    private fun put(name: String, songs: Iterable<Int>) {
        date += 60_000
        folder[name] = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Paper Owls - ${title(it)}\nMusic/$it.mp3\n" } to date
    }
    private fun songs(id: String) = runBlocking { LocalFilesProvider.tracks(app.env, id) }.map { it.title }

    @Before fun prepare() {
        Intents.init()
        intending(hasAction(Intent.ACTION_OPEN_DOCUMENT_TREE)).respondWith(
            Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMusic%2FPlaylists"))),
        )
        WatchedFolderRun.testSource = object : FolderWatch.Source {
            override fun files() = folder.map { (n, f) -> FolderWatch.Entry(n, f.first.length.toLong(), f.second) }
            override fun open(name: String) = folder.getValue(name).first.byteInputStream()
        }
        put("Road trip.m3u8", 0..5)
    }

    @After fun release() { Intents.release(); WatchedFolderRun.testSource = null; FileUpdates.clear(); LibraryImport.clear() }

    private fun openFiles() {
        launch(tabIntent(MainActivity.TAB_ACCOUNTS))
        waitText(s(R.string.files_manage))
        click(s(R.string.files_manage))
        waitText(s(R.string.fwatch_title))
    }

    @Test
    fun aFolderIsChosenFollowedAskedAboutAndStopped() {
        openFiles()
        waitText(s(R.string.wanted_folder_none))
        assertEquals("off until it is chosen", emptyList<String>(), LocalFilesProvider.entries(app.env).map { it.id })
        click(s(R.string.fwatch_title))
        waitText(s(R.string.fwatch_desc))
        click(s(R.string.wanted_folder_pick))
        waitText("Road trip", 20_000)
        waitText(s(R.string.fwatch_following, 1), substring = true)
        assertEquals((0..5).map(::title), songs("Road trip"))
        compose.waitForIdle(); Thread.sleep(700); snapshot("watched-folder")

        put("Road trip.m3u8", 0..6)
        click(s(R.string.notices_check_now))
        waitText(s(R.string.fwatch_looked, 0, 1, 0), 20_000)
        assertEquals((0..6).map(::title), songs("Road trip"))

        // Another playlist's songs: nothing changes until it is answered.
        put("Road trip.m3u8", 20..26)
        click(s(R.string.notices_check_now))
        waitText(s(R.string.fwatch_another, "Road trip.m3u8", "Road trip"), 20_000)
        assertEquals((0..6).map(::title), songs("Road trip"))
        compose.waitForIdle(); Thread.sleep(700); snapshot("watched-folder-asks")
        click(s(R.string.fileup_look))
        waitText(s(R.string.fileup_another, "Road trip"))
        click(s(R.string.fileup_another_ok))
        click(s(R.string.bell_update_update))
        waitFor("the playlist follows the file") { songs("Road trip") == (20..26).map(::title) }
        waitFor("nothing is asked any more") { FolderWatch.state(app.env).files.getValue("Road trip.m3u8").why == null }

        waitText(s(R.string.games_folder_stop))
        click(s(R.string.games_folder_stop))
        waitFor("stopped") { store.data.settings.watchedFolder.isEmpty() }
        put("Beach.m3u8", 0..3)
        waitText(s(R.string.wanted_folder_none))
        assertEquals(listOf("Road trip"), LocalFilesProvider.entries(app.env).map { it.id })
    }

    @Test
    fun aNoticeOpensTheQuestionAboutItsFile() {
        LocalFilesProvider.importTracks(app.env, "Road trip", listOf(com.xlollx.songport.model.Track("", title(9), listOf("Paper Owls"))))
        store.updateSettings { it.copy(watchedFolder = "content://com.android.externalstorage.documents/tree/primary%3AMusic") }
        val now = System.currentTimeMillis()
        FolderWatch.look(app.env, WatchedFolderRun.testSource, now - 60_000)
        val target = FolderWatch.look(app.env, WatchedFolderRun.testSource, now).notice!!.target
        assertEquals(NotifTarget.WatchedFile("Road trip.m3u8"), target)
        launch(mainIntent().putExtra(MainActivity.EXTRA_TARGET, target.encode()))
        waitText(s(R.string.fileup_exists, "Road trip"))
        click(s(R.string.fileup_new))
        waitFor("a playlist of its own") { FolderWatch.state(app.env).files.getValue("Road trip.m3u8").id == "Road trip (2)" }
        assertEquals(listOf(title(9)), songs("Road trip"))
        // Under the question, the page it is about.
        waitText(s(R.string.files_title))
    }
}
