package com.xlollx.songport.flows

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.CsvCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * File playlists › Playlists for NewPipe: a backup made here by Android's own SQLite with NewPipe's published
 * schema, a File playlist added to a copy, and the copy opened by Android's SQLite again. The store
 * builds have neither the tool nor its texts, so they are named here, not asked for by their ids.
 */
@RunWith(AndroidJUnit4::class)
class NewPipeFlowTest : FlowTest() {
    private val backup get() = File(app.cacheDir, "np-backup.zip")
    private val saved get() = File(app.cacheDir, "np-saved.zip")
    /** Where "save as" points. */
    @Volatile private var saveTo: File? = null

    @Before fun begin() {
        saved.delete(); makeBackup()
        Intents.init()
        intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(backup))) }
        intending(hasAction(Intent.ACTION_CREATE_DOCUMENT)).respondWithFunction { Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(saveTo))) }
    }

    @After fun end() { Intents.release(); backup.delete(); saved.delete() }

    @android.annotation.SuppressLint("DiscouragedApi")
    private fun np(name: String, vararg args: Any): String = s(app.resources.getIdentifier(name, "string", app.packageName), *args)

    private fun makeBackup() {
        val f = File(app.cacheDir, "np-made.db").also { SQLiteDatabase.deleteDatabase(it) }
        val schema = InstrumentationRegistry.getInstrumentation().context.assets.open("9.sql").bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("--") }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            schema.forEach(db::execSQL)
            db.version = 9
            for (i in 1..300) db.execSQL("INSERT INTO streams (service_id,url,title,stream_type,duration,uploader) VALUES (0,'https://www.youtube.com/watch?v=old%08d','Old $i','VIDEO_STREAM',100,'Me')".format(i))
            db.execSQL("INSERT INTO playlists (name,is_thumbnail_permanent,thumbnail_stream_id,display_index) VALUES ('Mine',0,1,0)")
            for (i in 1..300) db.execSQL("INSERT INTO playlist_stream_join VALUES (1,$i,${i - 1})")
        }
        ZipOutputStream(backup.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("newpipe.db")); z.write(f.readBytes()); z.closeEntry()
            z.putNextEntry(ZipEntry("preferences.json")); z.write("{}".toByteArray()); z.closeEntry()
        }
        SQLiteDatabase.deleteDatabase(f)
    }

    @Test
    fun aStoreBuildHasNoSuchTool() {
        assumeTrue(BuildConfig.STORE_BUILD)
        assertEquals(0, app.resources.getIdentifier("newpipe_title", "string", app.packageName))
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.songs_text_title))
        assertFalse(exists("NewPipe", substring = true))
        click(s(R.string.files_title))
        waitText(s(R.string.csv_import))
        assertFalse("nor in the File playlists", exists("NewPipe", substring = true))
    }

    @Test
    fun aPlaylistGoesIntoACopyOfTheBackup() {
        assumeFalse(BuildConfig.STORE_BUILD)
        val songs = listOf("Kitchen demo" to "Band", "Basement loop" to "Other Band", "Second moon" to "Band").map { (t, a) -> CsvCodec.withStableId(Track(id = "", title = t, artists = listOf(a))) }
        LocalFilesProvider.importTracks(app.env, "Road trip", songs)
        val read = runBlocking { LocalFilesProvider.tracks(app.env, "Road trip") }
        // Two songs a sync matched before; for the third there is no YouTube account to ask.
        store.putMatches(mapOf(FileStore.cacheKey("csv", read[0].id, "youtube") to "newvideo001", FileStore.cacheKey("csv", read[1].id, "youtube") to "newvideo002"))
        val before = backup.readBytes()

        // No row of Tools any more: it is with the other apps, inside the File playlists.
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.files_title))
        waitText(np("newpipe_title"))
        click(np("newpipe_title"))
        waitText(np("newpipe_intro"))
        clickTile(LocalFilesProvider.displayName)
        click(np("newpipe_choose"))
        waitText(np("newpipe_has", 1))
        click("Road trip")
        picture("newpipe-1-choose")
        click(np("newpipe_make"))
        waitText(np("newpipe_added", "Road trip", 2), ms = 20_000)
        waitText(np("newpipe_left", 1))
        picture("newpipe-2-made")

        // Pointed at the backup itself, it says no and writes nothing.
        saveTo = backup
        click(np("newpipe_save"))
        waitText(np("newpipe_same"))
        assertArrayEquals(before, backup.readBytes())
        saveTo = saved
        click(np("newpipe_save"))
        waitText(np("newpipe_saved"), ms = 20_000)
        assertArrayEquals(before, backup.readBytes())

        val f = File(app.cacheDir, "np-after.db").also { SQLiteDatabase.deleteDatabase(it) }
        ZipInputStream(saved.inputStream()).use { z -> assertEquals("newpipe.db", z.nextEntry.name); f.writeBytes(z.readBytes()); assertEquals("preferences.json", z.nextEntry.name) }
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            fun one(q: String) = db.rawQuery(q, null).use { c -> c.moveToFirst(); c.getString(0) }
            assertEquals("ok", one("PRAGMA integrity_check"))
            assertEquals("9", one("PRAGMA user_version"))
            assertEquals("302", one("SELECT count(*) FROM streams"))
            assertEquals("300", one("SELECT count(*) FROM playlist_stream_join WHERE playlist_id=1"))
            assertEquals("https://www.youtube.com/watch?v=newvideo002", one("SELECT s.url FROM playlist_stream_join j JOIN streams s ON s.uid=j.stream_id WHERE j.playlist_id=2 AND j.join_index=1"))
        }
        SQLiteDatabase.deleteDatabase(f)
    }

    /** The screen for people to look at: the new page is there for the test some frames before it is on the screen. */
    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
