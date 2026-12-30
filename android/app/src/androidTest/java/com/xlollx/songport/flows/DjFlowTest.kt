package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasTestTag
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
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.ui.DjKept
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipInputStream

/** Tools › For your DJ program: a playlist with the person's own files in it, and the songs without one listed. */
@RunWith(AndroidJUnit4::class)
class DjFlowTest : FlowTest() {
    private val saved get() = File(app.cacheDir, "dj-saved.zip")

    @Before fun begin() {
        saved.delete(); DjKept.clear(); DjKept.run.finished.value = null
        Intents.init()
        intending(hasAction(Intent.ACTION_CREATE_DOCUMENT)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(saved))) }
    }

    @After fun end() { Intents.release(); saved.delete(); DjKept.clear() }

    private fun song(title: String, artist: String, path: String? = null) = CsvCodec.withStableId(Track(id = "", title = title, artists = listOf(artist), path = path))

    /** The screen for people to look at: the new page is there for the test some frames before it is on the screen. */
    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }

    @Test
    fun aPlaylistForRekordboxHasOnlyMyFiles() {
        LocalFilesProvider.importTracks(app.env, "Friday", listOf(song("Tide", "Nora Vale"), song("Not here", "Mina"), song("Lamp", "Mina")))
        LocalFilesProvider.importTracks(app.env, "My library", listOf(song("Lamp", "Mina", "/music/Mina/lamp.mp3"), song("Tide", "Nora Vale", "/music/Nora/tide.mp3")))
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.dj_title))
        click(s(R.string.dj_title))
        waitText(s(R.string.dj_about))
        click(s(R.string.editor_choose_playlist))
        click("Friday")
        waitText(s(R.string.dj_look))
        picture("dj-1-choose")
        click(s(R.string.dj_look))
        waitText(s(R.string.dj_counts, 2, 1), ms = 20_000)
        waitText(s(R.string.dj_how_rekordbox))
        picture("dj-2-found")
        // A folder that is not whole is said, and nothing is written.
        scrollTo(compose.onNode(hasTestTag("dj_to"))).performTextReplacement("Set")
        click(s(R.string.dj_save))
        waitText(s(R.string.dj_bad_folder))
        assertFalse(saved.exists())
        scrollTo(compose.onNode(hasTestTag("dj_to"))).performTextReplacement("D:/Set")
        click("Traktor")
        waitText(s(R.string.dj_disk))
        picture("dj-3-traktor")
        click("rekordbox")
        click(s(R.string.dj_save))
        waitText(s(R.string.dj_saved, 2, 1), ms = 20_000)
        val files = ZipInputStream(saved.inputStream()).use { z -> generateSequence { z.nextEntry }.associate { it.name to String(z.readBytes()) } }
        assertEquals(setOf("Friday.xml", s(R.string.dj_without) + ".txt"), files.keys)
        assertTrue(files.getValue("Friday.xml").contains("file://localhost/D:/Set/Nora/tide.mp3"))
        assertTrue(files.getValue(s(R.string.dj_without) + ".txt").contains("Not here"))
    }
}
