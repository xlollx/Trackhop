package com.xlollx.songport.flows

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.ui.SongsInTextKept
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tools › Songs from a text: a discussion pasted or shared, its songs gone through, the list saved as a File playlist. */
@RunWith(AndroidJUnit4::class)
class SongsInTextFlowTest : FlowTest() {
    @Before fun nothingKept() { SongsInTextKept.clear(); SongsInTextKept.request.value = false; SongsInTextKept.run.finished.value = null }

    private val thread = """
        What is the one song you never skip?
        first_person
        2h ago
        Moderat - A New Error. Every single time.
        other-person
        Bonobo - Kerala
        For me it is "Teardrop" by Massive Attack, nothing else comes close.
        bonobo - kerala
        This one - so good
        Reply
    """.trimIndent()

    @Test
    fun aSharedDiscussionBecomesAFilePlaylist() {
        launch(shareIntent(thread))
        waitText(s(R.string.songs_text_find), ms = 20_000)
        picture("songs-from-a-text-1-paste")
        click(s(R.string.songs_text_find))
        waitText(s(R.string.songs_text_save, 3), ms = 20_000)
        waitText("×2")
        picture("songs-from-a-text-2-review")
        // The remark that reads like a song is there, unticked; one of the songs is left out.
        waitText("so good")
        click("Teardrop")
        waitText(s(R.string.songs_text_save, 2))
        remade()
        waitText(s(R.string.songs_text_save, 2))
        compose.onNode(hasSetTextAction()).performTextReplacement("Never skipped")
        click(s(R.string.songs_text_save, 2))
        waitText(s(R.string.csv_imported, 2))
        waitText(s(R.string.files_send_to))
        val saved = runBlocking { LocalFilesProvider.tracks(app.env, "Never skipped") }
        assertEquals(listOf("A New Error", "Kerala"), saved.map { it.title })
        assertTrue(store.data.jobs.isEmpty())
    }

    @Test
    fun aDiscussionsAddressAloneSaysHowToGoOn() {
        launch(shareIntent("https://www.reddit.com/r/Music/comments/abc/what_do_you_play/"))
        waitText(s(R.string.songs_text_page_only), ms = 20_000)
        picture("songs-from-a-text-3-page-only")
        // Nothing was asked of the site.
        assertTrue(attemptedHosts.none { it.contains("reddit") })
        compose.onNode(hasSetTextAction()).performTextReplacement("nothing in here")
        click(s(R.string.songs_text_find))
        waitText(s(R.string.songs_text_none))
    }

    @Test
    fun theToolIsInTheList() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.songs_text_title))
        waitText(s(R.string.songs_text_intro))
        waitNode("the text's field", hasSetTextAction())
        waitText(s(R.string.songs_text_label))
    }

    /** The screen for people to look at: the new page is there for the test some frames before it is on the screen. */
    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
