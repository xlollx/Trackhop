package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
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
import java.io.File

/** Tools › Songs from a text: a discussion pasted or shared, its songs gone through, the list saved as a File playlist. */
@RunWith(AndroidJUnit4::class)
class SongsInTextFlowTest : FlowTest() {
    @Before fun nothingKept() { SongsInTextKept.clear(); SongsInTextKept.request.value = false; SongsInTextKept.run.finished.value = null }

    private val thread = """
        What is the one song you never skip?
        first_person
        2h ago
        Velmora - A Slow Ferry. Every single time.
        other-person
        Tolvane - Meridda
        For me it is "Raindrift" by Northern Kettle, nothing else comes close.
        tolvane - meridda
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
        click("Raindrift")
        waitText(s(R.string.songs_text_save, 2))
        remade()
        waitText(s(R.string.songs_text_save, 2))
        compose.onNode(hasSetTextAction()).performTextReplacement("Never skipped")
        click(s(R.string.songs_text_save, 2))
        waitText(s(R.string.csv_imported, 2))
        waitText(s(R.string.files_send_to))
        val saved = runBlocking { LocalFilesProvider.tracks(app.env, "Never skipped") }
        assertEquals(listOf("A Slow Ferry", "Meridda"), saved.map { it.title })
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

    /** A chat exported from Telegram Desktop, all invented: its songs in the chat's order, nothing of who wrote. */
    @Test
    fun anExportedChatBecomesAFilePlaylist() {
        val f = File(app.cacheDir, "result.json")
        f.writeText("""{"name":"Somebody's shelf","type":"private_group","id":1,"messages":[
            {"id":1,"type":"service","date_unixtime":"1577880000","actor":"Somebody","action":"create_group","title":"Somebody's shelf","text":""},
            {"id":2,"type":"message","date_unixtime":"1577880060","from":"Somebody","file_name":"a.mp3","media_type":"audio_file","performer":"Harbour Lights Club","title":"Slow Ferry","duration_seconds":369,"text":""},
            {"id":3,"type":"message","date_unixtime":"1577966460","from":"Somebody","file_name":"b.flac","media_type":"audio_file","performer":"Paper Owls","title":"Tall Grass","duration_seconds":238,"text":""},
            {"id":4,"type":"message","date_unixtime":"1578052860","from":"Somebody","text":"remember the dentist tomorrow"},
            {"id":5,"type":"message","date_unixtime":"1578139260","from":"Somebody","text":"Northern Kettle - Second Snow"},
            {"id":6,"type":"message","date_unixtime":"1578225660","from":"Somebody","file_name":"c.mp3","media_type":"audio_file","performer":"Mira Tolle","title":"Glasshouse","duration_seconds":269,"text":""},
            {"id":7,"type":"message","date_unixtime":"1578312060","from":"Somebody","file_name":"d.mp3","media_type":"audio_file","performer":"Paper Owls","title":"Tall Grass","duration_seconds":238,"text":""}]}""")
        val page = File(app.cacheDir, "messages.html").apply { writeText("<!DOCTYPE html><html><body>Exported Data</body></html>") }
        var next = page
        Intents.init()
        try {
            intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(next))) }
            launch(tabIntent(MainActivity.TAB_TOOLS))
            waitText(s(R.string.tools_transfer_title))
            click(s(R.string.songs_text_title))
            click(s(R.string.songs_chat_open))
            waitText(s(R.string.songs_chat_not), ms = 20_000)
            picture("chat-1-open")
            next = f
            click(s(R.string.songs_chat_open))
            waitText(s(R.string.songs_text_save, 4), ms = 20_000)
            waitText(s(R.string.songs_chat_found, 6, 4, 0, 1))
            waitText("×2")
            picture("chat-2-review")
            compose.onNode(hasSetTextAction()).performTextReplacement("The shelf")
            click(s(R.string.songs_text_save, 4))
            waitText(s(R.string.csv_imported, 4))
        } finally { Intents.release(); f.delete(); page.delete() }
        val saved = runBlocking { LocalFilesProvider.tracks(app.env, "The shelf") }
        assertEquals(listOf("Slow Ferry", "Tall Grass", "Second Snow", "Glasshouse"), saved.map { it.title })
        assertEquals(369_000L, saved.first().durationMs)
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
